---
updated: 2026-12-02T12:00:00+01:00
last_run: { task: T02b, result: partial }
blocked: false
blocker: ""
next: T03
---
## Last run
- Added `SendReducer.kt` in feature:send: a pure `reduce(SendForm, SendAction)` state machine (Edit -> Review -> submitting) plus `reviewAction()` local validation (parse, positive, same wallet, currency).
- `SendViewModel` now routes every state change through the reducer; intents are `Review`, `BackToEdit`, `Confirm` (replacing `Submit`). Double-tap guard kept: the reducer only accepts `SubmitStarted` once, from Review; review pins source/destination/amount so Confirm queues exactly what was shown.
- `SendScreen` shows a review step (From / To / exact amount, "Confirm and send", "Edit"); top-bar back returns to Edit while reviewing. New strings added, unused `send_submit` removed.
- Tests: new `SendReducerTest` (8 cases); `SendViewModelTest` updated for review/confirm, plus confirm-without-review, back-and-change, refusal-returns-to-edit.
- NOT RUN: `./gradlew --offline :feature:send:testDebugUnitTest` fails (no Android SDK); `ktlintCheck`/`detekt` fail (ktlint-cli 1.8.0 / detekt-cli not in offline Gradle cache). JDK 21 is now present.
## Notes for next run
- Result is partial only because nothing compiled here: run `./gradlew ktlintCheck detekt lintDebug unitTest` with an Android SDK and network before marking T02 done.
- System back (BackHandler) is not wired on the review step; feature modules don't depend on activity-compose. Consider adding it with T03.
- T03 biometric step-up should hook in `SendViewModel.confirm()` before `SendAction.SubmitStarted` (or as a new step between Review and submitting in the reducer).
