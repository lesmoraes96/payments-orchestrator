package com.lesmoraes.payments.api;

import com.lesmoraes.payments.domain.Payment;
import com.lesmoraes.payments.domain.PaymentStatus;

import java.time.Instant;
import java.util.UUID;

public record PaymentResponse(UUID id, long amountMinor, String currency, PaymentStatus status,
                              String failureReason, Instant createdAt, Instant updatedAt) {

    public static PaymentResponse from(Payment p) {
        return new PaymentResponse(p.getId(), p.getAmountMinor(), p.getCurrency(), p.getStatus(),
                p.getFailureReason(), p.getCreatedAt(), p.getUpdatedAt());
    }
}
