package com.example.payments;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminApiTest extends ApiTest {

    @Test
    void adminCanListUsers() throws Exception {
        TestUser asha = signup("Asha");
        String adminToken = login("admin@payments.test", "admin-password-for-tests");

        JsonNode users = body(mvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk()));

        List<String> emails = new ArrayList<>();
        users.forEach(user -> emails.add(user.get("email").asString()));
        assertThat(emails).contains("admin@payments.test", asha.email());
        users.forEach(user -> assertThat(user.has("passwordHash")).isFalse());
    }
}
