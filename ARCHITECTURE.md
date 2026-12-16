# SONIQ architecture and audit

## Current structure

- `app/src/main/java/com/soniq/app/audio/PlatformEffects.kt` manages Android `AudioEffect` objects.
  When SONIQ is enabled, it tries session 0 (the deprecated output-mix path); if creation or
  parameter application fails, it releases the rejected objects and tries a legacy effect path, then
  falls back to sessions announced by other apps. On an output-device list change, it releases and
  retries the available paths for still-open sessions. It maps supported EQ, bass, dynamics,
  virtualizer and loudness controls to platform effects. Session announcements are not proof that an
  effect attached successfully or changed audible output.
- `AudioSessionReceiver.kt` receives Android audio-effect session open/close broadcasts and delegates
  lifecycle to `PlatformEffects`. Apps that do not announce their session cannot be targeted through
  this route.
- `app/src/main/cpp/dsp/` contains the native DSP chain used by SONIQ's own Oboe player, with a host
  test harness in `app/src/main/cpp/test/`.
- `Route.kt` reports output device types. A changed output-device list triggers effect recreation;
  same-device routing changes and OEM-specific route behavior are not independently verified.
- `diag/Diagnostics.kt` reports installed effect descriptors, API object/readback results, DSP signal
  measurements and session observations. Playback capture is an optional diagnostic path, not the
  system-wide processing engine.
- `.github/workflows/build-apk.yml` runs host DSP tests, Android unit tests and builds debug/release
  APKs. Both variants use the fixed repository debug key for install-over-update testing only.

## Processing paths and constraints

### SONIQ player

SONIQ decodes/plays its supported content through Oboe and its native DSP chain. EQ, bass, treble,
vocal shaping, compression, widening/spatial controls, echo, reverb, loudness and 8D processing are
implemented in that in-app path. The diagnostics can compare generated DSP output for test signals;
that validates DSP code, not playback through every device route.

### Other apps

The only no-root, ordinary-app mechanism used for direct effects is Android's `AudioEffect` API:

1. Try output mix session 0 (deprecated and implementation-dependent).
2. If the device rejects creation or applying settings, use app sessions announced through Android's
   audio-effect control broadcasts.

An API object being created/enabled is reported as an accepted API stage, never as verified processing.
Only platform effects can be applied to another app's session. Custom SONIQ DSP needs audio samples
and cannot be injected into arbitrary apps under ordinary Android app permissions.

The diagnostics expose independent stages: `API_AVAILABLE`, `EFFECT_CREATED`, `EFFECT_ENABLED`,
`SESSION_ATTACHED`, `PARAMETERS_APPLIED`, `AUDIO_CHANGE_VERIFIED` and `DEVICE_VERIFIED`. Android does
not expose an independent attachment readback for these objects; the constructor accepting a session
ID remains an API-level observation. Audio-change and device stages remain not tested without
controlled signal and physical-device evidence. If primary or fallback parameter application fails,
the effect bundle is released and reports the failure; original app audio is not muted.

### Playback capture diagnostic

The optional `AudioPlaybackCapture` / `MediaProjection` path measures whether an app permits capture.
It does not mute or replace the source stream; playing the captured output in parallel could cause
duplication and is not used as a general system-wide mode. Protected or non-capturable sources remain
untouched.

## Permissions, lifecycle and trust boundaries

There is no `DUMP` permission or ADB setup in the normal processing path. Capture diagnostics require
user-granted MediaProjection consent. No attempt is made to bypass capture policy. Platform effects
are released when their sessions close or SONIQ releases the effect manager. An app process crash
normally releases process-owned effect objects, but recovery behavior is OEM-dependent and has not
been device-tested.

## Audit findings and remaining gaps

- The project has a native in-app DSP engine, platform-effect management, session receiver, output
  device reporting and diagnostic UI.
- Session 0 and per-app `AudioEffect` remain best-effort; neither provides a portable guarantee of
  modifying Spotify, YouTube, Chrome, SoundCloud or other apps.
- No instrumentation/loopback evidence currently verifies platform effects on physical output.
- The output route is detected for diagnostics, but per-output persisted profiles and verified
  automatic effect re-routing are not implemented. Device-list changes trigger a best-effort
  release/retry; audible continuity across a route change remains unverified.
- The repository does not yet include a complete editable/importable/exportable custom-preset
  manager or a device-tested app compatibility catalog.
- Device-specific battery, latency and crash recovery measurements remain outstanding.
