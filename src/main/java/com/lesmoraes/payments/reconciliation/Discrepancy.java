package com.lesmoraes.payments.reconciliation;

public record Discrepancy(String reference, Type type, String detail) {

    public enum Type {
        /** The processor holds a live charge but our payment never reached AUTHORIZED (lost response). */
        LOCAL_NOT_AUTHORIZED_BUT_CHARGED,
        /** We believe the payment is authorized or beyond, and the processor has no record of it. */
        MISSING_AT_PROCESSOR,
        /** Both sides know the payment but disagree on its state. */
        STATE_MISMATCH,
        AMOUNT_MISMATCH,
        /** The processor knows a reference we have never created. */
        ORPHAN_AT_PROCESSOR
    }
}
