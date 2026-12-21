package com.dhruva.airtribe.prism;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Sells extra monthly requests through Razorpay when a customer key exhausts
 * its quota. There is no manual admin approval step: a verified payment adds
 * the paid allowance immediately to the same key and calendar month.
 */
@Service
public class RazorpayOverageTopUpService implements OverageTopUpService {
    private static final Logger LOGGER = LoggerFactory.getLogger(RazorpayOverageTopUpService.class);

    private final JdbcTemplate db;
    private final PaymentGateway payments;
    private final RequestQuotaService quota;
    private final int amountPaise;
    private final int requests;
    private final String currency;
    private final String checkoutName;

    @Autowired
    public RazorpayOverageTopUpService(JdbcTemplate db,
                                       PaymentGateway payments,
                                       RequestQuotaService quota,
                                       @Value("${prism.billing.overage-amount-paise:9900}") int amountPaise,
                                       @Value("${prism.billing.overage-requests:100}") int requests,
                                       @Value("${prism.billing.currency:INR}") String currency,
                                       @Value("${prism.billing.checkout-name:Prism Gateway}") String checkoutName) {
        this.db = db;
        this.payments = payments;
        this.quota = quota;
        this.amountPaise = Math.max(100, amountPaise);
        this.requests = Math.max(1, requests);
        this.currency = currency == null || currency.isBlank() ? "INR" : currency.trim().toUpperCase(Locale.ROOT);
        this.checkoutName = checkoutName == null || checkoutName.isBlank() ? "Prism Gateway" : checkoutName.trim();
        initialize();
    }

    @PostConstruct
    public void initialize() {
        for (String sql : List.of(
                "CREATE TABLE IF NOT EXISTS overage_topups(id BIGSERIAL PRIMARY KEY,user_id BIGINT NOT NULL,virtual_key TEXT,month TEXT NOT NULL,order_id TEXT NOT NULL UNIQUE,allowance INTEGER NOT NULL,amount_paise INTEGER NOT NULL,currency TEXT NOT NULL,status TEXT NOT NULL,razorpay_payment_id TEXT,created_at TEXT NOT NULL)",
                "CREATE TABLE IF NOT EXISTS overage_topups(id INTEGER PRIMARY KEY AUTOINCREMENT,user_id INTEGER NOT NULL,virtual_key TEXT,month TEXT NOT NULL,order_id TEXT NOT NULL UNIQUE,allowance INTEGER NOT NULL,amount_paise INTEGER NOT NULL,currency TEXT NOT NULL,status TEXT NOT NULL,razorpay_payment_id TEXT,created_at TEXT NOT NULL)")) {
            try { db.execute(sql); return; } catch (Exception ignored) { }
        }
    }

    @Override
    public Map<String, Object> status(long userId) {
        Map<String, Object> profile = profile(userId);
        String key = String.valueOf(profile.get("virtual_key"));
        RequestQuotaService.QuotaStatus usage = quota.status(key);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("used", usage.used());
        out.put("monthly_limit", usage.limit());
        out.put("remaining", Math.max(0, usage.limit() - usage.used()));
        out.put("allowance", usage.allowance());
        out.put("concurrent_limit", quota.isCustomerKey(key) ? 50 : usage.limit());
        out.put("requests", requests);
        out.put("amount_paise", amountPaise);
        out.put("currency", currency);
        out.put("enabled", payments.isConfigured());
        out.put("key_hint", ManagedAccessService.keyHint(key));
        out.put("month", usage.month());
        return out;
    }

