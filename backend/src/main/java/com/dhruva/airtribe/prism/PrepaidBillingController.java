package com.dhruva.airtribe.prism;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/** Customer-facing prepaid UPI pass checkout, UTR submission, and history. */
@RestController
public class PrepaidBillingController {
    private final PrepaidBillingService prepaid;
    private final ManagedAccessService managed;

    public PrepaidBillingController(PrepaidBillingService prepaid, ManagedAccessService managed) {
        this.prepaid = prepaid;
        this.managed = managed;
    }

    @PostMapping("/app/billing/purchase")
    public ResponseEntity<?> purchase(@RequestHeader(value = "Authorization", required = false) String header,
                                      @RequestBody(required = false) Map<String, Object> body) {
        try {
            long userId = managed.requireChatUser(header);
            return ResponseEntity.ok(prepaid.purchase(userId, body == null ? Map.of() : body));
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    @GetMapping("/app/billing/payments")
    public ResponseEntity<?> payments(@RequestHeader(value = "Authorization", required = false) String header,
                                      @RequestParam(defaultValue = "1") int page,
                                      @RequestParam(defaultValue = "20") int limit) {
        try {
            long userId = managed.requireChatUser(header);
            return ResponseEntity.ok(prepaid.payments(userId, page, limit));
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    @GetMapping("/app/billing/payments/{id}")
    public ResponseEntity<?> payment(@RequestHeader(value = "Authorization", required = false) String header,
                                     @PathVariable long id) {
        try {
            long userId = managed.requireChatUser(header);
            return ResponseEntity.ok(prepaid.payment(userId, id));
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    @PostMapping("/app/billing/payments/{id}/checkout")
    public ResponseEntity<?> checkout(@RequestHeader(value = "Authorization", required = false) String header,
                                      @PathVariable long id) {
        try {
            long userId = managed.requireChatUser(header);
            return ResponseEntity.ok(prepaid.checkout(userId, id));
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    @PostMapping("/app/billing/payments/{id}/reported")
    public ResponseEntity<?> reported(@RequestHeader(value = "Authorization", required = false) String header,
                                      @PathVariable long id,
                                      @RequestBody(required = false) Map<String, Object> body) {
        try {
            long userId = managed.requireChatUser(header);
            return ResponseEntity.ok(prepaid.reportPaid(userId, id, body == null ? Map.of() : body));
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    @PostMapping("/app/billing/payments/{id}/utr")
    public ResponseEntity<?> utr(@RequestHeader(value = "Authorization", required = false) String header,
                                 @PathVariable long id,
                                 @RequestBody(required = false) Map<String, Object> body) {
        try {
            long userId = managed.requireChatUser(header);
            return ResponseEntity.ok(prepaid.submitUtr(userId, id, body == null ? Map.of() : body));
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    @PostMapping("/app/billing/payments/{id}/cancel")
    public ResponseEntity<?> cancel(@RequestHeader(value = "Authorization", required = false) String header,
                                    @PathVariable long id) {
        try {
            long userId = managed.requireChatUser(header);
            return ResponseEntity.ok(prepaid.cancelPayment(userId, id));
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    private static ResponseEntity<?> failure(RuntimeException ex) {
        if (ex instanceof AuthService.AuthException auth) {
            return ResponseEntity.status(auth.status()).body(error(auth.getMessage(), null));
        }
        if (ex instanceof PrepaidBillingService.PaymentConflictException) {
            return ResponseEntity.status(409).body(error(ex.getMessage(), "payment_conflict"));
        }
        if (ex instanceof PrepaidBillingService.PaymentUnavailableException) {
            return ResponseEntity.status(503).body(error(ex.getMessage(), "billing_unavailable"));
        }
        if (ex instanceof IllegalArgumentException) {
            return ResponseEntity.badRequest().body(error(ex.getMessage(), null));
        }
        return ResponseEntity.status(500).body(error("Could not process the payment request.", "payment_error"));
    }

    private static Map<String, Object> error(String message, String code) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("message", message);
        if (code != null) detail.put("code", code);
        return Map.of("error", detail);
    }
}
