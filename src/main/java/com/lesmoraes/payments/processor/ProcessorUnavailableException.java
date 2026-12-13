package com.lesmoraes.payments.processor;

/** Infrastructure failure talking to the processor: timeout, connection error, lost response. Retryable. */
public class ProcessorUnavailableException extends RuntimeException {

    public ProcessorUnavailableException(String message) {
        super(message);
    }
}
