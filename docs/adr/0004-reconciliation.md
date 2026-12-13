# 0004. Reconciliation instead of pretending timeouts are certain

**Status:** accepted

## Context
If the processor completes a charge and the response is lost, we cannot tell from our side whether the customer was charged. Retries narrow the window, they do not close it.

## Decision
A reconciliation job compares our payments with the processor statement and **reports** discrepancies; it never repairs them automatically:
`LOCAL_NOT_AUTHORIZED_BUT_CHARGED` (the ghost charge), `MISSING_AT_PROCESSOR`, `STATE_MISMATCH`, `AMOUNT_MISMATCH`, `ORPHAN_AT_PROCESSOR`.
Payments younger than a grace period are skipped because they may still be in flight. It runs on a schedule and on demand (`POST /reconciliation/run`), and exports a discrepancy counter.

## Consequences
- Fixing a ghost charge (void it, or adopt it) is a business decision, so it is left to a person or a separate, deliberate process.
- `findAll()` is fine for a demo. Production would reconcile per settlement window with paging.
