package com.dhruva.airtribe.prism;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Per-virtual-key request quota.
 *
 * <p>A customer key gets a bounded number of in-flight slots and a bounded
 * number of successful requests per UTC calendar month. Both counters live in
 * the shared database, so opening another browser or solving a request on
 * another replica cannot raise the limit. Paid top-ups add an allowance to the
 * same key/month row.</p>
 */
@Service
public class RequestQuotaService implements RequestQuotaLookup {
    private final JdbcTemplate db;
    private final AdmissionService admission;
    private final int concurrentLimit;
    private final int monthlyLimit;

    @Autowired
    public RequestQuotaService(JdbcTemplate db,
                               AdmissionService admission,
                               @Value("${prism.quota.concurrent-requests:50}") int concurrentLimit,
                               @Value("${prism.quota.monthly-requests:50}") int monthlyLimit) {
        this.db = db;
        this.admission = admission;
        this.concurrentLimit = Math.max(1, concurrentLimit);
        this.monthlyLimit = Math.max(1, monthlyLimit);
        initialize();
    }

    /** Convenience constructor for isolated tests. */
    public RequestQuotaService(JdbcTemplate db, AdmissionService admission) { this(db, admission, 50, 50); }

    @PostConstruct
    public void initialize() {
        db.execute("CREATE TABLE IF NOT EXISTS quota_allowances(key_ref TEXT NOT NULL, month TEXT NOT NULL, allowance INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(key_ref,month))");
    }

    @Override
    public boolean isCustomerKey(String key) {
        if (key == null || key.isBlank()) return false;
        try {
            Integer owned = db.queryForObject("SELECT COUNT(*) FROM tenant_keys WHERE virtual_key=? AND user_id IS NOT NULL", Integer.class, key);
            return owned != null && owned > 0;
        } catch (Exception ex) {
            return false;
        }
    }

    @Override
    public String currentMonth() { return YearMonth.now(ZoneOffset.UTC).toString(); }

    @Override
    public int concurrentLimit() { return concurrentLimit; }

    @Override
    public QuotaStatus status(String key) {
        String month = currentMonth();
        long bucket = monthBucket(month);
        int allowance = allowance(key, month);
        long used = key == null || key.isBlank() ? 0 : admission.monthlyUsed(key, bucket, month);
        long inFlight = key == null || key.isBlank() ? 0 : admission.inFlightCount(key);
        return new QuotaStatus(monthlyLimit + allowance, (int) used, (int) inFlight, allowance, month);
    }

    /**
     * Claims a concurrent slot and one monthly request. Callers must close the
     * reservation when the request finishes; only confirm() keeps the monthly
     * charge for a successful response.
     */
    @Override
    public Reservation reserve(String key) {
        if (!isCustomerKey(key)) return new Claim(null, null, 0, null);
        String month = currentMonth();
        long bucket = monthBucket(month);
        int limit = monthlyLimit + allowance(key, month);
        // Fail fast on a spent monthly cap instead of waiting for a concurrent
        // slot. The atomic reserveMonthly below remains the race-safe guard.
        if (admission.monthlyUsed(key, bucket, month) >= limit) throw overage();
        Runnable slot = admission.acquireSlot(key, concurrentLimit);
        try {
            if (!admission.reserveMonthly(key, limit, bucket, month)) throw overage();
            return new Claim(admission, key, bucket, slot);
        } catch (RuntimeException ex) {
            slot.run();
            throw ex;
        }
    }

    private static PrismService.GatewayException overage() {
        return new PrismService.GatewayException(402, "overage_required",
                "Monthly request limit reached. Buy extra requests to continue.");
    }

    /** Non-blocking variant used by tests and status probes. */
    public boolean tryReserve(String key) {
        try (Reservation ignored = reserve(key)) { return true; }
        catch (PrismService.GatewayException ex) {
            if (ex.type.equals("overage_required") || ex.type.equals("capacity_exceeded")) return false;
            throw ex;
        }
    }

    /** Adds paid requests to this key's allowance for the current UTC month. */
    @Override
    public void addAllowance(String key, int requests) {
        if (key == null || key.isBlank() || requests <= 0) return;
        String month = currentMonth();
        db.update("INSERT INTO quota_allowances(key_ref,month,allowance) VALUES(?,?,?) "
                        + "ON CONFLICT(key_ref,month) DO UPDATE SET allowance=quota_allowances.allowance+excluded.allowance",
                key, month, requests);
    }

    /** Claws back unused paid requests when a pass is refunded or revoked. */
    @Override
    public void removeAllowance(String key, int requests) {
        if (key == null || key.isBlank() || requests <= 0) return;
        db.update("UPDATE quota_allowances SET allowance=MAX(0, allowance-?) WHERE key_ref=? AND month=?",
                requests, key, currentMonth());
    }

    private int allowance(String key, String month) {
        if (key == null || key.isBlank()) return 0;
        try {
            Integer value = db.queryForObject("SELECT allowance FROM quota_allowances WHERE key_ref=? AND month=?", Integer.class, key, month);
            return value == null ? 0 : value;
        } catch (Exception ex) {
            return 0;
        }
    }

    private static long monthBucket(String month) { return Long.parseLong(month.replace("-", "")); }

    /** A reserved request; idempotent so finally blocks can always call close(). */
    private static final class Claim implements Reservation {
        private final AdmissionService admission;
        private final String key;
        private final long bucket;
        private final Runnable releaseSlot;
        private final AtomicBoolean closed = new AtomicBoolean();
        private volatile boolean confirmed;

        private Claim(AdmissionService admission, String key, long bucket, Runnable releaseSlot) {
            this.admission = admission;
            this.key = key;
            this.bucket = bucket;
            this.releaseSlot = releaseSlot;
        }

        @Override public void confirm() { confirmed = true; }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) return;
            if (releaseSlot == null) return;
            if (!confirmed && admission != null) admission.releaseMonthly(key, bucket);
            releaseSlot.run();
        }
    }
}
