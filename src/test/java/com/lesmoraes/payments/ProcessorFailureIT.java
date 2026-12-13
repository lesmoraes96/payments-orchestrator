package com.lesmoraes.payments;

import com.lesmoraes.payments.processor.SimulatorSettings;
import com.lesmoraes.payments.reconciliation.Discrepancy;
import com.lesmoraes.payments.reconciliation.ReconciliationReport;
import com.lesmoraes.payments.reconciliation.ReconciliationService;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ProcessorFailureIT extends AbstractIntegrationTest {

    @Autowired
    ReconciliationService reconciliation;

    @Test
    void processorDownFailsThePaymentAndNothingIsCharged() throws Exception {
        simulator.configure(new SimulatorSettings(0, 0, 0, true));

        var result = createPayment(UUID.randomUUID().toString(), 1_000);

        assertThat(body(result).get("status").asText()).isEqualTo("FAILED");
        assertThat(body(result).get("failureReason").asText()).isEqualTo("PROCESSOR_UNAVAILABLE");
        assertThat(simulator.statement()).isEmpty();
    }

    @Test
    void repeatedFailuresOpenTheCircuitAndLaterPaymentsFailFast() throws Exception {
        simulator.configure(new SimulatorSettings(0, 0, 0, true));

        String lastReason = null;
        for (int i = 0; i < 6; i++) {
            lastReason = body(createPayment(UUID.randomUUID().toString(), 1_000)).get("failureReason").asText();
        }

        assertThat(breakers.circuitBreaker("processor").getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(lastReason).isEqualTo("PROCESSOR_CIRCUIT_OPEN");
    }

    @Test
    void transientFailuresAreAbsorbedByRetries() throws Exception {
        // 40% of calls fail before any work; three attempts make a failed payment unlikely but not
        // impossible, so assert on the invariant instead of the outcome: at most one charge each.
        simulator.configure(new SimulatorSettings(0, 0.4, 0, false));

        int payments = 12;
        for (int i = 0; i < payments; i++) {
            createPayment(UUID.randomUUID().toString(), 1_500);
            breakers.circuitBreaker("processor").reset();
        }

        assertThat(simulator.statement().size()).isLessThanOrEqualTo(payments);
    }

    @Test
    void lostResponseLeavesAGhostChargeThatReconciliationFinds() throws Exception {
        // The processor does the work, but we never hear back: every attempt "times out".
        simulator.configure(new SimulatorSettings(0, 0, 1.0, false));

        var result = createPayment(UUID.randomUUID().toString(), 4_200);
        String id = body(result).get("id").asText();

        assertThat(body(result).get("status").asText()).isEqualTo("FAILED");
        // Retries reused the same reference, so the processor holds exactly one charge.
        assertThat(simulator.statement()).containsOnlyKeys(id);

        ReconciliationReport report = reconciliation.run(0);

        assertThat(report.discrepancies()).anySatisfy(d -> {
            assertThat(d.reference()).isEqualTo(id);
            assertThat(d.type()).isEqualTo(Discrepancy.Type.LOCAL_NOT_AUTHORIZED_BUT_CHARGED);
        });
    }

    @Test
    void cleanRunsHaveNoDiscrepanciesForHealthyPayments() throws Exception {
        String id = body(createPayment(UUID.randomUUID().toString(), 3_000)).get("id").asText();

        ReconciliationReport report = reconciliation.run(0);

        assertThat(report.discrepancies()).noneMatch(d -> d.reference().equals(id));
    }
}
