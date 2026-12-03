#pragma once
#include <atomic>
#include <string>
#include <vector>

namespace nb {

struct HttpResponse {
    long status = 0;
    std::string body;
    std::string error;  // непусто, если сбой на уровне транспорта
    bool ok() const { return error.empty() && status >= 200 && status < 300; }
};

struct HttpOptions {
    std::vector<std::string> headers;
    std::string userAgent;
    long timeoutSec = 30;
    bool acceptEncoding = true;               // gzip/deflate для JSON, выключаем для медиа
    const std::atomic<bool>* cancel = nullptr;  // если станет true — запрос прерывается
};

class Http {
public:
    static void init(const std::string& caBundlePath);
    static HttpResponse get(const std::string& url, const HttpOptions& opts);
    static HttpResponse post(const std::string& url, const std::string& body, const HttpOptions& opts);
};

}  // namespace nb
