# Forge Wallet

An offline-first Android wallet built on [Ledger Forge](https://github.com/gunnarwrld/ledger-api).
Turn on airplane mode, send money, kill the app and go back online: the transfer settles
exactly once, and Ledger Forge records one transfer.

<p align="center">
  <img src="docs/img/hero.png" alt="Three phone screens. In airplane mode, Alice sends SEK 12.50 to Bob. Back on the home screen, still offline, Alice shows SEK 987.50 with SEK 12.50 pending and the transfer is marked Pending. After the network returns, the transfer has settled: Alice SEK 987.50, Bob SEK 262.50" width="820" />
</p>

<sub>Debug build on an Android 16 emulator against a local Ledger Forge: send while offline, pending, then settled
after the network came back with the app killed in between. Ledger Forge recorded one transfer.</sub>

**Kotlin 2.4 · Android (Jetpack Compose, API 26 to 37) · Room · WorkManager**

<p align="center">
  <a href="https://github.com/gunnarwrld/forge-wallet-android/actions/workflows/ci.yml"><img alt="CI" src="https://github.com/gunnarwrld/forge-wallet-android/actions/workflows/ci.yml/badge.svg"></a>
  <a href="LICENSE"><img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-blue"></a>
</p>

> **Status:** the payment path works end to end against a real Ledger Forge on an emulator, and
> refused transfers can be retried or dismissed. A pending transfer that keeps failing is shown as
> not confirmed, never as failed. It has not run on a physical device yet.
> [What's been verified, and what hasn't](docs/verification.md).

> **Demo only:** synthetic money and test accounts against a local Ledger Forge. No real payments, cards or bank data. Release builds hide balances from the Recents preview. See [docs/security.md](docs/security.md).

## Highlights

- **Exactly once under faults.** `ExactlyOnceChaosTest` runs 200 sends with a 40% chance of a
  fault on each attempt and random process restarts. Every transfer posts once and in order per
  wallet, retries keep their key, and no money is created or destroyed. It runs under Robolectric
  against `FakeLedger` with a fixed seed.
- **A lost response cannot move money twice.** A transfer gets one idempotency key when queued,
  and every retry sends it with the same body. Proved by `WalletSynchronizerTest`
  (`a lost response does not move the money twice`).
- **Spend offline, never overspend.** The funds check and the outbox insert run in one Room
  transaction, and pending debits count against the available balance at once. Proved by
  `OutboxDaoTest` (`refuses a transfer that pending debits leave uncovered`).
- **Strict about answers.** Only a 201 with a receipt settles, and only Ledger Forge's own
  refusals end a transfer; anything else retries. Proved by `LedgerClientTest`.
- **A debit shows once while its transfer has no answer.** Proved by `WalletSynchronizerTest`.
- **Refused transfers can be retried or dismissed.** A retry checks funds again and uses a new
  key. Proved by `OutboxDaoTest` and `OfflineFirstWalletRepositoryTest`.
- **Duplicate-send guard.** A double tap queues one transfer, and the same amount to the same
  person within two minutes asks for confirmation first. Proved by `SendViewModelTest` and
  `SendMoneyTest`.
- **Exact money.** `Long` minor units and exact parsing. Proved by `MoneyParserTest` and
  `MoneyPropertiesTest`.

## Architecture

Every send goes to a Room outbox first. A WorkManager job pushes it to Ledger Forge when a
network is available, then pulls each wallet.

```mermaid
sequenceDiagram
    actor User
    participant Room as Room (outbox)
    participant Worker as SyncWorker
    participant Ledger as Ledger Forge

    User->>Room: Send: check funds, insert row with key K (one transaction)
    Room-->>User: Pending. The available balance drops at once.
    Note over Worker: Waits for a network, survives process death
    Worker->>Ledger: POST /transfers, Idempotency-Key: K
    Ledger--xWorker: Commits, but the response is lost
    Worker->>Ledger: POST /transfers, Idempotency-Key: K, same body
    Ledger-->>Worker: 201, the original receipt
    Worker->>Room: Mark settled
    Worker->>Ledger: GET statement, then balance
    Worker->>Room: Store both, mark reconciled (one transaction)
```

The phone delivers at least once and Ledger Forge applies at most once, so each transfer moves
money exactly once. This relies on Ledger Forge keeping idempotency keys forever.
[ADR 0001](docs/adr/0001-exactly-once-payments.md) covers the response rules, the failure cases,
and the alternatives that were rejected.
[ADR 0002](docs/adr/0002-local-schema-migrations.md) covers Room migrations: the outbox is never
dropped, and every schema version stays in git.
[ADR 0003](docs/adr/0003-send-limits.md) covers demo send limits. The figures there are examples,
not a decision of the owner.

```mermaid
graph TD
    app --> home["feature:home"]
    app --> send["feature:send"]
    app --> activity["feature:activity"]
    app --> data["core:data"]
    home --> ui["core:ui"]
    send --> ui
    activity --> ui
    ui --> domain["core:domain"]
    ui --> ds["core:designsystem"]
    data --> domain
    data --> database["core:database"]
    data --> network["core:network"]
    domain --> money["core:money"]
    ds --> money
```

| Module | Contents |
|---|---|
| `app` | Hilt root, Navigation 3 back stack, WorkManager setup |
| `feature:home`, `feature:send`, `feature:activity` | Screens and ViewModels. They see `core:domain`, the design system and `core:ui`, never each other. |
| `core:ui` | How a transfer and its status look, shared by the features |
| `core:domain` | Models, repository interfaces, the `SendMoney` and `RetryTransfer` use cases. Pure Kotlin. |
| `core:data` | The sync worker, the outbox rules and the repository |
| `core:database` | Room: accounts, outbox, statement lines |
| `core:network` | Retrofit client and the rules for reading Ledger Forge's responses. Pure Kotlin. |
| `core:money` | `Money` in `Long` minor units, ISO 4217 exponents, exact parsing, locale formatting. Pure Kotlin. |
| `core:designsystem` | Theme, shapes, spacing and amount type, `AmountText` with tabular figures, `BalanceCard`, `PrimaryButton`, `TransactionRow`, `SectionHeader`, `EmptyState` |
| `core:testing` | `FakeLedger`, a fault-injecting Ledger Forge, plus shared fakes |
| `build-logic` | Convention plugins for AGP 9.5 (built-in Kotlin) |

## Quick start

There is no hosted backend. The demo needs a Ledger Forge running on your machine, so you need
Docker, a running Android emulator, and JDK 21 or newer (Android Studio's bundled JDK works).

Start Ledger Forge from a clone of [`ledger-api`](https://github.com/gunnarwrld/ledger-api):

```bash
docker compose up -d --build
```

Install the app. It expects Ledger Forge at `http://10.0.2.2:8080/` unless you pass
`-PledgerBaseUrl=...` (the URL must end with a slash).

```bash
./gradlew installDebug
```

1. Open the app. On Android 17 (API 37) and later, **allow** the local network prompt. Tap
   **Create demo wallets**: Alice gets SEK 1,000.00 and Bob SEK 250.00 on Ledger Forge.
2. Turn on airplane mode, then send money. It shows as pending and the available balance drops.
3. Swipe the app away. Don't force stop it: that cancels its scheduled work until the next launch.
4. Turn airplane mode off. The transfer settles without reopening the app.
5. Check the ledger, from the `ledger-api` folder: one transfer, however many times the request
   was sent.

```bash
docker compose exec postgres psql -U ledger -d ledger -c "select name, balance_minor from accounts where kind = 'CUSTOMER_WALLET'; select count(*) as transfers from journal_entries where entry_type = 'TRANSFER'"
```

Apps targeting API 37 need `ACCESS_LOCAL_NETWORK` to reach `10.0.2.2`, a private address; without
it, sockets just time out. Only debug builds ask for it.

[`scripts/verify_exactly_once.sh`](scripts/verify_exactly_once.sh) runs this scenario and three
harder ones on the emulator, including a response lost after the ledger commits, and checks the
results in Ledger Forge's database. It replaces the installed app and its data.

## Tests and CI

```bash
./gradlew unitTest                        # host unit tests in every module (JVM and Robolectric)
./gradlew ktlintCheck detekt lintDebug    # static analysis, as CI runs it
./gradlew assembleDebug                   # debug APK
./gradlew checkReleaseKept                # minified release, fails if R8 removed the ledger API
```

Tests use JUnit 4, kotest-property, Robolectric, Turbine and MockWebServer. CI runs the four
commands above on every push to `main` and every pull request, with Kotlin warnings as errors.
It does not start an emulator.

[`scripts/mutation_check.py`](scripts/mutation_check.py) introduces 12 known bugs one at a time;
at commit `619d586` each failed at least one test ([details](docs/verification.md)).

## Limits

- Verified only on emulators, never on a physical device, where Doze and app standby can delay
  background work.
- The 200-send chaos run exists as a JVM test, not yet on a device.
- CI assembles the minified release and checks R8's output, but nothing has run that APK.
- A retry after a top-up is refused until you refresh, because the app checks funds against the
  balance it last pulled.
- Correctness assumes idempotency keys never expire. A provider that expires keys would need a
  maximum age on outbox rows.
- The demo depends on a local Ledger Forge and creates SEK test wallets only.
- The send review step and biometric step-up are not built yet.

## License

MIT. See [LICENSE](LICENSE).
