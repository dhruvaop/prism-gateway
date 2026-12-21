package com.dhruva.airtribe.prism;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Covers the jobmailer-style prepaid UPI pass flow: unique paise checkout,
 * "I've paid" + 12-digit UTR, admin approve/reject/refund, same-plan stacking,
 * allowance credit idempotency, and admin grant/revoke/settings/plan rules.
 */
@SpringBootTest(properties = {
        "prism.billing.trial-requests=2",
        "prism.billing.pro-included-requests=1000",
        "prism.billing.enterprise-included-requests=2000",
        "prism.billing.upi-id=prism@upi",
        "prism.billing.upi-payee-name=Prism Test"
})
@AutoConfigureMockMvc
class PrepaidUpiBillingTest {
    private static final AtomicLong UTR_SEQUENCE = new AtomicLong(100_000_000_000L);

    @Autowired PrepaidBillingService prepaid;
    @Autowired ManagedAccessService managed;
    @Autowired RequestQuotaService quota;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;

    private final List<Long> createdUsers = new ArrayList<>();
    private final List<String> createdPlanCodes = new ArrayList<>();
    private String originalUpiId;
    private String originalPayeeName;

    @BeforeEach void rememberSettings() {
        originalUpiId = settingValue("upi_id");
        originalPayeeName = settingValue("payee_name");
    }

    @AfterEach void cleanUp() {
        for (Long id : createdUsers) {
            try {
                String key = db.queryForObject("SELECT virtual_key FROM access_users WHERE id=?", String.class, id);
                if (key != null) db.update("DELETE FROM quota_allowances WHERE key_ref=?", key);
            } catch (Exception ignored) { }
            db.update("DELETE FROM payments WHERE user_id=?", id);
            db.update("DELETE FROM subscriptions WHERE user_id=?", id);
            db.update("DELETE FROM tenant_keys WHERE user_id=?", id);
            db.update("DELETE FROM access_users WHERE id=?", id);
        }
        createdUsers.clear();
        for (String code : createdPlanCodes) db.update("DELETE FROM billing_plans WHERE code=?", code);
        createdPlanCodes.clear();
        restoreSetting("upi_id", originalUpiId);
        restoreSetting("payee_name", originalPayeeName);
    }

    @Test void purchaseAddsUniquePaiseAndReusesTheSameOpenPayment() {
        long first = createUser();
        long second = createUser();

        Map<String, Object> p1 = prepaid.purchase(first, Map.of("plan_code", "pro", "days", 30));
        assertEquals("open", p1.get("status"));
        assertEquals(49_900L, ((Number) p1.get("base_paise")).longValue());
        long amount1 = ((Number) p1.get("amount_paise")).longValue();
        assertTrue(amount1 > 49_900L && amount1 <= 49_999L, "amount must add 1-99 identifying paise");
        assertEquals("prism@upi", p1.get("upi_id"));
        assertEquals("Prism Test", p1.get("payee_name"));
        String ref = String.valueOf(p1.get("ref"));
        assertTrue(ref.startsWith("PAY-"));
        String uri = String.valueOf(p1.get("upi_uri"));
        assertTrue(uri.startsWith("upi://pay?pa=prism%40upi&pn=Prism%20Test&am="));
        assertTrue(uri.contains("&cu=INR&tn=Prism%20Pro%2030d%20" + ref));

        Map<String, Object> again = prepaid.purchase(first, Map.of("plan_code", "pro", "days", 30));
        assertEquals(p1.get("id"), again.get("id"), "same open plan/day purchase is reused");
        assertEquals(amount1, again.get("amount_paise"));

        Map<String, Object> p2 = prepaid.purchase(second, Map.of("plan_code", "pro", "days", 30));
        assertNotEquals(p1.get("id"), p2.get("id"));
        assertNotEquals(amount1, p2.get("amount_paise"), "open payments must not share an amount");

        Map<String, Object> status = prepaid.customerStatus(first);
        assertNotNull(status.get("prepaid_plans"));
        @SuppressWarnings("unchecked")
        Map<String, Object> upi = (Map<String, Object>) status.get("upi_payments");
        assertEquals(true, upi.get("enabled"));
        assertEquals("prism@upi", upi.get("upi_id"));
        @SuppressWarnings("unchecked")
        Map<String, Object> standing = (Map<String, Object>) status.get("standing");
        assertEquals("trial", standing.get("state"));
        assertEquals(1, ((List<?>) status.get("open_payments")).size());
        assertTrue(((List<?>) status.get("passes")).isEmpty());
        assertTrue(((List<?>) status.get("prepaid_plans")).size() >= 2);
    }

