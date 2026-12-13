# 0002. Idempotency keys on payment creation

**Status:** accepted

## Context
Clients retry on timeouts. Without protection, a retry charges the customer twice.

## Decision
`POST /payments` requires an `Idempotency-Key` header. The key has a unique constraint in the database. We also store a SHA-256 of the request (`amountMinor|currency`).
- Same key, same body: the original payment is returned (HTTP 200 instead of 201). Nothing is charged again.
- Same key, different body: HTTP 409. This is a client bug and must not be silently accepted.
- Concurrent requests with the same key: the unique constraint decides the winner; the loser catches the violation and replays the winner's result.

The processor call is also idempotent on its `reference`, which is the payment id, so an internal retry never creates a second charge.

## Consequences
- Keys are kept forever. A production system would expire them after a window and say so in the API contract.
- The check is in the database, not in memory, so it works across instances.
