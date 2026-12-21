package com.dhruva.airtribe.prism;

import java.util.Map;

/** Customer-facing overage checkout, isolated from subscription billing (ISP). */
public interface OverageTopUpService {
    Map<String, Object> status(long userId);
    Map<String, Object> createOrder(long userId);
    Map<String, Object> verifyPayment(long userId, Map<String, Object> body);
    void activateFromWebhook(String orderId, String paymentId, long amountPaise);

    /** Backwards-compatible callers that do not have the paid amount. */
    default void activateFromWebhook(String orderId, String paymentId) {
        activateFromWebhook(orderId, paymentId, -1L);
    }
}
