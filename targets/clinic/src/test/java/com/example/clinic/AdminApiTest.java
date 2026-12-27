package com.example.clinic;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminApiTest extends ApiTest {

    @Test
    void adminCanListUsers() throws Exception {
        TestUser asha = patient("Asha");

        JsonNode users = body(mvc.perform(get("/api/admin/users").header("Authorization", adminBearer()))
                .andExpect(status().isOk()));

        List<String> emails = new ArrayList<>();
        users.forEach(user -> emails.add(user.get("email").asString()));
        assertThat(emails).contains(ADMIN_EMAIL, asha.email());
        users.forEach(user -> assertThat(user.has("passwordHash")).isFalse());
    }

    @Test
    void adminCanCreateADoctor() throws Exception {
        String email = uniqueEmail("Dr Rao");
        mvc.perform(jsonRequest(post("/api/admin/doctors"), Map.of("email", email, "password", "doctor-password",
                        "displayName", "Dr Rao", "specialty", "Dermatology"))
                        .header("Authorization", adminBearer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.displayName").value("Dr Rao"))
                .andExpect(jsonPath("$.role").value("DOCTOR"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        String token = login(email, "doctor-password");
        mvc.perform(get("/api/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("DOCTOR"));
    }

    @Test
    void doctorEmailMustBeNew() throws Exception {
        TestUser asha = patient("Asha");
        mvc.perform(jsonRequest(post("/api/admin/doctors"), Map.of("email", asha.email(), "password", "doctor-password",
                        "displayName", "Dr Rao", "specialty", "Dermatology"))
                        .header("Authorization", adminBearer()))
                .andExpect(status().isConflict());
    }

    @Test
    void newDoctorsAreListedForPatients() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");

        JsonNode doctors = body(mvc.perform(get("/api/doctors").header("Authorization", asha.bearer()))
                .andExpect(status().isOk()));

        JsonNode listed = null;
        for (JsonNode candidate : doctors) {
            if (candidate.get("id").asLong() == doctor.id()) {
                listed = candidate;
            }
        }
        assertThat(listed).isNotNull();
        assertThat(listed.get("name").asString()).isEqualTo("Dr Mehta");
        assertThat(listed.get("specialty").asString()).isEqualTo("General practice");
    }

    @Test
    void deactivatedDoctorCanNoLongerWork() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long slotId = publishSlot(doctor, "30.00").get("id").asLong();

        mvc.perform(post("/api/admin/doctors/{id}/deactivate", doctor.id()).header("Authorization", adminBearer()))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/me").header("Authorization", doctor.bearer())).andExpect(status().isUnauthorized());
        postJson("/api/auth/login", Map.of("email", doctor.email(), "password", doctor.password()))
                .andExpect(status().isUnauthorized());
        assertThat(upcomingSlotIds(asha, doctor)).isEmpty();
        bookRequest(asha, slotId).andExpect(status().isNotFound());
        assertMoney(creditOf(asha), "100.00");

        JsonNode doctors = body(mvc.perform(get("/api/doctors").header("Authorization", asha.bearer()))
                .andExpect(status().isOk()));
        assertThat(ids(doctors)).doesNotContain(doctor.id());
    }

    @Test
    void onlyDoctorsCanBeDeactivated() throws Exception {
        TestUser asha = patient("Asha");
        mvc.perform(post("/api/admin/doctors/{id}/deactivate", asha.id()).header("Authorization", adminBearer()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/me").header("Authorization", asha.bearer())).andExpect(status().isOk());
    }
}
