// SONIQ offline processing for the Audio Studio: trim, tempo (WSOLA time-stretch),
// pitch shift (time-stretch + resample) and rendering through the same DSP Engine as the live player.
#pragma once
#include <vector>

namespace soniq {

// Interleaved stereo float in/out.
std::vector<float> wsolaStretch(const std::vector<float>& in, double speed);
std::vector<float> resampleStep(const std::vector<float>& in, double step, double fs);

// tempo: 1.0 = unchanged (pitch preserved). semitones: pitch shift (duration preserved).
// params: array of P_COUNT floats for the Engine, or nullptr for no effects.
// trimStart/trimEnd in frames (trimEnd <= 0 means "to end").
std::vector<float> renderOffline(const std::vector<float>& stereoIn, double fs, double tempo,
                                 double semitones, const float* params, long trimStart, long trimEnd);

}  // namespace soniq
