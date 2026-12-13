package com.lesmoraes.payments.processor;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * The processor as the rest of the application sees it: retries wrap the circuit breaker, so each
 * attempt counts towards the breaker's failure rate, and once the breaker is open attempts fail
 * fast without being retried. Policies live in {@code application.yml} (instance "processor").
 */
@Component
@Primary
public class ResilientProcessor implements ProcessorPort {

    private final SimulatedProcessor delegate;

    public ResilientProcessor(SimulatedProcessor delegate) {
        this.delegate = delegate;
    }

    @Override
    @Retry(name = "processor")
    @CircuitBreaker(name = "processor")
    public ProcessorResult authorize(AuthorizeRequest request) {
        return delegate.authorize(request);
    }

    @Override
    @Retry(name = "processor")
    @CircuitBreaker(name = "processor")
    public void capture(String reference) {
        delegate.capture(reference);
    }

    @Override
    @Retry(name = "processor")
    @CircuitBreaker(name = "processor")
    public void refund(String reference) {
        delegate.refund(reference);
    }
}
