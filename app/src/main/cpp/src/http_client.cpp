#include "http_client.h"

#include <curl/curl.h>

#include <mutex>

namespace nb {
namespace {

std::string g_caBundle;
std::once_flag g_curlInit;

size_t writeCb(char* ptr, size_t size, size_t nmemb, void* userdata) {
    auto* out = static_cast<std::string*>(userdata);
    out->append(ptr, size * nmemb);
    return size * nmemb;
}

int progressCb(void* userdata, curl_off_t, curl_off_t, curl_off_t, curl_off_t) {
    auto* cancel = static_cast<const std::atomic<bool>*>(userdata);
    return (cancel && cancel->load()) ? 1 : 0;
}

// Один easy-handle на поток: переиспользуется keep-alive соединение
struct HandleHolder {
    CURL* h;
    HandleHolder() : h(curl_easy_init()) {}
    ~HandleHolder() {
        if (h) curl_easy_cleanup(h);
    }
};

CURL* threadHandle() {
    thread_local HandleHolder holder;
    return holder.h;
}

HttpResponse perform(const std::string& url, const std::string* postBody, const HttpOptions& o) {
    HttpResponse resp;
    CURL* c = threadHandle();
    if (!c) {
        resp.error = "curl_easy_init failed";
        return resp;
    }
    curl_easy_reset(c);

    curl_easy_setopt(c, CURLOPT_URL, url.c_str());
    curl_easy_setopt(c, CURLOPT_WRITEFUNCTION, writeCb);
    curl_easy_setopt(c, CURLOPT_WRITEDATA, &resp.body);
    curl_easy_setopt(c, CURLOPT_FOLLOWLOCATION, 1L);
    curl_easy_setopt(c, CURLOPT_MAXREDIRS, 5L);
    curl_easy_setopt(c, CURLOPT_NOSIGNAL, 1L);
    curl_easy_setopt(c, CURLOPT_CONNECTTIMEOUT, 15L);
    curl_easy_setopt(c, CURLOPT_TIMEOUT, o.timeoutSec);
    curl_easy_setopt(c, CURLOPT_LOW_SPEED_LIMIT, 1024L);
    curl_easy_setopt(c, CURLOPT_LOW_SPEED_TIME, 20L);
    curl_easy_setopt(c, CURLOPT_TCP_KEEPALIVE, 1L);
    curl_easy_setopt(c, CURLOPT_SSL_VERIFYPEER, 1L);
    curl_easy_setopt(c, CURLOPT_SSL_VERIFYHOST, 2L);
    if (!g_caBundle.empty()) curl_easy_setopt(c, CURLOPT_CAINFO, g_caBundle.c_str());
    if (o.acceptEncoding) curl_easy_setopt(c, CURLOPT_ACCEPT_ENCODING, "");  // результат не критичен
    if (!o.userAgent.empty()) curl_easy_setopt(c, CURLOPT_USERAGENT, o.userAgent.c_str());

    if (postBody) {
        curl_easy_setopt(c, CURLOPT_POST, 1L);
        curl_easy_setopt(c, CURLOPT_POSTFIELDS, postBody->data());
        curl_easy_setopt(c, CURLOPT_POSTFIELDSIZE_LARGE, static_cast<curl_off_t>(postBody->size()));
    }

    if (o.cancel) {
        curl_easy_setopt(c, CURLOPT_XFERINFOFUNCTION, progressCb);
        curl_easy_setopt(c, CURLOPT_XFERINFODATA, const_cast<std::atomic<bool>*>(o.cancel));
        curl_easy_setopt(c, CURLOPT_NOPROGRESS, 0L);
    }

    curl_slist* list = nullptr;
    for (const auto& h : o.headers) list = curl_slist_append(list, h.c_str());
    if (list) curl_easy_setopt(c, CURLOPT_HTTPHEADER, list);

    CURLcode rc = curl_easy_perform(c);
    if (rc != CURLE_OK) {
        resp.error = curl_easy_strerror(rc);
    } else {
        curl_easy_getinfo(c, CURLINFO_RESPONSE_CODE, &resp.status);
    }
    if (list) curl_slist_free_all(list);
    return resp;
}

}  // namespace

void Http::init(const std::string& caBundlePath) {
    g_caBundle = caBundlePath;
    std::call_once(g_curlInit, [] { curl_global_init(CURL_GLOBAL_DEFAULT); });
}

HttpResponse Http::get(const std::string& url, const HttpOptions& opts) {
    return perform(url, nullptr, opts);
}

HttpResponse Http::post(const std::string& url, const std::string& body, const HttpOptions& opts) {
    return perform(url, &body, opts);
}

}  // namespace nb
