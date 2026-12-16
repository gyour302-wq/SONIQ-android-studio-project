// SONIQ native player: decoded PCM (int16 stereo) -> Hermite resampler -> DSP Engine -> Oboe output stream.
#pragma once
#include <atomic>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <oboe/Oboe.h>
#include "dsp/engine.h"

namespace soniq {

class Player {
public:
    Player();
    ~Player();

    // Stream control (not called from the audio thread).
    bool openStream(int deviceId);
    void closeStream();
    bool startStream();          // opens if needed, starts the callback
    void stopStream();           // releases the audio device (used after pause to save battery)
    void play();
    void pause();

    // PCM source. begin() allocates once; append() may be called while playing (streaming decode).
    bool pcmBegin(int sampleRate, int64_t capacityFrames);
    int64_t pcmAppend(const int16_t* stereo, int64_t frames);
    void pcmEnd();

    void seekSeconds(double s) { seekReq_.store(s, std::memory_order_release); }
    double positionSeconds() const;
    double durationSeconds() const;
    bool isPlaying() const { return playing_.load(); }
    bool finished() const { return finished_.load(); }
    void setEngineEnabled(bool on) { engineOn_.store(on); }
    int sessionId() const { return sessionId_; }
    std::string info();

    Engine& engine() { return engine_; }

    // oboe callbacks (invoked through the Callbacks adapter below)
    oboe::DataCallbackResult onAudioReady(oboe::AudioStream* s, void* data, int32_t numFrames);
    void onErrorAfterClose(oboe::AudioStream* s, oboe::Result error);

private:
    // Oboe's recommended shared_ptr callback form; the stream keeps the adapter alive.
    struct Callbacks : public oboe::AudioStreamDataCallback, public oboe::AudioStreamErrorCallback {
        explicit Callbacks(Player* p) : player(p) {}
        oboe::DataCallbackResult onAudioReady(oboe::AudioStream* s, void* d, int32_t n) override { return player->onAudioReady(s, d, n); }
        void onErrorAfterClose(oboe::AudioStream* s, oboe::Result e) override { player->onErrorAfterClose(s, e); }
        Player* player;
    };
    std::shared_ptr<Callbacks> callbacks_;
    std::mutex streamMutex_;
    std::shared_ptr<oboe::AudioStream> stream_;
    Engine engine_;
    int deviceId_ = 0;
    int sessionId_ = -1;
    double streamRate_ = 48000.0;
    std::atomic<bool> destroying_{false};
    std::atomic<bool> restarting_{false};

    std::unique_ptr<int16_t[]> pcm_;
    int64_t capacity_ = 0;
    std::atomic<int64_t> valid_{0};
    std::atomic<bool> decodeDone_{false};
    int srcRate_ = 44100;
    double step_ = 1.0;

    std::atomic<bool> playing_{false}, finished_{false}, engineOn_{true};
    std::atomic<double> seekReq_{-1.0};
    std::atomic<double> posFrames_{0.0};
    double pos_ = 0.0;      // audio thread only
    float fade_ = 0.f;      // audio thread only
};

}  // namespace soniq
