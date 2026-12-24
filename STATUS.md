---
updated: 2026-12-24T11:30:00+01:00
last_run: { task: T06, result: done }
blocked: false
blocker: ""
next: T05
---
## Last run
- This branch carries the whole send stack on top of main (which already has T08, #15, and the duplicate-send prompt, #27): T04 balance refresh (#12), T02 review step and reducer (#7), T03 screen-lock confirmation (#13) and T06 screenshot and Compose UI tests (#14).
- T04: a refused send or retry waits for the balance refresh (`SyncRequester.refreshBalances()`, up to 5 s) before trying once more.
- T03: Confirm checks for a duplicate first, then asks for a biometric or the screen lock (PIN, pattern or password). A phone without a screen lock gets an error on the review step and cannot send.
- T06: Roborazzi goldens for home, send, activity and the design system; Compose tests check that taps send the right intents.
## Notes for next run
- T05 (local FeatureFlags) is next.
- Still open for T09 (device run): a phone on API 26-29 with only a PIN, a phone on API 30+ with no screen lock, and a rotation while the prompt is shown.
- Goldens are exact-pixel and were recorded on Linux; record them on the CI runner (or set a small tolerance) before re-recording on another host.
