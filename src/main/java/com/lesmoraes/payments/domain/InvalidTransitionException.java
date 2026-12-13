package com.lesmoraes.payments.domain;

public class InvalidTransitionException extends RuntimeException {

    public InvalidTransitionException(PaymentStatus from, PaymentStatus to) {
        super("Illegal payment transition " + from + " -> " + to);
    }
}
