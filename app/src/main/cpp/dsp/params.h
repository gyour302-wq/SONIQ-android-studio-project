// SONIQ DSP - parameter IDs. MUST stay in sync with Kotlin `P` object in
// com.soniq.app.audio.EngineParams.kt (same numeric values).
#pragma once

namespace soniq {

enum Param : int {
    P_MASTER_ENABLE = 0,
    P_OUTPUT_GAIN_DB = 1,      // -24..+6

    P_EQ_ENABLE = 2,
    P_EQ_BAND0 = 3,            // 10 bands: 3..12, each -12..+12 dB
    P_EQ_BAND9 = 12,

    P_BASS_ENABLE = 13,
    P_BASS_DB = 14,            // 0..15
    P_BASS_FREQ = 15,          // 40..200 Hz

    P_TREBLE_ENABLE = 16,
    P_TREBLE_DB = 17,          // 0..12

    P_VOCAL_ENABLE = 18,
    P_VOCAL_AMOUNT = 19,       // 0..1

    P_COMP_ENABLE = 20,
    P_COMP_THRESH_DB = 21,     // -60..0
    P_COMP_RATIO = 22,         // 1..20
    P_COMP_ATTACK_MS = 23,     // 1..100
    P_COMP_RELEASE_MS = 24,    // 20..1000
    P_COMP_MAKEUP_DB = 25,     // 0..24

    P_WIDEN_ENABLE = 26,
    P_WIDEN_AMOUNT = 27,       // 0..2 (1 = unchanged stereo width)

    P_SURR3D_ENABLE = 28,
    P_SURR3D_AMOUNT = 29,      // 0..1

    P_VSURR_ENABLE = 30,
    P_VSURR_AMOUNT = 31,       // 0..1

    P_E8D_ENABLE = 32,
    P_E8D_INTENSITY = 33,      // 0..1
    P_E8D_PERIOD_S = 34,       // 2..30 s per full rotation

    P_ECHO_ENABLE = 35,
    P_ECHO_DELAY_MS = 36,      // 50..1000
    P_ECHO_FEEDBACK = 37,      // 0..0.9
    P_ECHO_MIX = 38,           // 0..1

    P_REVERB_ENABLE = 39,
    P_REVERB_ROOM = 40,        // 0..1
    P_REVERB_DAMP = 41,        // 0..1
    P_REVERB_MIX = 42,         // 0..1

    P_LOUD_ENABLE = 43,
    P_LOUD_GAIN_DB = 44,       // 0..12

    P_COUNT = 45
};

constexpr int kEqBands = 10;
constexpr int kAnalyzerBands = 16;

}  // namespace soniq
