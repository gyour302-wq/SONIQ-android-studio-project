// SONIQ DSP engine. Real-time safe: process() never allocates, locks or logs.
// Parameters are written from any thread via atomics and picked up at the next block.
#pragma once
#include <atomic>
#include "effects.h"
#include "params.h"

namespace soniq {

class Engine {
public:
    Engine();
    // Not real-time safe (allocates). Call before the audio stream starts.
    void prepare(double sampleRate);
    void reset();

    // Thread-safe, lock-free.
    void setParam(int id, float value);
    float getParam(int id) const;
    void setAnalyzerEnabled(bool on) { analyzerOn_.store(on, std::memory_order_relaxed); }

    // In-place stereo interleaved float processing. Audio thread only.
    void process(float* io, int frames);

    // Meters (written by audio thread, read by any thread).
    float peakL() const { return peakL_.load(std::memory_order_relaxed); }
    float peakR() const { return peakR_.load(std::memory_order_relaxed); }
    float gainReductionDb() const { return grDb_.load(std::memory_order_relaxed); }
    float rotatorLateral() const { return lateral_.load(std::memory_order_relaxed); }
    void copyBands(float* out16) const;

private:
    void refreshCoefficients();
    inline void processFrame(float& l, float& r);

    double fs_ = 48000.0;
    std::atomic<float> params_[P_COUNT];
    float applied_[P_COUNT];
    bool prepared_ = false;

    // chain
    StereoBiquad eq_[kEqBands];
    StereoBiquad bass_, treble_, vocalMid_, vocalAir_;
    Compressor comp_;
    Widener widen_;
    Surround3D surr3d_;
    VirtualSurround vsurr_;
    Rotator8D e8d_;
    Echo echo_;
    Reverb reverb_;

    // enable ramps (click-free toggling)
    Ramp rMaster_, rEq_, rBass_, rTreble_, rVocal_, rComp_, rWiden_, rSurr_, rVsurr_, rE8d_,
         rEcho_, rReverb_, rLoud_;
    float rampInc_ = 0.002f;

    // output gain / loudness smoothing
    float outGainCur_ = 1.f, loudCur_ = 1.f;
    float eqGainDbApplied_[kEqBands];

    // analyzer
    StereoBiquad dummy_;
    BiquadCoeffs bandC_[kAnalyzerBands];
    BiquadState bandS_[kAnalyzerBands];
    float bandPeakAcc_[kAnalyzerBands];
    std::atomic<float> bands_[kAnalyzerBands];
    std::atomic<bool> analyzerOn_{false};

    std::atomic<float> peakL_{0.f}, peakR_{0.f}, grDb_{0.f}, lateral_{0.f};
};

}  // namespace soniq
