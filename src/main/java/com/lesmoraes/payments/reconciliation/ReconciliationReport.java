package com.lesmoraes.payments.reconciliation;

import java.time.Instant;
import java.util.List;

public record ReconciliationReport(Instant ranAt, int paymentsChecked, int processorRecords,
                                   List<Discrepancy> discrepancies) {
}
