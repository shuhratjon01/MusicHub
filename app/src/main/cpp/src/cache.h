#pragma once
#include <chrono>
#include <cstdint>
#include <list>
#include <mutex>
#include <string>
#include <unordered_map>

namespace nb {

// Потокобезопасный LRU-кэш с TTL (кэш ответов API и разрешённых ссылок на потоки)
template <class V>
class TtlCache {
    using Clock = std::chrono::steady_clock;
    struct Entry {
        std::string key;
        V value;
        Clock::time_point expires;
    };

public:
    explicit TtlCache(size_t capacity) : cap_(capacity) {}

    bool get(const std::string& key, V& out) {
        std::lock_guard<std::mutex> lock(mu_);
        auto it = map_.find(key);
        if (it == map_.end()) return false;
        if (Clock::now() > it->second->expires) {
            order_.erase(it->second);
            map_.erase(it);
            return false;
        }
        order_.splice(order_.begin(), order_, it->second);
        out = it->second->value;
        return true;
    }

    void put(const std::string& key, V value, std::chrono::seconds ttl) {
        std::lock_guard<std::mutex> lock(mu_);
        auto it = map_.find(key);
        if (it != map_.end()) {
            order_.erase(it->second);
            map_.erase(it);
        }
        order_.push_front(Entry{key, std::move(value), Clock::now() + ttl});
        map_[key] = order_.begin();
        while (map_.size() > cap_) {
            map_.erase(order_.back().key);
            order_.pop_back();
        }
    }

    void erase(const std::string& key) {
        std::lock_guard<std::mutex> lock(mu_);
        auto it = map_.find(key);
        if (it == map_.end()) return;
        order_.erase(it->second);
        map_.erase(it);
    }

    void clear() {
        std::lock_guard<std::mutex> lock(mu_);
        order_.clear();
        map_.clear();
    }

private:
    size_t cap_;
    std::mutex mu_;
    std::list<Entry> order_;
    std::unordered_map<std::string, typename std::list<Entry>::iterator> map_;
};

// Дисковый кэш аудио-чанков с вытеснением по давности (mtime)
class DiskCache {
public:
    static void init(const std::string& dir, int64_t maxBytes);
    static bool read(const std::string& key, std::string& out);
    static void write(const std::string& key, const std::string& data);
    static int64_t sizeBytes();
    static void clear();
};

}  // namespace nb
