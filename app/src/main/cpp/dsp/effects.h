// SONIQ DSP - effect building blocks (header-only, no allocation in process paths).
#pragma once
#include <algorithm>
#include <cmath>
#include <vector>
#include "biquad.h"

namespace soniq {

constexpr float kPi = 3.14159265358979f;

inline float dbToLin(float db) { return std::exp(db * 0.11512925465f); }
inline float linToDb(float x) { return 8.685889638f * std::log(std::max(x, 1e-9f)); }

// Smooth 0..1 ramp used to crossfade effects in/out without clicks.
struct Ramp {
    float v = 0.f;
    inline float step(bool on, float inc) {
        if (on) { v += inc; if (v > 1.f) v = 1.f; }
        else    { v -= inc; if (v < 0.f) v = 0.f; }
        return v;
    }
};

struct OnePoleLP {
    float y = 0.f, a = 0.f;
    void setCutoff(double fc, double fs) { a = 1.f - std::exp(-2.0 * 3.14159265358979 * fc / fs); }
    inline float process(float x) { y += a * (x - y); if (std::fabs(y) < 1e-20f) y = 0.f; return y; }
    void reset() { y = 0.f; }
};

// Circular delay line with linear-interpolated fractional read.
// After push(x), read(0) == x (newest sample).
class DelayLine {
public:
    void init(int maxSamples) {
        int n = 1;
        while (n < maxSamples + 4) n <<= 1;
        buf_.assign(n, 0.f);
        mask_ = n - 1;
        w_ = 0;
    }
    void clear() { std::fill(buf_.begin(), buf_.end(), 0.f); w_ = 0; }
    inline void push(float x) { w_ = (w_ + 1) & mask_; buf_[w_] = x; }
    inline float read(float d) const {
        int i = static_cast<int>(d);
        float f = d - static_cast<float>(i);
        float s0 = buf_[(w_ - i) & mask_];
        float s1 = buf_[(w_ - i - 1) & mask_];
        return s0 + f * (s1 - s0);
    }
    int capacity() const { return mask_ + 1; }
private:
    std::vector<float> buf_;
    int mask_ = 0, w_ = 0;
};

// ---------------------------------------------------------------- Compressor
class Compressor {
public:
    void prepare(double fs) { fs_ = fs; gr_ = 0.f; }
    void reset() { gr_ = 0.f; }
    void setParams(float threshDb, float ratio, float attackMs, float releaseMs, float makeupDb) {
        thresh_ = threshDb;
        ratio_ = std::max(1.f, ratio);
        atk_ = std::exp(-1.f / (0.001f * std::max(0.1f, attackMs) * static_cast<float>(fs_)));
        rel_ = std::exp(-1.f / (0.001f * std::max(1.f, releaseMs) * static_cast<float>(fs_)));
        makeup_ = makeupDb;
    }
    // Stereo-linked feed-forward compressor, peak detector, smoothing in dB domain.
    inline void process(float& l, float& r) {
        const float peak = std::max(std::fabs(l), std::fabs(r));
        const float lvl = linToDb(peak);
        const float over = lvl - thresh_;
        const float target = over > 0.f ? over * (1.f - 1.f / ratio_) : 0.f;
        const float c = target > gr_ ? atk_ : rel_;
        gr_ = c * gr_ + (1.f - c) * target;
        const float g = dbToLin(makeup_ - gr_);
        l *= g; r *= g;
    }
    float gainReductionDb() const { return gr_; }
private:
    double fs_ = 48000;
    float thresh_ = -18.f, ratio_ = 3.f, atk_ = 0.99f, rel_ = 0.999f, makeup_ = 0.f, gr_ = 0.f;
};

// ---------------------------------------------------------------- Echo
// Stereo cross-feedback delay (ping-pong when the source is panned), low-passed feedback.
class Echo {
public:
    void prepare(double fs) {
        fs_ = fs;
        dl_.init(static_cast<int>(fs * 1.05));
        dr_.init(static_cast<int>(fs * 1.05));
        lpL_.setCutoff(4500, fs); lpR_.setCutoff(4500, fs);
        reset();
    }
    void reset() { dl_.clear(); dr_.clear(); lpL_.reset(); lpR_.reset(); }
    void setParams(float delayMs, float feedback, float mix) {
        delaySamples_ = std::max(1.f, delayMs * 0.001f * static_cast<float>(fs_));
        fb_ = std::min(0.92f, std::max(0.f, feedback));
        mix_ = mix;
    }
    inline void process(float& l, float& r) {
        const float eL = dl_.read(delaySamples_ - 1.f);
        const float eR = dr_.read(delaySamples_ - 1.f);
        dl_.push(l + fb_ * lpR_.process(eR));
        dr_.push(r + fb_ * lpL_.process(eL));
        l += mix_ * eL;
        r += mix_ * eR;
    }
private:
    double fs_ = 48000;
    DelayLine dl_, dr_;
    OnePoleLP lpL_, lpR_;
    float delaySamples_ = 4800.f, fb_ = 0.4f, mix_ = 0.3f;
};

// ---------------------------------------------------------------- Reverb (Freeverb topology)
class Reverb {
public:
    void prepare(double fs) {
        static const int combT[8] = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
        static const int apT[4] = {556, 441, 341, 225};
        const double sc = fs / 44100.0;
        for (int i = 0; i < 8; i++) {
            combL_[i].init(static_cast<int>(combT[i] * sc));
            combR_[i].init(static_cast<int>((combT[i] + 23) * sc));
        }
        for (int i = 0; i < 4; i++) {
            apL_[i].init(static_cast<int>(apT[i] * sc));
            apR_[i].init(static_cast<int>((apT[i] + 23) * sc));
        }
    }
    void reset() {
        for (int i = 0; i < 8; i++) { combL_[i].clear(); combR_[i].clear(); }
        for (int i = 0; i < 4; i++) { apL_[i].clear(); apR_[i].clear(); }
    }
    void setParams(float room, float damp, float mix) {
        fb_ = room * 0.28f + 0.7f;
        d1_ = damp * 0.4f;
        mix_ = mix;
    }
    inline void process(float& l, float& r) {
        const float in = (l + r) * 0.015f;
        float oL = 0.f, oR = 0.f;
        for (int i = 0; i < 8; i++) {
            oL += combL_[i].process(in, fb_, d1_);
            oR += combR_[i].process(in, fb_, d1_);
        }
        for (int i = 0; i < 4; i++) {
            oL = apL_[i].process(oL);
            oR = apR_[i].process(oR);
        }
        l += mix_ * 3.f * oL;
        r += mix_ * 3.f * oR;
    }
private:
    struct Comb {
        std::vector<float> b; int i = 0; float store = 0.f;
        void init(int n) { b.assign(std::max(n, 1), 0.f); i = 0; store = 0.f; }
        void clear() { std::fill(b.begin(), b.end(), 0.f); i = 0; store = 0.f; }
        inline float process(float in, float fb, float d1) {
            float out = b[i];
            store = out * (1.f - d1) + store * d1;
            if (std::fabs(store) < 1e-20f) store = 0.f;
            b[i] = in + store * fb;
            if (++i >= static_cast<int>(b.size())) i = 0;
            return out;
        }
    };
    struct Allpass {
        std::vector<float> b; int i = 0;
        void init(int n) { b.assign(std::max(n, 1), 0.f); i = 0; }
        void clear() { std::fill(b.begin(), b.end(), 0.f); i = 0; }
        inline float process(float in) {
            float bo = b[i];
            float out = -in + bo;
            b[i] = in + bo * 0.5f;
            if (++i >= static_cast<int>(b.size())) i = 0;
            return out;
        }
    };
    Comb combL_[8], combR_[8];
    Allpass apL_[4], apR_[4];
    float fb_ = 0.84f, d1_ = 0.2f, mix_ = 0.2f;
};

// ---------------------------------------------------------------- Stereo widener (mid/side)
struct Widener {
    float amount = 1.f;  // side gain; 1 = unchanged
    inline void process(float& l, float& r) const {
        const float m = 0.5f * (l + r);
        const float s = 0.5f * (l - r) * amount;
        l = m + s; r = m - s;
    }
};

// ---------------------------------------------------------------- 3D Surround (binaural crossfeed)
// Interaural time delay (~0.3 ms) + head-shadow low-pass on the cross path + mild pinna-notch.
class Surround3D {
public:
    void prepare(double fs) {
        fs_ = fs;
        dl_.init(static_cast<int>(fs * 0.005));
        dr_.init(static_cast<int>(fs * 0.005));
        lpL_.setCutoff(800, fs); lpR_.setCutoff(800, fs);
        itd_ = static_cast<float>(0.00032 * fs);
        pinna_.c = designBiquad(FilterType::Peaking, fs, 8000, 2.0, -4.0);
    }
    void reset() { dl_.clear(); dr_.clear(); lpL_.reset(); lpR_.reset(); pinna_.reset(); }
    void setAmount(float a) { amt_ = a; }
    inline void process(float& l, float& r) {
        dl_.push(l); dr_.push(r);
        const float xl = lpR_.process(dr_.read(itd_));   // right ear signal reaching left ear
        const float xr = lpL_.process(dl_.read(itd_));
        const float k = 0.55f * amt_;
        const float norm = 1.f / (1.f + k);
        float ol = (l + k * xl) * norm;
        float orr = (r + k * xr) * norm;
        float pl = ol, pr = orr;
        pinna_.process(pl, pr);
        l = ol + amt_ * (pl - ol);
        r = orr + amt_ * (pr - orr);
    }
private:
    double fs_ = 48000;
    DelayLine dl_, dr_;
    OnePoleLP lpL_, lpR_;
    StereoBiquad pinna_;
    float itd_ = 15.f, amt_ = 0.f;
};

// ---------------------------------------------------------------- Virtual surround
// Derives an ambience ("rear") signal from the side channel, delays and decorrelates it
// (two taps + low-pass) and feeds it back in anti-phase to widen the field beyond the speakers.
class VirtualSurround {
public:
    void prepare(double fs) {
        dl_.init(static_cast<int>(fs * 0.04));
        t1_ = static_cast<float>(0.011 * fs);
        t2_ = static_cast<float>(0.017 * fs);
        lp_.setCutoff(7000, fs);
    }
    void reset() { dl_.clear(); lp_.reset(); }
    void setAmount(float a) { amt_ = a; }
    inline void process(float& l, float& r) {
        const float s = 0.5f * (l - r);
        dl_.push(s);
        const float rear = lp_.process(0.7f * dl_.read(t1_) - 0.5f * dl_.read(t2_));
        const float norm = 1.f / (1.f + 0.6f * amt_);
        l = (l + amt_ * 1.1f * rear) * norm;
        r = (r - amt_ * 1.1f * rear) * norm;
    }
private:
    DelayLine dl_;
    OnePoleLP lp_;
    float t1_ = 500.f, t2_ = 800.f, amt_ = 0.f;
};

// ---------------------------------------------------------------- 8D audio
// A virtual source orbits the listener's head. Lateral position drives equal-power pan,
// interaural time delay on the far ear and a head-shadow low-pass; sources behind the head
// are darkened and attenuated. The side (L-R) content is kept partly to retain the stereo bed.
class Rotator8D {
public:
    void prepare(double fs) {
        fs_ = fs;
        dm_.init(static_cast<int>(fs * 0.002));
        maxItd_ = static_cast<float>(0.00066 * fs);
        lpFarL_.setCutoff(2200, fs); lpFarR_.setCutoff(2200, fs); lpBack_.setCutoff(2800, fs);
        phase_ = 0.f;
    }
    void reset() { dm_.clear(); lpFarL_.reset(); lpFarR_.reset(); lpBack_.reset(); }
    void setParams(float intensity, float periodS) {
        intensity_ = intensity;
        inc_ = 2.f * kPi / (std::max(1.f, periodS) * static_cast<float>(fs_));
    }
    float lateral() const { return lat_; }
    inline void process(float& l, float& r) {
        const float m = 0.5f * (l + r);
        const float s = l - r;
        phase_ += inc_;
        if (phase_ > 2.f * kPi) phase_ -= 2.f * kPi;
        const float lat = 0.9f * intensity_ * std::sin(phase_);    // -0.9 (left) .. +0.9 (right), never fully one-eared
        const float back = intensity_ * std::max(0.f, -std::cos(phase_));
        lat_ = lat;
        const float ang = (lat + 1.f) * kPi * 0.25f;
        const float gl = std::cos(ang) * 1.41421356f;
        const float gr = std::sin(ang) * 1.41421356f;
        dm_.push(m);
        float mL = dm_.read(std::max(0.f, lat) * maxItd_);        // source on right -> left ear is far
        float mR = dm_.read(std::max(0.f, -lat) * maxItd_);
        const float shL = std::max(0.f, lat) * 0.85f;
        const float shR = std::max(0.f, -lat) * 0.85f;
        mL += shL * (lpFarL_.process(mL) - mL);
        mR += shR * (lpFarR_.process(mR) - mR);
        const float bk = back * 0.7f;
        const float lb = lpBack_.process(0.5f * (mL + mR));
        const float att = 1.f - 0.25f * back;
        mL = (mL + bk * (lb - mL)) * att;
        mR = (mR + bk * (lb - mR)) * att;
        const float sideKeep = 1.f - 0.5f * intensity_;
        l = gl * mL + 0.5f * s * sideKeep;
        r = gr * mR - 0.5f * s * sideKeep;
    }
private:
    double fs_ = 48000;
    DelayLine dm_;
    OnePoleLP lpFarL_, lpFarR_, lpBack_;
    float phase_ = 0.f, inc_ = 0.0001f, intensity_ = 0.f, maxItd_ = 30.f, lat_ = 0.f;
};

}  // namespace soniq
