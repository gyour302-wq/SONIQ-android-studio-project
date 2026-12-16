# Changelog

## Unreleased

- Fixed stale global-output status when SONIQ is off: platform effect objects are released and the
  app now explicitly reports that system processing is inactive.
- Added a size-checked arm64 Release APK artifact for Redmi Note 9S downloads, while retaining the
  universal debug and release APKs.
- Distinguished API-level `AudioEffect` acceptance from verified audible processing in reports and
  user-facing status text.
- Marked source-app session announcements as informational rather than a passing processing test.
- Added host DSP and Android unit-test steps to the APK workflow.
- Added a tested primary/legacy activation fallback that releases a rejected effect set before
  trying another path, and retries live sessions when the output-device list changes.
- Added explicit AudioEffect diagnostic stages and kept session attachment, audio-change and
  physical-device verification distinct.
- Expanded DSP tests at 44.1/48 kHz and fixed full-scale clamping during master crossfade.
- Documented system-wide processing constraints, compatibility evidence and device tests still
  required.
