package com.dhruva.airtribe.prism;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Admission state shared by every gateway replica.
 *
 * <p>RPM windows, TPM windows, budget leases, request slots and monthly quotas
 * are claimed with atomic SQL against the shared database. A fixed window or
 * explicit slot row means a claim is safe regardless of how many processes race,
 * so limits are per virtual key rather than per browser session or per replica.
 */
@Service
public final class AdmissionService {
    private static final long WINDOW_MILLIS = 60_000;
    private static final String MONTHLY_KIND = "monthly_request";

    private final JdbcTemplate db;
    private final DatabaseDialect.Kind dialect;

    @Value("${prism.admission.reset-on-start:false}") private boolean resetOnStart;
    // Defaults keep manually constructed instances (unit tests, embedders) safe
    // even when Spring injection is not available.
    @Value("${prism.admission.lease-timeout-ms:120000}") private long leaseTimeoutMs = 120_000;
    @Value("${prism.admission.max-wait-ms:30000}") private long maxWaitMs = 30_000;
    @Value("${prism.quota.slot-timeout-ms:600000}") private long slotTimeoutMs = 600_000;

    public AdmissionService(JdbcTemplate db, @Value("${spring.datasource.url}") String databaseUrl) {
        this.db = db;
        this.dialect = DatabaseDialect.detect(databaseUrl);
    }

    @PostConstruct
    public void initialize() {
        db.execute("CREATE TABLE IF NOT EXISTS admission_counters(key_ref TEXT NOT NULL, kind TEXT NOT NULL, window_start BIGINT NOT NULL, used BIGINT NOT NULL DEFAULT 0, PRIMARY KEY(key_ref,kind,window_start))");
        db.execute("CREATE TABLE IF NOT EXISTS admission_leases(key_ref TEXT PRIMARY KEY, owner TEXT NOT NULL, expires_at BIGINT NOT NULL)");
        db.execute("CREATE TABLE IF NOT EXISTS admission_slots(key_ref TEXT NOT NULL, slot_no INTEGER NOT NULL, owner TEXT NOT NULL, expires_at BIGINT NOT NULL, PRIMARY KEY(key_ref,slot_no))");
        db.execute("CREATE INDEX IF NOT EXISTS admission_counters_window_idx ON admission_counters(kind,window_start)");
        db.execute("CREATE INDEX IF NOT EXISTS admission_slots_key_idx ON admission_slots(key_ref,expires_at)");
        if (resetOnStart) {
            if (dialect != DatabaseDialect.Kind.SQLITE)
                throw new IllegalStateException("prism.admission.reset-on-start=true is only allowed for an isolated SQLite test database; shared PostgreSQL admission state must not be wiped on boot");
            reset();
        }
    }

    /** Test/maintenance helper: clears all in-flight admission state. */
    public void reset() {
        db.update("DELETE FROM admission_counters");
        db.update("DELETE FROM admission_leases");
        db.update("DELETE FROM admission_slots");
    }

    private long bucket() { return System.currentTimeMillis() / WINDOW_MILLIS; }

    /** Atomically claims one request in the current 60-second window. */
    public boolean claimRequest(String key, int rpm) {
        if (rpm <= 0) return true;
        long window = bucket();
        String sql = "INSERT INTO admission_counters(key_ref,kind,window_start,used) VALUES(?,?,?,1) "
                + "ON CONFLICT(key_ref,kind,window_start) DO UPDATE SET used=admission_counters.used+1 WHERE admission_counters.used<?";
        boolean admitted = db.update(sql, key, "rpm", window, rpm) > 0;
        prune(window);
        return admitted;
    }

    /** Requests admitted in the current window, counted across all replicas. */
    public long requestsUsed(String key) {
        Long used = db.queryForObject("SELECT COALESCE(SUM(used),0) FROM admission_counters WHERE key_ref=? AND kind='rpm' AND window_start=?", Long.class, key, bucket());
        return used == null ? 0 : used;
    }

    /** Tokens already recorded in the shared TPM window. */
    public long tokensUsed(String key) {
        Long used = db.queryForObject("SELECT COALESCE(SUM(used),0) FROM admission_counters WHERE key_ref=? AND kind='tpm' AND window_start=?", Long.class, key, bucket());
        return used == null ? 0 : used;
    }

    /** Atomically adds completed token usage to the shared TPM window. */
    public void recordTokens(String key, int tokens) {
        if (key == null || tokens <= 0) return;
        long window = bucket();
        db.update("INSERT INTO admission_counters(key_ref,kind,window_start,used) VALUES(?,?,?,?) "
                        + "ON CONFLICT(key_ref,kind,window_start) DO UPDATE SET used=admission_counters.used+excluded.used",
                key, "tpm", window, tokens);
        prune(window);
    }

    private void prune(long window) {
        db.update("DELETE FROM admission_counters WHERE kind IN ('rpm','tpm') AND window_start<?", window - 1);
    }

