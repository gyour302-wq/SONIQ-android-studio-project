# SONIQ

SONIQ is an Android audio player and effects engine. The Android Gradle project is kept at the
repository root. GitHub Actions builds debug and release APKs from these sources and uploads them
as the `SONIQ-apks` artifact.

## System-wide mode (experimental)

System-wide mode uses Android `AudioPlaybackCapture` with explicit MediaProjection consent and
requires the one-time `DUMP` permission to discover playback session IDs:

```sh
adb shell pm grant com.soniq.app android.permission.DUMP
```

Then reopen SONIQ, enable **System-wide mode** in Settings, allow microphone access if requested,
and approve Android's audio-capture prompt. The mode filters each capture recorder to the source
app's UID and excludes SONIQ's own UID. It only replays audio after receiving non-silent captured
samples and mutes a source only after `DynamicsProcessing` is enabled on every detected audio
session for that UID. If capture is blocked (including by app policy or DRM), samples are silent
and SONIQ leaves the original audio alone. When the service ends, audio effects and capture
resources are released.

This mode is experimental and depends on Android/MIUI exposing playback sessions and honoring
session effects. It has not been tested on a Redmi Note 9S. Do not treat successful installation or
an enabled toggle as proof of device compatibility.

## Build

Use Android SDK platform 34, Build Tools 34.0.0, CMake 3.22.1, NDK 26.1.10909125 and JDK 17:

```sh
./gradlew assembleDebug assembleRelease
```

Debug and release variants use the fixed repository debug keystore so successive builds can update
the same installation. This key is for testing only, not for publishing to an app store.

## Phone checks needed

- Grant `DUMP` with the command above and confirm the app recognizes it after reopening.
- Start system-wide mode and approve MediaProjection; verify its foreground notification appears.
- Test a playback app known to allow capture; confirm effects are audible without duplicate audio.
- Test Spotify, Chrome and SoundCloud; confirm blocked playback stays audible and SONIQ reports no
  capturable samples without muting or replaying it.
- Change EQ, bass, reverb and 8D while a supported source plays and confirm the effects update live.
- Turn the mode off, revoke projection, stop SONIQ from Recents, and reboot; confirm original audio
  is restored and no source remains muted.
- Install a later APK over the existing build and confirm Android accepts the update signature.
