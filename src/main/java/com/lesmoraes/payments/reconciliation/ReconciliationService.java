package com.lesmoraes.payments.reconciliation;

import com.lesmoraes.payments.domain.Payment;
import com.lesmoraes.payments.persistence.PaymentRepository;
import com.lesmoraes.payments.processor.ProcessorStatementPort;
import com.lesmoraes.payments.processor.ProcessorStatementPort.ProcessorRecord;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Compares our payments with the processor's statement. It reports; it never repairs. A person (or
 * a deliberate, separate process) decides whether to void a ghost charge or to adopt it.
 */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    private final PaymentRepository payments;
    private final ProcessorStatementPort statementPort;
    private final MeterRegistry metrics;
    private final long scheduledGraceSeconds;

    public ReconciliationService(PaymentRepository payments, ProcessorStatementPort statementPort,
                                 MeterRegistry metrics,
                                 @Value("${payments.reconciliation.grace-seconds}") long scheduledGraceSeconds) {
        this.payments = payments;
        this.statementPort = statementPort;
        this.metrics = metrics;
        this.scheduledGraceSeconds = scheduledGraceSeconds;
    }

    @Scheduled(fixedDelayString = "${payments.reconciliation.interval-ms}",
            initialDelayString = "${payments.reconciliation.interval-ms}")
    public void runScheduled() {
        ReconciliationReport report = run(scheduledGraceSeconds);
        if (!report.discrepancies().isEmpty()) {
            log.warn("Reconciliation found {} discrepancies", report.discrepancies().size());
            report.discrepancies().forEach(d -> log.warn("  {} {} {}", d.type(), d.reference(), d.detail()));
        }
    }

    /**
     * @param graceSeconds payments younger than this are skipped, because they may still be in flight
     */
    public ReconciliationReport run(long graceSeconds) {
        Instant cutoff = Instant.now().minus(Duration.ofSeconds(graceSeconds));
        Map<String, ProcessorRecord> statement = statementPort.statement();
        List<Payment> local = payments.findAll();

        List<Discrepancy> found = new ArrayList<>();
        Set<String> knownLocally = new HashSet<>();
        int checked = 0;

        for (Payment p : local) {
            String ref = p.getId().toString();
            knownLocally.add(ref);
            if (p.getCreatedAt().isAfter(cutoff)) {
                continue;
            }
            checked++;
            ProcessorRecord record = statement.get(ref);
            compare(p, ref, record, found);
        }

        for (String ref : statement.keySet()) {
            if (!knownLocally.contains(ref)) {
                found.add(new Discrepancy(ref, Discrepancy.Type.ORPHAN_AT_PROCESSOR,
                        "processor has a charge we never created"));
            }
        }

        metrics.counter("reconciliation.runs").increment();
        metrics.counter("reconciliation.discrepancies").increment(found.size());
        return new ReconciliationReport(Instant.now(), checked, statement.size(), found);
    }

    private void compare(Payment p, String ref, ProcessorRecord record, List<Discrepancy> out) {
        switch (p.getStatus()) {
            case PENDING, FAILED -> {
                if (record != null && !"DECLINED".equals(record.state())) {
                    out.add(new Discrepancy(ref, Discrepancy.Type.LOCAL_NOT_AUTHORIZED_BUT_CHARGED,
                            "local=" + p.getStatus() + ", processor=" + record.state()));
                }
            }
            case DECLINED, AUTHORIZED, CAPTURED, REFUNDED -> {
                String expected = p.getStatus().name();
                if (record == null) {
                    out.add(new Discrepancy(ref, Discrepancy.Type.MISSING_AT_PROCESSOR,
                            "local=" + expected + ", processor has no record"));
                } else if (!expected.equals(record.state())) {
                    out.add(new Discrepancy(ref, Discrepancy.Type.STATE_MISMATCH,
                            "local=" + expected + ", processor=" + record.state()));
                } else if (record.amountMinor() != p.getAmountMinor()
                        || !record.currency().equals(p.getCurrency())) {
                    out.add(new Discrepancy(ref, Discrepancy.Type.AMOUNT_MISMATCH,
                            "local=" + p.getAmountMinor() + " " + p.getCurrency()
                                    + ", processor=" + record.amountMinor() + " " + record.currency()));
                }
            }
        }
    }
}
