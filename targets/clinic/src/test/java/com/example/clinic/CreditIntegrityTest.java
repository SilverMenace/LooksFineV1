package com.example.clinic;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CreditIntegrityTest extends ApiTest {

    @Test
    void everyKindOfChangeKeepsTheBooksConsistent() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        TestUser ravi = patient("Ravi");
        topUp(asha, "100.00");
        topUp(ravi, "50.00");
        long slotId = publishSlot(doctor, Instant.now().plus(Duration.ofDays(2)), 30, 2, "45.00").get("id").asLong();
        long ashasAppointment = book(asha, slotId).get("id").asLong();
        long ravisAppointment = book(ravi, slotId).get("id").asLong();
        refundRequest(doctor, ashasAppointment, "15.00").andExpect(status().isCreated());
        cancelRequest(ravi, ravisAppointment).andExpect(status().isOk());

        ClinicChecks.assertConsistent(jdbc);
        assertMoney(creditOf(asha), "70.00");
        assertMoney(creditOf(ravi), "50.00");
    }

    @Test
    void eachBookingWritesOneDebitForTheFee() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "30.00").get("id").asLong()).get("id").asLong();

        Map<String, Object> entry = jdbc.queryForMap(
                "select amount, kind from credit_entries where appointment_id = ?", id);

        assertMoney((BigDecimal) entry.get("amount"), "-30.00");
        assertThat(entry.get("kind")).isEqualTo("BOOKING");
    }

    @Test
    void eachTopUpWritesOneEntry() throws Exception {
        TestUser asha = patient("Asha");
        topUp(asha, "12.00");

        Map<String, Object> entry = jdbc.queryForMap(
                "select amount, kind from credit_entries where patient_id = ?", asha.id());

        assertMoney((BigDecimal) entry.get("amount"), "12.00");
        assertThat(entry.get("kind")).isEqualTo("TOP_UP");
    }

    @Test
    void creditEntriesCannotBeChanged() throws Exception {
        TestUser asha = patient("Asha");
        topUp(asha, "10.00");

        assertThatThrownBy(() -> jdbc.update("update credit_entries set amount = amount * 2"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("delete from credit_entries"))
                .isInstanceOf(DataAccessException.class);
        assertThat(jdbc.queryForObject("select count(*) from credit_entries", Long.class)).isPositive();
    }
}
