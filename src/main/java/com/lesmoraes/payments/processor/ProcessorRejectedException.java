package com.lesmoraes.payments.processor;

/** The processor understood the request and refused it (for example, capturing an unknown reference). Not retryable. */
public class ProcessorRejectedException extends RuntimeException {

    public ProcessorRejectedException(String message) {
        super(message);
    }
}
