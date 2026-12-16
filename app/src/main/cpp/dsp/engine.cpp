#include "engine.h"
#include <cstring>

namespace soniq {

static const float kEqFreqs[kEqBands] = {31.f, 62.f, 125.f, 250.f, 500.f, 1000.f, 2000.f, 4000.f, 8000.f, 16000.f};

static float defaultFor(int id) {
    switch (id) {
        case P_MASTER_ENABLE: return 1.f;
        case P_BASS_FREQ: return 100.f;
        case P_COMP_THRESH_DB: return -18.f;
        case P_COMP_RATIO: return 3.f;
        case P_COMP_ATTACK_MS: return 10.f;
        case P_COMP_RELEASE_MS: return 200.f;
        case P_WIDEN_AMOUNT: return 1.f;
        case P_E8D_PERIOD_S: return 8.f;
        case P_ECHO_DELAY_MS: return 350.f;
        case P_ECHO_FEEDBACK: return 0.35f;
        case P_ECHO_MIX: return 0.3f;
        case P_REVERB_ROOM: return 0.6f;
        case P_REVERB_DAMP: return 0.4f;
        case P_REVERB_MIX: return 0.25f;
        default: return 0.f;
    }
}

Engine::Engine() {
    for (int i = 0; i < P_COUNT; i++) {
        params_[i].store(defaultFor(i));
        applied_[i] = -12345.f;  // force first refresh
    }
    for (int i = 0; i < kAnalyzerBands; i++) { bands_[i].store(0.f); bandPeakAcc_[i] = 0.f; }
    for (int i = 0; i < kEqBands; i++) eqGainDbApplied_[i] = 0.f;
}

void Engine::prepare(double sampleRate) {
    fs_ = sampleRate;
    comp_.prepare(fs_);
    surr3d_.prepare(fs_);
    vsurr_.prepare(fs_);
    e8d_.prepare(fs_);
    echo_.prepare(fs_);
    reverb_.prepare(fs_);
    rampInc_ = static_cast<float>(1.0 / (0.015 * fs_));  // 15 ms crossfade
    // analyzer: 16 log-spaced band-pass filters 40 Hz .. 16 kHz
    const double lo = 40.0, hi = 16000.0;
    for (int i = 0; i < kAnalyzerBands; i++) {
        double f = lo * std::pow(hi / lo, static_cast<double>(i) / (kAnalyzerBands - 1));
        bandC_[i] = designBiquad(FilterType::BandPass, fs_, f, 2.5, 0.0);
        bandS_[i] = BiquadState();
    }
    for (int i = 0; i < P_COUNT; i++) applied_[i] = -12345.f;
    reset();
    prepared_ = true;
}

void Engine::reset() {
    for (auto& b : eq_) b.reset();
    bass_.reset(); treble_.reset(); vocalMid_.reset(); vocalAir_.reset();
    comp_.reset(); surr3d_.reset(); vsurr_.reset(); e8d_.reset(); echo_.reset(); reverb_.reset();
    outGainCur_ = 1.f; loudCur_ = 1.f;
}

void Engine::setParam(int id, float v) {
    if (id < 0 || id >= P_COUNT) return;
    params_[id].store(v, std::memory_order_relaxed);
}

float Engine::getParam(int id) const {
    if (id < 0 || id >= P_COUNT) return 0.f;
    return params_[id].load(std::memory_order_relaxed);
}

void Engine::copyBands(float* out) const {
    for (int i = 0; i < kAnalyzerBands; i++) out[i] = bands_[i].load(std::memory_order_relaxed);
}

void Engine::refreshCoefficients() {
    float p[P_COUNT];
    for (int i = 0; i < P_COUNT; i++) p[i] = params_[i].load(std::memory_order_relaxed);
    auto changed = [&](int a, int b) {
        for (int i = a; i <= b; i++) if (p[i] != applied_[i]) return true;
        return false;
    };
    if (changed(P_EQ_BAND0, P_EQ_BAND9)) {
        for (int i = 0; i < kEqBands; i++) {
            float g = std::max(-15.f, std::min(15.f, p[P_EQ_BAND0 + i]));
            eq_[i].c = designBiquad(FilterType::Peaking, fs_, kEqFreqs[i], 1.41, g);
        }
    }
    if (changed(P_BASS_DB, P_BASS_FREQ)) {
        bass_.c = designBiquad(FilterType::LowShelf, fs_, std::max(40.f, std::min(250.f, p[P_BASS_FREQ])), 0.7,
                               std::max(0.f, std::min(15.f, p[P_BASS_DB])));
    }
    if (changed(P_TREBLE_DB, P_TREBLE_DB)) {
        treble_.c = designBiquad(FilterType::HighShelf, fs_, 7000.0, 0.7,
                                 std::max(0.f, std::min(12.f, p[P_TREBLE_DB])));
    }
    if (changed(P_VOCAL_AMOUNT, P_VOCAL_AMOUNT)) {
        const float a = std::max(0.f, std::min(1.f, p[P_VOCAL_AMOUNT]));
        vocalMid_.c = designBiquad(FilterType::Peaking, fs_, 2800.0, 1.0, 6.0 * a);   // presence
        vocalAir_.c = designBiquad(FilterType::HighShelf, fs_, 10000.0, 0.7, 3.0 * a);  // air
    }
    if (changed(P_COMP_THRESH_DB, P_COMP_MAKEUP_DB)) {
        comp_.setParams(p[P_COMP_THRESH_DB], p[P_COMP_RATIO], p[P_COMP_ATTACK_MS], p[P_COMP_RELEASE_MS],
                        p[P_COMP_MAKEUP_DB]);
    }
    if (changed(P_WIDEN_AMOUNT, P_WIDEN_AMOUNT)) widen_.amount = std::max(0.f, std::min(2.f, p[P_WIDEN_AMOUNT]));
    if (changed(P_SURR3D_AMOUNT, P_SURR3D_AMOUNT)) surr3d_.setAmount(std::max(0.f, std::min(1.f, p[P_SURR3D_AMOUNT])));
    if (changed(P_VSURR_AMOUNT, P_VSURR_AMOUNT)) vsurr_.setAmount(std::max(0.f, std::min(1.f, p[P_VSURR_AMOUNT])));
    if (changed(P_E8D_INTENSITY, P_E8D_PERIOD_S)) {
        e8d_.setParams(std::max(0.f, std::min(1.f, p[P_E8D_INTENSITY])), p[P_E8D_PERIOD_S]);
    }
    if (changed(P_ECHO_DELAY_MS, P_ECHO_MIX)) {
        echo_.setParams(std::max(20.f, std::min(1000.f, p[P_ECHO_DELAY_MS])), p[P_ECHO_FEEDBACK], p[P_ECHO_MIX]);
    }
    if (changed(P_REVERB_ROOM, P_REVERB_MIX)) {
        reverb_.setParams(std::max(0.f, std::min(1.f, p[P_REVERB_ROOM])),
                          std::max(0.f, std::min(1.f, p[P_REVERB_DAMP])),
                          std::max(0.f, std::min(1.f, p[P_REVERB_MIX])));
    }
    std::memcpy(applied_, p, sizeof(p));
}

inline void Engine::processFrame(float& l, float& r) {
    const float* p = applied_;
    const float master = rMaster_.step(p[P_MASTER_ENABLE] > 0.5f, rampInc_);
    const float dryL = l, dryR = r;

    auto fx = [&](Ramp& rp, bool on, float& cl, float& cr, auto&& fn) {
        const float e = rp.step(on, rampInc_);
        if (e <= 0.f) return false;
        const float il = cl, ir = cr;
        fn(cl, cr);
        if (e < 1.f) { cl = il + e * (cl - il); cr = ir + e * (cr - ir); }
        return true;
    };

    // EQ
    fx(rEq_, p[P_EQ_ENABLE] > 0.5f, l, r, [&](float& a, float& b) {
        for (int i = 0; i < kEqBands; i++) if (p[P_EQ_BAND0 + i] != 0.f) eq_[i].process(a, b);
    });
    fx(rBass_, p[P_BASS_ENABLE] > 0.5f, l, r, [&](float& a, float& b) { bass_.process(a, b); });
    fx(rTreble_, p[P_TREBLE_ENABLE] > 0.5f, l, r, [&](float& a, float& b) { treble_.process(a, b); });
    fx(rVocal_, p[P_VOCAL_ENABLE] > 0.5f, l, r, [&](float& a, float& b) {
        vocalMid_.process(a, b); vocalAir_.process(a, b);
    });
    fx(rComp_, p[P_COMP_ENABLE] > 0.5f, l, r, [&](float& a, float& b) { comp_.process(a, b); });
    fx(rWiden_, p[P_WIDEN_ENABLE] > 0.5f, l, r, [&](float& a, float& b) { widen_.process(a, b); });
    fx(rSurr_, p[P_SURR3D_ENABLE] > 0.5f, l, r, [&](float& a, float& b) { surr3d_.process(a, b); });
    fx(rVsurr_, p[P_VSURR_ENABLE] > 0.5f, l, r, [&](float& a, float& b) { vsurr_.process(a, b); });
    fx(rE8d_, p[P_E8D_ENABLE] > 0.5f, l, r, [&](float& a, float& b) { e8d_.process(a, b); });
    fx(rEcho_, p[P_ECHO_ENABLE] > 0.5f, l, r, [&](float& a, float& b) { echo_.process(a, b); });
    fx(rReverb_, p[P_REVERB_ENABLE] > 0.5f, l, r, [&](float& a, float& b) { reverb_.process(a, b); });

    // Output gain + loudness (makeup gain feeding a soft-knee limiter).
    const float loudOn = rLoud_.step(p[P_LOUD_ENABLE] > 0.5f, rampInc_);
    const float outTarget = dbToLin(std::max(-24.f, std::min(6.f, p[P_OUTPUT_GAIN_DB])));
    const float loudTarget = dbToLin(std::max(0.f, std::min(12.f, p[P_LOUD_GAIN_DB])) * loudOn);
    outGainCur_ += 0.001f * (outTarget - outGainCur_);
    loudCur_ += 0.001f * (loudTarget - loudCur_);
    const float g = outGainCur_ * loudCur_;
    l *= g; r *= g;

    // Soft knee limiter above 0.8 (always on to keep the stage safe), hard clip at +/-1.
    auto lim = [](float x) {
        const float a = std::fabs(x);
        if (a > 0.8f) {
            const float y = 0.8f + 0.2f * std::tanh((a - 0.8f) / 0.2f);
            x = x < 0 ? -y : y;
        }
        return std::max(-1.f, std::min(1.f, x));
    };
    l = lim(l); r = lim(r);

    // master bypass crossfade against untouched input
    if (master < 1.f) { l = dryL + master * (l - dryL); r = dryR + master * (r - dryR); }
    // Keep the bypass crossfade safe even when the incoming float stream exceeds full scale.
    l = std::max(-1.f, std::min(1.f, l));
    r = std::max(-1.f, std::min(1.f, r));
}

void Engine::process(float* io, int frames) {
    if (!prepared_) return;
    refreshCoefficients();
    float pkL = 0.f, pkR = 0.f;
    const bool an = analyzerOn_.load(std::memory_order_relaxed);
    if (an) for (int i = 0; i < kAnalyzerBands; i++) bandPeakAcc_[i] = 0.f;

    for (int n = 0; n < frames; n++) {
        float l = io[2 * n], r = io[2 * n + 1];
        if (!(std::isfinite(l))) l = 0.f;
        if (!(std::isfinite(r))) r = 0.f;
        processFrame(l, r);
        io[2 * n] = l; io[2 * n + 1] = r;
        pkL = std::max(pkL, std::fabs(l));
        pkR = std::max(pkR, std::fabs(r));
        if (an) {
            const float m = 0.5f * (l + r);
            for (int b = 0; b < kAnalyzerBands; b++) {
                const float y = std::fabs(biquadTick(bandC_[b], bandS_[b], m));
                if (y > bandPeakAcc_[b]) bandPeakAcc_[b] = y;
            }
        }
    }
    peakL_.store(pkL, std::memory_order_relaxed);
    peakR_.store(pkR, std::memory_order_relaxed);
    grDb_.store(comp_.gainReductionDb(), std::memory_order_relaxed);
    lateral_.store(e8d_.lateral(), std::memory_order_relaxed);
    if (an) for (int b = 0; b < kAnalyzerBands; b++) bands_[b].store(bandPeakAcc_[b], std::memory_order_relaxed);
}

}  // namespace soniq
