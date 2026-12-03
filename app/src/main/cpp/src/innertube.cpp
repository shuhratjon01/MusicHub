#include "innertube.h"

#include <algorithm>
#include <chrono>
#include <cstdlib>
#include <ctime>
#include <mutex>
#include <regex>
#include <set>

#include "cache.h"
#include "http_client.h"
#include "log.h"
#include "parser.h"

namespace nb {
namespace {

const char* kMusicBase = "https://music.youtube.com/youtubei/v1/";
const char* kMusicKey = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30";
// Версия веб-клиента YT Music: "1.<вчерашняя дата>.01.00" (так делает и ytmusicapi) — устаревшая версия может давать пустую выдачу
std::string webRemixVersion() {
    time_t t = time(nullptr) - 86400;
    struct tm tmv {};
    gmtime_r(&t, &tmv);
    char buf[32];
    strftime(buf, sizeof(buf), "1.%Y%m%d.01.00", &tmv);
    return buf;
}
const char* kBrowserUA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0";
// Фильтр «Песни» (ytmusicapi: EgWKAQ + II + AWoMEA4QChADEAQQCRAF)
const char* kSongsFilter = "EgWKAQIIAWoMEA4QChADEAQQCRAF";

std::string g_hl = "en";
std::string g_gl = "US";

TtlCache<std::string> g_apiCache(96);
TtlCache<StreamInfo> g_streamCache(256);

std::string errorJson(const std::string& msg) {
    std::string safe;
    for (char c : msg) safe.push_back((c >= 32 && c < 127) ? c : '?');
    return json{{"ok", false}, {"error", safe}}.dump();
}

std::string dumpSafe(const json& j) {
    // ensure_ascii=true -> в JNI уходит чистый ASCII (эмодзи как суррогатные пары \uXXXX)
    return j.dump(-1, ' ', true, json::error_handler_t::replace);
}

// ---- конфигурация веб-клиента, как её получает браузер со страницы music.youtube.com ----
struct WebConfig {
    std::string version, visitorData, apiKey;
};
std::mutex g_cfgMu;
WebConfig g_cfg;
int g_cfgTries = 0;

WebConfig cfgCopy() {
    std::lock_guard<std::mutex> lock(g_cfgMu);
    return g_cfg;
}

std::string apiKey() {
    WebConfig c = cfgCopy();
    return c.apiKey.empty() ? std::string(kMusicKey) : c.apiKey;
}

int hexVal(char c) {
    if (c >= '0' && c <= '9') return c - '0';
    if (c >= 'a' && c <= 'f') return c - 'a' + 10;
    if (c >= 'A' && c <= 'F') return c - 'A' + 10;
    return -1;
}

// Достаёт строковое значение "KEY":"value" из HTML/JS без regex (страница большая)
std::string extractCfgString(const std::string& page, const std::string& key) {
    const std::string pats[] = {"\"" + key + "\":\"", "\"" + key + "\": \"", "\\\"" + key + "\\\":\\\""};
    for (const auto& pat : pats) {
        size_t p = page.find(pat);
        if (p == std::string::npos) continue;
        p += pat.size();
        std::string v;
        while (p < page.size() && v.size() < 700) {
            char c = page[p];
            if (c == '"' || (c == '\\' && p + 1 < page.size() && page[p + 1] == '"')) break;
            if (c == '\\' && p + 5 < page.size() && page[p + 1] == 'u') {
                int h = 0;
                bool ok = true;
                for (int k = 2; k < 6; ++k) {
                    int d = hexVal(page[p + k]);
                    if (d < 0) { ok = false; break; }
                    h = h * 16 + d;
                }
                if (ok && h < 128) { v.push_back(static_cast<char>(h)); p += 6; continue; }
            }
            if (c == '\\' && p + 3 < page.size() && page[p + 1] == 'x') {
                int h1 = hexVal(page[p + 2]), h2 = hexVal(page[p + 3]);
                if (h1 >= 0 && h2 >= 0) { v.push_back(static_cast<char>(h1 * 16 + h2)); p += 4; continue; }
            }
            v.push_back(c);
            ++p;
        }
        if (!v.empty()) return v;
    }
    return "";
}

void ensureWebConfig() {
    {
        std::lock_guard<std::mutex> lock(g_cfgMu);
        if (!g_cfg.visitorData.empty() || g_cfgTries >= 3) return;
        ++g_cfgTries;
    }
    HttpOptions o;
    o.userAgent = kBrowserUA;
    o.timeoutSec = 25;
    o.headers = {"Accept: text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8", "Accept-Language: en-US,en;q=0.9",
                 "Cookie: SOCS=CAI"};
    HttpResponse r = Http::get("https://music.youtube.com/", o);
    if (!r.error.empty()) {
        Log::e("web config: cannot load music.youtube.com: " + r.error);
        return;
    }
    WebConfig c;
    c.visitorData = extractCfgString(r.body, "VISITOR_DATA");
    c.version = extractCfgString(r.body, "INNERTUBE_CLIENT_VERSION");
    c.apiKey = extractCfgString(r.body, "INNERTUBE_API_KEY");
    Log::i("web config: music.youtube.com -> HTTP " + std::to_string(r.status) + ", " + std::to_string(r.body.size()) +
           " bytes; version=" + (c.version.empty() ? "?" : c.version) + " visitorData=" +
           (c.visitorData.empty() ? "NOT FOUND" : c.visitorData.substr(0, 14) + "...") + " apiKey=" + (c.apiKey.empty() ? "?" : "ok"));
    if (c.visitorData.empty()) Log::w("web config: page head: " + r.body.substr(0, 400));
    std::lock_guard<std::mutex> lock(g_cfgMu);
    if (!c.visitorData.empty()) g_cfg.visitorData = c.visitorData;
    if (!c.version.empty()) g_cfg.version = c.version;
    if (!c.apiKey.empty()) g_cfg.apiKey = c.apiKey;
}

json musicContext(const std::string& hlOverride = "", const std::string& glOverride = "") {
    WebConfig c = cfgCopy();
    json client = {{"clientName", "WEB_REMIX"},
                   {"clientVersion", c.version.empty() ? webRemixVersion() : c.version},
                   {"hl", hlOverride.empty() ? g_hl : hlOverride},
                   {"gl", glOverride.empty() ? g_gl : glOverride}};
    if (!c.visitorData.empty()) client["visitorData"] = c.visitorData;
    return json{{"context", {{"client", client}, {"user", json::object()}}}};
}

void collectKeys(const json& j, std::set<std::string>& keys, int depth = 0) {
    if (depth > 100 || keys.size() > 150) return;
    if (j.is_object()) {
        for (auto it = j.begin(); it != j.end(); ++it) {
            keys.insert(it.key());
            collectKeys(it.value(), keys, depth + 1);
        }
    } else if (j.is_array()) {
        for (const auto& e : j) collectKeys(e, keys, depth + 1);
    }
}

// Для диагностики: список ключей и начало «сырого» ответа пишем в журнал
void logRawResponse(const std::string& tag, const json& resp) {
    std::set<std::string> keys;
    collectKeys(resp, keys);
    std::string inv;
    for (const auto& k : keys) inv += k + " ";
    Log::w(tag + " key inventory: " + inv.substr(0, 650));
    const std::string raw = resp.dump(-1, ' ', true, json::error_handler_t::replace);
    for (size_t pos = 0; pos < raw.size() && pos < 2400; pos += 600) {
        Log::w(tag + " raw[" + std::to_string(pos) + "]: " + raw.substr(pos, 600));
    }
}

HttpOptions musicOptions() {
    HttpOptions o;
    o.userAgent = kBrowserUA;
    o.headers = {"Content-Type: application/json",
                 "Accept: */*",
                 "Origin: https://music.youtube.com",
                 "Referer: https://music.youtube.com/",
                 "X-Origin: https://music.youtube.com",
                 "X-YouTube-Client-Name: 67",
                 "Cookie: SOCS=CAI"};
    WebConfig c = cfgCopy();
    o.headers.push_back("X-YouTube-Client-Version: " + (c.version.empty() ? webRemixVersion() : c.version));
    if (!c.visitorData.empty()) o.headers.push_back("X-Goog-Visitor-Id: " + c.visitorData);
    return o;
}

bool postMusic(const std::string& endpointWithQuery, const json& body, json& out, std::string& err) {
    std::string url = std::string(kMusicBase) + endpointWithQuery;
    const std::string shortName = endpointWithQuery.substr(0, endpointWithQuery.find('?'));
    HttpResponse r = Http::post(url, dumpSafe(body), musicOptions());
    if (!r.error.empty()) {
        err = "Network: " + r.error;
        Log::e("POST " + shortName + " failed: " + r.error);
        return false;
    }
    Log::i("POST " + shortName + " -> HTTP " + std::to_string(r.status) + ", " + std::to_string(r.body.size()) + " bytes");
    if (r.status < 200 || r.status >= 300) {
        err = "HTTP " + std::to_string(r.status);
        Log::e("POST " + shortName + " bad status " + std::to_string(r.status) + ": " + r.body.substr(0, 200));
        return false;
    }
    out = json::parse(r.body, nullptr, false);
    if (out.is_discarded()) {
        err = "Invalid JSON from server";
        Log::e("POST " + shortName + ": response is not valid JSON");
        return false;
    }
    {
        std::string vd = jstr(out, "responseContext/visitorData");
        std::lock_guard<std::mutex> lock(g_cfgMu);
        if (g_cfg.visitorData.empty() && !vd.empty()) {
            g_cfg.visitorData = vd;
            Log::i("visitorData taken from server response");
        }
    }
    return true;
}

// ---------- клиенты /player ----------

struct ClientProfile {
    const char* name;
    const char* version;
    const char* nameId;
    const char* userAgent;
    json (*context)(const std::string& hl, const std::string& gl);
};

json ctxAndroidVr(const std::string& hl, const std::string& gl) {
    return json{{"clientName", "ANDROID_VR"},
                {"clientVersion", "1.60.19"},
                {"deviceMake", "Oculus"},
                {"deviceModel", "Quest 3"},
                {"androidSdkVersion", 32},
                {"osName", "Android"},
                {"osVersion", "12L"},
                {"hl", hl},
                {"gl", gl}};
}

json ctxIos(const std::string& hl, const std::string& gl) {
    return json{{"clientName", "IOS"},
                {"clientVersion", "20.10.4"},
                {"deviceMake", "Apple"},
                {"deviceModel", "iPhone16,2"},
                {"osName", "iPhone"},
                {"osVersion", "18.3.2.22D82"},
                {"hl", hl},
                {"gl", gl}};
}

const ClientProfile kClients[] = {
    {"ANDROID_VR", "1.60.19", "28",
     "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
     ctxAndroidVr},
    {"IOS", "20.10.4", "5", "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)", ctxIos},
};

int64_t clenFromUrl(const std::string& url) {
    std::smatch m;
    static const std::regex re("[?&]clen=(\\d+)");
    if (std::regex_search(url, m, re)) return std::atoll(m[1].str().c_str());
    return 0;
}

// Выбор лучшего аудио: m4a/AAC в приоритете (надёжнее для ExoPlayer), затем по битрейту
bool pickAudio(const json& streamingData, int preferItag, StreamInfo& out) {
    const json* fmts = jpath(streamingData, "adaptiveFormats");
    if (!fmts || !fmts->is_array()) return false;
    const json* best = nullptr;
    long long bestScore = -1;
    for (const auto& f : *fmts) {
        std::string mime = jstr(f, "mimeType");
        if (mime.rfind("audio/", 0) != 0) continue;
        if (jstr(f, "url").empty()) continue;  // зашифрованные signatureCipher не поддерживаем
        int itag = f.value("itag", 0);
        long long score = f.value("bitrate", 0);
        if (mime.rfind("audio/mp4", 0) == 0) score += 1000000000LL;
        if (preferItag > 0 && itag == preferItag) score += 100000000000LL;
        if (score > bestScore) {
            bestScore = score;
            best = &f;
        }
    }
    if (!best) return false;
    out.url = jstr(*best, "url");
    out.mime = jstr(*best, "mimeType");
    out.itag = best->value("itag", 0);
    out.bitrate = best->value("bitrate", 0);
    std::string cl = jstr(*best, "contentLength");
    out.contentLength = cl.empty() ? clenFromUrl(out.url) : std::atoll(cl.c_str());
    std::string dur = jstr(*best, "approxDurationMs");
    out.durationMs = dur.empty() ? 0 : std::atoi(dur.c_str());
    return out.contentLength > 0;
}

}  // namespace

void InnerTube::configure(const std::string& hl, const std::string& gl) {
    if (!hl.empty()) g_hl = hl;
    if (!gl.empty()) g_gl = gl;
    g_apiCache.clear();
}

std::string InnerTube::search(const std::string& query, const std::string& continuation) {
    const std::string cacheKey = "s|" + g_hl + "|" + query + "|" + continuation;
    std::string cached;
    if (g_apiCache.get(cacheKey, cached)) return cached;

    ensureWebConfig();
    const std::string base = std::string("search?prettyPrint=false&key=") + apiKey();

    // Продолжение выдачи (подгрузка при прокрутке)
    if (!continuation.empty()) {
        json resp;
        std::string err;
        if (!postMusic(base + "&ctoken=" + continuation + "&continuation=" + continuation, musicContext(), resp, err))
            return errorJson(err);
        SearchPage page = parseSearch(resp);
        Log::i("search continuation -> " + std::to_string(page.tracks.size()) + " tracks");
        std::string out = dumpSafe(toJson(page));
        if (!page.tracks.empty()) g_apiCache.put(cacheKey, out, std::chrono::minutes(10));
        return out;
    }

    if (query.empty()) return errorJson("Empty query");

    // 1) фильтр «Песни», 2) без фильтра, 3) без фильтра с языком/регионом en/US (если регион даёт урезанную выдачу)
    std::string diag;
    for (int attempt = 0; attempt < 3; ++attempt) {
        json body = attempt < 2 ? musicContext("en", "US") : musicContext();
        body["query"] = query;
        if (attempt == 0) body["params"] = kSongsFilter;

        json resp;
        std::string err;
        if (!postMusic(base, body, resp, err)) {
            if (attempt == 2) return errorJson(err);
            diag += "try" + std::to_string(attempt) + " " + err + "; ";
            continue;
        }

        SearchPage page = parseSearch(resp);
        const char* mode = attempt == 0 ? "songs filter, en/US" : (attempt == 1 ? "no filter, en/US" : "no filter, device locale");
        Log::i("search '" + query + "' attempt " + std::to_string(attempt) + " (" + mode + ") -> " +
               std::to_string(page.tracks.size()) + " tracks");
        if (!page.tracks.empty()) {
            std::string out = dumpSafe(toJson(page));
            g_apiCache.put(cacheKey, out, std::chrono::minutes(10));
            return out;
        }
        if (attempt >= 1) logRawResponse("search try" + std::to_string(attempt), resp);
        std::string keys;
        if (resp.is_object()) {
            for (auto it = resp.begin(); it != resp.end(); ++it) keys += it.key() + ",";
        }
        diag += videoIdDiagnostics(resp) + " ";
        diag += "try" + std::to_string(attempt) + " keys=" + keys + " len=" + std::to_string(resp.dump().size()) + "; ";
    }
    Log::e("search: no tracks parsed. " + diag);
    return errorJson("No tracks parsed. " + diag);
}

std::string InnerTube::home() {
    const std::string cacheKey = "home|" + g_hl + "|" + g_gl;
    std::string cached;
    if (g_apiCache.get(cacheKey, cached)) return cached;

    std::vector<Shelf> shelves;
    for (int attempt = 0; attempt < 2 && shelves.empty(); ++attempt) {
        if (attempt == 0) ensureWebConfig();
        json body = attempt == 0 ? musicContext("en", "US") : musicContext();
        body["browseId"] = "FEmusic_home";
        json resp;
        std::string err;
        if (!postMusic(std::string("browse?prettyPrint=false&key=") + apiKey(), body, resp, err)) {
            if (attempt == 1) return errorJson(err);
            continue;
        }
        shelves = parseHome(resp);
        Log::i(std::string("home attempt ") + std::to_string(attempt) + (attempt == 0 ? " (en/US)" : " (device locale)") + " -> " +
               std::to_string(shelves.size()) + " shelves");
        if (shelves.empty()) logRawResponse("home try" + std::to_string(attempt), resp);
    }
    std::string out = dumpSafe(toJson(shelves));
    if (!shelves.empty()) g_apiCache.put(cacheKey, out, std::chrono::minutes(5));
    return out;
}

bool InnerTube::resolveStream(const std::string& videoId, int preferItag, bool forceRefresh, StreamInfo& out,
                              std::string& err, int startClient) {
    const std::string cacheKey = "r|" + videoId + "|" + std::to_string(preferItag);
    if (!forceRefresh && g_streamCache.get(cacheKey, out)) return true;
    if (forceRefresh) g_streamCache.erase(cacheKey);

    std::string lastReason = "No playable audio format";
    const int nClients = static_cast<int>(sizeof(kClients) / sizeof(kClients[0]));
    for (int k = 0; k < nClients; ++k) {
        const int ci = (startClient + k) % nClients;
        const ClientProfile& cp = kClients[ci];
        json body = {{"context", {{"client", cp.context(g_hl, g_gl)}, {"user", json::object()}}},
                     {"videoId", videoId},
                     {"contentCheckOk", true},
                     {"racyCheckOk", true},
                     {"playbackContext", {{"contentPlaybackContext", {{"html5Preference", "HTML5_PREF_WANTS"}}}}}};

        HttpOptions o;
        o.userAgent = cp.userAgent;
        o.headers = {"Content-Type: application/json", std::string("X-YouTube-Client-Name: ") + cp.nameId,
                     std::string("X-YouTube-Client-Version: ") + cp.version, "Origin: https://www.youtube.com",
                     "Cookie: SOCS=CAI"};
        HttpResponse r = Http::post("https://www.youtube.com/youtubei/v1/player?prettyPrint=false", dumpSafe(body), o);
        if (!r.error.empty()) {
            lastReason = "Network: " + r.error;
            Log::e(std::string("player[") + cp.name + "] network error: " + r.error);
            continue;
        }
        if (r.status < 200 || r.status >= 300) {
            lastReason = "HTTP " + std::to_string(r.status);
            Log::e(std::string("player[") + cp.name + "] HTTP " + std::to_string(r.status));
            continue;
        }
        json resp = json::parse(r.body, nullptr, false);
        if (resp.is_discarded()) {
            lastReason = "Invalid JSON from player endpoint";
            Log::e(std::string("player[") + cp.name + "] invalid JSON");
            continue;
        }
        std::string status = jstr(resp, "playabilityStatus/status");
        if (status != "OK") {
            std::string reason = jstr(resp, "playabilityStatus/reason");
            lastReason = std::string(cp.name) + ": " + status + (reason.empty() ? "" : " - " + reason);
            Log::w("player[" + lastReason + "] video=" + videoId);
            continue;
        }
        const json* sd = jpath(resp, "streamingData");
        StreamInfo info;
        if (!sd || !pickAudio(*sd, preferItag, info)) {
            lastReason = std::string(cp.name) + ": no direct audio URL";
            Log::w(std::string("player[") + cp.name + "] no direct audio url (cipher/PO token?) video=" + videoId);
            continue;
        }
        info.videoId = videoId;
        info.userAgent = cp.userAgent;
        info.clientIdx = ci;
        if (info.durationMs == 0) {
            std::string d = jstr(resp, "videoDetails/lengthSeconds");
            if (!d.empty()) info.durationMs = std::atoi(d.c_str()) * 1000;
        }
        long ttl = 6 * 3600;
        std::string exp = jstr(resp, "streamingData/expiresInSeconds");
        if (!exp.empty()) ttl = std::atol(exp.c_str());
        ttl = std::max(60L, ttl - 300);
        g_streamCache.put(cacheKey, info, std::chrono::seconds(ttl));
        Log::i(std::string("resolved ") + videoId + " via " + cp.name + ": itag=" + std::to_string(info.itag) + " " + info.mime +
               " len=" + std::to_string(info.contentLength));
        out = info;
        return true;
    }
    err = lastReason;
    Log::e("resolve " + videoId + " failed: " + lastReason);
    return false;
}

}  // namespace nb
