package com.dhruva.airtribe.prism;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/** Admin prepaid UPI billing: plans, UPI settings, payments, and pass grants. */
@RestController
public class AdminPrepaidBillingController {
    private final PrepaidBillingService prepaid;
    private final HttpServletRequest request;

    public AdminPrepaidBillingController(PrepaidBillingService prepaid, HttpServletRequest request) {
        this.prepaid = prepaid;
        this.request = request;
    }

    // ---- Plans ----

    @GetMapping("/admin/billing/plans")
    public Map<String, Object> plans() {
        return Map.of("plans", prepaid.listPlans());
    }

    @PostMapping("/admin/billing/plans")
    public ResponseEntity<?> createPlan(@RequestBody(required = false) Map<String, Object> body) {
        try {
            return ResponseEntity.status(201).body(Map.of("plan", prepaid.createPlan(body == null ? Map.of() : body)));
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    @PutMapping("/admin/billing/plans/{id}")
    public ResponseEntity<?> updatePlan(@PathVariable long id, @RequestBody(required = false) Map<String, Object> body) {
        try {
            return ResponseEntity.ok(Map.of("plan", prepaid.updatePlan(id, body == null ? Map.of() : body)));
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    @PatchMapping("/admin/billing/plans/{id}")
    public ResponseEntity<?> patchPlan(@PathVariable long id, @RequestBody(required = false) Map<String, Object> body) {
        return updatePlan(id, body);
    }

    @DeleteMapping("/admin/billing/plans/{id}")
    public ResponseEntity<?> deletePlan(@PathVariable long id) {
        try {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("plan", prepaid.deletePlan(id));
            out.put("deleted", true);
            return ResponseEntity.ok(out);
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    // ---- UPI settings ----

    @GetMapping("/admin/billing/settings")
    public Map<String, Object> settings() {
        return prepaid.settings();
    }

    @PutMapping("/admin/billing/settings")
    public ResponseEntity<?> updateSettings(@RequestBody(required = false) Map<String, Object> body) {
        try {
            return ResponseEntity.ok(prepaid.updateSettings(body == null ? Map.of() : body));
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    // ---- Payments ----

    @GetMapping("/admin/payments")
    public ResponseEntity<?> payments(@RequestParam(required = false) String status,
                                      @RequestParam(required = false) String q,
                                      @RequestParam(required = false) String query,
                                      @RequestParam(defaultValue = "1") int page,
                                      @RequestParam(defaultValue = "20") int limit) {
        try {
            String search = q == null || q.isBlank() ? query : q;
            return ResponseEntity.ok(prepaid.adminPayments(status, search, page, limit));
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    @GetMapping("/admin/payments/{id}")
    public ResponseEntity<?> payment(@PathVariable long id) {
        try {
            return ResponseEntity.ok(prepaid.adminPayment(id));
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    @PostMapping("/admin/payments/{id}/approve")
    public ResponseEntity<?> approve(@PathVariable long id, @RequestBody(required = false) Map<String, Object> body) {
        try {
            String verifiedBy = (String) request.getAttribute(JwtAdminInterceptor.ADMIN_IDENTITY);
            return ResponseEntity.ok(prepaid.approvePayment(id, body == null ? Map.of() : body, verifiedBy));
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    @PostMapping("/admin/payments/{id}/reject")
    public ResponseEntity<?> reject(@PathVariable long id, @RequestBody(required = false) Map<String, Object> body) {
        try {
            return ResponseEntity.ok(prepaid.rejectPayment(id, body == null ? Map.of() : body));
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    @PostMapping("/admin/payments/{id}/refund")
    public ResponseEntity<?> refund(@PathVariable long id, @RequestBody(required = false) Map<String, Object> body) {
        try {
            return ResponseEntity.ok(prepaid.refundPayment(id, body == null ? Map.of() : body));
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    // ---- Customer billing / passes ----

    @GetMapping("/admin/billing/users/{userId}")
    public ResponseEntity<?> userBilling(@PathVariable long userId) {
        try {
            return ResponseEntity.ok(prepaid.adminUserBilling(userId));
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    @PostMapping("/admin/billing/users/{userId}/grant")
    public ResponseEntity<?> grant(@PathVariable long userId, @RequestBody(required = false) Map<String, Object> body) {
        try {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("pass", prepaid.grantPass(userId, body == null ? Map.of() : body));
            out.put("billing", prepaid.adminUserBilling(userId));
            return ResponseEntity.ok(out);
        } catch (RuntimeException ex) {
            return failure(ex);
        }
    }

    @PostMapping("/admin/billing/subscriptions/{id}/revoke")
    public ResponseEntity<?> revoke(@PathVariable long id) {
        try {
            return ResponseEntity.ok(Map.of("pass", prepaid.revokePass(id)));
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
        return ResponseEntity.status(500).body(error("Could not process the billing request.", "billing_error"));
    }

    private static Map<String, Object> error(String message, String code) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("message", message);
        if (code != null) detail.put("code", code);
        return Map.of("error", detail);
    }
}
