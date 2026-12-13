package com.lesmoraes.payments;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

class IdempotencyIT extends AbstractIntegrationTest {

    @Test
    void sameKeyAndBodyReturnsTheOriginalPayment() throws Exception {
        String key = UUID.randomUUID().toString();

        var first = createPayment(key, 2_500);
        var second = createPayment(key, 2_500);

        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(second.getResponse().getStatus()).isEqualTo(200);
        String id = body(first).get("id").asText();
        assertThat(body(second).get("id").asText()).isEqualTo(id);
        assertThat(simulator.statement()).containsOnlyKeys(id);
    }

    @Test
    void sameKeyWithADifferentBodyIsAConflict() throws Exception {
        String key = UUID.randomUUID().toString();

        createPayment(key, 2_500);
        var other = createPayment(key, 9_999);

        assertThat(other.getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void concurrentRequestsWithTheSameKeyChargeOnce() throws Exception {
        String key = UUID.randomUUID().toString();
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return body(createPayment(key, 7_777)).get("id").asText();
            }));
        }
        start.countDown();

        Set<String> ids = new HashSet<>();
        for (Future<String> f : results) {
            ids.add(f.get());
        }
        pool.shutdown();

        assertThat(ids).hasSize(1);
        assertThat(simulator.statement()).containsOnlyKeys(ids.iterator().next());
    }
}
