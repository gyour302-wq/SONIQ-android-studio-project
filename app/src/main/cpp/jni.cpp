// JNI bridge: com.soniq.app.audio.NativeEngine
#include <jni.h>
#include <algorithm>
#include <cmath>
#include <string>
#include <vector>
#include "dsp/offline.h"
#include "dsp/params.h"
#include "dsp/selftest.h"
#include "player.h"

using soniq::Player;

static Player* P(jlong h) { return reinterpret_cast<Player*>(h); }

extern "C" {

#define FN(ret, name) JNIEXPORT ret JNICALL Java_com_soniq_app_audio_NativeEngine_##name

FN(jlong, nCreate)(JNIEnv*, jobject) { return reinterpret_cast<jlong>(new Player()); }
FN(void, nDestroy)(JNIEnv*, jobject, jlong h) { delete P(h); }
FN(jboolean, nOpen)(JNIEnv*, jobject, jlong h, jint dev) { return P(h)->openStream(dev); }
FN(jboolean, nStart)(JNIEnv*, jobject, jlong h) { return P(h)->startStream(); }
FN(void, nPlay)(JNIEnv*, jobject, jlong h) { P(h)->play(); }
FN(void, nPause)(JNIEnv*, jobject, jlong h) { P(h)->pause(); }
FN(void, nStopStream)(JNIEnv*, jobject, jlong h) { P(h)->stopStream(); }

FN(jboolean, nPcmBegin)(JNIEnv*, jobject, jlong h, jint rate, jlong capacityFrames) {
    return P(h)->pcmBegin(rate, capacityFrames);
}
FN(jint, nPcmAppend)(JNIEnv* env, jobject, jlong h, jshortArray data, jint frames) {
    jshort* p = env->GetShortArrayElements(data, nullptr);
    jint n = static_cast<jint>(P(h)->pcmAppend(p, frames));
    env->ReleaseShortArrayElements(data, p, JNI_ABORT);
    return n;
}
FN(void, nPcmEnd)(JNIEnv*, jobject, jlong h) { P(h)->pcmEnd(); }
FN(void, nSeek)(JNIEnv*, jobject, jlong h, jdouble s) { P(h)->seekSeconds(s); }
FN(jdouble, nPosition)(JNIEnv*, jobject, jlong h) { return P(h)->positionSeconds(); }
FN(jdouble, nDuration)(JNIEnv*, jobject, jlong h) { return P(h)->durationSeconds(); }
FN(jboolean, nIsPlaying)(JNIEnv*, jobject, jlong h) { return P(h)->isPlaying(); }
FN(jboolean, nFinished)(JNIEnv*, jobject, jlong h) { return P(h)->finished(); }
FN(jint, nSessionId)(JNIEnv*, jobject, jlong h) { return P(h)->sessionId(); }
FN(void, nSetEngineEnabled)(JNIEnv*, jobject, jlong h, jboolean on) { P(h)->setEngineEnabled(on); }
FN(void, nSetParam)(JNIEnv*, jobject, jlong h, jint id, jfloat v) { P(h)->engine().setParam(id, v); }
FN(void, nSetAnalyzer)(JNIEnv*, jobject, jlong h, jboolean on) { P(h)->engine().setAnalyzerEnabled(on); }

// out[0..19] = peakL, peakR, gainReductionDb, 8D lateral position, 16 analyzer bands
FN(void, nMeters)(JNIEnv* env, jobject, jlong h, jfloatArray out) {
    float m[4 + soniq::kAnalyzerBands];
    auto& e = P(h)->engine();
    m[0] = e.peakL(); m[1] = e.peakR(); m[2] = e.gainReductionDb(); m[3] = e.rotatorLateral();
    e.copyBands(m + 4);
    env->SetFloatArrayRegion(out, 0, 4 + soniq::kAnalyzerBands, m);
}

// Prepares the engine for offline/block use without opening an audio stream (capture loop test).
FN(void, nPrepare)(JNIEnv*, jobject, jlong h, jint rate) { P(h)->engine().prepare(rate); }
// Runs interleaved stereo float samples through the engine in place. Only for an instance whose stream is NOT open.
FN(void, nProcess)(JNIEnv* env, jobject, jlong h, jfloatArray buf, jint frames) {
    jfloat* p = env->GetFloatArrayElements(buf, nullptr);
    P(h)->engine().process(p, frames);
    env->ReleaseFloatArrayElements(buf, p, 0);
}

FN(jstring, nInfo)(JNIEnv* env, jobject, jlong h) { return env->NewStringUTF(P(h)->info().c_str()); }

// One line per test: "PASS|FAIL\tname\tdetail"
FN(jstring, nSelfTest)(JNIEnv* env, jobject, jint rate) {
    std::string s;
    for (const auto& r : soniq::runDspSelfTests(rate))
        s += std::string(r.passed ? "PASS" : "FAIL") + "\t" + r.name + "\t" + r.detail + "\n";
    return env->NewStringUTF(s.c_str());
}

FN(jshortArray, nRenderOffline)(JNIEnv* env, jobject, jshortArray pcm, jint frames, jint rate, jdouble tempo,
                                jdouble semitones, jfloatArray params, jlong trimStart, jlong trimEnd) {
    std::vector<float> in(static_cast<size_t>(frames) * 2);
    jshort* p = env->GetShortArrayElements(pcm, nullptr);
    for (size_t i = 0; i < in.size(); i++) in[i] = p[i] / 32768.f;
    env->ReleaseShortArrayElements(pcm, p, JNI_ABORT);

    std::vector<float> prm;
    if (params) {
        jsize n = env->GetArrayLength(params);
        prm.assign(std::max<jsize>(n, soniq::P_COUNT), 0.f);
        env->GetFloatArrayRegion(params, 0, n, prm.data());
    }
    std::vector<float> out = soniq::renderOffline(in, rate, tempo, semitones, params ? prm.data() : nullptr,
                                                  trimStart, trimEnd);
    std::vector<jshort> s(out.size());
    for (size_t i = 0; i < out.size(); i++) {
        float v = std::max(-1.f, std::min(1.f, out[i]));
        s[i] = static_cast<jshort>(std::lrintf(v * 32767.f));
    }
    jshortArray res = env->NewShortArray(static_cast<jsize>(s.size()));
    env->SetShortArrayRegion(res, 0, static_cast<jsize>(s.size()), s.data());
    return res;
}

}  // extern "C"
