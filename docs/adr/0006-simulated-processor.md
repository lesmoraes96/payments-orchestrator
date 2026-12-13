# 0006. A simulated processor, and what it does not cover

**Status:** accepted

## Decision
There is no real payment provider. `SimulatedProcessor` keeps a ledger and exposes failure knobs (`latencyMs`, `failureRate`, `dropResponseRate`, `down`) through `/simulator/*`. `dropResponseRate` performs the work and then fails the response, which is exactly the ghost-charge case. Amount `666` is always declined. All data is fictional.

## Not covered
- Real card data, PCI scope, 3-D Secure, webhooks from the processor.
- Distributed tracing (OpenTelemetry). Metrics and logs only.
- Authentication and authorization on the API.
- Multi-currency rules, fees, partial captures and partial refunds.
- Idempotency key expiry, and consumer-side deduplication examples.
