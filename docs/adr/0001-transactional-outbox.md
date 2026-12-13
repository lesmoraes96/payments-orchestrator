# 0001. Transactional outbox for events

**Status:** accepted

## Context
Every status change must be announced on Kafka. Writing to the database and to Kafka are two separate systems, so doing both directly leaves a window where one succeeds and the other does not: a payment is captured but nobody hears about it, or an event is published for a change that rolled back.

## Decision
The status change and an `outbox_events` row are written in the same database transaction (`OutboxWriter` is `Propagation.MANDATORY`, so it cannot be called outside one). A poller reads unpublished rows with `select ... for update skip locked`, publishes them to Kafka keyed by payment id, and marks them published in the same transaction. If publishing fails the batch rolls back and is retried.

## Consequences
- Delivery is **at-least-once**. Consumers must deduplicate on the `event-id` header.
- Ordering is guaranteed per payment (same Kafka key, rows published in creation order). It is not guaranteed across payments.
- `skip locked` lets several instances poll without publishing the same row twice concurrently.
- Cost: publication latency of up to one poll interval (500 ms by default) and an extra table.
- Not chosen: CDC (Debezium). It removes the poller but adds infrastructure that does not help demonstrate the pattern.
