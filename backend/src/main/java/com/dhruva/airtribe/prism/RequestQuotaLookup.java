package com.dhruva.airtribe.prism;

/**
 * Narrow customer request-quota contract used by gateway transports.
 *
 * <p>Keeping this as an interface lets controllers depend on quota policy
 * without depending on the JDBC-backed implementation (ISP/DIP).</p>
 */
public interface RequestQuotaLookup {
    boolean isCustomerKey(String key);
    String currentMonth();
    int concurrentLimit();
    QuotaStatus status(String key);
    Reservation reserve(String key);
    void addAllowance(String key, int requests);
    void removeAllowance(String key, int requests);

    record QuotaStatus(int limit, int used, int inFlight, int allowance, String month) {
        public boolean exhausted() { return used >= limit; }
    }

    /** A claimed request slot; callers must close it, and confirm only success. */
    interface Reservation extends AutoCloseable {
        void confirm();
        @Override void close();
    }
}
