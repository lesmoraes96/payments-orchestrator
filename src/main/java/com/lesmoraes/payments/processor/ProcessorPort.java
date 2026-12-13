package com.lesmoraes.payments.processor;

/**
 * Outbound port to the card processor. Every operation is idempotent on {@code reference}: the
 * processor must return the same result if it receives the same reference twice. That property is
 * what makes retries safe.
 */
public interface ProcessorPort {

    ProcessorResult authorize(AuthorizeRequest request);

    void capture(String reference);

    void refund(String reference);

    record AuthorizeRequest(String reference, long amountMinor, String currency) {
    }

    record ProcessorResult(boolean approved, String declineReason) {
    }
}
