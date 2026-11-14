# ADR 0002: MVI for the send flow

- Status: accepted
- Date: 2026-11-14

## Context

The Revolut posting asks for MVVM. The send flow has seven steps, from the form through review,
the fingerprint prompt, queueing and the outbox, to settled or failed. Several things can happen
at awkward moments: a second tap on Send, a fingerprint callback arriving after the user has gone
back, or a status update for a transfer the screen has stopped showing. In a ViewModel with a
handful of mutable fields and callbacks, each of those is a branch someone has to remember.

## Decision

The send flow is MVI on top of a ViewModel:

- **One immutable model.** `SendModel` holds the wallets and the current `SendStep`. Each step
  carries only what it needs: a review holds a `TransferDraft`, a queued step also holds the
  transfer's id.
- **Events in.** Everything that happens is a `SendEvent`: what the user did, and what the
  fingerprint prompt, the outbox and the sync returned.
- **A pure reducer.** `SendReducer.reduce(model, event)` returns the next model and at most one
  effect. It does no I/O, has no clock and holds no state of its own.
- **Effects out.** `SendEffect` is work the reducer asks for: authenticate, queue, follow a
  transfer. `SendViewModel` runs effects and feeds their results back in as events. It holds no
  rules of its own.

An event only means something in one step and is ignored everywhere else. Confirm only works
from review, so a double tap can't queue twice. A fingerprint result only counts while the prompt
is up, so a late callback can't queue anything.

## Consequences

- The state machine is tested as plain functions: 17 reducer tests, including one that sends every
  out-of-place event to the form and to the review step and checks that nothing happens.
- It is still MVVM where it counts: a ViewModel exposes state as a `StateFlow` and Compose renders
  it. MVI adds one rule on top, that state only changes in the reducer. In an interview it's worth
  saying both: the pattern is MVVM, and this screen uses its stricter form.
- Effects are the seam for testing. The ViewModel tests use a fake repository, and the fingerprint
  prompt is reached through a flow the screen collects, so no test needs Android's biometric stack.
- Screens with no multi-step logic (Home, Activity) stay as plain ViewModels with intents.
  A reducer there would add ceremony without catching anything.

## Alternatives rejected

- **Plain MVVM with mutable fields.** Every guard against a double tap or a late callback becomes
  an `if` somewhere in a callback, with nothing to show the set is complete.
- **A state machine library.** A sealed interface and a `when` already give exhaustive checking at
  compile time. A dependency would add a learning curve and nothing the compiler doesn't check.
