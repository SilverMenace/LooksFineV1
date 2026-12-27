package com.example.clinic;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SlotApiTest extends ApiTest {

    @Test
    void doctorPublishesASlot() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        Instant startsAt = Instant.now().plus(Duration.ofDays(3)).truncatedTo(ChronoUnit.SECONDS);

        postJson("/api/slots", doctor, Map.of("startsAt", startsAt.toString(), "durationMinutes", 30, "fee", "45.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.doctorId").value(doctor.id()))
                .andExpect(jsonPath("$.doctorName").value("Dr Mehta"))
                .andExpect(jsonPath("$.specialty").value("General practice"))
                .andExpect(jsonPath("$.durationMinutes").value(30))
                .andExpect(jsonPath("$.capacity").value(1))
                .andExpect(jsonPath("$.available").value(1))
                .andExpect(jsonPath("$.fee").value(45.0));
    }

    @Test
    void aSlotCanHaveSeveralSeats() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        slotRequest(doctor, Instant.now().plus(Duration.ofDays(2)), 60, 4, "15.50")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.capacity").value(4))
                .andExpect(jsonPath("$.available").value(4))
                .andExpect(jsonPath("$.fee").value(15.5));
    }

    @Test
    void upcomingSlotsAreListedSoonestFirst() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        long later = publishSlot(doctor, Instant.now().plus(Duration.ofDays(5)), 30, 1, "20.00").get("id").asLong();
        long sooner = publishSlot(doctor, Instant.now().plus(Duration.ofDays(2)), 30, 1, "20.00").get("id").asLong();

        assertThat(upcomingSlotIds(asha, doctor)).containsExactly(sooner, later);
    }

    @Test
    void slotsOfOtherDoctorsAreNotMixedIn() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser other = doctor("Dr Rao");
        TestUser asha = patient("Asha");
        long mine = publishSlot(doctor, "20.00").get("id").asLong();
        long theirs = publishSlot(other, "20.00").get("id").asLong();

        assertThat(upcomingSlotIds(asha, doctor)).containsExactly(mine);
        assertThat(upcomingSlotIds(asha, other)).containsExactly(theirs);
    }

    @Test
    void listingShowsHowManySeatsAreLeft() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "50.00");
        long slotId = publishSlot(doctor, Instant.now().plus(Duration.ofDays(2)), 30, 2, "20.00").get("id").asLong();
        assertThat(seatsLeft(asha, doctor, slotId)).isEqualTo(2);

        book(asha, slotId);

        assertThat(seatsLeft(asha, doctor, slotId)).isEqualTo(1);
    }

    @Test
    void slotsThatAlreadyStartedAreNotListed() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        long slotId = publishSlot(doctor, "20.00").get("id").asLong();
        startSlotAlready(slotId);

        assertThat(upcomingSlotIds(asha, doctor)).isEmpty();
    }

    @Test
    void slotMustStartInTheFuture() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        slotRequest(doctor, Instant.now().minus(Duration.ofHours(1)), 30, 1, "20.00")
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void slotCannotBePublishedTooFarAhead() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        slotRequest(doctor, Instant.now().plus(Duration.ofDays(400)), 30, 1, "20.00")
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void durationAndCapacityMustBeSane() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        Instant startsAt = Instant.now().plus(Duration.ofDays(2));
        slotRequest(doctor, startsAt, 0, 1, "20.00")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.durationMinutes").exists());
        slotRequest(doctor, startsAt, 241, 1, "20.00").andExpect(status().isBadRequest());
        slotRequest(doctor, startsAt, 30, 0, "20.00")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.capacity").exists());
        slotRequest(doctor, startsAt, 30, 21, "20.00").andExpect(status().isBadRequest());
    }

    @Test
    void feeMustBeGivenInWholeCentsAndStayUnderTheLimit() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        Instant startsAt = Instant.now().plus(Duration.ofDays(2));
        slotRequest(doctor, startsAt, 30, 1, "20.005").andExpect(status().isBadRequest());
        slotRequest(doctor, startsAt, 30, 1, "1000.01").andExpect(status().isBadRequest());
        postJson("/api/slots", doctor, Map.of("startsAt", startsAt.toString(), "durationMinutes", 30))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.fee").exists());
    }

    @Test
    void patientsCannotPublishSlots() throws Exception {
        TestUser asha = patient("Asha");
        slotRequest(asha, Instant.now().plus(Duration.ofDays(2)), 30, 1, "20.00")
                .andExpect(status().isForbidden());
    }

    @Test
    void publishingNeedsAToken() throws Exception {
        postJson("/api/slots", Map.of("startsAt", Instant.now().plus(Duration.ofDays(2)).toString(),
                "durationMinutes", 30, "fee", "20.00"))
                .andExpect(status().isUnauthorized());
    }
}
