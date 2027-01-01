# ADR 0002: Local schema migrations never drop the outbox

- Status: accepted
- Date: 2026-12-31

## Context

The Room database is the device's record of wallets and of transfers that are still
waiting for Ledger Forge. ADR 0001 requires that an outbox row keep the same
idempotency key and the same request fields until the ledger answers. If a version
bump ships without a migration, Room throws on open. A destructive fallback would
drop every table, including pending payments, and a later send could mint a new key
and pay twice.

## Decision

1. Schema JSON for every version is committed under `core/database/schemas`. Version 1
   is history and is never edited.
2. Every version bump adds a migration in `ForgeMigrations.ALL` and a test that opens
   the previous schema with rows in it, including a queued payment.
3. The production builder calls `addMigrations` with that list. It never calls
   `fallbackToDestructiveMigration` or any of its variants.
4. A migration that changes `outbox` copies `PENDING` and `SETTLED` rows field for
   field, including the idempotency key, amount, parties, currency and status.
5. CI re-exports schemas during unit tests, then fails if a schema file changed,
   if a new schema file is untracked, or if a schema that already exists on `main`
   was edited.

## Consequences

- An app update keeps a waiting payment and its key.
- A missing migration fails the open instead of wiping data.
- Editing an old schema file, or forgetting to commit a new one, fails CI.

## Alternatives rejected

- **`fallbackToDestructiveMigration`.** Recovers from a missing migration by deleting
  the outbox.
- **`git diff` on the schemas folder alone.** Misses untracked files and a historical
  schema that was already committed on the branch.
