package com.dhruva.airtribe.prism;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class GatewayApiTest {
    @Autowired MockMvc mvc;
    @Autowired PrismService prism;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired JwtTokenService tokens;

    private String adminToken() {
        return tokens.issue(new AuthUser("test-bootstrap-admin", "Bootstrap Admin", "bootstrap@example.test", "ADMIN"));
    }

    private MvcResult chat(String key,String body)throws Exception{
        MockHttpServletRequestBuilder request=post("/v1/chat/completions").contentType(MediaType.APPLICATION_JSON).content(body);
        if(key!=null)request.header("Authorization","Bearer "+key);
        MvcResult result=mvc.perform(request).andReturn();
        return result.getRequest().isAsyncStarted()?mvc.perform(asyncDispatch(result)).andReturn():result;
    }
    private void assertError(MvcResult result,int status,String type)throws Exception{
        org.junit.jupiter.api.Assertions.assertEquals(status,result.getResponse().getStatus());
        org.junit.jupiter.api.Assertions.assertEquals(type,json.readTree(result.getResponse().getContentAsByteArray()).path("error").path("type").asText());
    }

    @Test void invalidVirtualKeyHasDistinctOpenAiError() throws Exception {
        assertError(chat("invalid","{\"model\":\"fast\",\"messages\":[{\"role\":\"user\",\"content\":\"hello\"}]}"),401,"authentication_error");
    }
    @Test void missingVirtualKeyIsRejected() throws Exception {
        assertError(chat(null,"{\"model\":\"fast\",\"messages\":[{\"role\":\"user\",\"content\":\"hello\"}]}"),401,"authentication_error");
    }
    @Test void modelAllowlistIsEnforcedBeforeProviderCall() throws Exception {
        assertError(chat("prism-sk-search-1a2b3c","{\"model\":\"smart\",\"messages\":[{\"role\":\"user\",\"content\":\"hello\"}]}"),403,"model_not_allowed");
    }
    @Test void unknownAliasReturnsClearNotFoundError() throws Exception {
        assertError(chat("prism-sk-search-1a2b3c","{\"model\":\"not-a-model\",\"messages\":[{\"role\":\"user\",\"content\":\"hello\"}]}"),404,"not_found_error");
    }
    @Test void classifierHandlesShortHardAndLongTrivialTraps() {
        org.junit.jupiter.api.Assertions.assertTrue(prism.autoRoute("Prove that the square root of 2 is irrational.").startsWith("smart|"));
        org.junit.jupiter.api.Assertions.assertTrue(prism.autoRoute("Here is our on-call roster: Monday Priya, Tuesday Chen, Wednesday Amara, Thursday Diego, Friday Fatima, Saturday Lukas, Sunday Mei, next Monday Tom, next Tuesday Sara. Who is on call this Thursday?").startsWith("fast|"));
    }
    @Test void overviewAndEvalApisAreAvailable() throws Exception {
        String email="admin-"+java.util.UUID.randomUUID()+"@example.com";
        String username="admin-"+java.util.UUID.randomUUID().toString().substring(0,8);
        MvcResult signup=mvc.perform(post("/auth/signup").header("Authorization","Bearer "+adminToken()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of("name","Test Admin","email",email,"username",username,"password","correct horse battery")))).andExpect(status().isCreated()).andReturn();
        String token=json.readTree(signup.getResponse().getContentAsByteArray()).path("token").asText();
        mvc.perform(get("/admin/overview").header("Authorization","Bearer "+token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.active_keys").value(org.hamcrest.Matchers.greaterThanOrEqualTo(4)));
        mvc.perform(get("/admin/router/eval").header("Authorization","Bearer "+token)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(20)).andExpect(jsonPath("$.accuracy").value(org.hamcrest.Matchers.greaterThanOrEqualTo(0.9)));
    }
    @Test void signupAndSigninPersistAccountAndProtectAdminApis() throws Exception {
        String email="signin-"+java.util.UUID.randomUUID()+"@example.com";
        String username="signin-"+java.util.UUID.randomUUID().toString().substring(0,8);
        String signupBody=json.writeValueAsString(java.util.Map.of("name","API User","email",email,"username",username,"password","correct horse battery"));
        mvc.perform(post("/auth/signup").header("Authorization","Bearer "+adminToken()).contentType(MediaType.APPLICATION_JSON).content(signupBody)).andExpect(status().isCreated());
        MvcResult login=mvc.perform(post("/auth/signin").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of("email",email,"password","correct horse battery")))).andExpect(status().isOk()).andExpect(jsonPath("$.token").isNotEmpty()).andReturn();
        String token=json.readTree(login.getResponse().getContentAsByteArray()).path("token").asText();
        mvc.perform(get("/admin/overview")).andExpect(status().isUnauthorized());
        mvc.perform(get("/admin/overview").header("Authorization","Bearer "+token)).andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM auth_users WHERE email=?",Integer.class,email));
    }
    @Test void adminCorsPreflightIsAllowedWithoutJwt() throws Exception {
        mvc.perform(options("/admin/overview").header("Origin","http://localhost:5173").header("Access-Control-Request-Method","GET").header("Access-Control-Request-Headers","authorization"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin","http://localhost:5173"));
    }
    @Test void seededTenantsAreStoredInThePersistentDatabase() {
        // Other tests may create customer keys; assert the durable seed set is
        // present instead of assuming this test owns the whole table.
        for (String key : java.util.List.of(
                "prism-sk-search-1a2b3c",
                "prism-sk-research-4d5e6f",
                "prism-sk-free-7g8h9i",
                "prism-sk-budget-demo-0j1k2l")) {
            org.junit.jupiter.api.Assertions.assertEquals(1,
                    db.queryForObject("SELECT COUNT(*) FROM tenant_keys WHERE virtual_key=?", Integer.class, key));
        }
        org.junit.jupiter.api.Assertions.assertEquals("search", db.queryForObject("SELECT team FROM tenant_keys WHERE virtual_key=?", String.class, "prism-sk-search-1a2b3c"));
    }
    @Test void malformedEmptyMessagesReturn400() throws Exception {
        assertError(chat("prism-sk-research-4d5e6f","{\"model\":\"fast\",\"messages\":[]}"),400,"invalid_request_error");
    }
    @Test void exhaustedBudgetHasDistinctError() throws Exception {
        db.update("INSERT INTO usage_monthly(virtual_key,month,team,requests,prompt_tokens,completion_tokens,cost_usd,cache_hits) VALUES(?,?,?,0,0,0,?,0) ON CONFLICT(virtual_key,month) DO UPDATE SET cost_usd=excluded.cost_usd", "prism-sk-budget-demo-0j1k2l",YearMonth.now(ZoneOffset.UTC).toString(),"budget-demo",0.00001);
        assertError(chat("prism-sk-budget-demo-0j1k2l","{\"model\":\"fast\",\"messages\":[{\"role\":\"user\",\"content\":\"hello\"}]}"),429,"budget_exceeded");
    }
    @Test void zeroPricedRouteCannotBypassAFiniteBudget() throws Exception {
        String key="prism-sk-budget-demo-0j1k2l";
        String month=YearMonth.now(ZoneOffset.UTC).toString();
        db.update("INSERT INTO usage_monthly(virtual_key,month,team,requests,prompt_tokens,completion_tokens,cost_usd,cache_hits) VALUES(?,?,?,1,0,0,0,0) ON CONFLICT(virtual_key,month) DO UPDATE SET requests=1,cost_usd=0", key,month,"budget-demo");
        try {
            // The selected free route records $0, but the request still consumes
            // the finite budget quota unit and must be rejected.
            assertError(chat(key,"{\"model\":\"fast\",\"messages\":[{\"role\":\"user\",\"content\":\"hello\"}]}"),429,"budget_exceeded");
        } finally {
            db.update("UPDATE usage_monthly SET requests=0,cost_usd=0 WHERE virtual_key=? AND month=?",key,month);
        }
    }
}
