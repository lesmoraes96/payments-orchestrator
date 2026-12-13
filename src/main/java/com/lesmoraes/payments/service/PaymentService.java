package com.lesmoraes.payments.service;

import com.lesmoraes.payments.domain.InvalidTransitionException;
import com.lesmoraes.payments.domain.Payment;
import com.lesmoraes.payments.domain.PaymentStatus;
import com.lesmoraes.payments.outbox.OutboxWriter;
import com.lesmoraes.payments.persistence.PaymentRepository;
import com.lesmoraes.payments.processor.ProcessorPort;
import com.lesmoraes.payments.processor.ProcessorPort.AuthorizeRequest;
import com.lesmoraes.payments.processor.ProcessorPort.ProcessorResult;
import com.lesmoraes.payments.processor.ProcessorUnavailableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Orchestrates a payment. The processor call is deliberately outside any database transaction:
 * holding a connection and row locks while waiting on a remote system is how pools get exhausted.
 * Each local step (insert PENDING, apply the outcome) is its own short transaction, and every
 * state change writes its outbox event in the same transaction.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository payments;
    private final OutboxWriter outbox;
    private final ProcessorPort processor;
    private final TransactionTemplate tx;
    private final MeterRegistry metrics;

    public PaymentService(PaymentRepository payments, OutboxWriter outbox, ProcessorPort processor,
                          TransactionTemplate tx, MeterRegistry metrics) {
        this.payments = payments;
        this.outbox = outbox;
        this.processor = processor;
        this.tx = tx;
        this.metrics = metrics;
    }

    public record CreateResult(Payment payment, boolean created) {
    }

    public CreateResult create(String idempotencyKey, long amountMinor, String currency) {
        String hash = fingerprint(amountMinor, currency);

        var existing = payments.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return replay(existing.get(), idempotencyKey, hash);
        }

        Payment pending;
        try {
            pending = tx.execute(status -> {
                Payment p = payments.saveAndFlush(Payment.create(idempotencyKey, hash, amountMinor, currency));
                countTransition(p.getStatus());
                return p;
            });
        } catch (DataIntegrityViolationException race) {
            // Another request with the same key won the insert; behave like a replay.
            Payment winner = payments.findByIdempotencyKey(idempotencyKey).orElseThrow(() -> race);
            return replay(winner, idempotencyKey, hash);
        }

        Payment settled = authorize(pending);
        return new CreateResult(settled, true);
    }

    public Payment get(UUID id) {
        return payments.findById(id).orElseThrow(() -> new PaymentNotFoundException(id));
    }

    public Payment capture(UUID id) {
        Payment payment = get(id);
        requireStatus(payment, PaymentStatus.AUTHORIZED, PaymentStatus.CAPTURED);
        processor.capture(id.toString());
        return transition(id, PaymentStatus.CAPTURED, null);
    }

    public Payment refund(UUID id) {
        Payment payment = get(id);
        requireStatus(payment, PaymentStatus.CAPTURED, PaymentStatus.REFUNDED);
        processor.refund(id.toString());
        return transition(id, PaymentStatus.REFUNDED, null);
    }

    private Payment authorize(Payment pending) {
        ProcessorResult result;
        try {
            result = processor.authorize(new AuthorizeRequest(
                    pending.getId().toString(), pending.getAmountMinor(), pending.getCurrency()));
        } catch (CallNotPermittedException e) {
            log.warn("Circuit open, failing payment {} fast", pending.getId());
            return transition(pending.getId(), PaymentStatus.FAILED, "PROCESSOR_CIRCUIT_OPEN");
        } catch (ProcessorUnavailableException e) {
            // The charge may or may not exist at the processor. We record FAILED and rely on
            // reconciliation to find charges that went through without us hearing about it.
            log.warn("Processor unavailable for payment {}: {}", pending.getId(), e.getMessage());
            return transition(pending.getId(), PaymentStatus.FAILED, "PROCESSOR_UNAVAILABLE");
        }
        return result.approved()
                ? transition(pending.getId(), PaymentStatus.AUTHORIZED, null)
                : transition(pending.getId(), PaymentStatus.DECLINED, result.declineReason());
    }

    private Payment transition(UUID id, PaymentStatus next, String reason) {
        return tx.execute(status -> {
            Payment p = payments.findById(id).orElseThrow(() -> new PaymentNotFoundException(id));
            if (p.getStatus() == next) {
                return p; // already applied by a concurrent retry; the operation is idempotent
            }
            p.transitionTo(next, reason);
            Payment saved = payments.saveAndFlush(p);
            outbox.recordStatusChange(saved);
            countTransition(next);
            return saved;
        });
    }

    private CreateResult replay(Payment existing, String key, String hash) {
        if (!existing.getRequestHash().equals(hash)) {
            throw new IdempotencyConflictException(key);
        }
        return new CreateResult(existing, false);
    }

    private static void requireStatus(Payment payment, PaymentStatus required, PaymentStatus alsoAcceptable) {
        PaymentStatus current = payment.getStatus();
        if (current != required && current != alsoAcceptable) {
            throw new InvalidTransitionException(current, alsoAcceptable);
        }
    }

    private void countTransition(PaymentStatus to) {
        metrics.counter("payments.transitions", "to", to.name()).increment();
    }

    static String fingerprint(long amountMinor, String currency) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((amountMinor + "|" + currency).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
