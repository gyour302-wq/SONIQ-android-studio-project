// Host test for the Studio offline processor (tempo, pitch, trim, effects render).
//   g++ -O2 -std=c++17 -I../dsp offline_test.cpp ../dsp/engine.cpp ../dsp/offline.cpp -o offline_test
#include <cmath>
#include <cstdio>
#include <vector>
#include "engine.h"
#include "offline.h"

static std::vector<float> tone(double fs, double f, double sec) {
    std::vector<float> v(static_cast<size_t>(2 * fs * sec));
    for (size_t i = 0; i < v.size() / 2; i++) v[2 * i] = v[2 * i + 1] = 0.5f * std::sin(6.283185307 * f * i / fs);
    return v;
}
// frequency estimate from positive-going zero crossings in the middle 60% of the signal
static double freqOf(const std::vector<float>& v, double fs) {
    const long n = v.size() / 2;
    long a = n * 0.2, b = n * 0.8, c = 0; long first = -1, last = -1;
    for (long i = a + 1; i < b; i++)
        if (v[2 * (i - 1)] < 0 && v[2 * i] >= 0) { if (first < 0) first = i; last = i; c++; }
    return c > 1 ? (c - 1) * fs / double(last - first) : 0;
}

int main() {
    const double fs = 44100;
    int fail = 0;
    auto check = [&](const char* name, bool ok, double a, double b) {
        std::printf("[%s] %s (%.3f, %.3f)\n", ok ? "PASS" : "FAIL", name, a, b);
        if (!ok) fail++;
    };
    auto in = tone(fs, 440, 6.0);
    for (double t : {0.75, 1.5, 2.0}) {
        auto o = soniq::renderOffline(in, fs, t, 0, nullptr, 0, 0);
        double durRatio = (o.size() / 2.0) / (in.size() / 2.0) * t;
        double f = freqOf(o, fs);
        char n[64]; std::snprintf(n, sizeof n, "tempo x%.2f keeps pitch 440 Hz & duration/%.2f", t, t);
        check(n, std::fabs(durRatio - 1) < 0.02 && std::fabs(f - 440) < 6, durRatio, f);
    }
    for (double st : {12.0, -12.0, 7.0}) {
        auto o = soniq::renderOffline(in, fs, 1.0, st, nullptr, 0, 0);
        double expect = 440 * std::pow(2.0, st / 12);
        double durRatio = (o.size() / 2.0) / (in.size() / 2.0);
        double f = freqOf(o, fs);
        char n[64]; std::snprintf(n, sizeof n, "pitch %+.0f st -> %.1f Hz, duration kept", st, expect);
        check(n, std::fabs(f - expect) / expect < 0.02 && std::fabs(durRatio - 1) < 0.02, f, durRatio);
    }
    {
        auto o = soniq::renderOffline(in, fs, 1.0, 0, nullptr, (long)(fs * 1), (long)(fs * 3));
        check("trim 1s..3s gives 2 s", std::fabs(o.size() / 2.0 / fs - 2.0) < 0.001, o.size() / 2.0 / fs, 2.0);
    }
    {
        float p[soniq::P_COUNT] = {0};
        p[soniq::P_MASTER_ENABLE] = 1; p[soniq::P_LOUD_ENABLE] = 1; p[soniq::P_LOUD_GAIN_DB] = 6;
        p[soniq::P_OUTPUT_GAIN_DB] = 0;
        // engine defaults that are not zero
        p[soniq::P_BASS_FREQ] = 100; p[soniq::P_COMP_RATIO] = 3; p[soniq::P_WIDEN_AMOUNT] = 1; p[soniq::P_E8D_PERIOD_S] = 8;
        p[soniq::P_ECHO_DELAY_MS] = 300;
        auto o = soniq::renderOffline(tone(fs, 1000, 2.0), fs, 1, 0, p, 0, 0);
        double s = 0; long n = o.size() / 2; for (long i = n / 2; i < n; i++) s += o[2 * i] * o[2 * i];
        double g = 20 * std::log10(std::sqrt(s / (n - n / 2)) / (0.5 / std::sqrt(2.0)));
        check("render applies engine (+6 dB loudness)", std::fabs(g - 6) < 0.6, g, 6);
    }
    std::printf("%d failure(s)\n", fail);
    return fail ? 1 : 0;
}
