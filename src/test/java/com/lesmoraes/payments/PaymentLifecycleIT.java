package com.lesmoraes.payments;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaymentLifecycleIT extends AbstractIntegrationTest {

    @Test
    void authorizesCapturesAndRefunds() throws Exception {
        var created = createPayment(UUID.randomUUID().toString(), 10_000);
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        String id = body(created).get("id").asText();
        assertThat(body(created).get("status").asText()).isEqualTo("AUTHORIZED");

        mvc.perform(post("/payments/" + id + "/capture"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CAPTURED"));

        mvc.perform(post("/payments/" + id + "/refund"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"));

        mvc.perform(get("/payments/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"));
    }

    @Test
    void refundBeforeCaptureIsRejected() throws Exception {
        String id = body(createPayment(UUID.randomUUID().toString(), 5_000)).get("id").asText();

        mvc.perform(post("/payments/" + id + "/refund"))
                .andExpect(status().isConflict());
    }

    @Test
    void declinedPaymentsAreTerminal() throws Exception {
        var declined = createPayment(UUID.randomUUID().toString(), 666);
        assertThat(body(declined).get("status").asText()).isEqualTo("DECLINED");
        String id = body(declined).get("id").asText();

        mvc.perform(post("/payments/" + id + "/capture"))
                .andExpect(status().isConflict());
    }

    @Test
    void unknownPaymentIs404() throws Exception {
        mvc.perform(get("/payments/" + UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void invalidBodyIs400() throws Exception {
        var result = mvc.perform(post("/payments")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType("application/json")
                .content("{\"amountMinor\":-5,\"currency\":\"euro\"}")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
    }
}
