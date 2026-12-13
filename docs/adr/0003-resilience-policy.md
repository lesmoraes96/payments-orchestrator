# 0003. Retry and circuit breaker around the processor

**Status:** accepted

## Context
The processor is a remote system that can be slow, flaky or down.

## Decision
Calls go through Resilience4j with `Retry` outermost and `CircuitBreaker` inside it, so every attempt counts toward the breaker. Three attempts, 100 ms apart, only for `ProcessorUnavailableException`. The breaker opens at a 50% failure rate over 10 calls (minimum 5) and stays open 10 s. While it is open, new payments fail immediately as `FAILED / PROCESSOR_CIRCUIT_OPEN` instead of piling up threads.

Retries are safe only because the processor call is idempotent on `reference` (see ADR 0002).

The processor call is made outside any database transaction, so a slow processor cannot exhaust the connection pool.

## Consequences
- A timeout is ambiguous: the charge may exist. We record `FAILED` and rely on reconciliation (ADR 0004).
- Declines are business outcomes, not failures, and do not count toward the breaker.