    @Test void approveCreatesPassAndCreditsIncludedAllowanceOnce() {
        long userId = createUser();
        String key = virtualKey(userId);
        Map<String, Object> payment = prepaid.purchase(userId, Map.of("plan_code", "pro", "days", 30));
        long paymentId = ((Number) payment.get("id")).longValue();

        Map<String, Object> reported = prepaid.reportPaid(userId, paymentId, Map.of());
        assertNotNull(reported.get("customer_reported_at"));

        assertThrows(IllegalArgumentException.class, () -> prepaid.submitUtr(userId, paymentId, Map.of("utr", "12345")));
        String utr = nextUtr();
        Map<String, Object> withUtr = prepaid.submitUtr(userId, paymentId, Map.of("utr", utr));
        assertEquals(utr, withUtr.get("upi_ref"));

        int before = quota.status(key).allowance();
        Map<String, Object> paid = prepaid.approvePayment(paymentId, Map.of());
        assertEquals("paid", paid.get("status"));
        assertNotNull(paid.get("verified_at"));
        assertNotNull(paid.get("subscription_id"));
        assertEquals(before + 1000, quota.status(key).allowance(), "Pro pass credits its included requests once");

        assertThrows(PrepaidBillingService.PaymentConflictException.class,
                () -> prepaid.approvePayment(paymentId, Map.of()));
        assertEquals(before + 1000, quota.status(key).allowance(), "replaying approval must not credit again");

        Map<String, Object> status = prepaid.customerStatus(userId);
        @SuppressWarnings("unchecked")
        Map<String, Object> standing = (Map<String, Object>) status.get("standing");
        assertEquals("active", standing.get("state"));
        assertEquals("pro", standing.get("plan"));
        List<?> passes = (List<?>) status.get("passes");
        assertEquals(1, passes.size());
        @SuppressWarnings("unchecked")
        Map<String, Object> pass = (Map<String, Object>) passes.get(0);
        assertEquals("active", pass.get("state"));
        assertEquals("upi", pass.get("source"));
        assertEquals(30L, ((Number) pass.get("days")).longValue());

        long collected = ((Number) managed.metrics().get("collected_paise")).longValue();
        assertTrue(collected >= ((Number) paid.get("amount_paise")).longValue());
    }

