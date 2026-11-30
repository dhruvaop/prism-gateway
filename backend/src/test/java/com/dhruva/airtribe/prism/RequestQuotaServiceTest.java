package com.dhruva.airtribe.prism;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Customer keys are limited per key, across sessions and across replicas. */
class RequestQuotaServiceTest {
    private SingleConnectionDataSource dataSource;
    private JdbcTemplate db;
    private AdmissionService admission;
    private RequestQuotaService quota;

    @BeforeEach void setUp() {
        dataSource = new SingleConnectionDataSource("jdbc:sqlite::memory:", true);
        db = new JdbcTemplate(dataSource);
        db.execute("CREATE TABLE tenant_keys(virtual_key TEXT PRIMARY KEY, user_id INTEGER)");
        db.update("INSERT INTO tenant_keys(virtual_key,user_id) VALUES(?,?)", "customer-key", 7);
        db.update("INSERT INTO tenant_keys(virtual_key,user_id) VALUES(?,?)", "seeded-key", null);
        admission = new AdmissionService(db, "jdbc:sqlite::memory:");
        ReflectionTestUtils.setField(admission, "maxWaitMs", 50L);
        admission.initialize();
        quota = new RequestQuotaService(db, admission, 50, 50);
    }

    @AfterEach void tearDown() { dataSource.destroy(); }

    private void successfulRequests(int count) {
        for (int i = 0; i < count; i++) {
            RequestQuotaService.Reservation reservation = quota.reserve("customer-key");
            reservation.confirm();
            reservation.close();
        }
    }

    @Test void permitsFiftyConcurrentSlotsAndRejectsTheNextOne() throws Exception {
        RequestQuotaService.Reservation[] held = new RequestQuotaService.Reservation[50];
        for (int i = 0; i < 50; i++) held[i] = quota.reserve("customer-key");
        assertEquals(50, quota.status("customer-key").inFlight());

        assertFalse(quota.tryReserve("customer-key"), "slot 51 must be rejected immediately in this test");
        for (RequestQuotaService.Reservation reservation : held) reservation.close();
        assertEquals(0, quota.status("customer-key").inFlight());
    }

    @Test void rejectsRequestNumberFiftyOneForTheCalendarMonth() {
        successfulRequests(50);
        RequestQuotaService.QuotaStatus status = quota.status("customer-key");
        assertEquals(50, status.used());
        assertEquals(50, status.limit());

        PrismService.GatewayException ex = org.junit.jupiter.api.Assertions.assertThrows(
                PrismService.GatewayException.class, () -> quota.reserve("customer-key"));
        assertEquals(402, ex.status);
        assertEquals("overage_required", ex.type);
    }

    @Test void failedRequestDoesNotConsumeTheMonthlyQuota() {
        RequestQuotaService.Reservation cancelled = quota.reserve("customer-key");
        cancelled.close();
        assertEquals(0, quota.status("customer-key").used());

        successfulRequests(50);
        assertEquals(50, quota.status("customer-key").used());
    }

    @Test void aPaidTopUpRaisesTheMonthlyCapForThatKeyOnly() {
        successfulRequests(50);
        quota.addAllowance("customer-key", 100);

        assertEquals(150, quota.status("customer-key").limit());
        assertEquals(50, quota.status("seeded-key").limit());
        try (RequestQuotaService.Reservation extra = quota.reserve("customer-key")) {
            assertEquals(51, quota.status("customer-key").used());
        }
    }

    @Test void quotaStateIsSharedAcrossServiceInstances() throws Exception {
        RequestQuotaService replicaB = new RequestQuotaService(db, admission, 50, 50);
        try (RequestQuotaService.Reservation first = quota.reserve("customer-key")) {
            assertEquals(1, replicaB.status("customer-key").inFlight());
        }
        CountDownLatch started = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        Future<Boolean> second = pool.submit(() -> {
            started.countDown();
            try (RequestQuotaService.Reservation ignored = replicaB.reserve("customer-key")) { return true; }
        });
        assertTrue(started.await(2, TimeUnit.SECONDS));
        assertTrue(second.get(3, TimeUnit.SECONDS));
        pool.shutdownNow();
    }
}
