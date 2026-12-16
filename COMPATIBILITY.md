# Compatibility status

No physical-device tests are recorded in this repository yet. A successful build, Android API
object creation, session announcement or audio-capture measurement is not proof that an effect
changed what a listener heard.

| Target | Status | Evidence / limitation |
|---|---|---|
| Android AudioEffect session 0 | API path implemented; device behavior unverified | Deprecated output-mix session; OEM implementation controls whether it affects output |
| App-announced audio sessions | Best-effort path implemented; device behavior unverified | Requires the source app to announce its session; announcement alone is not processing evidence |
| SONIQ in-app DSP | Host signal tests available; device playback unverified | Native DSP output is tested offline; no physical loopback or listening result recorded |
| MediaProjection playback capture | Optional diagnostic only | Requires explicit user consent; capture permission may be denied by source app |
| Capture-blocking apps | Not bypassed | Protected/non-capturable audio is left alone |
| Redmi Note 9S / Android 12 | Not tested | No device evidence available |
| Spotify | Not tested | No verified session attachment or output comparison |
| YouTube / YouTube Music | Not tested | No verified session attachment or output comparison |
| Chrome | Not tested | No verified session attachment or output comparison |
| SoundCloud | Not tested | No verified session attachment or output comparison |
| Bluetooth / wired / phone speaker | Not tested | Route classification exists; effect output has not been measured |

The workflow provides a separate arm64 Release APK artifact for Redmi Note 9S downloads; universal
Debug and Release APKs remain available in the regular artifact.

## Redmi Note 9S / Android 12 procedure

1. Install the same-signed Debug APK; preserve the installed app when updating.
2. Open SONIQ, turn the effects switch on, and confirm the foreground service/status stays visible.
3. Start playback in YouTube. Record whether a session is announced and each `API_AVAILABLE`,
   `EFFECT_CREATED`, `EFFECT_ENABLED`, `SESSION_ATTACHED` and `PARAMETERS_APPLIED` diagnostic.
   Record `AUDIO_CHANGE_VERIFIED` as not tested until a controlled before/after loopback or signal
   comparison proves a change.
4. Repeat independently for Spotify and Chrome. Do not infer support from installation, session
   detection, or MediaProjection capture.
5. Repeat each source app using the built-in speaker, wired headphones, and Bluetooth headphones.
6. While playback continues, change an EQ band and bass setting. Record whether the parameter
   readback changes and separately whether the output changes.
7. Switch output devices while audio is playing. Confirm the original app audio continues, record
   whether SONIQ logs a route retry, and repeat the measured before/after comparison.
8. Turn SONIQ off, then stop/restart the service and source app. Confirm no source audio was muted
   and record effect release/recreation diagnostics.
9. Mark an app/device verified only with a saved measurement showing the configured effect changed
   output. Listening alone is useful feedback but is not controlled verification.

## Interpretation of app statuses

- **SONIQ OFF**: system-effect objects are released; no processing is active.
- **API attached**: Android accepted creation/configuration calls. This does not establish audible
  processing.
- **Session announced**: the source app exposed an audio session. This does not establish successful
  attachment or a sound change.
- **Processing verified**: reserved for controlled input/output or device loopback evidence. There
  are currently no such results for other apps.
