package com.dhruva.airtribe.prism;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Google sign-in is server-side: the browser sends only the short-lived ID
 * token, and a verifier abstraction proves it came from Google for this client.
 */
@SpringBootTest(properties = {
        "prism.auth.single-admin=true",
        "prism.auth.admin-email=sole.admin@example.test"
})
@AutoConfigureMockMvc
class GoogleIdentityAuthTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired ManagedAccessService managed;
    @MockBean GoogleIdentityVerifier verifier;

    private final List<String> emails = new ArrayList<>();

    @AfterEach void cleanUp() {
        for (String email : emails) {
            db.update("DELETE FROM admission_counters WHERE key_ref IN (SELECT virtual_key FROM tenant_keys WHERE user_id IN (SELECT id FROM access_users WHERE lower(email)=?))", email);
            db.update("DELETE FROM admission_leases WHERE key_ref IN (SELECT virtual_key FROM tenant_keys WHERE user_id IN (SELECT id FROM access_users WHERE lower(email)=?))", email);
            db.update("DELETE FROM admission_slots WHERE key_ref IN (SELECT virtual_key FROM tenant_keys WHERE user_id IN (SELECT id FROM access_users WHERE lower(email)=?))", email);
            db.update("DELETE FROM quota_allowances WHERE key_ref IN (SELECT virtual_key FROM tenant_keys WHERE user_id IN (SELECT id FROM access_users WHERE lower(email)=?))", email);
            db.update("DELETE FROM overage_topups WHERE user_id IN (SELECT id FROM access_users WHERE lower(email)=?)", email);
            db.update("DELETE FROM tenant_keys WHERE user_id IN (SELECT id FROM access_users WHERE lower(email)=?)", email);
            db.update("DELETE FROM access_users WHERE lower(email)=?", email);
            db.update("DELETE FROM auth_users WHERE lower(email)=?", email);
        }
        emails.clear();
    }

    @Test void onlyTheAllowlistedGoogleIdentityCanBecomeAdmin() throws Exception {
        String subject = "google-admin-" + UUID.randomUUID();
        emails.add("sole.admin@example.test");
        when(verifier.verify(anyString())).thenReturn(new GoogleIdentityVerifier.GoogleIdentity(
                subject, "sole.admin@example.test", "Sole Admin", true));

        mvc.perform(post("/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"credential\":\"valid-admin-token\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value("sole.admin@example.test"))
                .andExpect(jsonPath("$.user.role").value("ADMIN"));

        assertEquals(1, db.queryForObject(
                "SELECT COUNT(*) FROM auth_users WHERE lower(email)=? AND google_sub=?",
                Integer.class, "sole.admin@example.test", subject));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM auth_users WHERE role='ADMIN'", Integer.class));
    }

    @Test void aDifferentGoogleIdentityCannotBecomeAdmin() throws Exception {
        emails.add("someone.else@example.test");
        when(verifier.verify(anyString())).thenReturn(new GoogleIdentityVerifier.GoogleIdentity(
                "other-" + UUID.randomUUID(), "someone.else@example.test", "Someone Else", true));

        mvc.perform(post("/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"credential\":\"valid-but-not-admin\"}"))
                .andExpect(status().isForbidden());
    }

    @Test void googleSignInCannotReenableADisabledAccount() {
        String email = "gdisabled-" + UUID.randomUUID() + "@example.test";
        emails.add(email);
        Map<String, Object> created = managed.createUser(Map.of(
                "name", "Disabled Google User",
                "username", "gdisabled" + UUID.randomUUID().toString().replace("-", "").substring(0, 8),
                "email", email,
                "password", "Password!2026",
                "team", "Self-serve",
                "access_mode", "chat"));
        long userId = ((Number) created.get("user_id")).longValue();
        db.update("UPDATE access_users SET enabled=0 WHERE id=?", userId);

        GoogleIdentityVerifier.GoogleIdentity identity = new GoogleIdentityVerifier.GoogleIdentity(
                "google-disabled-" + UUID.randomUUID(), email, "Disabled Google User", true);
        AuthService.AuthException ex = assertThrows(AuthService.AuthException.class,
                () -> managed.googleSignIn(identity));
        assertEquals(403, ex.status());
        assertEquals(0, db.queryForObject("SELECT enabled FROM access_users WHERE id=?", Integer.class, userId));
    }

    @Test void customerGoogleSignInCreatesOrLinksAChatAccountWithAnApiKey() throws Exception {
        String email = "customer-" + UUID.randomUUID() + "@example.test";
        emails.add(email);
        String subject = "google-customer-" + UUID.randomUUID();
        when(verifier.verify(anyString())).thenReturn(new GoogleIdentityVerifier.GoogleIdentity(
                subject, email, "Google Customer", true));

        var result = mvc.perform(post("/app/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"credential\":\"valid-customer-token\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.email").value(email))
                .andReturn();

        @SuppressWarnings("unchecked")
        Map<String, Object> payload = json.readValue(result.getResponse().getContentAsByteArray(), Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> user = (Map<String, Object>) payload.get("user");
        long userId = ((Number) user.get("id")).longValue();
        assertTrue(userId > 0);
        assertEquals(subject, db.queryForObject("SELECT google_sub FROM access_users WHERE id=?", String.class, userId));
        assertEquals(1, db.queryForObject(
                "SELECT COUNT(*) FROM tenant_keys WHERE user_id=? AND virtual_key LIKE 'prism-sk-%'",
                Integer.class, userId));
    }
}
