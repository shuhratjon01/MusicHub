#include "log.h"

#include <sys/time.h>

#include <ctime>
#include <deque>
#include <mutex>

#ifdef __ANDROID__
#include <android/log.h>
#endif

namespace nb {
namespace {
std::mutex g_mu;
std::deque<std::string> g_lines;
constexpr size_t kMaxLines = 500;
constexpr size_t kMaxLen = 700;
}  // namespace

void Log::add(char level, const std::string& msgIn) {
    std::string msg = msgIn.size() > kMaxLen ? msgIn.substr(0, kMaxLen) + "..." : msgIn;

    timeval tv {};
    gettimeofday(&tv, nullptr);
    time_t sec = tv.tv_sec;
    tm lt {};
    localtime_r(&sec, &lt);
    char ts[32];
    snprintf(ts, sizeof(ts), "%02d:%02d:%02d.%03d", lt.tm_hour, lt.tm_min, lt.tm_sec, static_cast<int>(tv.tv_usec / 1000));

    std::string line = std::string(ts) + " [" + level + "] " + msg;
    {
        std::lock_guard<std::mutex> lock(g_mu);
        g_lines.push_back(line);
        while (g_lines.size() > kMaxLines) g_lines.pop_front();
    }
#ifdef __ANDROID__
    __android_log_print(level == 'E' ? ANDROID_LOG_ERROR : (level == 'W' ? ANDROID_LOG_WARN : ANDROID_LOG_INFO),
                        "NativeBeat", "%s", msg.c_str());
#endif
}

std::string Log::dump() {
    std::lock_guard<std::mutex> lock(g_mu);
    std::string out;
    for (const auto& l : g_lines) {
        out += l;
        out += '\n';
    }
    return out;
}

void Log::clear() {
    std::lock_guard<std::mutex> lock(g_mu);
    g_lines.clear();
}

}  // namespace nb
