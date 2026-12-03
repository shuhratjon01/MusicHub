#pragma once
#include <cstdint>
#include <string>

namespace nb {

struct StreamInfo {
    std::string videoId;
    std::string url;
    std::string mime;
    std::string userAgent;  // UA клиента, под которым получена ссылка
    int itag = 0;
    int bitrate = 0;
    int64_t contentLength = 0;
    int durationMs = 0;
    int clientIdx = 0;  // каким клиентом получена ссылка (для переключения при 403)
};

class InnerTube {
public:
    static void configure(const std::string& hl, const std::string& gl);

    // Возвращают нормализованный JSON: {"ok":true,...} либо {"ok":false,"error":"..."}
    static std::string search(const std::string& query, const std::string& continuation);
    static std::string home();

    // Получить прямую ссылку на аудиопоток (с кэшем и перебором клиентов)
    static bool resolveStream(const std::string& videoId, int preferItag, bool forceRefresh, StreamInfo& out,
                              std::string& err, int startClient = 0);
};

}  // namespace nb
