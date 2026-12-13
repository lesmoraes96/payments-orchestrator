# payments-orchestrator

A small payment orchestration service that is about **what goes wrong**, not the happy path. It authorizes, captures and refunds payments against a simulated processor, and shows how to stay correct when the processor is slow, down, or answers too late.

Java 17 · Spring Boot 3 · PostgreSQL · Kafka · Resilience4j · Testcontainers

> All data is fictional and the processor is simulated. This is a portfolio project, not production code.

## What it demonstrates

| Concern | How it is handled | Where |
|---|---|---|
| Client retries | `Idempotency-Key` + unique constraint + request hash | [ADR 0002](docs/adr/0002-idempotency-keys.md) |
| DB and Kafka disagree | Transactional outbox, `skip locked` poller, at-least-once | [ADR 0001](docs/adr/0001-transactional-outbox.md) |
| Processor flaky or down | Retry + circuit breaker, call outside the DB transaction | [ADR 0003](docs/adr/0003-resilience-policy.md) |
| Lost response, money moved | Reconciliation reports ghost charges | [ADR 0004](docs/adr/0004-reconciliation.md) |
| Invalid operations | Explicit state machine + optimistic locking | [ADR 0005](docs/adr/0005-state-machine.md) |

```mermaid
flowchart LR
    C[Client] -->|POST /payments + Idempotency-Key| API
    API --> S[PaymentService]
    S -->|1. insert PENDING| DB[(PostgreSQL)]
    S -->|2. authorize, outside tx| P[Processor<br/>retry + circuit breaker]
    S -->|3. status + outbox row, one tx| DB
    O[Outbox poller] -->|skip locked| DB
    O -->|at-least-once| K[[Kafka payments.events]]
    R[Reconciliation] --> DB
    R --> P
```

## Failure modes

| What happens | Result |
|---|---|
| Same `Idempotency-Key` and body sent twice | Same payment returned (200), one charge |
| Same key, different body | 409 |
| 8 concurrent requests, same key | One payment, one charge |
| Processor returns an error | Retried up to 3 times, same `reference` so no double charge |
| Processor down | Payment ends `FAILED / PROCESSOR_UNAVAILABLE` |
| Repeated failures | Circuit opens; new payments fail fast with `PROCESSOR_CIRCUIT_OPEN` |
| Processor charges but the response is lost | Local `FAILED`, processor has a charge: **reconciliation reports `LOCAL_NOT_AUTHORIZED_BUT_CHARGED`** |
| Refund before capture | 409 |
| Kafka unavailable | Events stay in the outbox and are published later |

Each row in the first half of this table is covered by an integration test against real PostgreSQL and Kafka containers.

## Try it

**[Live demo](https://payments-resilience-demo.streamlit.app/)**: an interactive model (`demo/`) where you break the processor and watch idempotency, the circuit breaker and reconciliation react. It is a simplified Python model of this service, not the service itself. The free app sleeps after a few days idle and takes about 30 seconds to wake.

## Run it

```bash
mvn verify            # unit + integration tests (needs Docker for Testcontainers)

docker compose up --build   # app :8080, Prometheus :9090, Grafana :3000
```

```bash
curl -s -X POST localhost:8080/payments \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-1' \
  -d '{"amountMinor": 12500, "currency": "EUR"}'

# break the processor, then watch the circuit open
curl -s -X PUT localhost:8080/simulator/settings -H 'Content-Type: application/json' \
  -d '{"latencyMs":0,"failureRate":0,"dropResponseRate":1.0,"down":false}'

curl -s -X POST 'localhost:8080/reconciliation/run?graceSeconds=0'
```

Endpoints: `POST /payments`, `GET /payments/{id}`, `POST /payments/{id}/capture`, `POST /payments/{id}/refund`, `GET|PUT /simulator/settings`, `POST /simulator/reset`, `POST /reconciliation/run`. Metrics at `/actuator/prometheus`.

## Known limitations

- No real processor, no authentication, no distributed tracing (see [ADR 0006](docs/adr/0006-simulated-processor.md)).
- The `docker-compose.yml` stack (Kafka, Prometheus, Grafana) was written carefully but is **not** run in CI; the tests are.
- Idempotency keys never expire; reconciliation loads all payments.

## License

MIT
