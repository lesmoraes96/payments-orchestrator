package com.lesmoraes.payments.processor;

import java.util.Map;

/** What the processor says it has on its books; the input of reconciliation. */
public interface ProcessorStatementPort {

    Map<String, ProcessorRecord> statement();

    record ProcessorRecord(String reference, long amountMinor, String currency, String state) {
    }
}