    @Override
    public Map<String, Object> createOrder(long userId) {
        if (!payments.isConfigured()) throw new IllegalStateException("Razorpay is not configured on this gateway.");
        Map<String, Object> profile = profile(userId);
        String key = String.valueOf(profile.get("virtual_key"));
        Map<String, Object> order = payments.createOrder(userId, "overage_" + requests, amountPaise, currency, checkoutName, profile);
        String orderId = String.valueOf(order.get("order_id"));
        db.update("INSERT INTO overage_topups(user_id,virtual_key,month,order_id,allowance,amount_paise,currency,status,created_at) VALUES(?,?,?,?,?,?,?,'pending',?)",
                userId, key, quota.currentMonth(), orderId, requests, amountPaise, currency, Instant.now().toString());
        Map<String, Object> out = new LinkedHashMap<>(order);
        out.put("kind", "overage");
        out.put("requests", requests);
        out.put("amount", amountPaise);
        out.put("amount_paise", amountPaise);
        out.put("currency", currency);
        out.put("key_id", payments.keyId());
        LOGGER.info("razorpay_overage_order_created userId={} orderId={} allowance={}", userId, orderId, requests);
        return out;
    }

    @Override
    public Map<String, Object> verifyPayment(long userId, Map<String, Object> body) {
        String orderId = text(body, "razorpay_order_id");
        String paymentId = text(body, "razorpay_payment_id");
        String signature = text(body, "razorpay_signature");
        if (orderId.isBlank() || paymentId.isBlank() || signature.isBlank()) {
            throw new IllegalArgumentException("The Razorpay payment response is incomplete.");
        }
        if (!payments.isConfigured()) throw new IllegalStateException("Razorpay is not configured on this gateway.");
        Map<String, Object> topUp;
        try {
            topUp = db.queryForMap("SELECT * FROM overage_topups WHERE order_id=? AND user_id=?", orderId, userId);
        } catch (EmptyResultDataAccessException ex) {
            throw new IllegalArgumentException("This payment order does not belong to your account.");
        }
        if (!"active".equals(String.valueOf(topUp.get("status")))) {
            if (!payments.verifyPaymentSignature(orderId, paymentId, signature)) {
                LOGGER.warn("razorpay_overage_signature_rejected userId={} orderId={}", userId, orderId);
                throw new IllegalArgumentException("Payment signature verification failed.");
            }
            activate(topUp, paymentId);
        }
        LOGGER.info("razorpay_overage_activated userId={} orderId={} allowance={}", userId, orderId, topUp.get("allowance"));
        return status(userId);
    }

    @Override
    public void activateFromWebhook(String orderId, String paymentId, long amountPaise) {
        if (orderId == null || orderId.isBlank()) return;
        try {
            Map<String, Object> topUp = db.queryForMap("SELECT * FROM overage_topups WHERE order_id=?", orderId);
            if ("active".equals(String.valueOf(topUp.get("status")))) return;
            long expected = number(topUp.get("amount_paise"));
            if (amountPaise > 0 && amountPaise != expected) {
                LOGGER.warn("razorpay_overage_amount_mismatch orderId={} expected={} paid={}", orderId, expected, amountPaise);
                return;
            }
            activate(topUp, paymentId == null ? "" : paymentId);
            LOGGER.info("razorpay_overage_webhook_activated orderId={} allowance={}", orderId, topUp.get("allowance"));
        } catch (EmptyResultDataAccessException ignored) {
            // Not an overage order; subscription billing handles it.
        }
    }

    private void activate(Map<String, Object> topUp, String paymentId) {
        long id = number(topUp.get("id"));
        String key = String.valueOf(topUp.get("virtual_key"));
        int allowance = (int) number(topUp.get("allowance"));
        db.update("UPDATE overage_topups SET status='active',razorpay_payment_id=? WHERE id=? AND status='pending'", paymentId, id);
        quota.addAllowance(key, allowance);
    }

    private Map<String, Object> profile(long userId) {
        try {
            return db.queryForMap("SELECT name,email,virtual_key FROM access_users WHERE id=?", userId);
        } catch (EmptyResultDataAccessException ex) {
            throw new IllegalArgumentException("Account not found.");
        }
    }

    private static String text(Map<String, Object> body, String key) {
        Object value = body == null ? null : body.get(key);
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static long number(Object value) {
        try { return ((Number) value).longValue(); } catch (Exception ex) { return 0; }
    }
}
