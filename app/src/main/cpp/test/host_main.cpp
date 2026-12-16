// Host-side runner for the DSP self-tests:
//   g++ -O2 -std=c++17 -I../dsp host_main.cpp ../dsp/engine.cpp ../dsp/selftest.cpp -o dsp_selftest && ./dsp_selftest
#include <cstdio>
#include "selftest.h"

int main() {
    int failed = 0;
    for (double fs : {48000.0, 44100.0}) {
        std::printf("== sample rate %.0f Hz ==\n", fs);
        for (const auto& r : soniq::runDspSelfTests(fs)) {
            std::printf("[%s] %s: %s\n", r.passed ? "PASS" : "FAIL", r.name.c_str(), r.detail.c_str());
            if (!r.passed) failed++;
        }
    }
    std::printf("%d failure(s)\n", failed);
    return failed ? 1 : 0;
}
