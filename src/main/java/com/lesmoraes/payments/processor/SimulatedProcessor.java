package com.lesmoraes.payments.processor;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicReference;

/**
 * In-memory stand-in for a card processor, with injectable failures. It keeps its own ledger,
 * keyed by the idempotency reference, so the service's reconciliation has something to compare with.
 *
 * <p>Rule of thumb for demos: an amount of exactly 666 minor units is always declined.
 */
@Component
public class SimulatedProcessor implements ProcessorPort, ProcessorStatementPort {

    public static final long ALWAYS_DECLINED_AMOUNT = 666;

    private final ConcurrentHashMap<String, Charge> ledger = new ConcurrentHashMap<>();
    private final AtomicReference<SimulatorSettings> settings = new AtomicReference<>(SimulatorSettings.healthy());

    @Override
    public ProcessorResult authorize(AuthorizeRequest request) {
        beforeWork();
        Charge charge = ledger.computeIfAbsent(request.reference(), ref -> new Charge(ref, request.amountMinor(),
                request.currency(), request.amountMinor() == ALWAYS_DECLINED_AMOUNT ? "DECLINED" : "AUTHORIZED"));
        afterWork();
        boolean approved = !"DECLINED".equals(charge.state);
        return new ProcessorResult(approved, approved ? null : "DECLINED_BY_ISSUER");
    }

    @Override
    public void capture(String reference) {
        beforeWork();
        Charge charge = require(reference);
        synchronized (charge) {
            if ("AUTHORIZED".equals(charge.state)) {
                charge.state = "CAPTURED";
            } else if (!"CAPTURED".equals(charge.state)) {
                throw new ProcessorRejectedException("Cannot capture a charge in state " + charge.state);
            }
        }
        afterWork();
    }

    @Override
    public void refund(String reference) {
        beforeWork();
        Charge charge = require(reference);
        synchronized (charge) {
            if ("CAPTURED".equals(charge.state)) {
                charge.state = "REFUNDED";
            } else if (!"REFUNDED".equals(charge.state)) {
                throw new ProcessorRejectedException("Cannot refund a charge in state " + charge.state);
            }
        }
        afterWork();
    }

    @Override
    public Map<String, ProcessorRecord> statement() {
        Map<String, ProcessorRecord> view = new LinkedHashMap<>();
        ledger.forEach((ref, c) -> view.put(ref, new ProcessorRecord(c.reference, c.amountMinor, c.currency, c.state)));
        return view;
    }

    public SimulatorSettings settings() {
        return settings.get();
    }

    public void configure(SimulatorSettings newSettings) {
        settings.set(newSettings);
    }

    /** Back to a healthy processor with an empty ledger. */
    public void reset() {
        settings.set(SimulatorSettings.healthy());
        ledger.clear();
    }

    private Charge require(String reference) {
        Charge charge = ledger.get(reference);
        if (charge == null) {
            throw new ProcessorRejectedException("Unknown reference " + reference);
        }
        return charge;
    }

    private void beforeWork() {
        SimulatorSettings s = settings.get();
        if (s.down()) {
            throw new ProcessorUnavailableException("processor is down");
        }
        if (s.latencyMs() > 0) {
            try {
                Thread.sleep(s.latencyMs());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ProcessorUnavailableException("interrupted");
            }
        }
        if (ThreadLocalRandom.current().nextDouble() < s.failureRate()) {
            throw new ProcessorUnavailableException("connection reset before processing");
        }
    }

    /** The work is done at this point; the caller may still never hear about it. */
    private void afterWork() {
        if (ThreadLocalRandom.current().nextDouble() < settings.get().dropResponseRate()) {
            throw new ProcessorUnavailableException("timeout waiting for the response");
        }
    }

    private static final class Charge {
        private final String reference;
        private final long amountMinor;
        private final String currency;
        private volatile String state;

        private Charge(String reference, long amountMinor, String currency, String state) {
            this.reference = reference;
            this.amountMinor = amountMinor;
            this.currency = currency;
            this.state = state;
        }
    }
}
