#pragma once
#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <functional>
#include <map>
#include <memory>
#include <mutex>
#include <string>

#include "innertube.h"

namespace nb {

// Чанковый читатель аудиопотока: сеть (curl, Range) -> RAM-окно -> дисковый кэш.
// Читается из любого потока через read(position, ...), в т.ч. при перемотке.
class StreamSession : public std::enable_shared_from_this<StreamSession> {
public:
    // bulk=true — режим скачивания: крупные чанки, минимум параллельных запросов
    static std::shared_ptr<StreamSession> open(const std::string& videoId, std::string& err, bool bulk = false);

    int64_t length() const { return length_; }
    const StreamInfo& initialInfo() const { return initial_; }

    // >0 — прочитано байт, 0 — конец потока, <0 — ошибка/закрыт
    int64_t read(int64_t position, uint8_t* dst, int64_t n);
    void close();

private:
    struct Chunk {
        enum State { Pending, Ready, Failed } state = Pending;
        std::string data;
    };

    StreamSession(StreamInfo info, bool bulk);
    std::shared_ptr<Chunk> acquire(int64_t idx);
    void schedule(int64_t idx);  // под mu_
    void fetch(int64_t idx);
    void evictLocked(int64_t centerIdx);
    std::string cacheKey(int64_t idx) const;

    StreamInfo initial_;
    int64_t length_;
    int64_t chunkSize_;
    int readAhead_;
    size_t maxChunks_;
    int64_t chunkCount_;

    std::mutex infoMu_;
    StreamInfo info_;
    std::mutex refreshMu_;

    std::mutex mu_;
    std::condition_variable cv_;
    std::map<int64_t, std::shared_ptr<Chunk>> chunks_;
    std::atomic<bool> closed_{false};
};

// Реестр открытых сессий: JNI оперирует числовыми дескрипторами
class StreamRegistry {
public:
    static int64_t open(const std::string& videoId, std::string& err, bool bulk = false);
    static std::shared_ptr<StreamSession> get(int64_t handle);
    static void close(int64_t handle);
};

}  // namespace nb
