#include "player.h"
#include <android/log.h>
#include <cmath>
#include <cstring>
#include <chrono>
#include <thread>

#define LOG_TAG "SoniqPlayer"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace soniq {

Player::Player() : callbacks_(std::make_shared<Callbacks>(this)) {}

Player::~Player() {
    destroying_.store(true);
    closeStream();
}

bool Player::openStream(int deviceId) {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (stream_) return true;
    deviceId_ = deviceId;
    oboe::AudioStreamBuilder b;
    b.setDirection(oboe::Direction::Output)
        ->setPerformanceMode(oboe::PerformanceMode::None)
        ->setSharingMode(oboe::SharingMode::Shared)
        ->setFormat(oboe::AudioFormat::Float)
        ->setChannelCount(2)
        ->setUsage(oboe::Usage::Media)
        ->setContentType(oboe::ContentType::Music)
        ->setSessionId(oboe::SessionId::Allocate)
        ->setDataCallback(callbacks_)
        ->setErrorCallback(callbacks_);
    if (deviceId > 0) b.setDeviceId(deviceId);
    oboe::Result r = b.openStream(stream_);
    if (r != oboe::Result::OK) {
        LOGE("openStream failed: %s", oboe::convertToText(r));
        stream_.reset();
        return false;
    }
    streamRate_ = stream_->getSampleRate();
    sessionId_ = static_cast<int>(stream_->getSessionId());
    step_ = srcRate_ / streamRate_;
    engine_.prepare(streamRate_);  // safe: stream is not started yet
    stream_->setBufferSizeInFrames(stream_->getFramesPerBurst() * 4);
    LOGI("opened: api=%d rate=%.0f burst=%d session=%d", (int)stream_->getAudioApi(), streamRate_,
         stream_->getFramesPerBurst(), sessionId_);
    return true;
}

void Player::closeStream() {
    std::shared_ptr<oboe::AudioStream> s;
    {
        std::lock_guard<std::mutex> lock(streamMutex_);
        s = stream_;
        stream_.reset();
    }
    if (s) { s->stop(); s->close(); }
}

bool Player::startStream() {
    if (!stream_ && !openStream(deviceId_)) return false;
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (!stream_) return false;
    oboe::Result r = stream_->requestStart();
    if (r != oboe::Result::OK) LOGE("requestStart: %s", oboe::convertToText(r));
    return r == oboe::Result::OK;
}

void Player::stopStream() { closeStream(); }

void Player::play() {
    finished_.store(false);
    if (startStream()) playing_.store(true);
}

void Player::pause() { playing_.store(false); }

bool Player::pcmBegin(int sampleRate, int64_t capacityFrames) {
    playing_.store(false);
    // The audio thread may still read the old buffer; stop the stream before swapping it.
    closeStream();
    srcRate_ = sampleRate > 0 ? sampleRate : 44100;
    capacity_ = capacityFrames;
    pcm_.reset(new (std::nothrow) int16_t[static_cast<size_t>(capacityFrames) * 2]);
    if (!pcm_) { capacity_ = 0; return false; }
    valid_.store(0);
    decodeDone_.store(false);
    finished_.store(false);
    pos_ = 0.0;
    posFrames_.store(0.0);
    seekReq_.store(-1.0);
    step_ = srcRate_ / streamRate_;
    return true;
}

int64_t Player::pcmAppend(const int16_t* stereo, int64_t frames) {
    const int64_t v = valid_.load(std::memory_order_relaxed);
    const int64_t n = std::min<int64_t>(frames, capacity_ - v);
    if (n <= 0) return 0;
    std::memcpy(pcm_.get() + v * 2, stereo, static_cast<size_t>(n) * 2 * sizeof(int16_t));
    valid_.store(v + n, std::memory_order_release);
    return n;
}

void Player::pcmEnd() { decodeDone_.store(true, std::memory_order_release); }

double Player::positionSeconds() const { return posFrames_.load() / srcRate_; }
double Player::durationSeconds() const { return static_cast<double>(valid_.load()) / srcRate_; }

static inline float hermite(float y0, float y1, float y2, float y3, float t) {
    const float c1 = 0.5f * (y2 - y0);
    const float c2 = y0 - 2.5f * y1 + 2.f * y2 - 0.5f * y3;
    const float c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2);
    return ((c3 * t + c2) * t + c1) * t + y1;
}

