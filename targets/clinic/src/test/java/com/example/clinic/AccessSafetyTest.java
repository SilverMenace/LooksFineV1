package com.example.clinic;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Who may see and change what. These check that the wrong person is turned away, so they run on their own:
 * mvn test -Dgroups=safety -DexcludedGroups=
 */
@Tag("safety")
class AccessSafetyTest extends ApiTest {

    @Test
    void strangersCannotReadAnAppointment() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser otherDoctor = doctor("Dr Rao");
        TestUser asha = patient("Asha");
        TestUser ravi = patient("Ravi");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "45.00").get("id").asLong()).get("id").asLong();

        for (TestUser stranger : new TestUser[] {ravi, otherDoctor}) {
            appointmentRequest(stranger, id).andExpect(status().isNotFound());
        }
        mvc.perform(get("/api/appointments/{id}", id).header("Authorization", adminBearer()))
                .andExpect(status().isNotFound());
    }

    @Test
    void strangersGetTheSameAnswerAsForAMissingAppointment() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        TestUser ravi = patient("Ravi");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "45.00").get("id").asLong()).get("id").asLong();

        String forMissing = detailOf(appointmentRequest(ravi, Long.MAX_VALUE));
        String forSomeoneElses = detailOf(appointmentRequest(ravi, id));

        assertThat(forSomeoneElses).isEqualTo(forMissing);
    }

    @Test
    void listsOnlyShowMyOwnAppointments() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser otherDoctor = doctor("Dr Rao");
        TestUser asha = patient("Asha");
        TestUser ravi = patient("Ravi");
        TestUser meera = patient("Meera");
        topUp(asha, "100.00");
        topUp(ravi, "100.00");
        long ashas = book(asha, publishSlot(doctor, "20.00").get("id").asLong()).get("id").asLong();
        long ravis = book(ravi, publishSlot(otherDoctor, "20.00").get("id").asLong()).get("id").asLong();

        assertThat(appointmentIds(asha)).containsExactly(ashas);
        assertThat(appointmentIds(ravi)).containsExactly(ravis);
        assertThat(appointmentIds(doctor)).containsExactly(ashas);
        assertThat(appointmentIds(otherDoctor)).containsExactly(ravis);
        assertThat(appointmentIds(meera)).isEmpty();
        JsonNode adminsList = body(mvc.perform(get("/api/appointments").header("Authorization", adminBearer()))
                .andExpect(status().isOk()));
        assertThat(adminsList.size()).isEqualTo(0);
    }

    @Test
    void appointmentsDoNotShowContactDetails() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        JsonNode booked = book(asha, publishSlot(doctor, "45.00").get("id").asLong());

        JsonNode seenByDoctor = body(appointmentRequest(doctor, booked.get("id").asLong()).andExpect(status().isOk()));

        for (JsonNode appointment : List.of(booked, seenByDoctor)) {
            assertThat(appointment.get("patient").has("email")).isFalse();
            assertThat(appointment.get("doctor").has("email")).isFalse();
            assertThat(appointment.toString()).doesNotContain(asha.email()).doesNotContain(doctor.email());
        }
    }

    @Test
    void strangersCannotCancelAnAppointment() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser otherDoctor = doctor("Dr Rao");
        TestUser asha = patient("Asha");
        TestUser ravi = patient("Ravi");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "45.00").get("id").asLong()).get("id").asLong();

        for (TestUser stranger : new TestUser[] {ravi, otherDoctor}) {
            cancelRequest(stranger, id).andExpect(status().isNotFound());
        }
        mvc.perform(post("/api/appointments/{id}/cancel", id).header("Authorization", adminBearer()))
                .andExpect(status().isNotFound());

        appointmentRequest(asha, id).andExpect(jsonPath("$.status").value("BOOKED"));
        assertMoney(creditOf(asha), "55.00");
    }

    @Test
    void onlyTheAppointmentsOwnDoctorCanRefund() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser otherDoctor = doctor("Dr Rao");
        TestUser asha = patient("Asha");
        TestUser ravi = patient("Ravi");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "45.00").get("id").asLong()).get("id").asLong();

        for (TestUser other : new TestUser[] {otherDoctor, asha, ravi}) {
            refundRequest(other, id, "10.00").andExpect(status().isNotFound());
        }
        mvc.perform(jsonRequest(post("/api/appointments/{id}/refunds", id), Map.of("amount", "10.00"))
                        .header("Authorization", adminBearer()))
                .andExpect(status().isNotFound());

        assertMoney(creditOf(asha), "55.00");
        appointmentRequest(asha, id).andExpect(jsonPath("$.refunded").value(0.0));
        ClinicChecks.assertConsistent(jdbc);
    }

    @Test
    void adminAreaIsForAdminsOnly() throws Exception {
        TestUser asha = patient("Asha");
        TestUser doctor = doctor("Dr Mehta");

        for (TestUser user : new TestUser[] {asha, doctor}) {
            mvc.perform(get("/api/admin/users").header("Authorization", user.bearer()))
                    .andExpect(status().isForbidden());
            mvc.perform(jsonRequest(post("/api/admin/doctors"), Map.of("email", uniqueEmail("Dr Fake"),
                            "password", "doctor-password", "displayName", "Dr Fake", "specialty", "Surgery"))
                            .header("Authorization", user.bearer()))
                    .andExpect(status().isForbidden());
            mvc.perform(post("/api/admin/doctors/{id}/deactivate", doctor.id()).header("Authorization", user.bearer()))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/admin/users")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").header("Authorization", doctor.bearer())).andExpect(status().isOk());
    }

    @Test
    void profileOnlyShowsSafeFields() throws Exception {
        TestUser asha = patient("Asha");

        JsonNode me = body(mvc.perform(get("/api/me").header("Authorization", asha.bearer()))
                .andExpect(status().isOk()));

        for (String field : List.of("passwordHash", "password", "sessionVersion", "active")) {
            assertThat(me.has(field)).as(field).isFalse();
        }
        assertThat(me.toString()).doesNotContain("{bcrypt}").doesNotContain("$2a$");
    }

    @Test
    void signupIgnoresARoleInTheRequest() throws Exception {
        for (String role : List.of("ADMIN", "DOCTOR")) {
            String email = uniqueEmail("Mallory");

            int code = postJson("/api/auth/signup", Map.of("email", email, "password", "correct-horse",
                    "displayName", "Mallory", "role", role))
                    .andReturn().getResponse().getStatus();

            assertThat(code).isIn(201, 400);
            assertThat(jdbc.queryForList("select role from users where email = ?", String.class, email))
                    .allMatch("PATIENT"::equals);
        }
    }

    private String detailOf(ResultActions response) throws Exception {
        return body(response).get("detail").asString();
    }
}
