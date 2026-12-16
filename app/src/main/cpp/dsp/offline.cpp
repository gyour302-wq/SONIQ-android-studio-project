#include "offline.h"
#include <algorithm>
#include <cmath>
#include "engine.h"

namespace soniq {

std::vector<float> wsolaStretch(const std::vector<float>& in, double speed) {
    const long frames = static_cast<long>(in.size() / 2);
    if (frames < 4096 || std::fabs(speed - 1.0) < 1e-4) return in;
    const int N = 2048, Hs = N / 2, D = 4, tol = N / 4;
    const double Ha = Hs * speed;
    const long outFrames = static_cast<long>(std::ceil(frames / speed));
    std::vector<float> out(static_cast<size_t>(2 * (outFrames + N)), 0.f);

    std::vector<float> win(N);
    for (int i = 0; i < N; i++) win[i] = 0.5f - 0.5f * std::cos(2.f * 3.14159265f * i / N);

    // mono, decimated copy used for the similarity search (zero padded)
    const long dn = frames / D + N / D + 16;
    std::vector<float> dm(static_cast<size_t>(dn), 0.f);
    for (long j = 0; j < frames / D; j++) {
        float a = 0.f;
        for (int k = 0; k < D; k++) a += in[2 * (j * D + k)] + in[2 * (j * D + k) + 1];
        dm[j] = a / (2 * D);
    }
    auto mono = [&](long i) -> float { return i < frames ? 0.5f * (in[2 * i] + in[2 * i + 1]) : 0.f; };

    long prev = 0;
    for (long k = 0;; k++) {
        const long outPos = k * Hs;
        if (outPos >= outFrames) break;
        long nominal = static_cast<long>(std::llround(k * Ha));
        if (nominal >= frames) break;
        long chosen = nominal;
        if (k > 0) {
            const long target = prev + Hs;
            const int L = Hs / D;
            const long lo = std::max(0L, nominal - tol), hi = std::min(frames - 1, nominal + tol);
            double best = -1e30; long bestC = nominal;
            const long ti = target / D;
            for (long c = lo; c <= hi; c += D) {
                const long ci = c / D;
                if (ci + L >= dn || ti + L >= dn) break;
                double xc = 0, e = 1e-9;
                for (int j = 0; j < L; j++) { xc += dm[ci + j] * dm[ti + j]; e += dm[ci + j] * dm[ci + j]; }
                const double score = xc / std::sqrt(e);
                if (score > best) { best = score; bestC = c; }
            }
            // refine at full rate around the coarse optimum
            double bestF = -1e30; long refined = bestC;
            for (long c = std::max(0L, bestC - D); c <= std::min(frames - 1, bestC + D); c++) {
                double xc = 0, e = 1e-9;
                for (int j = 0; j < Hs; j += 2) { float a = mono(c + j), b = mono(target + j); xc += a * b; e += a * a; }
                const double score = xc / std::sqrt(e);
                if (score > bestF) { bestF = score; refined = c; }
            }
            chosen = refined;
        }
        for (int i = 0; i < N; i++) {
            const long idx = chosen + i;
            if (idx >= frames) break;
            const long o = outPos + i;
            out[2 * o] += win[i] * in[2 * idx];
            out[2 * o + 1] += win[i] * in[2 * idx + 1];
        }
        prev = chosen;
    }
    out.resize(static_cast<size_t>(2 * outFrames));
    return out;
}

std::vector<float> resampleStep(const std::vector<float>& inRaw, double step, double fs) {
    if (std::fabs(step - 1.0) < 1e-6) return inRaw;
    std::vector<float> in = inRaw;
    const long frames = static_cast<long>(in.size() / 2);
    if (step > 1.0) {  // anti-alias before decimating
        const double fc = 0.45 * fs / step;
        StereoBiquad f1, f2;
        f1.c = designBiquad(FilterType::LowPass, fs, fc, 0.707, 0);
        f2.c = f1.c;
        for (long i = 0; i < frames; i++) {
            float l = in[2 * i], r = in[2 * i + 1];
            f1.process(l, r); f2.process(l, r);
            in[2 * i] = l; in[2 * i + 1] = r;
        }
    }
    const long outFrames = static_cast<long>(std::floor((frames - 1) / step));
    std::vector<float> out(static_cast<size_t>(2 * std::max(0L, outFrames)));
    for (long j = 0; j < outFrames; j++) {
        const double pos = j * step;
        const long i1 = static_cast<long>(pos);
        const float t = static_cast<float>(pos - i1);
        const long i0 = std::max(0L, i1 - 1), i2 = std::min(frames - 1, i1 + 1), i3 = std::min(frames - 1, i1 + 2);
        for (int ch = 0; ch < 2; ch++) {
            const float y0 = in[2 * i0 + ch], y1 = in[2 * i1 + ch], y2 = in[2 * i2 + ch], y3 = in[2 * i3 + ch];
            const float c0 = y1, c1 = 0.5f * (y2 - y0), c2 = y0 - 2.5f * y1 + 2.f * y2 - 0.5f * y3,
                        c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2);
            out[2 * j + ch] = ((c3 * t + c2) * t + c1) * t + c0;
        }
    }
    return out;
}

std::vector<float> renderOffline(const std::vector<float>& stereoIn, double fs, double tempo,
                                 double semitones, const float* params, long trimStart, long trimEnd) {
    const long total = static_cast<long>(stereoIn.size() / 2);
    long a = std::max(0L, trimStart), b = trimEnd > 0 ? std::min(total, trimEnd) : total;
    if (b <= a) return {};
    std::vector<float> x(stereoIn.begin() + 2 * a, stereoIn.begin() + 2 * b);

    const double r = std::pow(2.0, semitones / 12.0);
    const double stretch = std::max(0.25, std::min(4.0, tempo)) / r;
    x = wsolaStretch(x, stretch);
    x = resampleStep(x, r, fs);

    if (params) {
        Engine e;
        e.prepare(fs);
        for (int i = 0; i < P_COUNT; i++) e.setParam(i, params[i]);
        const bool tails = params[P_ECHO_ENABLE] > 0.5f || params[P_REVERB_ENABLE] > 0.5f;
        if (tails) x.resize(x.size() + static_cast<size_t>(2 * 3 * fs), 0.f);  // keep 3 s of echo/reverb tail
        const long n = static_cast<long>(x.size() / 2);
        for (long i = 0; i < n; i += 1024) e.process(&x[2 * i], static_cast<int>(std::min(1024L, n - i)));
    }
    return x;
}

}  // namespace soniq
