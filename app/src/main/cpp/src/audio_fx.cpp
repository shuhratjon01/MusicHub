#include "audio_fx.h"

#include <algorithm>
#include <cmath>

namespace nb {
namespace {
constexpr double kPi = 3.14159265358979323846;
const double kBandFreqs[AudioFx::kBands] = {50, 90, 160, 280, 500, 900, 1600, 2800, 5000, 8000, 12000, 16000};

inline float softClip(float x) {
    const float t = 0.85f;
    float a = std::fabs(x);
    if (a <= t) return x;
    float over = (a - t) / (1.f - t);
    float y = t + (1.f - t) * std::tanh(over);
    return x < 0 ? -y : y;
}
}  // namespace

AudioFx& AudioFx::get() {
    static AudioFx instance;
    return instance;
}

AudioFx::AudioFx() {
    for (auto& b : bands_) b.store(0.f);
    smooth_.fill(0.f);
    acc_.assign(kWindow, 0.f);
    hann_.resize(kWindow);
    for (size_t i = 0; i < kWindow; ++i) {
        hann_[i] = static_cast<float>(0.5 * (1.0 - std::cos(2.0 * kPi * i / (kWindow - 1))));
    }
}

void AudioFx::configure(int sampleRate, int channels) {
    sampleRate_ = std::max(8000, sampleRate);
    channels_ = std::clamp(channels, 1, 2);
    for (int b = 0; b < kBands; ++b) {
        valid_[b] = kBandFreqs[b] < sampleRate_ * 0.45;
        coeff_[b] = 2.0 * std::cos(2.0 * kPi * kBandFreqs[b] / sampleRate_);
    }
    appliedVersion_ = -1;
    reset();
}

void AudioFx::reset() {
    z1_[0] = z1_[1] = z2_[0] = z2_[1] = 0;
    accPos_ = 0;
    smooth_.fill(0.f);
    for (auto& b : bands_) b.store(0.f);
}

void AudioFx::setBassDb(float db) {
    bassDb_.store(std::clamp(db, -12.f, 15.f));
    paramVersion_.fetch_add(1);
}

// RBJ low-shelf, f0 = 110 Гц, S = 1
void AudioFx::updateCoefficients() {
    const double dB = bassDb_.load();
    bassActive_ = std::fabs(dB) > 0.05;
    if (!bassActive_) return;
    const double A = std::pow(10.0, dB / 40.0);
    const double w0 = 2.0 * kPi * 110.0 / sampleRate_;
    const double cs = std::cos(w0), sn = std::sin(w0);
    const double alpha = sn / 2.0 * std::sqrt(2.0);
    const double sq = 2.0 * std::sqrt(A) * alpha;
    const double b0 = A * ((A + 1) - (A - 1) * cs + sq);
    const double b1 = 2 * A * ((A - 1) - (A + 1) * cs);
    const double b2 = A * ((A + 1) - (A - 1) * cs - sq);
    const double a0 = (A + 1) + (A - 1) * cs + sq;
    const double a1 = -2 * ((A - 1) + (A + 1) * cs);
    const double a2 = (A + 1) + (A - 1) * cs - sq;
    bq_.b0 = b0 / a0;
    bq_.b1 = b1 / a0;
    bq_.b2 = b2 / a0;
    bq_.a1 = a1 / a0;
    bq_.a2 = a2 / a0;
}

void AudioFx::process(int16_t* s, size_t count) {
    const int ver = paramVersion_.load();
    if (ver != appliedVersion_) {
        updateCoefficients();
        appliedVersion_ = ver;
    }
    const int ch = channels_;
    const size_t frames = count / ch;
    for (size_t i = 0; i < frames; ++i) {
        float mono = 0.f;
        for (int c = 0; c < ch; ++c) {
            float x = s[i * ch + c] * (1.0f / 32768.0f);
            if (bassActive_) {
                // transposed direct form II
                double y = bq_.b0 * x + z1_[c];
                z1_[c] = bq_.b1 * x - bq_.a1 * y + z2_[c];
                z2_[c] = bq_.b2 * x - bq_.a2 * y;
                float f = softClip(static_cast<float>(y));
                s[i * ch + c] = static_cast<int16_t>(std::lrintf(std::clamp(f, -1.f, 1.f) * 32767.f));
                x = f;
            }
            mono += x;
        }
        acc_[accPos_++] = mono / ch;
        if (accPos_ == kWindow) {
            analyze();
            accPos_ = 0;
        }
    }
}

void AudioFx::analyze() {
    for (int b = 0; b < kBands; ++b) {
        float level = 0.f;
        if (valid_[b]) {
            double s1 = 0, s2 = 0;
            const double coeff = coeff_[b];
            for (size_t n = 0; n < kWindow; ++n) {
                double s0 = acc_[n] * hann_[n] + coeff * s1 - s2;
                s2 = s1;
                s1 = s0;
            }
            double power = s1 * s1 + s2 * s2 - coeff * s1 * s2;
            double amp = 2.0 * std::sqrt(std::max(0.0, power)) / (kWindow * 0.5);
            double db = 20.0 * std::log10(amp + 1e-9) + b * 1.6;  // компенсация наклона спектра
            level = static_cast<float>(std::clamp((db + 62.0) / 52.0, 0.0, 1.0));
        }
        smooth_[b] = std::max(level, smooth_[b] * 0.8f);
        bands_[b].store(smooth_[b]);
    }
}

void AudioFx::getBands(float* out, int n) const {
    for (int i = 0; i < n; ++i) out[i] = i < kBands ? bands_[i].load() : 0.f;
}

}  // namespace nb
