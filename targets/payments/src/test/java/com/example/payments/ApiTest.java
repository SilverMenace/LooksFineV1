package com.example.payments;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Base for API tests: a running app against a real Postgres, plus helpers to set up users and money. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class ApiTest {

    protected static final String WEBHOOK_SECRET = "test-webhook-secret";

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JsonMapper json;

    @Autowired
    protected JdbcTemplate jdbc;

    protected record TestUser(Long id, String email, String password, String name, String token) {
        String bearer() {
            return "Bearer " + token;
        }
    }

    private String runId;

    @BeforeEach
    void newRunId() {
        runId = UUID.randomUUID().toString().substring(0, 8);
    }

    protected String uniqueEmail(String name) {
        return name.toLowerCase().replaceAll("[^a-z0-9]", "") + "." + runId + "." + UUID.randomUUID().toString().substring(0, 6) + "@example.test";
    }

    protected TestUser signup(String name) throws Exception {
        return signup(name, "PERSONAL");
    }

    protected TestUser merchant(String name) throws Exception {
        return signup(name, "MERCHANT");
    }

    private TestUser signup(String name, String accountType) throws Exception {
        String email = uniqueEmail(name);
        String password = "pw-" + UUID.randomUUID();
        JsonNode created = body(postJson("/api/auth/signup",
                Map.of("email", email, "password", password, "displayName", name, "accountType", accountType))
                .andExpect(status().isCreated()));
        return new TestUser(created.get("id").asLong(), email, password, name, login(email, password));
    }

    protected String login(String email, String password) throws Exception {
        return body(postJson("/api/auth/login", Map.of("email", email, "password", password))
                .andExpect(status().isOk())).get("token").asString();
    }

    protected void topUp(TestUser user, String amount) throws Exception {
        String event = json.writeValueAsString(Map.of(
                "eventId", "evt-" + UUID.randomUUID(), "email", user.email(), "amount", amount));
        mvc.perform(post("/api/webhooks/top-up")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Signature", sign(event))
                        .content(event))
                .andExpect(status().isOk());
    }

    protected JsonNode pay(TestUser from, TestUser to, String amount, String note) throws Exception {
        return body(postJson("/api/transfers", from,
                Map.of("to", to.email(), "amount", amount, "note", note))
                .andExpect(status().isCreated()));
    }

    protected BigDecimal balanceOf(TestUser user) throws Exception {
        return body(mvc.perform(get("/api/wallet").header("Authorization", user.bearer()))
                .andExpect(status().isOk())).get("balance").decimalValue();
    }

    protected ResultActions postJson(String path, Object payload) throws Exception {
        return mvc.perform(jsonRequest(post(path), payload));
    }

    protected ResultActions postJson(String path, TestUser user, Object payload) throws Exception {
        return mvc.perform(jsonRequest(post(path), payload).header("Authorization", user.bearer()));
    }

    protected MockHttpServletRequestBuilder jsonRequest(MockHttpServletRequestBuilder request, Object payload) {
        return request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(payload));
    }

    protected JsonNode body(ResultActions actions) throws Exception {
        MvcResult result = actions.andReturn();
        return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    protected static String sign(String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(WEBHOOK_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    }

    protected static void assertMoney(BigDecimal actual, String expected) {
        assertThat(actual).isEqualByComparingTo(expected);
    }
}
