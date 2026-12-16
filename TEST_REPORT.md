# SONIQ test report

## Current verification

| Area | Status | Evidence |
|---|---|---|
| Source audit | PARTIAL | Reviewed Android configuration, session/fallback handling, DSP, diagnostics, output routing and CI; remaining gaps are listed in `ARCHITECTURE.md` |
| Native DSP | VERIFIED (host signal tests) | `tools/run_host_tests.sh`: 21 measured checks at each of 48 kHz and 44.1 kHz, plus 8 offline processor checks; zero failures |
| Fallback orchestration | VERIFIED (unit tests) | 7 JUnit cases cover primary success, null/throwing creation, rejected/throwing configuration, release-before-fallback, exhausted candidates and release exceptions |
| Gradle validation | VERIFIED (GitHub Actions) | Run `49813265525`, commit `d367d2f4d89c83d4119780205dc22feb0f481110`; wrapper validation and `./gradlew help` passed with JDK 17 |
| Debug / release APK | VERIFIED (GitHub Actions) | Same run completed `testDebugUnitTest`, `assembleDebug`, `assembleRelease`, and uploaded `SONIQ-apks` |
| AudioEffect API stages | PARTIAL | Diagnostic probes report API availability, object creation, enable readback and parameter readback; no physical-device result |
| Session attachment | NOT TESTED | Android accepts the session ID in the constructor, but exposes no independent attachment readback |
| System-wide processing | NOT TESTED | Session 0 is deprecated/OEM-dependent; no controlled loopback comparison |
| Spotify, YouTube, Chrome, SoundCloud | NOT TESTED | Requires hands-on testing on a device |
| Redmi Note 9S / Android 12 | NOT TESTED | Device unavailable in this environment |
| Bluetooth, wired, speaker | NOT TESTED | No route-specific audio measurements |

The current screenshot supplied by the user shows **SONIQ OFF** and the foreground service stopped.
That is expected to mean system effects are inactive; an earlier UI could still show a retained
session-0 object as accepted. The current source change releases it when switched off and reports the
off state explicitly. This follow-up change still needs its own CI build before distributing its APK.

The installed local JDK 27 is incompatible with the project's Kotlin version, and local dependency
resolution is blocked by DNS. CI used JDK 17 and successfully built this exact commit. The first
CI attempt found Kotlin type errors; a subsequent CI run passed after they were fixed. A later
Gradle-validation retry encountered Maven Central HTTP 429 responses, then passed on rerun.

The generated APKs are in the `SONIQ-apks` artifact of run `49813265525`. Downloaded copies are:

- Debug: `app/build/outputs/ci-artifacts/debug/app-debug.apk`
- Release: `app/build/outputs/ci-artifacts/release/app-release.apk`

## Required device test before claiming system-wide support

On the Redmi Note 9S running Android 12, install the built APK, start SONIQ, then test each source
app (Spotify, YouTube, Chrome, SoundCloud and a local player) separately. For each, record whether a
session is announced, whether the API reports an attachment, and whether a controlled before/after
signal or loopback measurement shows the configured EQ changing the output. Repeat with Bluetooth,
wired headphones and the built-in speaker. Also test live parameter changes, turning SONIQ off,
source app termination and SONIQ termination. Mark an app supported only when the output change is
measured—not merely because a status or API call succeeded.
