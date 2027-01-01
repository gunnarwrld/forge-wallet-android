# Verification

Measured on 12 Nov 2026 with the app at commit `619d586`, on the Pixel 10 Pro emulator (Android 17,
API 37) against `ledger-api` master at `dbcad16`, running in Docker. The checks read Ledger Forge's Postgres
database, not the app. This is an emulator, not a physical device.

## End to end, against the real server

To re-run all of this:

```bash
scripts/verify_exactly_once.sh /path/to/ledger-api
```

| Scenario | How | Result |
|---|---|---|
| Offline send, then process death | Airplane mode on, send 12.50, home, `am kill`, airplane mode off. The app isn't reopened. | Nothing reached the ledger while offline. Android restarted the process and the transfer settled 3 s after reconnecting. 1 transfer, correct balances. |
| Process death with a request in flight | Freeze the container with `docker compose pause app`, send 5.00, `kill -9` the app, unfreeze. | 1 transfer, correct balances. |
| Refused, then retried | Drain Alice on the server behind the app's back, send 4.00, refund Alice, refresh, tap Retry. | Ledger Forge answered 422 and posted nothing, and the refused attempt left no key behind. The retry posted once under a new key. Correct balances. |
| Commit, then lost response, then process death | [`scripts/lossy_proxy.py`](../scripts/lossy_proxy.py) drops the first response after the ledger commits. Send 7.00, then `kill -9` the app while it waits to retry. | 1 transfer, correct balances, and the debit shows once throughout. See the log below. |

The proxy's log for that last transfer:

```
attempt 1  key=8ea9712b…  201  transferId=4fa81e32…  response dropped
attempt 2  key=8ea9712b…  201  transferId=4fa81e32…  delivered
```

Same key and same body on both attempts, and the second returned the first one's `transferId`.

## Found by running it

The unit tests had the first of these down as expected behaviour, and nothing checked the second:

- **A debit counted twice during the retry window.** The screen showed the payment twice and the
  balance short by that amount until the replay landed. Fixed by not pulling a wallet with an
  unanswered transfer. See [ADR 0001](adr/0001-exactly-once-payments.md).
- **Currency codes ran into the digits** (`SEK968.50`), on the JDK and on Android.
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
introduces these bugs one at a time. With the app at commit `12b2eff`, every one failed tests:

| Bug introduced | Tests that failed |
|---|---|
| A new idempotency key on every attempt | 6 |
| Giving up on a transient failure | 11 |
| Never reconciling settled rows | 11 |
| Pulling before pushing | 10 |
| Pulling a wallet whose transfer has no answer | 2 |
| `KEEP` instead of `APPEND_OR_REPLACE` during a run | 1 |
| Treating any 4xx as a refusal, proxies included | 1 |
| Removing the funds check when queueing | 5 |
| Retrying a row that didn't fail | 2 |
| Retrying without checking funds again | 1 |
| Retrying under the refused key | 2 |
| Removing the double-tap guard | 3 |

## Minified release

CI runs `checkReleaseKept`, which assembles the minified release (R8 and resource shrinking) and
fails if `app/build/outputs/mapping/release/usage.txt` has a line that is exactly one of these
names. That is how the file records a class R8 deleted. A `Class:` header only means unused
members were dropped:

- `LedgerApi`
- `TransferRequestDto` and `TransferReceiptDto`, and their generated serializers
- `ForgeWalletApplication`
- `ForgeDatabase` and the generated `ForgeDatabase_Impl`

`app/proguard-rules.pro` keeps the Retrofit interface, its HTTP annotations, and the
kotlinx.serialization models. It does not keep Hilt or Room as a whole. The login-free check of
the client is still `LedgerClientTest` against MockWebServer. That test does not run the minified
process, and CI does not start an emulator.

## Updating a dependency

`gradle/verification-metadata.xml` holds the SHA-256 of every library and plugin the build
downloads. Gradle stops when a download has another checksum, or none in the file. The checksums
were recorded from the repositories in `settings.gradle.kts`, so they catch a file that changes
later. They do not prove that the first download was good.

Dependabot opens weekly pull requests for Gradle libraries and for the GitHub Actions, which are
pinned by commit. A Gradle update is expected to fail CI until its checksums are added. On that branch:

```bash
./gradlew --write-verification-metadata sha256 ktlintCheck detekt lintDebug unitTest \
  verifyRoborazziDebug assembleDebug checkReleaseKept -PledgerBaseUrl=https://example.com/
```

Read the diff before committing it: only the updated library and what it brings along should change.
Old versions stay in the file until someone removes them.

`aapt2` has a different jar for each operating system, and the command records only the one for the
system it runs on. After an Android Gradle Plugin update, add the other two by hand from Google's
Maven repository (`aapt2-<version>-linux.jar` and `-osx.jar`). CI runs on Linux and needs the first.

## Screenshots

Roborazzi records Compose screens for home, send (the edit step and the review step), activity,
and the design-system components. The goldens are the PNGs under each module's `src/test/snapshots`.
CI compares them with `verifyRoborazziDebug` and fails if a pixel differs. Compose UI tests in the
same modules check the labels those screens already expose: the back buttons, the amount field,
the submit buttons, and section headings.

Record again after an intentional visual change, then commit the new PNGs:

```bash
./gradlew recordRoborazziDebug
```

Check them locally the way CI does:

```bash
./gradlew verifyRoborazziDebug
```

This does not replace the on-device chaos run.

## Not verified yet

- A physical device. Doze and app standby can delay background work there.
- The on-device version of the chaos run: 200 sends with airplane toggles and kills.
- A minified release process on a device. CI checks that the release assembles and that the
  symbols above survived R8. Nothing has run that APK.
- The Android Studio IDE. Everything so far ran through Gradle on the command line.
