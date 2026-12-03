#include "stream_session.h"

#include <algorithm>
#include <chrono>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <thread>
#include <unordered_map>
#include <vector>

#include "cache.h"
#include "http_client.h"
#include "log.h"

namespace nb {
namespace {

constexpr int64_t kPlayChunk = 256 * 1024;   // воспроизведение: ~16 c звука при 128 кбит/с
constexpr int64_t kBulkChunk = 1024 * 1024;  // скачивание: меньше запросов
constexpr int kWorkers = 3;

class ThreadPool {
public:
    static ThreadPool& instance() {
        static ThreadPool* pool = new ThreadPool(kWorkers);  // намеренно не освобождается
        return *pool;
    }
    void submit(std::function<void()> fn) {
        {
            std::lock_guard<std::mutex> lock(mu_);
            q_.push_back(std::move(fn));
        }
        cv_.notify_one();
    }

private:
    explicit ThreadPool(int n) {
        for (int i = 0; i < n; ++i) {
            std::thread([this] {
                for (;;) {
                    std::function<void()> job;
                    {
                        std::unique_lock<std::mutex> lock(mu_);
                        cv_.wait(lock, [this] { return !q_.empty(); });
                        job = std::move(q_.front());
                        q_.pop_front();
                    }
                    job();
                }
            }).detach();
        }
    }
    std::mutex mu_;
    std::condition_variable cv_;
    std::deque<std::function<void()>> q_;
};

}  // namespace

StreamSession::StreamSession(StreamInfo info, bool bulk)
    : initial_(info),
      length_(info.contentLength),
      chunkSize_(bulk ? kBulkChunk : kPlayChunk),
      readAhead_(bulk ? 1 : 3),
      maxChunks_(bulk ? 4 : 14),
      chunkCount_((info.contentLength + (bulk ? kBulkChunk : kPlayChunk) - 1) / (bulk ? kBulkChunk : kPlayChunk)),
      info_(info) {}

std::shared_ptr<StreamSession> StreamSession::open(const std::string& videoId, std::string& err, bool bulk) {
    StreamInfo info;
    if (!InnerTube::resolveStream(videoId, 0, false, info, err)) return nullptr;
    if (info.contentLength <= 0) {
        err = "Unknown content length";
        return nullptr;
    }
    Log::i("open stream " + videoId + " (" + std::to_string(info.contentLength) + " bytes)");
    std::shared_ptr<StreamSession> s(new StreamSession(info, bulk));
    {
        std::lock_guard<std::mutex> lock(s->mu_);
        s->schedule(0);  // прогрев: ExoPlayer сразу начнёт читать с начала
    }
    return s;
}

std::string StreamSession::cacheKey(int64_t idx) const {
    return initial_.videoId + "_" + std::to_string(initial_.itag) + "_c" + std::to_string(chunkSize_ / 1024) + "_" + std::to_string(idx);
}

void StreamSession::schedule(int64_t idx) {
    if (idx < 0 || idx >= chunkCount_ || closed_.load()) return;
    if (chunks_.count(idx)) return;
    chunks_[idx] = std::make_shared<Chunk>();
    auto self = shared_from_this();
    ThreadPool::instance().submit([self, idx] { self->fetch(idx); });
}

namespace {

std::string urlParam(const std::string& url, const std::string& key) {
    for (const char* sep : {"?", "&"}) {
        size_t p = url.find(std::string(sep) + key + "=");
        if (p == std::string::npos) continue;
        p += key.size() + 2;
        size_t e = url.find('&', p);
        return url.substr(p, e == std::string::npos ? std::string::npos : e - p);
    }
    return "";
}

// Краткая «анатомия» ссылки для журнала (без секретных подписей)
std::string urlSummary(const std::string& url) {
    size_t s = url.find("://");
    s = s == std::string::npos ? 0 : s + 3;
    size_t e = url.find('/', s);
    std::string host = url.substr(s, e == std::string::npos ? std::string::npos : e - s);
    return host + " c=" + urlParam(url, "c") + " n=" + (urlParam(url, "n").empty() ? "no" : "yes") +
           " pot=" + (urlParam(url, "pot").empty() ? "no" : "yes") + " expire=" + urlParam(url, "expire");
}

std::string printable(const std::string& s, size_t max) {
    std::string out;
    for (size_t i = 0; i < s.size() && out.size() < max; ++i) out.push_back((s[i] >= 32 && s[i] < 127) ? s[i] : '.');
    return out;
}

}  // namespace

void StreamSession::fetch(int64_t idx) {
    const int64_t start = idx * chunkSize_;
    const int64_t want = std::min<int64_t>(chunkSize_, length_ - start);
    std::string data;
    bool ok = false;

    if (!closed_.load()) {
        if (DiskCache::read(cacheKey(idx), data) && static_cast<int64_t>(data.size()) == want) {
            ok = true;
        } else {
            data.clear();
        }
    }

    for (int attempt = 0; !ok && attempt < 5 && !closed_.load(); ++attempt) {
        StreamInfo cur;
        {
            std::lock_guard<std::mutex> lock(infoMu_);
            cur = info_;
        }
        HttpOptions o;
        o.userAgent = cur.userAgent;
        o.acceptEncoding = false;
        o.timeoutSec = 45;
        o.cancel = &closed_;

        // чётные попытки — &range= в URL, нечётные — заголовок Range (разные серверы любят разное)
        const bool useHeader = (attempt % 2 == 1);
        const std::string rng = std::to_string(start) + "-" + std::to_string(start + want - 1);
        std::string url = cur.url;
        if (useHeader) {
            o.headers.push_back("Range: bytes=" + rng);
        } else {
            url += "&range=" + rng;
        }

        HttpResponse r = Http::get(url, o);
        if (r.ok() && static_cast<int64_t>(r.body.size()) == want) {
            data = std::move(r.body);
            ok = true;
            DiskCache::write(cacheKey(idx), data);
            break;
        }
        if (closed_.load()) break;

        Log::w(initial_.videoId + " chunk " + std::to_string(idx) + " attempt " + std::to_string(attempt + 1) + "/5 (" +
               (useHeader ? "Range header" : "range param") + "): HTTP " + std::to_string(r.status) +
               (r.error.empty() ? "" : " " + r.error) + ", got " + std::to_string(r.body.size()) + "/" + std::to_string(want) +
               " bytes" + (r.status >= 400 ? ", body: " + printable(r.body, 120) : "") + " | " + urlSummary(cur.url));

        // Ссылка могла протухнуть или клиент не пускают дальше — берём новую, переключая клиента
        if (r.status == 403 || r.status == 404 || r.status == 410) {
            std::lock_guard<std::mutex> rl(refreshMu_);
            bool stale;
            {
                std::lock_guard<std::mutex> lock(infoMu_);
                stale = (info_.url == cur.url);
            }
            if (stale) {
                StreamInfo fresh;
                std::string err;
                if (InnerTube::resolveStream(initial_.videoId, initial_.itag, true, fresh, err, cur.clientIdx + 1)) {
                    if (fresh.contentLength == length_) {
                        std::lock_guard<std::mutex> lock(infoMu_);
                        info_ = fresh;
                        Log::i(initial_.videoId + ": stream URL refreshed after HTTP " + std::to_string(r.status) +
                               ", client index " + std::to_string(cur.clientIdx) + " -> " + std::to_string(fresh.clientIdx));
                    } else {
                        Log::w(initial_.videoId + ": refreshed URL has different length (" + std::to_string(fresh.contentLength) +
                               " vs " + std::to_string(length_) + "), ignored");
                    }
                } else {
                    Log::w(initial_.videoId + ": URL refresh failed: " + err);
                }
            }
        }
        std::this_thread::sleep_for(std::chrono::milliseconds(r.status == 429 ? 1500 : 300 * (attempt + 1)));
    }

    std::lock_guard<std::mutex> lock(mu_);
    auto it = chunks_.find(idx);
    if (it != chunks_.end()) {
        if (ok) {
            it->second->data = std::move(data);
            it->second->state = Chunk::Ready;
        } else {
            it->second->state = Chunk::Failed;
            if (!closed_.load()) Log::e(initial_.videoId + " chunk " + std::to_string(idx) + " failed after all retries");
        }
    }
    cv_.notify_all();
}

void StreamSession::evictLocked(int64_t centerIdx) {
    while (chunks_.size() > maxChunks_) {
        int64_t victim = -1;
        int64_t worst = -1;
        for (const auto& kv : chunks_) {
            if (kv.second->state == Chunk::Pending) continue;
            int64_t dist = std::llabs(kv.first - centerIdx);
            if (dist > worst) {
                worst = dist;
                victim = kv.first;
            }
        }
        if (victim < 0) break;
        chunks_.erase(victim);  // данные остаются на диске
    }
}

std::shared_ptr<StreamSession::Chunk> StreamSession::acquire(int64_t idx) {
    std::unique_lock<std::mutex> lock(mu_);
    for (int retry = 0; retry < 2; ++retry) {
        if (closed_.load()) return nullptr;
        schedule(idx);
        for (int i = 1; i <= readAhead_; ++i) schedule(idx + i);
        auto found = chunks_.find(idx);
        if (found == chunks_.end()) return nullptr;
        auto chunk = found->second;
        cv_.wait(lock, [&] { return chunk->state != Chunk::Pending || closed_.load(); });
        if (closed_.load()) return nullptr;
        if (chunk->state == Chunk::Ready) {
            evictLocked(idx);
            return chunk;
        }
        chunks_.erase(idx);  // Failed -> даём шанс повторной загрузки
    }
    return nullptr;
}

int64_t StreamSession::read(int64_t position, uint8_t* dst, int64_t n) {
    if (closed_.load()) return -1;
    if (position < 0) return -1;
    if (position >= length_) return 0;
    n = std::min(n, length_ - position);

    int64_t total = 0;
    while (total < n) {
        const int64_t pos = position + total;
        const int64_t idx = pos / chunkSize_;
        auto chunk = acquire(idx);
        if (!chunk) return total > 0 ? total : -1;
        const int64_t off = pos - idx * chunkSize_;
        const int64_t avail = static_cast<int64_t>(chunk->data.size()) - off;
        if (avail <= 0) return total > 0 ? total : -1;
        const int64_t take = std::min(avail, n - total);
        std::memcpy(dst + total, chunk->data.data() + off, static_cast<size_t>(take));
        total += take;
    }
    return total;
}

void StreamSession::close() {
    closed_ = true;
    std::lock_guard<std::mutex> lock(mu_);
    cv_.notify_all();
}

// ---------- реестр ----------

namespace {
std::mutex g_regMu;
std::unordered_map<int64_t, std::shared_ptr<StreamSession>> g_sessions;
int64_t g_nextHandle = 1;
}  // namespace

int64_t StreamRegistry::open(const std::string& videoId, std::string& err, bool bulk) {
    auto s = StreamSession::open(videoId, err, bulk);
    if (!s) return 0;
    std::lock_guard<std::mutex> lock(g_regMu);
    int64_t h = g_nextHandle++;
    g_sessions[h] = std::move(s);
    return h;
}

std::shared_ptr<StreamSession> StreamRegistry::get(int64_t handle) {
    std::lock_guard<std::mutex> lock(g_regMu);
    auto it = g_sessions.find(handle);
    return it == g_sessions.end() ? nullptr : it->second;
}

void StreamRegistry::close(int64_t handle) {
    std::shared_ptr<StreamSession> s;
    {
        std::lock_guard<std::mutex> lock(g_regMu);
        auto it = g_sessions.find(handle);
        if (it == g_sessions.end()) return;
        s = std::move(it->second);
        g_sessions.erase(it);
    }
    s->close();
}

}  // namespace nb
