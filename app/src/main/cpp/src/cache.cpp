#include "cache.h"

#include <dirent.h>
#include <sys/stat.h>
#include <unistd.h>
#include <utime.h>

#include <algorithm>
#include <atomic>
#include <cstdio>
#include <vector>

namespace nb {
namespace {

std::mutex g_mu;
std::string g_dir;
int64_t g_max = 256LL * 1024 * 1024;
std::atomic<int64_t> g_total{0};

struct FileInfo {
    std::string path;
    int64_t size;
    time_t mtime;
};

std::string sanitize(const std::string& key) {
    std::string s;
    s.reserve(key.size());
    for (char ch : key) {
        bool ok = (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9') ||
                  ch == '_' || ch == '-';
        s.push_back(ok ? ch : '_');
    }
    return s;
}

std::vector<FileInfo> listFiles() {
    std::vector<FileInfo> files;
    DIR* d = opendir(g_dir.c_str());
    if (!d) return files;
    while (dirent* e = readdir(d)) {
        if (e->d_name[0] == '.') continue;
        std::string p = g_dir + "/" + e->d_name;
        struct stat st {};
        if (stat(p.c_str(), &st) == 0 && S_ISREG(st.st_mode)) {
            files.push_back({p, static_cast<int64_t>(st.st_size), st.st_mtime});
        }
    }
    closedir(d);
    return files;
}

// вызывается под g_mu
void trimLocked() {
    if (g_total.load() <= g_max) return;
    auto files = listFiles();
    std::sort(files.begin(), files.end(), [](const FileInfo& a, const FileInfo& b) { return a.mtime < b.mtime; });
    int64_t total = 0;
    for (const auto& f : files) total += f.size;
    const int64_t target = g_max * 9 / 10;
    for (const auto& f : files) {
        if (total <= target) break;
        if (unlink(f.path.c_str()) == 0) total -= f.size;
    }
    g_total = total;
}

}  // namespace

void DiskCache::init(const std::string& dir, int64_t maxBytes) {
    std::lock_guard<std::mutex> lock(g_mu);
    g_dir = dir;
    g_max = maxBytes;
    mkdir(dir.c_str(), 0700);
    int64_t total = 0;
    for (const auto& f : listFiles()) total += f.size;
    g_total = total;
    trimLocked();
}

bool DiskCache::read(const std::string& key, std::string& out) {
    std::string path;
    {
        std::lock_guard<std::mutex> lock(g_mu);
        if (g_dir.empty()) return false;
        path = g_dir + "/" + sanitize(key);
    }
    FILE* f = fopen(path.c_str(), "rb");
    if (!f) return false;
    fseek(f, 0, SEEK_END);
    long len = ftell(f);
    fseek(f, 0, SEEK_SET);
    if (len < 0) {
        fclose(f);
        return false;
    }
    out.resize(static_cast<size_t>(len));
    size_t got = len > 0 ? fread(&out[0], 1, static_cast<size_t>(len), f) : 0;
    fclose(f);
    if (got != static_cast<size_t>(len)) {
        out.clear();
        return false;
    }
    utime(path.c_str(), nullptr);  // «touch» для LRU
    return true;
}

void DiskCache::write(const std::string& key, const std::string& data) {
    std::lock_guard<std::mutex> lock(g_mu);
    if (g_dir.empty()) return;
    const std::string path = g_dir + "/" + sanitize(key);
    const std::string tmp = path + ".tmp";
    FILE* f = fopen(tmp.c_str(), "wb");
    if (!f) return;
    size_t put = fwrite(data.data(), 1, data.size(), f);
    fclose(f);
    if (put != data.size()) {
        unlink(tmp.c_str());
        return;
    }
    if (rename(tmp.c_str(), path.c_str()) != 0) {
        unlink(tmp.c_str());
        return;
    }
    g_total += static_cast<int64_t>(data.size());
    trimLocked();
}

int64_t DiskCache::sizeBytes() {
    std::lock_guard<std::mutex> lock(g_mu);
    int64_t total = 0;
    for (const auto& f : listFiles()) total += f.size;
    g_total = total;
    return total;
}

void DiskCache::clear() {
    std::lock_guard<std::mutex> lock(g_mu);
    for (const auto& f : listFiles()) unlink(f.path.c_str());
    g_total = 0;
}

}  // namespace nb