    @Test void samePlanStacksAfterItsEndWhileDifferentPlanStartsNow() {
        long userId = createUser();
        buyAndApprove(userId, "pro", 30);
        Map<String, Object> firstPass = latestPass(userId);
        Instant firstEnd = Instant.parse(String.valueOf(firstPass.get("ends_at")));

        buyAndApprove(userId, "pro", 30);
        Map<String, Object> secondPass = db.queryForMap(
                "SELECT * FROM subscriptions WHERE user_id=? ORDER BY id DESC LIMIT 1", userId);
        assertEquals(firstEnd, Instant.parse(String.valueOf(secondPass.get("starts_at"))),
                "buying the same active plan adds days after it ends");
        assertEquals(firstEnd.plus(30, ChronoUnit.DAYS), Instant.parse(String.valueOf(secondPass.get("ends_at"))));

        Map<String, Object> status = prepaid.customerStatus(userId);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> passes = (List<Map<String, Object>>) status.get("passes");
        Map<String, Object> scheduled = passes.stream().filter(p -> ((Number) p.get("id")).longValue() == ((Number) secondPass.get("id")).longValue()).findFirst().orElseThrow();
        assertEquals("scheduled", scheduled.get("state"));
        @SuppressWarnings("unchecked")
        Map<String, Object> standing = (Map<String, Object>) status.get("standing");
        assertEquals("active", standing.get("state"));
        assertEquals(2L, ((Number) standing.get("active_passes")).longValue());
        assertEquals(firstEnd.plus(30, ChronoUnit.DAYS).toString(), standing.get("covered_until"));

        Instant before = Instant.now().minusSeconds(2);
        buyAndApprove(userId, "enterprise", 30);
        Map<String, Object> enterprisePass = db.queryForMap(
                "SELECT * FROM subscriptions WHERE user_id=? AND plan='enterprise' ORDER BY id DESC LIMIT 1", userId);
        Instant enterpriseStart = Instant.parse(String.valueOf(enterprisePass.get("starts_at")));
        assertTrue(!enterpriseStart.isAfter(Instant.now()), "a different plan starts now");
        assertTrue(!enterpriseStart.isBefore(before));
        assertTrue(enterpriseStart.isBefore(firstEnd), "different plan does not wait for the current plan");
        assertEquals(enterpriseStart.plus(30, ChronoUnit.DAYS), Instant.parse(String.valueOf(enterprisePass.get("ends_at"))));
    }

    @Test void rejectRefundGrantAndRevokeKeepEachPassIsolated() {
        long userId = createUser();
        String key = virtualKey(userId);

        Map<String, Object> first = prepaid.purchase(userId, Map.of("plan_code", "pro", "days", 30));
        long firstId = ((Number) first.get("id")).longValue();
        Map<String, Object> rejected = prepaid.rejectPayment(firstId, Map.of("note", "No UPI credit found"));
        assertEquals("rejected", rejected.get("status"));
        assertEquals("No UPI credit found", rejected.get("rejection_note"));
        assertNotNull(rejected.get("rejected_at"));
        assertThrows(PrepaidBillingService.PaymentConflictException.class, () -> prepaid.approvePayment(firstId, Map.of()));
        Map<String, Object> rejectedList = prepaid.adminPayments("rejected", String.valueOf(first.get("ref")), 1, 20);
        assertEquals(1, ((List<?>) rejectedList.get("items")).size());

        Map<String, Object> second = prepaid.purchase(userId, Map.of("plan_code", "pro", "days", 30));
        long secondId = ((Number) second.get("id")).longValue();
        String usedUtr = nextUtr();
        prepaid.submitUtr(userId, secondId, Map.of("utr", usedUtr));
        Map<String, Object> paid = prepaid.approvePayment(secondId, Map.of());
        long subscriptionId = ((Number) paid.get("subscription_id")).longValue();
        assertTrue(quota.status(key).allowance() >= 1000);

        Map<String, Object> duplicate = prepaid.purchase(userId, Map.of("plan_code", "enterprise", "days", 30));
        long duplicateId = ((Number) duplicate.get("id")).longValue();
        assertThrows(PrepaidBillingService.PaymentConflictException.class,
                () -> prepaid.submitUtr(userId, duplicateId, Map.of("utr", usedUtr)),
                "a paid payment's UPI reference cannot be reused on another payment");
        prepaid.cancelPayment(userId, duplicateId);
        assertThrows(PrepaidBillingService.PaymentConflictException.class, () -> prepaid.submitUtr(userId, duplicateId, Map.of("utr", nextUtr())));

        Map<String, Object> refunded = prepaid.refundPayment(secondId, Map.of("note", "Refunded to UPI"));
        assertEquals("refunded", refunded.get("status"));
        assertEquals("Refunded to UPI", refunded.get("refund_note"));
        assertNotNull(refunded.get("refunded_at"));
        assertEquals("refunded", db.queryForObject("SELECT status FROM subscriptions WHERE id=?", String.class, subscriptionId));
        assertThrows(PrepaidBillingService.PaymentConflictException.class, () -> prepaid.refundPayment(secondId, Map.of()));
        @SuppressWarnings("unchecked")
        Map<String, Object> afterRefund = (Map<String, Object>) prepaid.customerStatus(userId).get("standing");
        assertNotEquals("active", afterRefund.get("state"), "refunding the pass removes active standing");
        assertEquals(0, quota.status(key).allowance(), "refunding reclaims the credited allowance");

        int allowanceBeforeGrant = quota.status(key).allowance();
        Map<String, Object> granted = prepaid.grantPass(userId, Map.of("plan_code", "enterprise", "days", 7));
        assertEquals("grant", granted.get("source"));
        assertEquals("active", granted.get("state"));
        assertEquals(0L, ((Number) granted.get("amount_paise")).longValue());
        assertEquals(7L, ((Number) granted.get("days")).longValue());
        assertEquals(allowanceBeforeGrant + 2000, quota.status(key).allowance());
        @SuppressWarnings("unchecked")
        Map<String, Object> afterGrant = (Map<String, Object>) prepaid.customerStatus(userId).get("standing");
        assertEquals("active", afterGrant.get("state"));
        assertEquals("enterprise", afterGrant.get("plan"));

        long grantId = ((Number) granted.get("id")).longValue();
        Map<String, Object> revoked = prepaid.revokePass(grantId);
        assertEquals("revoked", revoked.get("state"));
        assertEquals("revoked", revoked.get("status"));
        assertEquals(0, quota.status(key).allowance(), "revoking reclaims the credited allowance");
        assertThrows(PrepaidBillingService.PaymentConflictException.class, () -> prepaid.revokePass(grantId));

        Map<String, Object> billing = prepaid.adminUserBilling(userId);
        assertNotNull(billing.get("user"));
        assertEquals(3, ((List<?>) billing.get("payments")).size());
        assertTrue(((List<?>) billing.get("passes")).size() >= 2);
    }

