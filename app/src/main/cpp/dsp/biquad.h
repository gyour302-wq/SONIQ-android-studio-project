// SONIQ DSP - RBJ biquad filters (Audio EQ Cookbook), transposed direct form II.
#pragma once
#include <cmath>

namespace soniq {

struct BiquadCoeffs {
    double b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0;
};

enum class FilterType { Peaking, LowShelf, HighShelf, LowPass, HighPass, BandPass };

inline BiquadCoeffs designBiquad(FilterType t, double fs, double f0, double q, double gainDb) {
    const double kPi = 3.14159265358979323846;
    if (f0 > fs * 0.49) f0 = fs * 0.49;
    if (f0 < 10.0) f0 = 10.0;
    if (q < 0.1) q = 0.1;
    const double A = std::pow(10.0, gainDb / 40.0);
    const double w0 = 2.0 * kPi * f0 / fs;
    const double cw = std::cos(w0), sw = std::sin(w0);
    const double alpha = sw / (2.0 * q);
    const double sqA2a = 2.0 * std::sqrt(A) * alpha;
    double b0, b1, b2, a0, a1, a2;
    switch (t) {
        case FilterType::Peaking:
            b0 = 1 + alpha * A; b1 = -2 * cw; b2 = 1 - alpha * A;
            a0 = 1 + alpha / A; a1 = -2 * cw; a2 = 1 - alpha / A;
            break;
        case FilterType::LowShelf:
            b0 = A * ((A + 1) - (A - 1) * cw + sqA2a);
            b1 = 2 * A * ((A - 1) - (A + 1) * cw);
            b2 = A * ((A + 1) - (A - 1) * cw - sqA2a);
            a0 = (A + 1) + (A - 1) * cw + sqA2a;
            a1 = -2 * ((A - 1) + (A + 1) * cw);
            a2 = (A + 1) + (A - 1) * cw - sqA2a;
            break;
        case FilterType::HighShelf:
            b0 = A * ((A + 1) + (A - 1) * cw + sqA2a);
            b1 = -2 * A * ((A - 1) + (A + 1) * cw);
            b2 = A * ((A + 1) + (A - 1) * cw - sqA2a);
            a0 = (A + 1) - (A - 1) * cw + sqA2a;
            a1 = 2 * ((A - 1) - (A + 1) * cw);
            a2 = (A + 1) - (A - 1) * cw - sqA2a;
            break;
        case FilterType::LowPass:
            b0 = (1 - cw) / 2; b1 = 1 - cw; b2 = (1 - cw) / 2;
            a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha;
            break;
        case FilterType::HighPass:
            b0 = (1 + cw) / 2; b1 = -(1 + cw); b2 = (1 + cw) / 2;
            a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha;
            break;
        case FilterType::BandPass:
        default:
            b0 = alpha; b1 = 0; b2 = -alpha;
            a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha;
            break;
    }
    BiquadCoeffs c;
    c.b0 = b0 / a0; c.b1 = b1 / a0; c.b2 = b2 / a0;
    c.a1 = a1 / a0; c.a2 = a2 / a0;
    return c;
}

struct BiquadState {
    double z1 = 0, z2 = 0;
};

inline float biquadTick(const BiquadCoeffs& c, BiquadState& s, float x) {
    const double y = c.b0 * x + s.z1;
    s.z1 = c.b1 * x - c.a1 * y + s.z2;
    s.z2 = c.b2 * x - c.a2 * y;
    // flush denormals
    if (std::fabs(s.z1) < 1e-25) s.z1 = 0;
    if (std::fabs(s.z2) < 1e-25) s.z2 = 0;
    return static_cast<float>(y);
}

struct StereoBiquad {
    BiquadCoeffs c;
    BiquadState s[2];
    inline void process(float& l, float& r) {
        l = biquadTick(c, s[0], l);
        r = biquadTick(c, s[1], r);
    }
    void reset() { s[0] = BiquadState(); s[1] = BiquadState(); }
};

}  // namespace soniq
