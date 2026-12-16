# SONIQ

SONIQ is an Android audio player and effects engine. The Android Gradle project is kept at the
repository root. GitHub Actions builds debug and release APKs from these sources and uploads them
as the `SONIQ-apks` artifact.

## Effects for other apps

Turn SONIQ on and start playback in another app. SONIQ listens for Android's audio-effect session
announcements and first tries to attach platform effects to Android's global output mix (session 0).
If creation or parameter application fails, it releases those objects, tries legacy effects, then
uses announced app sessions. A detected output-device list change triggers release and retry. This
needs no downloaded music, ADB permission, or MediaProjection prompt. Session 0 is deprecated and OEM-dependent:
successful creation does not prove that the effect changes audible output, and a working global
effect may apply to all device audio, including SONIQ's own player. Android and MIUI also control
whether each app announces a session. EQ, bass, dynamics and some virtualization may be available;
custom SONIQ 8D, echo and reverb require audio samples and remain available in SONIQ's own player
only. This behavior has not been verified on a Redmi Note 9S.

The Compatibility screen reports `API_AVAILABLE`, `EFFECT_CREATED`, `EFFECT_ENABLED`,
`SESSION_ATTACHED`, `PARAMETERS_APPLIED`, `AUDIO_CHANGE_VERIFIED`, and `DEVICE_VERIFIED` separately.
The last two remain unverified until there is signal-comparison/device evidence. Its optional playback-capture tests still request MediaProjection consent;
those are diagnostics only and are not needed for platform audio effects.

For a Redmi Note 9S, download the `SONIQ-Redmi-Note9S-arm64` GitHub Actions artifact and extract the
APK from the downloaded archive. It is an arm64 Release build; the regular `SONIQ-apks` artifact
still contains the universal Debug and Release APKs.

SONIQ starts OFF. Tap the power control at the top of Home to attempt system effects. OFF releases
platform effect objects and leaves other apps' original audio unchanged. Turning it ON is still a
best-effort Android API path, not proof that other apps' audio is processed.

## Build

Use Android SDK platform 34, Build Tools 34.0.0, CMake 3.22.1, NDK 26.1.10909125 and JDK 17:

```sh
tools/run_host_tests.sh
./gradlew testDebugUnitTest
./gradlew assembleDebug assembleRelease
```

Debug and release variants use the fixed repository debug keystore so successive builds can update
the same installation. This key is for testing only, not for publishing to an app store.

- Turn SONIQ on, start audio in supported music apps and confirm their sessions appear in Settings.
- Check whether the Android output-mix effect changes sound; a successful API attach is not proof.
- Change EQ and bass while music plays and confirm the settings apply live.
- Test Spotify, Chrome and SoundCloud; note which apps expose sessions on the phone.
- Confirm 8D and reverb remain limited to SONIQ's own player where Android does not expose samples.
- Install a later APK over the existing build and confirm Android accepts the update signature.

See [ARCHITECTURE.md](ARCHITECTURE.md), [COMPATIBILITY.md](COMPATIBILITY.md) and
[TEST_REPORT.md](TEST_REPORT.md) for implementation boundaries and verification status.