    @Test void settingsAndPlansAreValidatedAndSoftDeleted() {
        long userId = createUser();
        assertThrows(IllegalArgumentException.class,
                () -> prepaid.updateSettings(Map.of("upi_id", "not a upi id", "payee_name", "Prism")));

        Map<String, Object> updated = prepaid.updateSettings(Map.of("upi_id", "college@okaxis", "payee_name", "Prism Learning"));
        assertEquals("college@okaxis", updated.get("upi_id"));
        assertEquals("Prism Learning", updated.get("payee_name"));
        assertEquals(true, updated.get("enabled"));
        assertEquals("database", updated.get("source"));

        Map<String, Object> cleared = prepaid.updateSettings(Map.of("upi_id", ""));
        assertEquals(false, cleared.get("enabled"));
        assertThrows(PrepaidBillingService.PaymentUnavailableException.class,
                () -> prepaid.purchase(userId, Map.of("plan_code", "pro", "days", 30)));

        prepaid.updateSettings(Map.of("upi_id", "prism@upi", "payee_name", "Prism Test"));

        String code = "testplan" + UUID.randomUUID().toString().replace("-", "").substring(0, 6);
        createdPlanCodes.add(code);
        assertThrows(IllegalArgumentException.class, () -> prepaid.createPlan(Map.of(
                "code", code, "name", "Test Plan", "options", List.of())));
        Map<String, Object> plan = prepaid.createPlan(Map.of(
                "code", code,
                "name", "Test Plan",
                "description", "Temporary test plan",
                "included_requests", 250,
                "options", List.of(Map.of("days", 30, "price_paise", 9_900, "regular_price_paise", 19_900))));
        long planId = ((Number) plan.get("id")).longValue();
        assertEquals(code, plan.get("code"));
        List<?> options = (List<?>) plan.get("options");
        assertEquals(1, options.size());
        @SuppressWarnings("unchecked")
        Map<String, Object> option = (Map<String, Object>) options.get(0);
        assertEquals(9_900L, ((Number) option.get("price_paise")).longValue());

        Map<String, Object> edited = prepaid.updatePlan(planId, Map.of(
                "name", "Test Plan Plus",
                "options", List.of(Map.of("days", 30, "price_paise", 8_900), Map.of("days", 90, "price_paise", 24_900))));
        assertEquals("Test Plan Plus", edited.get("name"));
        assertEquals(2, ((List<?>) edited.get("options")).size());

        Map<String, Object> removed = prepaid.deletePlan(planId);
        assertEquals(false, removed.get("active"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> activePlans = (List<Map<String, Object>>) prepaid.customerStatus(userId).get("prepaid_plans");
        assertTrue(activePlans.stream().noneMatch(p -> code.equals(p.get("code"))), "soft-deleted plans are hidden from customers");
        assertTrue(prepaid.listPlans().stream().anyMatch(p -> code.equals(p.get("code"))), "admins still see the soft-deleted plan");
    }

    @Test void billingStatusKeepsExistingFieldsAndAddsPrepaidFields() throws Exception {
        Map<String, Object> signup = managed.selfSignup(Map.of(
                "name", "Prepaid Tester",
                "email", "prepaid-" + UUID.randomUUID() + "@example.test",
                "password", "PrepaidPass!2026"));
        @SuppressWarnings("unchecked")
        Map<String, Object> user = (Map<String, Object>) signup.get("user");
        createdUsers.add(((Number) user.get("id")).longValue());
        String token = String.valueOf(signup.get("token"));

        mvc.perform(get("/app/billing/status").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trial.limit").value(2))
                .andExpect(jsonPath("$.plans").isArray())
                .andExpect(jsonPath("$.currency").exists())
                .andExpect(jsonPath("$.prepaid_plans").isArray())
                .andExpect(jsonPath("$.upi_payments.enabled").value(true))
                .andExpect(jsonPath("$.standing.state").value("trial"))
                .andExpect(jsonPath("$.passes").isArray())
                .andExpect(jsonPath("$.open_payments").isArray());

        mvc.perform(get("/admin/billing/settings")).andExpect(status().isUnauthorized());
        mvc.perform(get("/admin/payments")).andExpect(status().isUnauthorized());
    }

    private long createUser() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        Map<String, Object> created = managed.createUser(Map.of(
                "name", "Prepaid Tester",
                "username", "pre" + suffix,
                "email", "pre" + suffix + "@example.test",
                "password", "PrepaidPass!2026",
                "team", "Self-serve",
                "access_mode", "both"));
        long id = ((Number) created.get("user_id")).longValue();
        createdUsers.add(id);
        db.update("UPDATE access_users SET self_signup=1 WHERE id=?", id);
        return id;
    }

    private String virtualKey(long userId) {
        return db.queryForObject("SELECT virtual_key FROM access_users WHERE id=?", String.class, userId);
    }

    private Map<String, Object> buyAndApprove(long userId, String planCode, int days) {
        Map<String, Object> payment = prepaid.purchase(userId, Map.of("plan_code", planCode, "days", days));
        long id = ((Number) payment.get("id")).longValue();
        prepaid.reportPaid(userId, id, Map.of());
        prepaid.submitUtr(userId, id, Map.of("utr", nextUtr()));
        return prepaid.approvePayment(id, Map.of());
    }

    private Map<String, Object> latestPass(long userId) {
        return db.queryForMap("SELECT * FROM subscriptions WHERE user_id=? ORDER BY id DESC LIMIT 1", userId);
    }

    private static String nextUtr() {
        return String.valueOf(UTR_SEQUENCE.getAndIncrement());
    }

    private String settingValue(String key) {
        List<String> values = db.queryForList("SELECT value FROM billing_settings WHERE key=?", String.class, key);
        return values.isEmpty() ? null : values.get(0);
    }

    private void restoreSetting(String key, String value) {
        if (value == null) {
            db.update("DELETE FROM billing_settings WHERE key=?", key);
            return;
        }
        int updated = db.update("UPDATE billing_settings SET value=? WHERE key=?", value, key);
        if (updated == 0) db.update("INSERT INTO billing_settings(key,value) VALUES(?,?)", key, value);
    }
}
