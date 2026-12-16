#include "selftest.h"
#include <chrono>
#include <cmath>
#include <cstdio>
#include <random>
#include "engine.h"

namespace soniq {
namespace {

constexpr double kTwoPi = 6.283185307179586;

std::string fmt(const char* f, double a = 0, double b = 0, double c = 0) {
    char buf[200];
    std::snprintf(buf, sizeof(buf), f, a, b, c);
    return buf;
}

struct Buf {
    std::vector<float> d;  // interleaved stereo
    int frames() const { return static_cast<int>(d.size() / 2); }
};

Buf sine(double fs, double f, double ampL, double ampR, double seconds) {
    Buf b;
    const int n = static_cast<int>(fs * seconds);
    b.d.resize(2 * n);
    for (int i = 0; i < n; i++) {
        double s = std::sin(kTwoPi * f * i / fs);
        b.d[2 * i] = static_cast<float>(ampL * s);
        b.d[2 * i + 1] = static_cast<float>(ampR * s);
    }
    return b;
}

void run(Engine& e, Buf& b) {
    const int blk = 256;
    for (int i = 0; i < b.frames(); i += blk) {
        int n = std::min(blk, b.frames() - i);
        e.process(&b.d[2 * i], n);
    }
}

double rms(const Buf& b, int ch, int from, int to) {
    double s = 0;
    for (int i = from; i < to; i++) { double x = b.d[2 * i + ch]; s += x * x; }
    return std::sqrt(s / std::max(1, to - from));
}
double db(double x) { return 20.0 * std::log10(std::max(x, 1e-12)); }

double thd(const Buf& b, double fs, double freq, int from, int to) {
    auto amplitude = [&](int harmonic) {
        double re = 0.0, im = 0.0;
        const double w = kTwoPi * freq * harmonic / fs;
        for (int i = from; i < to; ++i) {
            const double x = b.d[2 * i];
            re += x * std::cos(w * i);
            im -= x * std::sin(w * i);
        }
        return 2.0 * std::hypot(re, im) / std::max(1, to - from);
    };
    const double fundamental = amplitude(1);
    double harmonics = 0.0;
    for (int h = 2; h <= 10; ++h) {
        const double a = amplitude(h);
        harmonics += a * a;
    }
    return std::sqrt(harmonics) / std::max(fundamental, 1e-12);
}

// Gain in dB of a sine through the engine, measured on the last half second.
double measureGain(double fs, double freq, void (*cfg)(Engine&), double amp = 0.1) {
    Engine e;
    e.prepare(fs);
    cfg(e);
    Buf b = sine(fs, freq, amp, amp, 1.5);
    run(e, b);
    const int n = b.frames();
    return db(rms(b, 0, n - static_cast<int>(fs * 0.5), n)) - db(amp / std::sqrt(2.0));
}

}  // namespace

std::vector<TestResult> runDspSelfTests(double fs) {
    std::vector<TestResult> out;
    auto add = [&](const char* name, bool ok, const std::string& d) { out.push_back({name, ok, d}); };

    // 1. Transparency with every effect disabled
    {
        Engine e; e.prepare(fs);
        Buf in = sine(fs, 1000, 0.3, 0.25, 0.5);
        Buf b = in;
        run(e, b);
        double maxErr = 0;
        for (size_t i = 0; i < b.d.size(); i++) maxErr = std::max(maxErr, (double)std::fabs(b.d[i] - in.d[i]));
        add("Bypass transparency", maxErr < 1e-4, fmt("max error %.2e", maxErr));
    }
    // 2. 10-band EQ: +12 dB at 1 kHz band, flat far away
    {
        double g1k = measureGain(fs, 1000, [](Engine& e) {
            e.setParam(P_EQ_ENABLE, 1); e.setParam(P_EQ_BAND0 + 5, 12.f); });
        double g100 = measureGain(fs, 100, [](Engine& e) {
            e.setParam(P_EQ_ENABLE, 1); e.setParam(P_EQ_BAND0 + 5, 12.f); });
        add("Equalizer (10-band)", std::fabs(g1k - 12.0) < 0.7 && std::fabs(g100) < 1.0,
            fmt("1 kHz %+.2f dB (target +12), 100 Hz %+.2f dB (target 0)", g1k, g100));
        double g1kMin = measureGain(fs, 1000, [](Engine& e) {
            e.setParam(P_EQ_ENABLE, 1); e.setParam(P_EQ_BAND0 + 5, -12.f); });
        add("Equalizer minimum gain", std::fabs(g1kMin + 12.0) < 0.7,
            fmt("1 kHz %+.2f dB (target -12)", g1kMin));
    }
    // 3. Bass boost
    {
        auto cfg = [](Engine& e) { e.setParam(P_BASS_ENABLE, 1); e.setParam(P_BASS_DB, 12.f); e.setParam(P_BASS_FREQ, 100.f); };
        double g40 = measureGain(fs, 40, cfg), g4k = measureGain(fs, 4000, cfg);
        add("Bass boost", g40 > 9.0 && std::fabs(g4k) < 0.5, fmt("40 Hz %+.2f dB, 4 kHz %+.2f dB", g40, g4k));
        double minFreq = measureGain(fs, 40, [](Engine& e) {
            e.setParam(P_BASS_ENABLE, 1); e.setParam(P_BASS_DB, 12.f); e.setParam(P_BASS_FREQ, 40.f); });
        double maxFreq = measureGain(fs, 200, [](Engine& e) {
            e.setParam(P_BASS_ENABLE, 1); e.setParam(P_BASS_DB, 12.f); e.setParam(P_BASS_FREQ, 200.f); });
        add("Bass frequency endpoints", minFreq > 3.0 && maxFreq > 3.0,
            fmt("40 Hz setting response %.2f dB; 200 Hz setting response %.2f dB", minFreq, maxFreq));
    }
    // 4. Treble
    {
        auto cfg = [](Engine& e) { e.setParam(P_TREBLE_ENABLE, 1); e.setParam(P_TREBLE_DB, 9.f); };
        double g12k = measureGain(fs, 12000, cfg), g200 = measureGain(fs, 200, cfg);
        add("Treble enhancement", g12k > 7.0 && std::fabs(g200) < 0.5, fmt("12 kHz %+.2f dB, 200 Hz %+.2f dB", g12k, g200));
        double maxTreble = measureGain(fs, 12000, [](Engine& e) {
            e.setParam(P_TREBLE_ENABLE, 1); e.setParam(P_TREBLE_DB, 12.f); });
        add("Treble maximum setting", maxTreble > 9.0,
            fmt("12 kHz %+.2f dB (12 dB requested)", maxTreble));
    }
    // 5. Vocal enhancement
    {
        auto cfg = [](Engine& e) { e.setParam(P_VOCAL_ENABLE, 1); e.setParam(P_VOCAL_AMOUNT, 1.f); };
        double g = measureGain(fs, 2800, cfg), g100 = measureGain(fs, 100, cfg);
        add("Vocal enhancement", g > 4.5 && std::fabs(g100) < 0.5, fmt("2.8 kHz %+.2f dB, 100 Hz %+.2f dB", g, g100));
    }
    // 6. Compressor
    {
        double g = measureGain(fs, 1000, [](Engine& e) {
            e.setParam(P_COMP_ENABLE, 1); e.setParam(P_COMP_THRESH_DB, -30.f); e.setParam(P_COMP_RATIO, 8.f);
            e.setParam(P_COMP_ATTACK_MS, 1.f); e.setParam(P_COMP_RELEASE_MS, 100.f); e.setParam(P_COMP_MAKEUP_DB, 0.f);
        }, 0.8);
        // input peak -1.9 dBFS, 28.1 dB over threshold -> ~24.6 dB gain reduction expected
        add("Dynamic compression", g < -20.0 && g > -28.0, fmt("level change %+.2f dB (expected about -24.6)", g));
    }
    // 7. Loudness + limiter
    {
        double g = measureGain(fs, 1000, [](Engine& e) { e.setParam(P_LOUD_ENABLE, 1); e.setParam(P_LOUD_GAIN_DB, 6.f); }, 0.1);
        Engine e; e.prepare(fs);
        e.setParam(P_LOUD_ENABLE, 1); e.setParam(P_LOUD_GAIN_DB, 12.f);
        Buf b = sine(fs, 200, 0.95, 0.95, 1.0);
        run(e, b);
        double pk = 0;
        for (float v : b.d) pk = std::max(pk, (double)std::fabs(v));
        add("Loudness enhancement + limiter", std::fabs(g - 6.0) < 0.6 && pk <= 1.0001,
            fmt("gain %+.2f dB (target +6), peak with +12 dB on 0.95 input = %.3f (<=1.0)", g, pk));
    }
    // 8. Preamp endpoints
    {
        double maxGain = measureGain(fs, 1000, [](Engine& e) { e.setParam(P_OUTPUT_GAIN_DB, 6.f); }, 0.1);
        double minGain = measureGain(fs, 1000, [](Engine& e) { e.setParam(P_OUTPUT_GAIN_DB, -24.f); }, 0.5);
        add("Preamp endpoints", std::fabs(maxGain - 6.0) < 0.6 && std::fabs(minGain + 24.0) < 0.6,
            fmt("maximum %+.2f dB (target +6), minimum %+.2f dB (target -24)", maxGain, minGain));
    }
    // 9. Stereo widening
    {
        Engine e; e.prepare(fs);
        e.setParam(P_WIDEN_ENABLE, 1); e.setParam(P_WIDEN_AMOUNT, 0.f);
        Buf b = sine(fs, 500, 0.4, 0.0, 0.6);
        run(e, b);
        int n = b.frames();
        double dLR = std::fabs(rms(b, 0, n / 2, n) - rms(b, 1, n / 2, n));
        Engine e2; e2.prepare(fs);
        e2.setParam(P_WIDEN_ENABLE, 1); e2.setParam(P_WIDEN_AMOUNT, 2.f);
        Buf b2 = sine(fs, 500, 0.3, 0.1, 0.6);
        Buf in2 = b2;
        run(e2, b2);
        double sideIn = rms(in2, 0, n / 2, n) - rms(in2, 1, n / 2, n);
        double sideOut = rms(b2, 0, n / 2, n) - rms(b2, 1, n / 2, n);
        add("Stereo widening", dLR < 1e-3 && sideOut > sideIn * 1.5,
            fmt("amount 0 -> L-R rms diff %.4f (mono); amount 2 -> side x%.2f", dLR, sideOut / sideIn));
    }
    // 10. 3D surround crossfeed
    {
        Engine e; e.prepare(fs);
        e.setParam(P_SURR3D_ENABLE, 1); e.setParam(P_SURR3D_AMOUNT, 1.f);
        Buf b = sine(fs, 300, 0.4, 0.0, 0.8);
        run(e, b);
        int n = b.frames();
        double r = rms(b, 1, n / 2, n);
        add("3D surround (crossfeed + ITD)", r > 0.03, fmt("hard-left input -> right ear rms %.3f", r));
    }
    // 11. Virtual surround
    {
        Engine e; e.prepare(fs);
        e.setParam(P_VSURR_ENABLE, 1); e.setParam(P_VSURR_AMOUNT, 1.f);
        Buf b = sine(fs, 300, 0.4, 0.0, 0.8);
        Buf in = b;
        run(e, b);
        int n = b.frames();
        double dr = rms(b, 1, n / 2, n);
        add("Virtual surround", dr > 0.02, fmt("hard-left input -> opposite channel rms %.3f", dr));
    }
    // 12. 8D rotation: L/R level must swing both ways over one rotation
    {
        Engine e; e.prepare(fs);
        e.setParam(P_E8D_ENABLE, 1); e.setParam(P_E8D_INTENSITY, 1.f); e.setParam(P_E8D_PERIOD_S, 2.f);
        Buf b = sine(fs, 440, 0.3, 0.3, 4.0);
        run(e, b);
        const int win = static_cast<int>(fs * 0.05);
        double mx = -99, mn = 99;
        for (int i = static_cast<int>(fs * 1.0); i + win < b.frames(); i += win) {
            double d = db(rms(b, 0, i, i + win)) - db(rms(b, 1, i, i + win));
            mx = std::max(mx, d); mn = std::min(mn, d);
        }
        // intensity 0 must be transparent
        Engine e0; e0.prepare(fs);
        e0.setParam(P_E8D_ENABLE, 1); e0.setParam(P_E8D_INTENSITY, 0.f);
        Buf in = sine(fs, 440, 0.3, 0.2, 0.5), b0 = in;
        run(e0, b0);
        double err = 0;
        for (size_t i = 0; i < b0.d.size(); i++) err = std::max(err, (double)std::fabs(b0.d[i] - in.d[i]));
        add("8D rotation", mx > 6.0 && mn < -6.0 && err < 1e-3,
            fmt("L/R swing %+.1f dB .. %+.1f dB over rotation; intensity 0 error %.1e", mn, mx, err));
    }
    // 13. Echo
    {
        Engine e; e.prepare(fs);
        e.setParam(P_ECHO_ENABLE, 1); e.setParam(P_ECHO_DELAY_MS, 100.f); e.setParam(P_ECHO_FEEDBACK, 0.5f);
        e.setParam(P_ECHO_MIX, 1.f);
        Buf b; b.d.assign(2 * static_cast<size_t>(fs * 0.6), 0.f);
        // warm up the 15 ms enable ramp with silence, then impulse at 0.2 s
        const int imp = static_cast<int>(fs * 0.2);
        b.d[2 * imp] = 0.5f;
        run(e, b);
        const int d = static_cast<int>(fs * 0.1);
        float echo1 = b.d[2 * (imp + d)];
        double r2 = 0;
        for (int i = imp + 2 * d - 20; i < imp + 2 * d + 200 && i < b.frames(); i++) r2 += std::fabs(b.d[2 * i + 1]);
        add("Echo", std::fabs(echo1 - 0.5) < 0.02 && r2 > 0.01,
            fmt("1st echo at +100 ms = %.3f (expected 0.5); 2nd echo energy on opposite channel %.3f", echo1, r2));
    }
    // 14. Reverb tail
    {
        Engine e; e.prepare(fs);
        e.setParam(P_REVERB_ENABLE, 1); e.setParam(P_REVERB_ROOM, 0.8f); e.setParam(P_REVERB_MIX, 0.6f);
        Buf b; b.d.assign(2 * static_cast<size_t>(fs * 3.0), 0.f);
        const int imp = static_cast<int>(fs * 0.2);
        b.d[2 * imp] = b.d[2 * imp + 1] = 0.5f;
        run(e, b);
        auto seg = [&](double t0, double t1) { return rms(b, 0, (int)(fs * t0), (int)(fs * t1)); };
        double early = seg(0.3, 0.8), late = seg(2.0, 3.0);
        add("Reverb", early > 1e-4 && late < early && late > 0,
            fmt("tail rms 0.3-0.8 s: %.5f, 2-3 s: %.5f (decaying)", early, late));
        Engine minRoom; minRoom.prepare(fs);
        minRoom.setParam(P_REVERB_ENABLE, 1); minRoom.setParam(P_REVERB_ROOM, 0.f);
        minRoom.setParam(P_REVERB_DAMP, 0.f); minRoom.setParam(P_REVERB_MIX, 1.f);
        Buf impulse; impulse.d.assign(2 * static_cast<size_t>(fs), 0.f);
        impulse.d[2 * static_cast<int>(fs * 0.1)] = 0.5f;
        Buf minimum = impulse;
        run(minRoom, minimum);
        Engine maxRoom; maxRoom.prepare(fs);
        maxRoom.setParam(P_REVERB_ENABLE, 1); maxRoom.setParam(P_REVERB_ROOM, 1.f);
        maxRoom.setParam(P_REVERB_DAMP, 1.f); maxRoom.setParam(P_REVERB_MIX, 1.f);
        Buf maximum = impulse;
        run(maxRoom, maximum);
        const double minRms = rms(minimum, 0, 0, minimum.frames());
        const double maxRms = rms(maximum, 0, 0, maximum.frames());
        add("Reverb endpoint settings",
            std::isfinite(minRms) && std::isfinite(maxRms) && std::fabs(maxRms - minRms) > 1e-5,
            fmt("room 0 output RMS %.5f; room 1 output RMS %.5f", minRms, maxRms));
    }
    // 15. Distortion under safe and limiting levels
    {
        Engine e; e.prepare(fs);
        Buf clean = sine(fs, 1000, 0.5, 0.5, 1.0);
        run(e, clean);
        const int from = static_cast<int>(fs * 0.5);
        const double cleanThd = thd(clean, fs, 1000, from, clean.frames());
        Engine limited; limited.prepare(fs);
        Buf hot = sine(fs, 1000, 1.5, 1.5, 1.0);
        run(limited, hot);
        double peak = 0.0;
        for (float v : hot.d) peak = std::max(peak, static_cast<double>(std::fabs(v)));
        add("Distortion and limiter safety", cleanThd < 0.002 && peak <= 1.0001,
            fmt("bypass THD %.5f; limited peak %.4f", cleanThd, peak));
    }
    // 16. Stability under abuse
    {
        Engine e; e.prepare(fs);
        for (int i = 0; i < P_COUNT; i++) e.setParam(i, 1.f);
        for (int i = 0; i < kEqBands; i++) e.setParam(P_EQ_BAND0 + i, 12.f);
        e.setParam(P_OUTPUT_GAIN_DB, 6.f); e.setParam(P_BASS_DB, 15.f); e.setParam(P_BASS_FREQ, 100.f);
        e.setParam(P_COMP_THRESH_DB, -40.f); e.setParam(P_COMP_RATIO, 20.f); e.setParam(P_COMP_ATTACK_MS, 1.f);
        e.setParam(P_COMP_RELEASE_MS, 20.f); e.setParam(P_COMP_MAKEUP_DB, 24.f);
        e.setParam(P_ECHO_FEEDBACK, 0.9f); e.setParam(P_ECHO_DELAY_MS, 60.f); e.setParam(P_REVERB_ROOM, 1.f);
        e.setParam(P_LOUD_GAIN_DB, 12.f); e.setParam(P_WIDEN_AMOUNT, 2.f); e.setParam(P_E8D_PERIOD_S, 2.f);
        e.setParam(P_ECHO_MIX, 1.f); e.setParam(P_REVERB_MIX, 1.f);
        std::mt19937 rng(1);
        std::uniform_real_distribution<float> u(-1.f, 1.f);
        Buf b; b.d.resize(2 * static_cast<size_t>(fs * 6));
        for (auto& v : b.d) v = u(rng);
        run(e, b);
        bool finite = true; double pk = 0;
        for (float v : b.d) { if (!std::isfinite(v)) finite = false; pk = std::max(pk, (double)std::fabs(v)); }
        add("Stability (all effects at extremes, 6 s noise)", finite && pk <= 1.0001, fmt("finite=%.0f, peak %.3f", finite ? 1 : 0, pk));
    }
    // 17. CPU cost
    {
        Engine e; e.prepare(fs);
        e.setAnalyzerEnabled(true);
        for (int i = 0; i < kEqBands; i++) e.setParam(P_EQ_BAND0 + i, 3.f);
        const int en[] = {P_EQ_ENABLE, P_BASS_ENABLE, P_TREBLE_ENABLE, P_VOCAL_ENABLE, P_COMP_ENABLE, P_WIDEN_ENABLE,
                          P_SURR3D_ENABLE, P_VSURR_ENABLE, P_E8D_ENABLE, P_ECHO_ENABLE, P_REVERB_ENABLE, P_LOUD_ENABLE};
        for (int p : en) e.setParam(p, 1.f);
        e.setParam(P_BASS_DB, 6.f); e.setParam(P_TREBLE_DB, 4.f); e.setParam(P_VOCAL_AMOUNT, .5f);
        e.setParam(P_SURR3D_AMOUNT, .5f); e.setParam(P_VSURR_AMOUNT, .5f); e.setParam(P_E8D_INTENSITY, .8f);
        Buf b = sine(fs, 440, 0.2, 0.2, 5.0);
        auto t0 = std::chrono::steady_clock::now();
        run(e, b);
        auto t1 = std::chrono::steady_clock::now();
        double sec = std::chrono::duration<double>(t1 - t0).count();
        double load = sec / 5.0 * 100.0;
        add("CPU cost, all 12 effects + analyzer", load < 50.0, fmt("%.1f%% of one core for realtime playback (this device/host)", load));
    }
    return out;
}

}  // namespace soniq
