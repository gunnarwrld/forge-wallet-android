# ADR 0003: Demo send limits on the outbox enqueue path

- Status: proposed (the owner has not chosen the amounts)
- Date: 2027-01-01

## Context

A send already rejects a non-positive amount, the same wallet, a currency mismatch, a
possible duplicate, and a short balance. The send screen already asks for a biometric or
the device screen lock. `SendMoney` already uses `Clock` for the duplicate window.

Nothing yet bounds how much can be queued in one transfer or over a rolling window. The
numbers below are examples from the issue, not a decision of the owner. Actual per-currency
caps and the rolling window stay open.

## Decision

1. Example limits live in one place, `SendLimits.EXAMPLE`: 5,000 per transfer and 10,000
   per rolling 24 hours, in major units. Each currency converts those figures with its
   exponent, so JPY (0 decimals) and KWD (3 decimals) stay in integer minor units.
2. The per-transfer cap and the rolling sum are checked in the same Room transaction that
   inserts the outbox row, including a retry. A separate total read is not the gate.
3. Failed and dismissed rows do not count toward the rolling sum. Pending, settled and
   reconciled rows do.
4. A refusal returns its own result and its own screen text. It stores nothing.
5. A payment already waiting in the outbox is never thrown away when the limits apply.
6. No new table, column or index is required. The existing outbox rows are enough.

## Consequences

- Two sends at the same time cannot both pass the rolling check.
- Changing the example numbers does not need a schema migration.
- Owner-chosen caps can replace `SendLimits.EXAMPLE` later without changing the check path.

## Alternatives rejected

- **Check only in `SendMoney`.** A retry requeues through `enqueueIfFunded` and would skip
  the limits.
- **Read `queuedTotalSince` and then insert.** Two sends can both see a total under the
  cap and both insert.
