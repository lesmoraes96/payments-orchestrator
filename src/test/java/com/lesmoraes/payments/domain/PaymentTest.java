package com.lesmoraes.payments.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentTest {

    private Payment newPayment() {
        return Payment.create("key-1", "hash", 1000, "EUR");
    }

    @Test
    void startsPending() {
        Payment p = newPayment();
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(p.getId()).isNotNull();
    }

    @Test
    void walksTheHappyPath() {
        Payment p = newPayment();
        p.transitionTo(PaymentStatus.AUTHORIZED, null);
        p.transitionTo(PaymentStatus.CAPTURED, null);
        p.transitionTo(PaymentStatus.REFUNDED, null);
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
    }

    @Test
    void rejectsSkippingAStep() {
        Payment p = newPayment();
        assertThatThrownBy(() -> p.transitionTo(PaymentStatus.CAPTURED, null))
                .isInstanceOf(InvalidTransitionException.class);
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void terminalStatesStayTerminal() {
        Payment p = newPayment();
        p.transitionTo(PaymentStatus.FAILED, "PROCESSOR_UNAVAILABLE");
        assertThatThrownBy(() -> p.transitionTo(PaymentStatus.AUTHORIZED, null))
                .isInstanceOf(InvalidTransitionException.class);
        assertThat(p.getFailureReason()).isEqualTo("PROCESSOR_UNAVAILABLE");
    }
}