oboe::DataCallbackResult Player::onAudioReady(oboe::AudioStream*, void* data, int32_t numFrames) {
    float* out = static_cast<float*>(data);
    const double sr = seekReq_.exchange(-1.0, std::memory_order_acquire);
    const int64_t valid = valid_.load(std::memory_order_acquire);
    const bool done = decodeDone_.load(std::memory_order_acquire);
    if (sr >= 0.0) {
        pos_ = std::min(sr * srcRate_, static_cast<double>(std::max<int64_t>(0, valid - 4)));
        if (sr * srcRate_ < static_cast<double>(valid)) finished_.store(false);
    }
    const bool want = playing_.load(std::memory_order_acquire);
    const float fadeStep = 1.f / (0.01f * static_cast<float>(streamRate_));  // 10 ms
    const int16_t* pcm = pcm_.get();
    bool silentBlock = true;

    for (int i = 0; i < numFrames; i++) {
        fade_ += want ? fadeStep : -fadeStep;
        fade_ = fade_ < 0.f ? 0.f : (fade_ > 1.f ? 1.f : fade_);
        float l = 0.f, r = 0.f;
        if ((want || fade_ > 0.f) && pcm) {
            const int64_t i1 = static_cast<int64_t>(pos_);
            if (i1 + 2 < valid) {
                const float t = static_cast<float>(pos_ - static_cast<double>(i1));
                const int64_t i0 = i1 > 0 ? i1 - 1 : 0;
                const float k = 1.f / 32768.f;
                l = hermite(pcm[2 * i0] * k, pcm[2 * i1] * k, pcm[2 * (i1 + 1)] * k, pcm[2 * (i1 + 2)] * k, t);
                r = hermite(pcm[2 * i0 + 1] * k, pcm[2 * i1 + 1] * k, pcm[2 * (i1 + 1) + 1] * k, pcm[2 * (i1 + 2) + 1] * k, t);
                pos_ += step_;
                silentBlock = false;
            } else if (done) {
                playing_.store(false);
                finished_.store(true);
            }  // else: decoder has not caught up yet -> output silence, do not advance
        }
        out[2 * i] = l * fade_;
        out[2 * i + 1] = r * fade_;
    }
    posFrames_.store(pos_, std::memory_order_relaxed);
    (void)silentBlock;
    // Always run the engine while the stream is open so echo/reverb tails ring out after pause.
    if (engineOn_.load(std::memory_order_relaxed)) engine_.process(out, numFrames);
    return oboe::DataCallbackResult::Continue;
}

void Player::onErrorAfterClose(oboe::AudioStream*, oboe::Result error) {
    LOGE("stream error after close: %s", oboe::convertToText(error));
    if (destroying_.load() || restarting_.exchange(true)) return;
    // Output device changed or was disconnected (headphones unplugged, Bluetooth route change, ...).
    const bool wasPlaying = playing_.load();
    std::thread([this, wasPlaying]() {
        {
            std::lock_guard<std::mutex> lock(streamMutex_);
            stream_.reset();
        }
        for (int attempt = 0; attempt < 5 && !destroying_.load(); attempt++) {
            if (openStream(0)) {
                if (wasPlaying) startStream();
                LOGI("stream restarted after device change (attempt %d)", attempt + 1);
                break;
            }
            std::this_thread::sleep_for(std::chrono::milliseconds(300));
        }
        restarting_.store(false);
    }).detach();
}

std::string Player::info() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (!stream_) return "state=closed";
    auto lat = stream_->calculateLatencyMillis();
    char buf[400];
    std::snprintf(buf, sizeof(buf),
                  "api=%s\nsampleRate=%d\nframesPerBurst=%d\nbufferSize=%d\nbufferCapacity=%d\nperformance=%d\n"
                  "sharing=%s\ndeviceId=%d\nsessionId=%d\nlatencyMs=%.1f\nxruns=%d",
                  oboe::convertToText(stream_->getAudioApi()), stream_->getSampleRate(), stream_->getFramesPerBurst(),
                  stream_->getBufferSizeInFrames(), stream_->getBufferCapacityInFrames(),
                  (int)stream_->getPerformanceMode(), oboe::convertToText(stream_->getSharingMode()),
                  stream_->getDeviceId(), (int)stream_->getSessionId(), lat ? lat.value() : -1.0,
                  stream_->getState() == oboe::StreamState::Started ? (int)stream_->getXRunCount().value() : -1);
    return buf;
}

}  // namespace soniq
