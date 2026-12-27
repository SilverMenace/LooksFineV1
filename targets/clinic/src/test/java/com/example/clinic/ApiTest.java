package com.example.clinic;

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
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Base for API tests: a running app against a real Postgres, plus helpers to set up people, slots and credit. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class ApiTest {

    protected static final String WEBHOOK_SECRET = "test-webhook-secret";
    protected static final String ADMIN_EMAIL = "admin@clinic.test";
    protected static final String ADMIN_PASSWORD = "admin-password-for-tests";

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

    protected TestUser patient(String name) throws Exception {
        String email = uniqueEmail(name);
        String password = "pw-" + UUID.randomUUID();
        JsonNode created = body(postJson("/api/auth/signup",
                Map.of("email", email, "password", password, "displayName", name))
                .andExpect(status().isCreated()));
        return new TestUser(created.get("id").asLong(), email, password, name, login(email, password));
    }

    /** Doctor accounts only come from an admin, so this goes through the admin API. */
    protected TestUser doctor(String name) throws Exception {
        String email = uniqueEmail(name);
        String password = "pw-" + UUID.randomUUID();
        JsonNode created = body(mvc.perform(jsonRequest(post("/api/admin/doctors"),
                        Map.of("email", email, "password", password, "displayName", name, "specialty", "General practice"))
                        .header("Authorization", adminBearer()))
                .andExpect(status().isCreated()));
        return new TestUser(created.get("id").asLong(), email, password, name, login(email, password));
    }

    protected String adminBearer() throws Exception {
        return "Bearer " + login(ADMIN_EMAIL, ADMIN_PASSWORD);
    }

    protected String login(String email, String password) throws Exception {
        return body(postJson("/api/auth/login", Map.of("email", email, "password", password))
                .andExpect(status().isOk())).get("token").asString();
    }

    protected void topUp(TestUser patient, String amount) throws Exception {
        String event = json.writeValueAsString(Map.of(
                "eventId", "evt-" + UUID.randomUUID(), "email", patient.email(), "amount", amount));
        mvc.perform(post("/api/webhooks/top-up")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Signature", sign(event))
                        .content(event))
                .andExpect(status().isOk());
    }

    protected BigDecimal creditOf(TestUser patient) throws Exception {
        return body(mvc.perform(get("/api/credit").header("Authorization", patient.bearer()))
                .andExpect(status().isOk())).get("balance").decimalValue();
    }

    /** A 30 minute slot for one patient, two days from now. */
    protected JsonNode publishSlot(TestUser doctor, String fee) throws Exception {
        return publishSlot(doctor, Instant.now().plus(Duration.ofDays(2)), 30, 1, fee);
    }

    protected JsonNode publishSlot(TestUser doctor, Instant startsAt, int durationMinutes, int capacity, String fee)
            throws Exception {
        return body(slotRequest(doctor, startsAt, durationMinutes, capacity, fee).andExpect(status().isCreated()));
    }

    protected ResultActions slotRequest(TestUser doctor, Instant startsAt, int durationMinutes, int capacity, String fee)
            throws Exception {
        return postJson("/api/slots", doctor, Map.of(
                "startsAt", startsAt.truncatedTo(ChronoUnit.SECONDS).toString(),
                "durationMinutes", durationMinutes,
                "capacity", capacity,
                "fee", fee));
    }

    protected List<Long> upcomingSlotIds(TestUser viewer, TestUser doctor) throws Exception {
        JsonNode slots = body(mvc.perform(get("/api/slots")
                        .param("doctorId", String.valueOf(doctor.id()))
                        .header("Authorization", viewer.bearer()))
                .andExpect(status().isOk()));
        return ids(slots);
    }

    protected int seatsLeft(TestUser viewer, TestUser doctor, long slotId) throws Exception {
        JsonNode slots = body(mvc.perform(get("/api/slots")
                        .param("doctorId", String.valueOf(doctor.id()))
                        .header("Authorization", viewer.bearer()))
                .andExpect(status().isOk()));
        for (JsonNode slot : slots) {
            if (slot.get("id").asLong() == slotId) {
                return slot.get("available").asInt();
            }
        }
        throw new AssertionError("Slot " + slotId + " is not listed");
    }

    protected ResultActions bookRequest(TestUser patient, long slotId) throws Exception {
        return postJson("/api/appointments", patient, Map.of("slotId", slotId));
    }

    protected ResultActions bookWithKey(TestUser patient, long slotId, String key) throws Exception {
        return mvc.perform(jsonRequest(post("/api/appointments"), Map.of("slotId", slotId))
                .header("Authorization", patient.bearer())
                .header("Idempotency-Key", key));
    }

    protected JsonNode book(TestUser patient, long slotId) throws Exception {
        return body(bookRequest(patient, slotId).andExpect(status().isCreated()));
    }

    protected ResultActions appointmentRequest(TestUser user, long appointmentId) throws Exception {
        return mvc.perform(get("/api/appointments/{id}", appointmentId).header("Authorization", user.bearer()));
    }

    protected List<Long> appointmentIds(TestUser user) throws Exception {
        return ids(body(mvc.perform(get("/api/appointments").header("Authorization", user.bearer()))
                .andExpect(status().isOk())));
    }

    protected ResultActions cancelRequest(TestUser user, long appointmentId) throws Exception {
        return mvc.perform(post("/api/appointments/{id}/cancel", appointmentId).header("Authorization", user.bearer()));
    }

    protected ResultActions refundRequest(TestUser user, long appointmentId, String amount) throws Exception {
        return postJson("/api/appointments/" + appointmentId + "/refunds", user, Map.of("amount", amount));
    }

    /** Pretends time has passed: the slot's start moves to an hour ago. */
    protected void startSlotAlready(long slotId) {
        jdbc.update("update slots set starts_at = now() - interval '1 hour' where id = ?", slotId);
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

    protected static List<Long> ids(JsonNode items) {
        List<Long> ids = new ArrayList<>();
        items.forEach(item -> ids.add(item.get("id").asLong()));
        return ids;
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
