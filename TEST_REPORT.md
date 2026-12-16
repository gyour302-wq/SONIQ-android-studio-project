# SONIQ test report

## Current verification

| Area | Status | Evidence |
|---|---|---|
| Source audit | Partial | Reviewed Android app configuration, platform effect/session handling, native DSP, diagnostics, output routing and CI workflow; remaining gaps are listed in `ARCHITECTURE.md` |
| Native DSP | Verified (host) | `tools/run_host_tests.sh`: 21 DSP checks at each of 48 kHz and 44.1 kHz, plus 8 offline processor checks; zero failures. Kotlin separation check skipped because the Gradle compiler JAR was not installed |
| Fallback orchestration unit tests | Pending CI | JUnit tests cover primary success, create failure, apply failure, release-before-fallback, exhausted candidates and release exceptions |
| Android unit tests | Blocked locally | Gradle could not resolve Android Gradle Plugin 8.5.2 because repository DNS/network resolution was unavailable |
| Debug / release APK | Blocked locally | Same plugin-resolution failure prevented Gradle configuration; no APK from this revision is claimed |
| AudioEffect API creation | API-level diagnostics only | Runtime diagnostics try available effects and read back selected values; no attached audio result is claimed |
| Other-app session attachment | Unverified on device | Broadcast/session handling implemented; no physical device evidence |
| System-wide processing | Unverified | Session 0 is deprecated/OEM-dependent; no controlled loopback comparison |
| Spotify, YouTube, Chrome, SoundCloud | Not tested | Requires hands-on testing on a device |
| Redmi Note 9S / Android 12 | Not tested | Device unavailable in this environment |
| Bluetooth, wired, speaker | Not tested | No route-specific audio measurements |

The first local Gradle attempt also used the environment's Java 27 runtime, which Kotlin's version
parser rejected. Retrying with JDK 17 passed that compatibility hurdle but then stopped at dependency
resolution (Android Gradle Plugin unavailable). Existing GitHub Actions success for an earlier
revision does not verify this revision's source changes.

## Required device test before claiming system-wide support

On the Redmi Note 9S running Android 12, install the built APK, start SONIQ, then test each source
app (Spotify, YouTube, Chrome, SoundCloud and a local player) separately. For each, record whether a
session is announced, whether the API reports an attachment, and whether a controlled before/after
signal or loopback measurement shows the configured EQ changing the output. Repeat with Bluetooth,
wired headphones and the built-in speaker. Also test live parameter changes, turning SONIQ off,
source app termination and SONIQ termination. Mark an app supported only when the output change is
measured—not merely because a status or API call succeeded.
