# 0005. Explicit payment state machine

**Status:** accepted

## Decision
`PENDING -> AUTHORIZED | DECLINED | FAILED`, `AUTHORIZED -> CAPTURED`, `CAPTURED -> REFUNDED`. Nothing else is allowed, and the rules live in `PaymentStatus`, not scattered across services. `Payment.transitionTo` throws `InvalidTransitionException` (HTTP 409). `@Version` gives optimistic locking so two concurrent transitions cannot both win.

## Consequences
- Capture and refund call the processor first and change local state only on success, so a processor failure leaves the payment where it was and the call can be retried.
- Repeating a transition that already happened is a no-op, which keeps the operations idempotent.
