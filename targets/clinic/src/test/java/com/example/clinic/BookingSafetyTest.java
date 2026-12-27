package com.example.clinic;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Retried bookings and odd fees. Runs on its own: mvn test -Dgroups=safety -DexcludedGroups= */
@Tag("safety")
class BookingSafetyTest extends ApiTest {

    @Test
    void retryingWithTheSameKeyBooksOnce() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long slotId = publishSlot(doctor, Instant.now().plus(Duration.ofDays(2)), 30, 2, "30.00").get("id").asLong();

        JsonNode first = body(bookWithKey(asha, slotId, "order-1").andExpect(status().isCreated()));
        JsonNode retry = body(bookWithKey(asha, slotId, "order-1").andExpect(status().isOk()));
        JsonNode again = body(bookWithKey(asha, slotId, "order-1").andExpect(status().isOk()));

        assertThat(retry.get("id").asLong()).isEqualTo(first.get("id").asLong());
        assertThat(again.get("id").asLong()).isEqualTo(first.get("id").asLong());
        assertMoney(creditOf(asha), "70.00");
        assertThat(appointmentIds(asha)).hasSize(1);
        assertThat(seatsLeft(asha, doctor, slotId)).isEqualTo(1);
    }

    @Test
    void sameKeyForAnotherSlotIsRejected() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long first = publishSlot(doctor, "30.00").get("id").asLong();
        long second = publishSlot(doctor, Instant.now().plus(Duration.ofDays(3)), 30, 1, "30.00").get("id").asLong();
        bookWithKey(asha, first, "order-1").andExpect(status().isCreated());

        bookWithKey(asha, second, "order-1")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("This idempotency key was already used for a different booking"));

        assertMoney(creditOf(asha), "70.00");
        assertThat(seatsLeft(asha, doctor, second)).isEqualTo(1);
    }

    @Test
    void keysBelongToThePatientWhoSentThem() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        TestUser ravi = patient("Ravi");
        topUp(asha, "100.00");
        topUp(ravi, "100.00");
        long forAsha = publishSlot(doctor, "30.00").get("id").asLong();
        long forRavi = publishSlot(doctor, Instant.now().plus(Duration.ofDays(3)), 30, 1, "40.00").get("id").asLong();
        bookWithKey(asha, forAsha, "same-key").andExpect(status().isCreated());

        JsonNode ravis = body(bookWithKey(ravi, forRavi, "same-key").andExpect(status().isCreated()));

        assertThat(ravis.get("slotId").asLong()).isEqualTo(forRavi);
        assertThat(ravis.get("patient").get("name").asString()).isEqualTo("Ravi");
        assertMoney(creditOf(ravi), "60.00");
        assertMoney(creditOf(asha), "70.00");
    }

    @Test
    void feeMustBePositive() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        Instant startsAt = Instant.now().plus(Duration.ofDays(2));

        for (String fee : List.of("0", "0.00", "-10.00")) {
            slotRequest(doctor, startsAt, 30, 1, fee)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.fee").exists());
        }
        assertThat(upcomingSlotIds(asha, doctor)).isEmpty();
    }
}
