#pragma once
#include <array>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace nb {

// Обработка PCM16 в реальном времени: низкочастотная полка (bass boost) + мягкий лимитер
// + спектр на 12 полос (Гёрцель с окном Ханна) для визуализатора.
class AudioFx {
public:
    static constexpr int kBands = 12;
    static AudioFx& get();

    void configure(int sampleRate, int channels);
    void reset();
    void setBassDb(float db);
    // samples — interleaved int16, count = frames * channels; обрабатывается на месте
    void process(int16_t* samples, size_t count);
    void getBands(float* out, int n) const;

private:
    AudioFx();
    void updateCoefficients();
    void analyze();

    struct Biquad {
        double b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0;
    };

    static constexpr size_t kWindow = 2048;

    std::atomic<float> bassDb_{0.f};
    std::atomic<int> paramVersion_{0};
    int appliedVersion_ = -1;

    int sampleRate_ = 44100;
    int channels_ = 2;
    Biquad bq_;
    double z1_[2] = {0, 0};
    double z2_[2] = {0, 0};
    bool bassActive_ = false;

    std::vector<float> acc_;
    size_t accPos_ = 0;
    std::vector<float> hann_;
    std::array<double, kBands> coeff_{};
    std::array<bool, kBands> valid_{};
    std::array<float, kBands> smooth_{};
    std::array<std::atomic<float>, kBands> bands_;
};

}  // namespace nb
