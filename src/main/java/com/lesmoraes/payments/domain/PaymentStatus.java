package com.lesmoraes.payments.domain;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Payment lifecycle. Only the transitions listed here are legal; everything else is rejected
 * by {@link Payment#transitionTo(PaymentStatus, String)}.
 *
 * <pre>
 * PENDING --> AUTHORIZED --> CAPTURED --> REFUNDED
 *    |
 *    +-----> DECLINED   (processor said no)
 *    +-----> FAILED     (processor unreachable, circuit open, response lost)
 * </pre>
 */
public enum PaymentStatus {
    PENDING, AUTHORIZED, DECLINED, FAILED, CAPTURED, REFUNDED;

    private static final Map<PaymentStatus, Set<PaymentStatus>> ALLOWED = new EnumMap<>(PaymentStatus.class);

    static {
        ALLOWED.put(PENDING, EnumSet.of(AUTHORIZED, DECLINED, FAILED));
        ALLOWED.put(AUTHORIZED, EnumSet.of(CAPTURED));
        ALLOWED.put(CAPTURED, EnumSet.of(REFUNDED));
    }

    public boolean canTransitionTo(PaymentStatus next) {
        return ALLOWED.getOrDefault(this, EnumSet.noneOf(PaymentStatus.class)).contains(next);
    }
}
