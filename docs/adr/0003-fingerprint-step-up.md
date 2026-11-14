# ADR 0003: Fingerprint step-up for large transfers

- Status: accepted (v1); device-bound signing (v2) is planned
- Date: 2026-11-14

## Context

Anyone holding an unlocked phone can open the app and send money. Banks ask for a stronger check
on riskier actions, and a fingerprint is the least friction that adds one. The plan's challenges
section warns that a biometric prompt on its own is just a dialog: whatever runs after it, runs
whether the check was real or not.

## Decision (v1)

- **Threshold:** from 100 in the transfer's own currency (`StepUpPolicy`), the review step asks for
  a fingerprint before anything is queued. Below that, Send queues straight away.
- **It gates the outbox write, not the network call.** The transfer is queued only after the prompt
  succeeds. A request that is already queued goes out whether or not the user is there, which is
  what lets it survive airplane mode and process death.
- **BIOMETRIC_STRONG only.** A class 2 face unlock that a photo can fool doesn't count. Without a
  strong biometric enrolled, large transfers are refused with a message saying to set one up, rather
  than falling back to something weaker.
- **The prompt shows the amount and the recipient**, so the user confirms this transfer and not
  just "confirm".
- **Cancelling** goes back to review quietly. A failure goes back to review and says so.

## Consequences

- v1 is a UI control. It stops a casual thief with an unlocked phone, but not malware that drives
  the app or writes to its database, and Ledger Forge can't tell whether a fingerprint was ever
  checked.
- The demo emulator needs an enrolled fingerprint to send 100 or more. `adb emu finger touch 1`
  satisfies the prompt.

## v2: device-bound signing (planned)

A Keystore key that requires user authentication (`setUserAuthenticationParameters(0,
AUTH_BIOMETRIC_STRONG)`) signs the transfer request inside the prompt's `CryptoObject`. Ledger Forge
verifies the signature against a public key the device registered. The fingerprint then becomes
a control the server enforces, not just one the UI shows. It needs `POST /devices` and a verified
signature header on transfers in Ledger Forge.
