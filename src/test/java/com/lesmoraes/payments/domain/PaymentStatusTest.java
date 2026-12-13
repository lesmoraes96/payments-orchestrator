package com.lesmoraes.payments.domain;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentStatusTest {

    @Test
    void allowsOnlyTheDocumentedTransitions() {
        for (PaymentStatus from : PaymentStatus.values()) {
            Set<PaymentStatus> allowed = switch (from) {
                case PENDING -> EnumSet.of(PaymentStatus.AUTHORIZED, PaymentStatus.DECLINED, PaymentStatus.FAILED);
                case AUTHORIZED -> EnumSet.of(PaymentStatus.CAPTURED);
                case CAPTURED -> EnumSet.of(PaymentStatus.REFUNDED);
                default -> EnumSet.noneOf(PaymentStatus.class);
            };
            for (PaymentStatus to : PaymentStatus.values()) {
                assertThat(from.canTransitionTo(to))
                        .as("%s -> %s", from, to)
                        .isEqualTo(allowed.contains(to));
            }
        }
    }
}