    /**
     * Acquires the per-key budget lease. Only one replica can hold it, so the
     * spend check, upstream call and usage write form one serializable unit.
     * This is kept for seeded/demo keys; customer keys use capacity-N slots.
     */
    public Runnable acquire(String key) {
        String owner = UUID.randomUUID().toString();
        long deadline = System.currentTimeMillis() + maxWaitMs;
        while (true) {
            long now = System.currentTimeMillis();
            int inserted = db.update(
                    "INSERT INTO admission_leases(key_ref,owner,expires_at) VALUES(?,?,?) "
                            + "ON CONFLICT(key_ref) DO UPDATE SET owner=excluded.owner, expires_at=excluded.expires_at "
                            + "WHERE admission_leases.expires_at < ?",
                    key, owner, now + leaseTimeoutMs, now);
            if (inserted > 0) {
                return () -> db.update("DELETE FROM admission_leases WHERE key_ref=? AND owner=?", key, owner);
            }
            if (System.currentTimeMillis() >= deadline) {
                throw new PrismService.GatewayException(503, "request_interrupted", "Timed out waiting for this key's budget lease");
            }
            try { Thread.sleep(20); } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new PrismService.GatewayException(503, "request_interrupted", "Request interrupted while waiting for budget accounting");
            }
        }
    }

    /**
     * Claims one of N concurrent request slots for a key. Each slot is a unique
     * row, so the conditional upsert is race-safe across replicas. Stale slots
     * are stolen only after their timeout, which prevents a crashed request
     * from holding capacity forever.
     */
    public Runnable acquireSlot(String key, int capacity) {
        int slots = Math.max(1, capacity);
        String owner = UUID.randomUUID().toString();
        long deadline = System.currentTimeMillis() + maxWaitMs;
        while (true) {
            long now = System.currentTimeMillis();
            int start = ThreadLocalRandom.current().nextInt(slots);
            for (int i = 0; i < slots; i++) {
                int slot = (start + i) % slots;
                int inserted = db.update(
                        "INSERT INTO admission_slots(key_ref,slot_no,owner,expires_at) VALUES(?,?,?,?) "
                                + "ON CONFLICT(key_ref,slot_no) DO UPDATE SET owner=excluded.owner, expires_at=excluded.expires_at "
                                + "WHERE admission_slots.expires_at < ?",
                        key, slot, owner, now + slotTimeoutMs, now);
                if (inserted > 0) {
                    return () -> db.update("DELETE FROM admission_slots WHERE key_ref=? AND slot_no=? AND owner=?", key, slot, owner);
                }
            }
            if (System.currentTimeMillis() >= deadline) {
                throw new PrismService.GatewayException(503, "capacity_exceeded", "Too many concurrent requests for this key.");
            }
            try { Thread.sleep(10); } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new PrismService.GatewayException(503, "request_interrupted", "Request interrupted while waiting for a request slot");
            }
        }
    }

    /** Live in-flight slots for this key, shared by every replica. */
    public long inFlightCount(String key) {
        Long used = db.queryForObject("SELECT COUNT(*) FROM admission_slots WHERE key_ref=? AND expires_at>?", Long.class, key, System.currentTimeMillis());
        return used == null ? 0 : used;
    }

    /** Successful monthly requests recorded for this key, seeded from usage history. */
    public long monthlyUsed(String key, long bucket, String monthLabel) {
        seedMonthly(key, bucket, monthLabel);
        Long used = db.queryForObject("SELECT COALESCE(SUM(used),0) FROM admission_counters WHERE key_ref=? AND kind=? AND window_start=?",
                Long.class, key, MONTHLY_KIND, bucket);
        return used == null ? 0 : used;
    }

    private void seedMonthly(String key, long bucket, String monthLabel) {
        try {
            db.update("INSERT INTO admission_counters(key_ref,kind,window_start,used) "
                            + "SELECT ?,?,?,COALESCE((SELECT requests FROM usage_monthly WHERE virtual_key=? AND month=?),0) "
                            + "WHERE NOT EXISTS(SELECT 1 FROM admission_counters WHERE key_ref=? AND kind=? AND window_start=?)",
                    key, MONTHLY_KIND, bucket, key, monthLabel, key, MONTHLY_KIND, bucket);
        } catch (Exception ex) {
            // Isolated unit databases may not create usage_monthly. The
            // counter is still usable; production always has the table.
            db.update("INSERT INTO admission_counters(key_ref,kind,window_start,used) VALUES(?,?,?,0) "
                            + "ON CONFLICT(key_ref,kind,window_start) DO NOTHING",
                    key, MONTHLY_KIND, bucket);
        }
    }

    /** Atomically reserves one monthly request; returns false at the cap. */
    public boolean reserveMonthly(String key, int limit, long bucket, String monthLabel) {
        seedMonthly(key, bucket, monthLabel);
        int updated = db.update("UPDATE admission_counters SET used=used+1 "
                        + "WHERE key_ref=? AND kind=? AND window_start=? AND used<?",
                key, MONTHLY_KIND, bucket, Math.max(0, limit));
        if (updated > 0) pruneMonthly(bucket);
        return updated > 0;
    }

    /** Releases a reservation that did not result in a successful request. */
    public void releaseMonthly(String key, long bucket) {
        db.update("UPDATE admission_counters SET used=CASE WHEN used>0 THEN used-1 ELSE 0 END "
                        + "WHERE key_ref=? AND kind=? AND window_start=?",
                key, MONTHLY_KIND, bucket);
    }

    private void pruneMonthly(long bucket) {
        db.update("DELETE FROM admission_counters WHERE kind=? AND window_start<?", MONTHLY_KIND, bucket);
    }
}
