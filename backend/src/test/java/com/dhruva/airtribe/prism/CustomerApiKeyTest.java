package com.dhruva.airtribe.prism;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A regular customer can mint a key that works directly against the LLM API. */
@SpringBootTest
@AutoConfigureMockMvc
class CustomerApiKeyTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ManagedAccessService managed;
    @Autowired AuthService auth;
    @Autowired PrismService prism;

    private Long createdUserId;

    @AfterEach void cleanUp() {
        if (createdUserId != null) {
            db.update("DELETE FROM admission_counters WHERE key_ref IN (SELECT virtual_key FROM tenant_keys WHERE user_id=?)", createdUserId);
            db.update("DELETE FROM admission_leases WHERE key_ref IN (SELECT virtual_key FROM tenant_keys WHERE user_id=?)", createdUserId);
            db.update("DELETE FROM admission_slots WHERE key_ref IN (SELECT virtual_key FROM tenant_keys WHERE user_id=?)", createdUserId);
            db.update("DELETE FROM quota_allowances WHERE key_ref IN (SELECT virtual_key FROM tenant_keys WHERE user_id=?)", createdUserId);
            db.update("DELETE FROM tenant_keys WHERE user_id=?", createdUserId);
            db.update("DELETE FROM access_users WHERE id=?", createdUserId);
            createdUserId = null;
        }
    }

    @Test void rotatedKeyReplacesTheOldKeyAndIsUsableByTheGateway() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        Map<String, Object> created = managed.createUser(Map.of(
                "name", "Key Tester",
                "username", "key" + suffix,
                "email", "key" + suffix + "@example.test",
                "password", "KeyPass!2026",
                "team", "Self-serve",
                "access_mode", "both"));
        createdUserId = ((Number) created.get("user_id")).longValue();
        String oldKey = String.valueOf(created.get("virtual_key"));
        String token = auth.issueChatToken(createdUserId, "key" + suffix, "Key Tester", "key" + suffix + "@example.test");

        mvc.perform(get("/app/keys").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key").doesNotExist())
                .andExpect(jsonPath("$.quota.concurrent_limit").value(50))
                .andExpect(jsonPath("$.quota.monthly_limit").value(50));

        var rotated = mvc.perform(post("/app/keys/rotate").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key").isNotEmpty())
                .andReturn();
        String newKey = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(rotated.getResponse().getContentAsByteArray()).path("key").asText();
        assertNotEquals(oldKey, newKey);
        assertTrue(newKey.startsWith("prism-sk-"));
        assertEquals("Self-serve", prism.authenticate("Bearer " + newKey).team());
    }
}
