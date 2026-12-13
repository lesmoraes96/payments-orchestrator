package com.lesmoraes.payments.outbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Relays outbox rows to Kafka. Delivery is at-least-once: if the process dies after sending but
 * before the transaction commits, the row is sent again. Consumers must de-duplicate on the
 * {@code event-id} header.
 */
@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxRepository repository;
    private final KafkaTemplate<String, String> kafka;
    private final String topic;
    private final int batchSize;

    public OutboxPublisher(OutboxRepository repository,
                           KafkaTemplate<String, String> kafka,
                           MeterRegistry metrics,
                           @Value("${payments.events.topic}") String topic,
                           @Value("${payments.outbox.batch-size}") int batchSize) {
        this.repository = repository;
        this.kafka = kafka;
        this.topic = topic;
        this.batchSize = batchSize;
        Gauge.builder("outbox.pending", repository, OutboxRepository::countByPublishedAtIsNull)
                .description("Events written to the outbox and not yet published to Kafka")
                .register(metrics);
    }

    @Scheduled(fixedDelayString = "${payments.outbox.poll-interval-ms}")
    @Transactional
    public void publishPending() {
        List<OutboxEvent> batch = repository.lockBatch(batchSize);
        for (OutboxEvent event : batch) {
            ProducerRecord<String, String> record =
                    new ProducerRecord<>(topic, event.getAggregateId().toString(), event.getPayload());
            record.headers().add("event-id", event.getId().toString().getBytes(StandardCharsets.UTF_8));
            record.headers().add("event-type", event.getEventType().getBytes(StandardCharsets.UTF_8));
            try {
                kafka.send(record).get(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                log.warn("Kafka publish failed for event {}; the batch will be retried", event.getId(), e);
                throw new IllegalStateException("Outbox publish failed", e);
            }
            event.markPublished(Instant.now());
        }
        if (!batch.isEmpty()) {
            log.debug("Published {} outbox events", batch.size());
        }
    }
}
