package com.dhruva.airtribe.prism;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Prepaid UPI passes modeled on jobmailer.in.
 *
 * <p>Customers pay once by direct UPI (no auto-renewal) for a fixed number of
 * days. Each checkout adds a unique 1-99 paise suffix so the amount identifies
 * the payment; the customer submits the 12-digit UPI reference (UTR) and an
 * administrator approves, rejects, or refunds the payment. Approved payments
 * create one subscription row per purchase so passes stack, refunds stay
 * isolated, and demo quota allowance is credited exactly once.</p>
 */
@Service
public class PrepaidBillingService {
    private static final Logger LOGGER = LoggerFactory.getLogger(PrepaidBillingService.class);
    private static final Pattern UPI_ID_PATTERN = Pattern.compile("^[a-zA-Z0-9.\\-_]{2,256}@[a-zA-Z]{2,64}$");
    private static final Pattern UTR_PATTERN = Pattern.compile("^\\d{12}$");
    private static final Pattern PLAN_CODE_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9_-]{1,31}$");
    private static final Set<String> PAYMENT_STATUSES = Set.of("open", "paid", "rejected", "cancelled", "refunded");
    private static final long MIN_PRICE_PAISE = 100L;
    private static final long MAX_PRICE_PAISE = 100_000_000L;

    private final JdbcTemplate db;
    private final RequestQuotaLookup quota;
    private final ObjectMapper json = new ObjectMapper();
    private final String defaultUpiId;
    private final String defaultPayeeName;
    private final String currency;
    private final int trialRequests;
    private final int proIncludedRequests;
    private final int enterpriseIncludedRequests;

    public PrepaidBillingService(JdbcTemplate db,
                                RequestQuotaLookup quota,
                                @Value("${prism.billing.upi-id:}") String defaultUpiId,
                                @Value("${prism.billing.upi-payee-name:}") String defaultPayeeName,
                                @Value("${prism.billing.currency:INR}") String currency,
                                @Value("${prism.billing.trial-requests:5}") int trialRequests,
                                @Value("${prism.billing.pro-included-requests:5000}") int proIncludedRequests,
                                @Value("${prism.billing.enterprise-included-requests:50000}") int enterpriseIncludedRequests) {
        this.db = db;
        this.quota = quota;
        this.defaultUpiId = defaultUpiId == null ? "" : defaultUpiId.trim();
        this.defaultPayeeName = defaultPayeeName == null ? "" : defaultPayeeName.trim();
        this.currency = currency == null || currency.isBlank() ? "INR" : currency.trim().toUpperCase(Locale.ROOT);
        this.trialRequests = Math.max(0, trialRequests);
        this.proIncludedRequests = Math.max(0, proIncludedRequests);
        this.enterpriseIncludedRequests = Math.max(0, enterpriseIncludedRequests);
    }

    /** Conflict with an existing payment state, surfaced as HTTP 409. */
    public static class PaymentConflictException extends RuntimeException {
        public PaymentConflictException(String message) { super(message); }
    }

    /** UPI collection is not configured, surfaced as HTTP 503. */
    public static class PaymentUnavailableException extends RuntimeException {
        public PaymentUnavailableException(String message) { super(message); }
    }

    private record Option(int days, long pricePaise, long regularPricePaise) { }

    // ------------------------------------------------------------------
    // Customer: status, plans, passes, payments
    // ------------------------------------------------------------------

    /** Billing status additions merged into GET /app/billing/status. */
    public Map<String, Object> customerStatus(long userId) {
        ensureSeeded();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("prepaid_plans", activePlans());
        Map<String, Object> settings = settingsMap();
        Map<String, Object> upi = new LinkedHashMap<>();
        upi.put("enabled", Boolean.TRUE.equals(settings.get("enabled")));
        upi.put("upi_id", settings.get("upi_id"));
        upi.put("payee_name", settings.get("payee_name"));
        out.put("upi_payments", upi);
        out.put("standing", standing(userId));
        out.put("passes", passes(userId));
        out.put("open_payments", openPayments(userId));
        return out;
    }

    /** Creates or reuses an open payment with a unique paise amount. */
    public synchronized Map<String, Object> purchase(long userId, Map<String, Object> body) {
        ensureSeeded();
        Map<String, Object> settings = settingsMap();
        if (!Boolean.TRUE.equals(settings.get("enabled"))) {
            throw new PaymentUnavailableException("UPI payments aren't switched on yet.");
        }
        Map<String, Object> input = body == null ? Map.of() : body;
        String planCode = firstNonBlank(text(input, "plan_code"), firstNonBlank(text(input, "plan"), text(input, "plan_id")))
                .trim().toLowerCase(Locale.ROOT);
        if (planCode.isBlank()) throw bad("Choose a plan.");
        Map<String, Object> planRow = activePlanRowByCode(planCode);
        if (planRow == null) throw bad("This plan isn't available right now.");
        List<Option> options = parseOptions(String.valueOf(planRow.get("options")));
        Option selected = null;
        if (input.get("days") == null && options.size() == 1) {
            selected = options.get(0);
        } else if (input.get("days") != null) {
            int days = (int) whole(input.get("days"), "days");
            for (Option option : options) if (option.days() == days) selected = option;
        }
        if (selected == null) throw bad("Choose a valid price option for this plan.");

        Map<String, Object> existing = firstRow(
                "SELECT * FROM payments WHERE user_id=? AND plan_code=? AND days=? AND status='open' ORDER BY id DESC LIMIT 1",
                userId, planCode, selected.days());
        if (existing != null) {
            long existingBase = numLong(existing.get("base_paise"));
            if (existingBase == selected.pricePaise()) return paymentDto(existing);
            // The plan price changed since the open payment was created; retire it.
            db.update("UPDATE payments SET status='cancelled',updated_at=? WHERE id=? AND status='open'",
                    Instant.now().toString(), numLong(existing.get("id")));
        }

        long base = selected.pricePaise();
        long amount = -1;
        for (int suffix = 1; suffix <= 99; suffix++) {
            long candidate = base + suffix;
            if (count("SELECT COUNT(*) FROM payments WHERE status='open' AND amount_paise=?", candidate) == 0) {
                amount = candidate;
                break;
            }
        }
        if (amount < 0) {
            throw new PaymentConflictException("Too many open payments at this price right now. Please try again in a few minutes.");
        }

        String ref = newRef();
        String now = Instant.now().toString();
        String upiId = String.valueOf(settings.get("upi_id"));
        try {
            db.update("INSERT INTO payments(ref,user_id,purpose,plan_code,plan_name,days,base_paise,amount_paise,currency,status,upi_id,created_at,updated_at) "
                            + "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    ref, userId, "subscription", planCode, String.valueOf(planRow.get("name")), selected.days(),
                    base, amount, currency, "open", upiId, now, now);
        } catch (Exception ex) {
            LOGGER.warn("prepaid_payment_create_failed userId={} plan={} reason={}", userId, planCode, ex.getClass().getSimpleName());
            throw new PaymentConflictException("Could not start the payment. Please try again.");
        }
        Map<String, Object> created = firstRow("SELECT * FROM payments WHERE ref=?", ref);
        if (created == null) throw new PaymentConflictException("Could not start the payment. Please try again.");
        LOGGER.info("prepaid_payment_opened userId={} paymentId={} ref={} plan={} days={} amountPaise={}",
                userId, numLong(created.get("id")), ref, planCode, selected.days(), amount);
        return paymentDto(created);
    }

    public Map<String, Object> payments(long userId, int page, int limit) {
        int safe = safePage(page), size = safeLimit(limit, 20);
        long total = numLong(db.queryForObject("SELECT COUNT(*) FROM payments WHERE user_id=?", Long.class, userId));
        List<Map<String, Object>> rows = db.queryForList(
                "SELECT * FROM payments WHERE user_id=? ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?",
                userId, size, (long) (safe - 1) * size);
        List<Map<String, Object>> items = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) items.add(paymentDto(row));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("pagination", pagination(safe, size, total));
        return out;
    }

    public Map<String, Object> payment(long userId, long paymentId) {
        return paymentDto(ownedPaymentRow(userId, paymentId));
    }

    /** Starts (or re-issues) the UPI checkout details for an open payment. */
    public Map<String, Object> checkout(long userId, long paymentId) {
        Map<String, Object> row = ownedPaymentRow(userId, paymentId);
        if (!"open".equals(String.valueOf(row.get("status")))) {
            throw new PaymentConflictException("This payment is no longer open.");
        }
        Map<String, Object> settings = settingsMap();
        if (!Boolean.TRUE.equals(settings.get("enabled"))) {
            throw new PaymentUnavailableException("UPI payments aren't switched on yet.");
        }
        String currentUpi = String.valueOf(settings.get("upi_id"));
        String storedUpi = row.get("upi_id") == null ? "" : String.valueOf(row.get("upi_id"));
        if (!currentUpi.equals(storedUpi)) {
            db.update("UPDATE payments SET upi_id=?,updated_at=? WHERE id=? AND status='open'",
                    currentUpi, Instant.now().toString(), paymentId);
            row = ownedPaymentRow(userId, paymentId);
        }
        return paymentDto(row);
    }

    /** Marks "I've paid" from the customer; idempotent while the payment is open. */
    public Map<String, Object> reportPaid(long userId, long paymentId, Map<String, Object> body) {
        Map<String, Object> row = ownedPaymentRow(userId, paymentId);
        if (!"open".equals(String.valueOf(row.get("status")))) {
            throw new PaymentConflictException("This payment is no longer open.");
        }
        Map<String, Object> input = body == null ? Map.of() : body;
        boolean reported = !(input.containsKey("reported") && !boolValue(input.get("reported"), true));
        String now = Instant.now().toString();
        String note = input.containsKey("note") ? cleanNote(text(input, "note")) : null;
        if (reported) {
            db.update("UPDATE payments SET customer_reported_at=COALESCE(customer_reported_at,?),updated_at=?,customer_note=COALESCE(?,customer_note) WHERE id=? AND status='open'",
                    now, now, note, paymentId);
        } else {
            db.update("UPDATE payments SET customer_reported_at=NULL,updated_at=? WHERE id=? AND status='open'", now, paymentId);
        }
        return paymentDto(ownedPaymentRow(userId, paymentId));
    }

    /** Stores the 12-digit UPI reference (UTR) for admin verification. */
    public Map<String, Object> submitUtr(long userId, long paymentId, Map<String, Object> body) {
        Map<String, Object> input = body == null ? Map.of() : body;
        String utr = firstNonBlank(text(input, "utr"), text(input, "upi_ref")).trim();
        if (!UTR_PATTERN.matcher(utr).matches()) {
            throw bad("Enter the 12-digit UPI reference (UTR) from your UPI app.");
        }
        Map<String, Object> row = ownedPaymentRow(userId, paymentId);
        if (!"open".equals(String.valueOf(row.get("status")))) {
            throw new PaymentConflictException("This payment is no longer open.");
        }
        if (count("SELECT COUNT(*) FROM payments WHERE upi_ref=? AND status='paid' AND id<>?", utr, paymentId) > 0) {
            throw new PaymentConflictException("This UPI reference is already attached to another paid payment.");
        }
        String now = Instant.now().toString();
        int updated;
        try {
            updated = db.update("UPDATE payments SET upi_ref=?,customer_reported_at=COALESCE(customer_reported_at,?),updated_at=? WHERE id=? AND status='open'",
                    utr, now, now, paymentId);
        } catch (DataIntegrityViolationException duplicate) {
            throw new PaymentConflictException("This UPI reference is already attached to another payment.");
        }
        if (updated != 1) throw new PaymentConflictException("This payment is no longer open.");
        return paymentDto(ownedPaymentRow(userId, paymentId));
    }

    public Map<String, Object> cancelPayment(long userId, long paymentId) {
        Map<String, Object> row = ownedPaymentRow(userId, paymentId);
        if (!"open".equals(String.valueOf(row.get("status")))) {
            throw new PaymentConflictException("Only open payments can be cancelled.");
        }
        int updated = db.update("UPDATE payments SET status='cancelled',updated_at=? WHERE id=? AND status='open'",
                Instant.now().toString(), paymentId);
        if (updated != 1) throw new PaymentConflictException("This payment is no longer open.");
        return paymentDto(ownedPaymentRow(userId, paymentId));
    }

    // ------------------------------------------------------------------
    // Admin: plans
    // ------------------------------------------------------------------

    public List<Map<String, Object>> listPlans() {
        ensureSeeded();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : db.queryForList("SELECT * FROM billing_plans ORDER BY sort_order,id")) out.add(planDto(row));
        return out;
    }

    public Map<String, Object> createPlan(Map<String, Object> body) {
        ensureSeeded();
        Map<String, Object> input = body == null ? Map.of() : body;
        String code = text(input, "code").trim().toLowerCase(Locale.ROOT);
        if (!PLAN_CODE_PATTERN.matcher(code).matches()) {
            throw bad("Plan code must be 2-32 lowercase letters, numbers, dashes, or underscores.");
        }
        String name = text(input, "name").trim();
        if (name.length() < 2 || name.length() > 80) throw bad("Plan name must be 2-80 characters.");
        String description = text(input, "description").trim();
        if (description.length() > 500) throw bad("Description must be at most 500 characters.");
        long included = wholeOr(input, "included_requests", 0);
        if (included < 0 || included > 100_000_000L) throw bad("Included requests must be a non-negative whole number.");
        List<Option> options = parseOptionsInput(input.get("options"));
        int active = boolValue(input.get("active"), true) ? 1 : 0;
        long sort = wholeOr(input, "sort_order", 0);
        String now = Instant.now().toString();
        try {
            db.update("INSERT INTO billing_plans(code,name,description,included_requests,options,active,sort_order,created_at,updated_at) "
                            + "VALUES(?,?,?,?,?,?,?,?,?)",
                    code, name, description, included, optionsJson(options), active, sort, now, now);
        } catch (Exception ex) {
            if (planRowByCode(code) != null) throw bad("A plan with this code already exists.");
            throw bad("Could not create plan: " + rootMessage(ex));
        }
        return planDto(planRowByCode(code));
    }

    public Map<String, Object> updatePlan(long id, Map<String, Object> body) {
        ensureSeeded();
        Map<String, Object> old = firstRow("SELECT * FROM billing_plans WHERE id=?", id);
        if (old == null) throw new AuthService.AuthException(404, "Plan not found.");
        Map<String, Object> input = body == null ? Map.of() : body;
        String code = String.valueOf(old.get("code"));
        if (input.containsKey("code")) {
            code = text(input, "code").trim().toLowerCase(Locale.ROOT);
            if (!PLAN_CODE_PATTERN.matcher(code).matches()) {
                throw bad("Plan code must be 2-32 lowercase letters, numbers, dashes, or underscores.");
            }
        }
        String name = input.containsKey("name") ? text(input, "name").trim() : String.valueOf(old.get("name"));
        if (name.length() < 2 || name.length() > 80) throw bad("Plan name must be 2-80 characters.");
        String description = input.containsKey("description") ? text(input, "description").trim()
                : old.get("description") == null ? "" : String.valueOf(old.get("description"));
        if (description.length() > 500) throw bad("Description must be at most 500 characters.");
        long included = input.containsKey("included_requests") ? wholeOr(input, "included_requests", 0)
                : old.get("included_requests") == null ? 0 : numLong(old.get("included_requests"));
        if (included < 0 || included > 100_000_000L) throw bad("Included requests must be a non-negative whole number.");
        List<Option> options = input.containsKey("options") ? parseOptionsInput(input.get("options"))
                : parseOptions(String.valueOf(old.get("options")));
        int active = input.containsKey("active") ? (boolValue(input.get("active"), true) ? 1 : 0)
                : old.get("active") == null ? 1 : (int) numLong(old.get("active"));
        long sort = input.containsKey("sort_order") ? wholeOr(input, "sort_order", 0)
                : old.get("sort_order") == null ? 0 : numLong(old.get("sort_order"));
        String now = Instant.now().toString();
        try {
            db.update("UPDATE billing_plans SET code=?,name=?,description=?,included_requests=?,options=?,active=?,sort_order=?,updated_at=? WHERE id=?",
                    code, name, description, included, optionsJson(options), active, sort, now, id);
        } catch (Exception ex) {
            throw bad("Could not update plan: " + rootMessage(ex));
        }
        return planDto(firstRow("SELECT * FROM billing_plans WHERE id=?", id));
    }

    /** Soft-deletes a plan so existing payments and passes keep their history. */
    public Map<String, Object> deletePlan(long id) {
        ensureSeeded();
        Map<String, Object> old = firstRow("SELECT * FROM billing_plans WHERE id=?", id);
        if (old == null) throw new AuthService.AuthException(404, "Plan not found.");
        db.update("UPDATE billing_plans SET active=0,updated_at=? WHERE id=?", Instant.now().toString(), id);
        return planDto(firstRow("SELECT * FROM billing_plans WHERE id=?", id));
    }

    // ------------------------------------------------------------------
    // Admin: UPI settings
    // ------------------------------------------------------------------

    public Map<String, Object> settings() {
        return settingsMap();
    }

    public Map<String, Object> updateSettings(Map<String, Object> body) {
        Map<String, Object> input = body == null ? Map.of() : body;
        Map<String, String> stored = storedSettings();
        String upiId = input.containsKey("upi_id") ? text(input, "upi_id").trim()
                : resolveSetting(stored, "upi_id", defaultUpiId);
        String payee = input.containsKey("payee_name") ? text(input, "payee_name").trim()
                : resolveSetting(stored, "payee_name", defaultPayeeName);
        if (!upiId.isBlank() && !UPI_ID_PATTERN.matcher(upiId).matches()) {
            throw bad("Enter a valid UPI ID like name@bank. Use letters, numbers, dots, dashes, or underscores before @.");
        }
        if (payee.isBlank()) payee = "Prism";
        if (payee.length() > 80) throw bad("Payee name must be at most 80 characters.");
        saveSetting("upi_id", upiId);
        saveSetting("payee_name", payee);
        LOGGER.info("prepaid_upi_settings_updated enabled={}", UPI_ID_PATTERN.matcher(upiId).matches());
        return settingsMap();
    }

    // ------------------------------------------------------------------
    // Admin: payments, approve/reject/refund
    // ------------------------------------------------------------------

    public Map<String, Object> adminPayments(String status, String query, int page, int limit) {
        int safe = safePage(page), size = safeLimit(limit, 20);
        String state = status == null ? "" : status.trim().toLowerCase(Locale.ROOT);
        if (state.equals("all")) state = "";
        if (!state.isBlank() && !PAYMENT_STATUSES.contains(state)) {
            throw bad("Unknown payment status filter.");
        }
        StringBuilder from = new StringBuilder(" FROM payments p LEFT JOIN access_users u ON u.id=p.user_id WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (!state.isBlank()) {
            from.append(" AND p.status=?");
            args.add(state);
        }
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (!q.isBlank()) {
            String like = "%" + q + "%";
            from.append(" AND (lower(COALESCE(u.name,'')) LIKE ? OR lower(COALESCE(u.email,'')) LIKE ? OR lower(COALESCE(u.username,'')) LIKE ? OR lower(p.ref) LIKE ? OR lower(COALESCE(p.upi_ref,'')) LIKE ? OR lower(p.plan_name) LIKE ?)");
            for (int i = 0; i < 6; i++) args.add(like);
        }
        Object[] whereArgs = args.toArray();
        long total = numLong(db.queryForObject("SELECT COUNT(*)" + from, Long.class, whereArgs));
        List<Object> listArgs = new ArrayList<>(args);
        listArgs.add(size);
        listArgs.add((long) (safe - 1) * size);
        List<Map<String, Object>> rows = db.queryForList(
                "SELECT p.*,u.name AS user_name,u.email AS user_email,u.username AS user_username" + from
                        + " ORDER BY p.created_at DESC,p.id DESC LIMIT ? OFFSET ?",
                listArgs.toArray());
        List<Map<String, Object>> items = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) items.add(paymentDto(row));
        Map<String, Object> counts = new LinkedHashMap<>();
        for (String key : List.of("open", "paid", "rejected", "cancelled", "refunded")) counts.put(key, 0L);
        for (Map<String, Object> row : db.queryForList("SELECT status,COUNT(*) AS c FROM payments GROUP BY status")) {
            counts.put(String.valueOf(row.get("status")), numLong(row.get("c")));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("pagination", pagination(safe, size, total));
        out.put("counts", counts);
        return out;
    }

    public Map<String, Object> adminPayment(long id) {
        Map<String, Object> row = adminPaymentRow(id);
        if (row == null) throw new AuthService.AuthException(404, "Payment not found.");
        return paymentDto(row);
    }

    @Transactional
    public Map<String, Object> approvePayment(long paymentId, Map<String, Object> body) {
        return approvePayment(paymentId, body, null);
    }

    @Transactional
    public Map<String, Object> approvePayment(long paymentId, Map<String, Object> body, String adminIdentity) {
        Map<String, Object> row = adminPaymentRow(paymentId);
        if (row == null) throw new AuthService.AuthException(404, "Payment not found.");
        if (!"open".equals(String.valueOf(row.get("status")))) {
            throw new PaymentConflictException("Only open payments can be approved.");
        }
        String utr = row.get("upi_ref") == null ? "" : String.valueOf(row.get("upi_ref")).trim();
        if (!utr.isEmpty() && count("SELECT COUNT(*) FROM payments WHERE upi_ref=? AND status='paid' AND id<>?", utr, paymentId) > 0) {
            throw new PaymentConflictException("This UPI reference is already attached to another paid payment.");
        }
        String now = Instant.now().toString();
        // Audit identity comes from the authenticated token, never the request body.
        String verifiedBy = adminIdentity == null ? "" : adminIdentity.trim();
        if (verifiedBy.isEmpty()) verifiedBy = "admin";
        int claimed;
        try {
            claimed = db.update("UPDATE payments SET status='paid',verified_at=?,verified_by=?,updated_at=? WHERE id=? AND status='open'",
                    now, verifiedBy, now, paymentId);
        } catch (DataIntegrityViolationException duplicate) {
            throw new PaymentConflictException("This UPI reference is already attached to another paid payment.");
        }
        if (claimed != 1) throw new PaymentConflictException("This payment has already been processed.");

        long userId = numLong(row.get("user_id"));
        String planCode = String.valueOf(row.get("plan_code"));
        int days = (int) numLong(row.get("days"));
        long amount = numLong(row.get("amount_paise"));
        String currencyCode = row.get("currency") == null ? currency : String.valueOf(row.get("currency"));
        Instant start = nextPassStart(userId, planCode);
        Instant end = start.plus(days, ChronoUnit.DAYS);
        db.update("INSERT INTO subscriptions(user_id,plan,status,amount_paise,currency,razorpay_order_id,razorpay_payment_id,starts_at,ends_at,created_at,source,payment_id) "
                        + "VALUES(?,?,?,?,?,NULL,NULL,?,?,?,'upi',?)",
                userId, planCode, "active", amount, currencyCode, start.toString(), end.toString(), now, paymentId);
        Long subscriptionId = null;
        try {
            subscriptionId = db.queryForObject("SELECT id FROM subscriptions WHERE payment_id=? ORDER BY id DESC LIMIT 1", Long.class, paymentId);
        } catch (Exception ignored) { }
        db.update("UPDATE payments SET subscription_id=?,updated_at=? WHERE id=?", subscriptionId, now, paymentId);

        Map<String, Object> plan = planRowByCode(planCode);
        int included = plan == null || plan.get("included_requests") == null ? 0 : (int) numLong(plan.get("included_requests"));
        String key = customerKey(userId);
        if (quota != null && key != null && !key.isBlank() && included > 0) {
            quota.addAllowance(key, included);
            LOGGER.info("prepaid_allowance_credited userId={} plan={} requests={}", userId, planCode, included);
        }
        LOGGER.info("prepaid_payment_approved paymentId={} userId={} plan={} days={} amountPaise={} subscriptionId={}",
                paymentId, userId, planCode, days, amount, subscriptionId);
        return paymentDto(adminPaymentRow(paymentId));
    }

    public Map<String, Object> rejectPayment(long paymentId, Map<String, Object> body) {
        Map<String, Object> row = adminPaymentRow(paymentId);
        if (row == null) throw new AuthService.AuthException(404, "Payment not found.");
        if (!"open".equals(String.valueOf(row.get("status")))) {
            throw new PaymentConflictException("Only open payments can be rejected.");
        }
        Map<String, Object> input = body == null ? Map.of() : body;
        String note = firstNonBlank(text(input, "note"), text(input, "rejection_note")).trim();
        if (note.length() > 500) throw bad("Note must be at most 500 characters.");
        String now = Instant.now().toString();
        int updated = db.update("UPDATE payments SET status='rejected',rejected_at=?,rejection_note=?,updated_at=? WHERE id=? AND status='open'",
                now, note.isEmpty() ? null : note, now, paymentId);
        if (updated != 1) throw new PaymentConflictException("This payment has already been processed.");
        LOGGER.info("prepaid_payment_rejected paymentId={}", paymentId);
        return paymentDto(adminPaymentRow(paymentId));
    }

    @Transactional
    public Map<String, Object> refundPayment(long paymentId, Map<String, Object> body) {
        Map<String, Object> row = adminPaymentRow(paymentId);
        if (row == null) throw new AuthService.AuthException(404, "Payment not found.");
        if (!"paid".equals(String.valueOf(row.get("status")))) {
            throw new PaymentConflictException("Only paid payments can be refunded.");
        }
        Map<String, Object> input = body == null ? Map.of() : body;
        String note = firstNonBlank(text(input, "note"), text(input, "refund_note")).trim();
        if (note.isEmpty()) note = "Refunded by admin.";
        if (note.length() > 500) throw bad("Note must be at most 500 characters.");
        String now = Instant.now().toString();
        int updated = db.update("UPDATE payments SET status='refunded',refunded_at=?,refund_note=?,updated_at=? WHERE id=? AND status='paid'",
                now, note, now, paymentId);
        if (updated != 1) throw new PaymentConflictException("This payment has already been processed.");
        reclaimAllowance(numLong(row.get("user_id")), String.valueOf(row.get("plan_code")));
        Long subscriptionId = row.get("subscription_id") == null ? null : numLong(row.get("subscription_id"));
        if (subscriptionId == null) {
            try {
                subscriptionId = db.queryForObject("SELECT id FROM subscriptions WHERE payment_id=? ORDER BY id DESC LIMIT 1", Long.class, paymentId);
            } catch (Exception ignored) { }
        }
        if (subscriptionId != null) {
            db.update("UPDATE subscriptions SET status='refunded',ends_at=? WHERE id=?", now, subscriptionId);
        }
        LOGGER.info("prepaid_payment_refunded paymentId={} subscriptionId={}", paymentId, subscriptionId);
        return paymentDto(adminPaymentRow(paymentId));
    }

    // ------------------------------------------------------------------
    // Admin: per-customer billing, grant/revoke passes
    // ------------------------------------------------------------------

    public Map<String, Object> adminUserBilling(long userId) {
        ensureSeeded();
        Map<String, Object> userRow = firstRow("SELECT id,name,username,email,self_signup,trial_requests_used,created_at FROM access_users WHERE id=?", userId);
        if (userRow == null) throw new AuthService.AuthException(404, "Account not found.");
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("id", numLong(userRow.get("id")));
        user.put("name", userRow.get("name"));
        user.put("username", userRow.get("username"));
        user.put("email", userRow.get("email"));
        user.put("self_signup", userRow.get("self_signup") == null ? 0 : numLong(userRow.get("self_signup")));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("user", user);
        out.put("standing", standing(userId));
        out.put("passes", passes(userId));
        out.put("payments", payments(userId, 1, 100).get("items"));
        return out;
    }

    public Map<String, Object> grantPass(long userId, Map<String, Object> body) {
        ensureSeeded();
        if (firstRow("SELECT id FROM access_users WHERE id=?", userId) == null) {
            throw new AuthService.AuthException(404, "Account not found.");
        }
        Map<String, Object> input = body == null ? Map.of() : body;
        String planCode = firstNonBlank(text(input, "plan_code"), text(input, "plan")).trim().toLowerCase(Locale.ROOT);
        Map<String, Object> planRow = planRowByCode(planCode);
        if (planRow == null) throw bad("Choose an existing plan to grant.");
        int days;
        if (input.get("days") != null) {
            days = (int) whole(input.get("days"), "days");
        } else {
            List<Option> options = parseOptions(String.valueOf(planRow.get("options")));
            if (options.isEmpty()) throw bad("Enter the number of days for this pass.");
            days = options.get(0).days();
        }
        if (days < 1 || days > 3650) throw bad("Days must be between 1 and 3650.");
        String now = Instant.now().toString();
        Instant start = nextPassStart(userId, planCode);
        Instant end = start.plus(days, ChronoUnit.DAYS);
        db.update("INSERT INTO subscriptions(user_id,plan,status,amount_paise,currency,razorpay_order_id,razorpay_payment_id,starts_at,ends_at,created_at,source,payment_id) "
                        + "VALUES(?,?,?,?,?,NULL,NULL,?,?,?,'grant',NULL)",
                userId, planCode, "active", 0L, currency, start.toString(), end.toString(), now);
        Long subscriptionId = null;
        try {
            subscriptionId = db.queryForObject("SELECT id FROM subscriptions WHERE user_id=? AND plan=? AND source='grant' AND payment_id IS NULL ORDER BY id DESC LIMIT 1",
                    Long.class, userId, planCode);
        } catch (Exception ignored) { }
        int included = planRow.get("included_requests") == null ? 0 : (int) numLong(planRow.get("included_requests"));
        String key = customerKey(userId);
        if (quota != null && key != null && !key.isBlank() && included > 0) {
            quota.addAllowance(key, included);
            LOGGER.info("prepaid_grant_allowance_credited userId={} plan={} requests={}", userId, planCode, included);
        }
        LOGGER.info("prepaid_pass_granted userId={} plan={} days={} subscriptionId={}", userId, planCode, days, subscriptionId);
        if (subscriptionId == null) throw new PaymentConflictException("Could not grant the pass. Please try again.");
        return passDto(firstRow("SELECT * FROM subscriptions WHERE id=?", subscriptionId), planNames());
    }

    public Map<String, Object> revokePass(long subscriptionId) {
        Map<String, Object> row = firstRow("SELECT * FROM subscriptions WHERE id=?", subscriptionId);
        if (row == null) throw new AuthService.AuthException(404, "Pass not found.");
        String status = String.valueOf(row.get("status"));
        Instant now = Instant.now();
        Instant end = parseInstant(row.get("ends_at"));
        if (!"active".equals(status) || end == null || !end.isAfter(now)) {
            throw new PaymentConflictException("Only active passes can be revoked.");
        }
        int updated = db.update("UPDATE subscriptions SET status='revoked',ends_at=? WHERE id=? AND status='active'",
                now.toString(), subscriptionId);
        if (updated != 1) throw new PaymentConflictException("This pass has already been updated.");
        reclaimAllowance(numLong(row.get("user_id")), String.valueOf(row.get("plan")));
        LOGGER.info("prepaid_pass_revoked subscriptionId={} userId={} plan={}", subscriptionId, row.get("user_id"), row.get("plan"));
        return passDto(firstRow("SELECT * FROM subscriptions WHERE id=?", subscriptionId), planNames());
    }

    private void reclaimAllowance(long userId, String planCode) {
        if (quota == null || planCode == null || planCode.isBlank()) return;
        Map<String, Object> plan = planRowByCode(planCode);
        int included = plan == null || plan.get("included_requests") == null ? 0 : (int) numLong(plan.get("included_requests"));
        if (included <= 0) return;
        String key = customerKey(userId);
        if (key == null || key.isBlank()) return;
        quota.removeAllowance(key, included);
        LOGGER.info("prepaid_allowance_reclaimed userId={} plan={} requests={}", userId, planCode, included);
    }

    // ------------------------------------------------------------------
    // Internal helpers: plans/settings/seed
    // ------------------------------------------------------------------

    private void ensureSeeded() {
        try {
            Integer count = db.queryForObject("SELECT COUNT(*) FROM billing_plans", Integer.class);
            if (count != null && count > 0) return;
            seedPlan("pro", "Pro",
                    "A steady plan for everyday chat, search, reasoning, and code.",
                    proIncludedRequests, 1,
                    List.of(new Option(30, 49_900, 49_900), new Option(365, 499_000, 598_800)));
            seedPlan("enterprise", "Enterprise",
                    "More included requests and priority routing for heavier work.",
                    enterpriseIncludedRequests, 2,
                    List.of(new Option(30, 199_900, 199_900), new Option(365, 1_999_000, 2_398_800)));
        } catch (Exception ex) {
            LOGGER.warn("prepaid_plan_seed_failed reason={}", ex.getClass().getSimpleName());
        }
    }

    private void seedPlan(String code, String name, String description, int included, int sort, List<Option> options) {
        String now = Instant.now().toString();
        try {
            db.update("INSERT INTO billing_plans(code,name,description,included_requests,options,active,sort_order,created_at,updated_at) VALUES(?,?,?,?,?,1,?,?,?)",
                    code, name, description, included, optionsJson(options), sort, now, now);
        } catch (Exception ignored) { }
    }

    private Map<String, Object> activePlanRowByCode(String code) {
        return firstRow("SELECT * FROM billing_plans WHERE code=? AND active=1", code);
    }

    private Map<String, Object> planRowByCode(String code) {
        return firstRow("SELECT * FROM billing_plans WHERE code=?", code);
    }

    private List<Map<String, Object>> activePlans() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : db.queryForList("SELECT * FROM billing_plans WHERE active=1 ORDER BY sort_order,id")) out.add(planDto(row));
        return out;
    }

    private Map<String, Object> planDto(Map<String, Object> row) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", numLong(row.get("id")));
        out.put("code", String.valueOf(row.get("code")));
        out.put("name", String.valueOf(row.get("name")));
        out.put("description", row.get("description") == null ? "" : String.valueOf(row.get("description")));
        out.put("included_requests", row.get("included_requests") == null ? 0 : numLong(row.get("included_requests")));
        out.put("options", optionsToMaps(parseOptions(String.valueOf(row.get("options")))));
        out.put("active", row.get("active") == null || numLong(row.get("active")) != 0);
        out.put("sort_order", row.get("sort_order") == null ? 0 : numLong(row.get("sort_order")));
        out.put("created_at", row.get("created_at"));
        out.put("updated_at", row.get("updated_at"));
        return out;
    }

    private List<Option> parseOptionsInput(Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) throw bad("Add at least one price option.");
        if (list.size() > 12) throw bad("A plan can have at most 12 price options.");
        List<Option> out = new ArrayList<>();
        Set<Integer> seenDays = new HashSet<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) throw bad("Each price option needs days and price_paise.");
            Object daysRaw = map.get("days");
            Object priceRaw = map.containsKey("price_paise") ? map.get("price_paise") : map.get("price");
            Object regularRaw = map.containsKey("regular_price_paise") ? map.get("regular_price_paise")
                    : map.containsKey("regular_price") ? map.get("regular_price") : null;
            int days = (int) whole(daysRaw, "days");
            if (days < 1 || days > 3650) throw bad("Option days must be between 1 and 3650.");
            if (!seenDays.add(days)) throw bad("Each option must use a different number of days.");
            long price = whole(priceRaw, "price_paise");
            if (price < MIN_PRICE_PAISE || price > MAX_PRICE_PAISE) throw bad("Price must be between Rs 1 and Rs 10,00,000.");
            long regular = regularRaw == null || String.valueOf(regularRaw).isBlank() ? price : whole(regularRaw, "regular_price_paise");
            if (regular <= 0) regular = price;
            if (regular < price) throw bad("Regular price must be at least the selling price.");
            out.add(new Option(days, price, regular));
        }
        return out;
    }

    private List<Option> parseOptions(String stored) {
        try {
            List<Map<String, Object>> raw = json.readValue(stored == null ? "[]" : stored, new TypeReference<>() { });
            List<Option> out = new ArrayList<>();
            for (Map<String, Object> item : raw) {
                int days = (int) whole(item.get("days"), "days");
                long price = whole(item.get("price_paise") != null ? item.get("price_paise") : item.get("price"), "price_paise");
                Object regularRaw = item.get("regular_price_paise") != null ? item.get("regular_price_paise") : item.get("regular_price");
                long regular = regularRaw == null || String.valueOf(regularRaw).isBlank() ? price : whole(regularRaw, "regular_price_paise");
                if (regular <= 0) regular = price;
                out.add(new Option(days, price, regular));
            }
            return out;
        } catch (Exception ex) {
            return List.of();
        }
    }

    private List<Map<String, Object>> optionsToMaps(List<Option> options) {
        List<Map<String, Object>> out = new ArrayList<>(options.size());
        for (Option option : options) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("days", option.days());
            map.put("price_paise", option.pricePaise());
            map.put("regular_price_paise", option.regularPricePaise());
            out.add(map);
        }
        return out;
    }

    private String optionsJson(List<Option> options) {
        try {
            return json.writeValueAsString(optionsToMaps(options));
        } catch (Exception ex) {
            throw new IllegalStateException("Could not encode plan options.", ex);
        }
    }

    private Map<String, String> storedSettings() {
        Map<String, String> out = new HashMap<>();
        try {
            for (Map<String, Object> row : db.queryForList("SELECT key,value FROM billing_settings")) {
                out.put(String.valueOf(row.get("key")), row.get("value") == null ? "" : String.valueOf(row.get("value")));
            }
        } catch (Exception ignored) { }
        return out;
    }

    private String resolveSetting(Map<String, String> stored, String key, String fallback) {
        if (stored.containsKey(key)) {
            String value = stored.get(key);
            return value == null ? "" : value.trim();
        }
        return fallback == null ? "" : fallback.trim();
    }

    private Map<String, Object> settingsMap() {
        Map<String, String> stored = storedSettings();
        String upiId = resolveSetting(stored, "upi_id", defaultUpiId);
        String payee = resolveSetting(stored, "payee_name", defaultPayeeName);
        if (payee.isBlank()) payee = "Prism";
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("upi_id", upiId);
        out.put("payee_name", payee);
        out.put("enabled", UPI_ID_PATTERN.matcher(upiId).matches());
        out.put("source", stored.containsKey("upi_id") ? "database" : defaultUpiId.isBlank() ? "none" : "property");
        return out;
    }

    private void saveSetting(String key, String value) {
        int updated = db.update("UPDATE billing_settings SET value=? WHERE key=?", value, key);
        if (updated == 0) {
            try {
                db.update("INSERT INTO billing_settings(key,value) VALUES(?,?)", key, value);
            } catch (Exception ex) {
                db.update("UPDATE billing_settings SET value=? WHERE key=?", value, key);
            }
        }
    }

    // ------------------------------------------------------------------
    // Internal helpers: standing, passes, payments
    // ------------------------------------------------------------------

    private Map<String, Object> standing(long userId) {
        String now = Instant.now().toString();
        long activeCount = numLong(db.queryForObject(
                "SELECT COUNT(*) FROM subscriptions WHERE user_id=? AND status='active' AND ends_at>?", Long.class, userId, now));
        String coveredUntil = null;
        try {
            coveredUntil = db.queryForObject(
                    "SELECT MAX(ends_at) FROM subscriptions WHERE user_id=? AND status='active' AND ends_at>?", String.class, userId, now);
        } catch (Exception ignored) { }
        Map<String, Object> current = firstRow(
                "SELECT * FROM subscriptions WHERE user_id=? AND status='active' AND ends_at>? AND (starts_at IS NULL OR starts_at<=?) ORDER BY ends_at DESC,id DESC LIMIT 1",
                userId, now, now);
        if (current == null) {
            current = firstRow("SELECT * FROM subscriptions WHERE user_id=? AND status='active' AND ends_at>? ORDER BY ends_at DESC,id DESC LIMIT 1",
                    userId, now);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        if (current != null) {
            String plan = String.valueOf(current.get("plan"));
            Map<String, String> names = planNames();
            out.put("state", "active");
            out.put("plan", plan);
            out.put("plan_name", names.getOrDefault(plan, capitalize(plan)));
            out.put("starts_at", current.get("starts_at"));
            out.put("ends_at", current.get("ends_at"));
            out.put("covered_until", coveredUntil);
            out.put("active_passes", activeCount);
            return out;
        }
        Map<String, Object> user = firstRow("SELECT COALESCE(self_signup,0) AS self_signup,COALESCE(trial_requests_used,0) AS trial_used FROM access_users WHERE id=?", userId);
        if (user == null) throw new AuthService.AuthException(404, "Account not found.");
        boolean selfSignup = numLong(user.get("self_signup")) == 1;
        if (!selfSignup) {
            out.put("state", "workspace");
            out.put("plan", null);
            out.put("plan_name", null);
            out.put("ends_at", null);
            out.put("covered_until", null);
            return out;
        }
        int used = (int) numLong(user.get("trial_used"));
        int remaining = Math.max(0, trialRequests - used);
        Map<String, Object> trial = new LinkedHashMap<>();
        trial.put("limit", trialRequests);
        trial.put("used", used);
        trial.put("remaining", remaining);
        out.put("state", remaining > 0 ? "trial" : "expired");
        out.put("plan", null);
        out.put("plan_name", null);
        out.put("ends_at", null);
        out.put("covered_until", null);
        out.put("trial", trial);
        return out;
    }

    private List<Map<String, Object>> passes(long userId) {
        Map<String, String> names = planNames();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : db.queryForList(
                "SELECT * FROM subscriptions WHERE user_id=? ORDER BY created_at DESC,id DESC", userId)) {
            out.add(passDto(row, names));
        }
        return out;
    }

    private Map<String, Object> passDto(Map<String, Object> row, Map<String, String> names) {
        Instant now = Instant.now();
        String status = String.valueOf(row.get("status"));
        Instant starts = parseInstant(row.get("starts_at"));
        Instant ends = parseInstant(row.get("ends_at"));
        String state;
        if ("refunded".equals(status)) state = "refunded";
        else if ("revoked".equals(status)) state = "revoked";
        else if ("pending".equals(status)) state = "pending";
        else if ("active".equals(status)) {
            if (ends != null && !ends.isAfter(now)) state = "ended";
            else if (starts != null && starts.isAfter(now)) state = "scheduled";
            else state = "active";
        } else state = status;
        String plan = String.valueOf(row.get("plan"));
        long days = 0;
        if (starts != null && ends != null) days = Math.max(0, Duration.between(starts, ends).toDays());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", numLong(row.get("id")));
        out.put("plan", plan);
        out.put("plan_name", names.getOrDefault(plan, capitalize(plan)));
        out.put("days", days);
        out.put("status", status);
        out.put("state", state);
        out.put("source", row.get("source") == null ? "razorpay" : String.valueOf(row.get("source")));
        out.put("amount_paise", numLong(row.get("amount_paise")));
        out.put("currency", row.get("currency") == null ? currency : String.valueOf(row.get("currency")));
        out.put("starts_at", row.get("starts_at"));
        out.put("ends_at", row.get("ends_at"));
        out.put("payment_id", row.get("payment_id") == null ? null : numLong(row.get("payment_id")));
        out.put("created_at", row.get("created_at"));
        return out;
    }

    private List<Map<String, Object>> openPayments(long userId) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : db.queryForList(
                "SELECT * FROM payments WHERE user_id=? AND status='open' ORDER BY created_at DESC,id DESC LIMIT 20", userId)) {
            out.add(paymentDto(row));
        }
        return out;
    }

    private Map<String, Object> ownedPaymentRow(long userId, long paymentId) {
        Map<String, Object> row = firstRow("SELECT * FROM payments WHERE id=? AND user_id=?", paymentId, userId);
        if (row == null) throw new AuthService.AuthException(404, "Payment not found.");
        return row;
    }

    private Map<String, Object> adminPaymentRow(long paymentId) {
        return firstRow("SELECT p.*,u.name AS user_name,u.email AS user_email,u.username AS user_username "
                + "FROM payments p LEFT JOIN access_users u ON u.id=p.user_id WHERE p.id=?", paymentId);
    }

    private Map<String, Object> paymentDto(Map<String, Object> row) {
        String payee = resolveSetting(storedSettings(), "payee_name", defaultPayeeName);
        if (payee.isBlank()) payee = "Prism";
        long id = numLong(row.get("id"));
        long userId = numLong(row.get("user_id"));
        String ref = String.valueOf(row.get("ref"));
        String planCode = String.valueOf(row.get("plan_code"));
        String planName = String.valueOf(row.get("plan_name"));
        int days = (int) numLong(row.get("days"));
        long base = numLong(row.get("base_paise"));
        long amount = numLong(row.get("amount_paise"));
        String curr = row.get("currency") == null ? currency : String.valueOf(row.get("currency"));
        String status = String.valueOf(row.get("status"));
        String upiId = row.get("upi_id") == null ? "" : String.valueOf(row.get("upi_id"));
        String noteText = "Prism " + planName + " " + days + "d " + ref;
        String upiUri = buildUpiUri(upiId, payee, amount, curr, noteText);

        Map<String, Object> checkout = new LinkedHashMap<>();
        checkout.put("upi_id", upiId);
        checkout.put("payee_name", payee);
        checkout.put("amount_paise", amount);
        checkout.put("amount", formatAmount(amount));
        checkout.put("currency", curr);
        checkout.put("upi_uri", upiUri);
        checkout.put("reference", ref);
        checkout.put("note", noteText);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put("ref", ref);
        out.put("user_id", userId);
        if (row.containsKey("user_name") || row.containsKey("user_email") || row.containsKey("user_username")) {
            out.put("user_name", row.get("user_name"));
            out.put("user_email", row.get("user_email"));
            out.put("user_username", row.get("user_username"));
        }
        out.put("purpose", row.get("purpose") == null ? "subscription" : String.valueOf(row.get("purpose")));
        out.put("plan_code", planCode);
        out.put("plan_name", planName);
        out.put("days", days);
        out.put("base_paise", base);
        out.put("amount_paise", amount);
        out.put("amount", formatAmount(amount));
        out.put("currency", curr);
        out.put("status", status);
        out.put("upi_id", upiId);
        out.put("payee_name", payee);
        out.put("upi_uri", upiUri);
        out.put("upi_ref", row.get("upi_ref"));
        out.put("customer_note", row.get("customer_note"));
        out.put("customer_reported_at", row.get("customer_reported_at"));
        out.put("verified_at", row.get("verified_at"));
        out.put("verified_by", row.get("verified_by"));
        out.put("rejected_at", row.get("rejected_at"));
        out.put("rejection_note", row.get("rejection_note"));
        out.put("refunded_at", row.get("refunded_at"));
        out.put("refund_note", row.get("refund_note"));
        out.put("subscription_id", row.get("subscription_id") == null ? null : numLong(row.get("subscription_id")));
        out.put("created_at", row.get("created_at"));
        out.put("updated_at", row.get("updated_at"));
        out.put("checkout", checkout);
        return out;
    }

    // ------------------------------------------------------------------
    // Internal helpers: misc
    // ------------------------------------------------------------------

    private Instant nextPassStart(long userId, String planCode) {
        String now = Instant.now().toString();
        Map<String, Object> row = firstRow(
                "SELECT ends_at FROM subscriptions WHERE user_id=? AND plan=? AND status='active' AND ends_at>? ORDER BY ends_at DESC LIMIT 1",
                userId, planCode, now);
        Instant current = Instant.now();
        if (row != null) {
            Instant end = parseInstant(row.get("ends_at"));
            if (end != null && end.isAfter(current)) return end;
        }
        return current;
    }

    private String customerKey(long userId) {
        try {
            List<String> keys = db.queryForList("SELECT virtual_key FROM access_users WHERE id=?", String.class, userId);
            return keys.isEmpty() ? null : keys.get(0);
        } catch (Exception ex) {
            return null;
        }
    }

    private Map<String, String> planNames() {
        Map<String, String> out = new HashMap<>();
        try {
            for (Map<String, Object> row : db.queryForList("SELECT code,name FROM billing_plans")) {
                out.put(String.valueOf(row.get("code")), String.valueOf(row.get("name")));
            }
        } catch (Exception ignored) { }
        return out;
    }

    private Map<String, Object> firstRow(String sql, Object... args) {
        List<Map<String, Object>> rows = db.queryForList(sql, args);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private int count(String sql, Object... args) {
        Integer value = db.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private static int safePage(int page) { return Math.max(1, page); }

    private static int safeLimit(int limit, int fallback) {
        int value = limit <= 0 ? fallback : limit;
        return Math.max(1, Math.min(100, value));
    }

    private static Map<String, Object> pagination(int page, int limit, long total) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("page", page);
        out.put("limit", limit);
        out.put("total", total);
        out.put("total_pages", (total + limit - 1) / limit);
        return out;
    }

    private String newRef() {
        for (int attempt = 0; attempt < 5; attempt++) {
            String ref = "PAY-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
            if (count("SELECT COUNT(*) FROM payments WHERE ref=?", ref) == 0) return ref;
        }
        return "PAY-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT);
    }

    private static String buildUpiUri(String upiId, String payee, long amountPaise, String currencyCode, String note) {
        return "upi://pay?pa=" + encode(upiId)
                + "&pn=" + encode(payee)
                + "&am=" + formatAmount(amountPaise)
                + "&cu=" + encode(currencyCode)
                + "&tn=" + encode(note);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String formatAmount(long paise) {
        return BigDecimal.valueOf(paise, 2).toPlainString();
    }

    private static Instant parseInstant(Object value) {
        if (value == null) return null;
        try { return Instant.parse(String.valueOf(value)); }
        catch (Exception ex) { return null; }
    }

    private static String capitalize(String value) {
        if (value == null || value.isBlank()) return "";
        return value.substring(0, 1).toUpperCase(Locale.ROOT) + value.substring(1);
    }

    private String cleanNote(String raw) {
        String note = raw == null ? "" : raw.trim();
        if (note.length() > 500) throw bad("Note must be at most 500 characters.");
        return note.isEmpty() ? null : note;
    }

    private static String text(Map<String, Object> body, String key) {
        Object value = body == null ? null : body.get(key);
        return value == null ? "" : String.valueOf(value);
    }

    private static long whole(Object value, String field) {
        if (value == null) throw bad(field + " is required.");
        try {
            return new BigDecimal(String.valueOf(value).trim()).longValueExact();
        } catch (Exception ex) {
            throw bad(field + " must be a whole number.");
        }
    }

    private static long wholeOr(Map<String, Object> body, String key, long fallback) {
        if (body == null || !body.containsKey(key) || body.get(key) == null || String.valueOf(body.get(key)).isBlank()) return fallback;
        return whole(body.get(key), key);
    }

    private static boolean boolValue(Object value, boolean fallback) {
        if (value == null) return fallback;
        if (value instanceof Boolean b) return b;
        String text = String.valueOf(value).trim().toLowerCase(Locale.ROOT);
        if (text.equals("true") || text.equals("1")) return true;
        if (text.equals("false") || text.equals("0")) return false;
        return fallback;
    }

    private static long numLong(Object value) {
        if (value instanceof Number n) return n.longValue();
        if (value == null) return 0L;
        try { return new BigDecimal(String.valueOf(value)).longValue(); }
        catch (Exception ex) { return 0L; }
    }

    private static String firstNonBlank(String first, String second) {
        return first == null || first.isBlank() ? (second == null ? "" : second) : first;
    }

    private static String rootMessage(Exception ex) {
        Throwable cause = ex;
        while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
        String message = cause.getMessage();
        return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
    }

    private static IllegalArgumentException bad(String message) {
        return new IllegalArgumentException(message);
    }
}
