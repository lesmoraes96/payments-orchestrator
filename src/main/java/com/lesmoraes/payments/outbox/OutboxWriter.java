package com.lesmoraes.payments.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lesmoraes.payments.domain.Payment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Writes domain events into the outbox table. It must run inside the same transaction as the
 * state change it describes (hence {@link Propagation#MANDATORY}).
 */
@Component
public class OutboxWriter {

    private final OutboxRepository repository;
    private final ObjectMapper mapper;

    public OutboxWriter(OutboxRepository repository, ObjectMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordStatusChange(Payment payment) {
        UUID eventId = UUID.randomUUID();
        String type = "payment." + payment.getStatus().name().toLowerCase();
        PaymentEvent event = new PaymentEvent(eventId, payment.getId(), type, payment.getStatus().name(),
                payment.getAmountMinor(), payment.getCurrency(), payment.getFailureReason(), Instant.now());
        try {
            repository.save(new OutboxEvent(eventId, payment.getId(), type, mapper.writeValueAsString(event)));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialise outbox event", e);
        }
    }

    public record PaymentEvent(UUID eventId, UUID paymentId, String type, String status, long amountMinor,
                               String currency, String failureReason, Instant occurredAt) {
    }
}
