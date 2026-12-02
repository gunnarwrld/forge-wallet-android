# Plan: gunnarwrld/forge-wallet-android
Goal: Ship a production-grade offline-first Android wallet on Ledger Forge with exactly-once transfers, review + biometric step-up, visual/UI regression coverage, and a verified release build.     Milestone: v1 Portfolio Cut, 2026-12-13

## Tasks
| id | task | type | size | state |
|----|------|------|------|-------|
| T01 | Write PLAN.md and STATUS.md from the README, docs, and codebase | docs | S | done |
| T02 | Add send review step and explicit MVI state reducer in feature:send | feature | M | partial |
| T03 | Add biometric step-up confirmation before queueing a transfer (androidx.biometric 1.1.0) | security | M | todo |
| T04 | Auto-refresh balances when local funds check refuses a send or retry | feature | S | todo |
| T05 | Add local FeatureFlags interface in core with a flag-gated variant | feature | S | todo |
| T06 | Add Roborazzi screenshot tests and Compose accessibility/UI tests for screens and design system | tests | M | todo |
| T07 | Document MVI/Navigation 3 ADR and polish README (key-lifetime assumption, metrics table, demo GIF slot) | docs | S | todo |
| T08 | Verify minified release build R8 rules and add release assembly check in CI | ci | M | todo |
| T09 | Run on-device chaos verification, test on physical device, and record demo GIF | tests | L | todo |

## Done when
- Send flow includes a review step and biometric step-up confirmation with full unit test coverage.
- Local funds refusal triggers an automatic balance refresh so post-top-up retries succeed smoothly.
- Roborazzi screenshot tests, Compose UI tests, `ktlintCheck`, `detekt`, `lintDebug`, and `unitTest` all pass in CI.
- Minified release APK builds cleanly and is verified at runtime against Ledger Forge.
- README includes the demo GIF, measured metrics, and the non-expiring idempotency key assumption.
