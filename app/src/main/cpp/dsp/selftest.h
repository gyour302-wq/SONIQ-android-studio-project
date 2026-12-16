// Measured self-tests for the DSP engine. Used by the host test runner and by the
// on-device Compatibility screen (via JNI). A test passes only if a measurement confirms it.
#pragma once
#include <string>
#include <vector>

namespace soniq {

struct TestResult {
    std::string name;
    bool passed;
    std::string detail;
};

std::vector<TestResult> runDspSelfTests(double sampleRate);

}  // namespace soniq
