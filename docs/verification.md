# Verification

Measured on 14 Nov 2026 with the app at commit `ff7ac02`, on the Pixel 10 Pro emulator (Android 17,
API 37) against `ledger-api` master at `dbcad16`, running in Docker. The checks read Ledger Forge's Postgres
database, not the app. This is an emulator, not a physical device.

## End to end, against the real server

To re-run all of this:

```bash
scripts/verify_exactly_once.sh /path/to/ledger-api
```

| Scenario | How | Result |
|---|---|---|
| Offline send, then process death | Airplane mode on, send 12.50, home, `am kill`, airplane mode off. The app isn't reopened. | Nothing reached the ledger while offline. Android restarted the process and the transfer settled 4 s after reconnecting. 1 transfer, correct balances. |
| Process death with a request in flight | Freeze the container with `docker compose pause app`, send 5.00, `kill -9` the app, unfreeze. | 1 transfer, correct balances. |
| Refused, then retried | Drain Alice on the server behind the app's back, send 4.00, refund Alice, refresh, tap Retry. | Ledger Forge answered 422 and posted nothing, and the refused attempt left no key behind. The retry posted once under a new key. Correct balances. |
| Fingerprint step-up | Send 150.00, which needs a fingerprint, and tap Send on the review screen. Press Back on the system prompt, tap Send again, then touch the emulator's sensor with `adb -e emu finger touch 1`. | Nothing was queued while the prompt was up or after Back. After the touch, 1 transfer and correct balances. |
| Commit, then lost response, then process death | [`scripts/lossy_proxy.py`](../scripts/lossy_proxy.py) drops the first response after the ledger commits. Send 7.00, then `kill -9` the app while it waits to retry. | 1 transfer, correct balances, and the debit shows once throughout. See the log below. |

The proxy's log for that last transfer:

```
attempt 1  key=b12a63c9…  201  transferId=9595e7ea…  response dropped
attempt 2  key=b12a63c9…  201  transferId=9595e7ea…  delivered
attempt 3  key=b12a63c9…  201  transferId=9595e7ea…  delivered
```

Same key and same body on every attempt, and each one returned the first one's `transferId`. In
this run the kill landed while the second attempt was in flight: WorkManager's log shows that
attempt starting and no result for it. The proxy handed the replayed receipt to a process that was
already gone, so the restarted app asked a third time and got the same answer.

## Found by running it

The unit tests had the first of these down as expected behaviour, and nothing checked the second:

- **A debit counted twice during the retry window.** The screen showed the payment twice and the
  balance short by that amount until the replay landed. Fixed by not pulling a wallet with an
  unanswered transfer. See [ADR 0001](adr/0001-exactly-once-payments.md).
- **Currency codes ran into the digits** (`SEK968.50`), on the JDK and on Android.
- **The keyboard covered the Continue button** on the send form. Scaffold leaves the keyboard out
  of its insets, so the form now pads for it.
- **A retry after a top-up is refused until the app refreshes.** The app checks funds against the
  balance it last pulled, so after money arrives behind its back it still sees the old balance.
  That's the safe direction, but a user may not know to refresh. Refreshing automatically when the
  local funds check refuses would fix it.

## Automated

`ExactlyOnceChaosTest` runs 200 sends with a 40% chance of a fault on each attempt and random
process restarts. It checks that every transfer posts exactly once and in order per wallet, that
a retry never uses a new key, that no wallet can spend more than it has, and that no money is
created or destroyed. The seed is fixed, so a failure can be replayed.

To check that the tests can fail, [`scripts/mutation_check.py`](../scripts/mutation_check.py)
introduces these bugs one at a time. With the app at commit `9fd53c9`, every one failed tests:

| Bug introduced | Tests that failed |
|---|---|
| A new idempotency key on every attempt | 5 |
| Giving up on a transient failure | 9 |
| Never reconciling settled rows | 10 |
| Pulling before pushing | 10 |
| Pulling a wallet whose transfer has no answer | 2 |
| `KEEP` instead of `APPEND_OR_REPLACE` during a run | 1 |
| Treating any 4xx as a refusal, proxies included | 1 |
| Removing the funds check when queueing | 3 |
| Retrying a row that didn't fail | 2 |
| Retrying without checking funds again | 1 |
| Retrying under the refused key | 2 |
| Confirming again while the first confirm is queuing | 2 |
| Never asking for a fingerprint | 4 |
| Queueing when the fingerprint prompt is cancelled | 1 |
| Asking only above 100, not from 100 | 5 |
| A threshold that assumes two decimal places | 1 |

## Not verified yet

- A physical device. Doze and app standby can delay background work there.
- A real fingerprint sensor, and the dialog BiometricPrompt falls back to on Android 8.0 and 8.1.
  Step-up has only been tried with the emulator's virtual sensor on Android 17.
- The on-device version of the chaos run: 200 sends with airplane toggles and kills.
- A minified release build at runtime. It builds, but nothing has exercised it.
- The Android Studio IDE. Everything so far ran through Gradle on the command line.
