package com.dhruva.airtribe.prism;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** Exhausted customers go straight to a verified Razorpay top-up, not a human. */
@SpringBootTest(properties = {
        "prism.billing.overage-amount-paise=9900",
        "prism.billing.overage-requests=100"
})
class OverageTopUpTest {
    @Autowired JdbcTemplate db;
    @Autowired ManagedAccessService managed;
    @Autowired RequestQuotaService quota;
    @Autowired OverageTopUpService topUps;
    @MockBean PaymentGateway paymentGateway;

    private Long createdUserId;

    @AfterEach void cleanUp() {
        if (createdUserId != null) {
            db.update("DELETE FROM overage_topups WHERE user_id=?", createdUserId);
            db.update("DELETE FROM tenant_keys WHERE user_id=?", createdUserId);
            db.update("DELETE FROM access_users WHERE id=?", createdUserId);
            createdUserId = null;
        }
    }

    @Test void paidTopUpIncreasesTheMonthlyRequestCapForTheCustomersKey() {
        when(paymentGateway.isConfigured()).thenReturn(true);
        when(paymentGateway.keyId()).thenReturn("rzp_public_test_key");
        when(paymentGateway.createOrder(anyLong(), anyString(), anyInt(), anyString(), anyString(), any()))
                .thenReturn(Map.of("order_id", "order_" + UUID.randomUUID(), "key_id", "rzp_public_test_key"));
        when(paymentGateway.verifyPaymentSignature(anyString(), anyString(), anyString())).thenReturn(true);

        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        Map<String, Object> created = managed.createUser(Map.of(
                "name", "Overage Tester",
                "username", "overage" + suffix,
                "email", "overage" + suffix + "@example.test",
                "password", "OveragePass!2026",
                "team", "Self-serve",
                "access_mode", "both"));
        createdUserId = ((Number) created.get("user_id")).longValue();
        String key = String.valueOf(db.queryForObject("SELECT virtual_key FROM access_users WHERE id=?", String.class, createdUserId));
        String month = quota.currentMonth();
        db.update("INSERT INTO usage_monthly(virtual_key,month,team,requests,prompt_tokens,completion_tokens,cost_usd,cache_hits) VALUES(?,?,?,50,0,0,0,0) ON CONFLICT(virtual_key,month) DO UPDATE SET requests=50",
                key, month, "Self-serve");

        assertEquals(50, quota.status(key).limit());
        assertEquals(50, quota.status(key).used());
        assertTrue(quota.status(key).exhausted());

        Map<String, Object> order = topUps.createOrder(createdUserId);
        assertEquals("overage", order.get("kind"));
        Map<String, Object> verified = topUps.verifyPayment(createdUserId, Map.of(
                "razorpay_order_id", order.get("order_id"),
                "razorpay_payment_id", "pay_" + suffix,
                "razorpay_signature", "signed"));
        assertEquals(150, ((Number) verified.get("monthly_limit")).longValue());
        assertEquals(150, quota.status(key).limit());
    }
}
