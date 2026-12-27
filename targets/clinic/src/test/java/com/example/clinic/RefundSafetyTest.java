package com.example.clinic;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Refund totals and amounts. Runs on its own: mvn test -Dgroups=safety -DexcludedGroups= */
@Tag("safety")
class RefundSafetyTest extends ApiTest {

    @Test
    void refundsCannotAddUpToMoreThanTheFee() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "60.00").get("id").asLong()).get("id").asLong();

        refundRequest(doctor, id, "40.00").andExpect(status().isCreated());
        refundRequest(doctor, id, "40.00").andExpect(status().isUnprocessableContent());
        refundRequest(doctor, id, "20.01").andExpect(status().isUnprocessableContent());
        refundRequest(doctor, id, "20.00").andExpect(status().isCreated());
        refundRequest(doctor, id, "0.01").andExpect(status().isUnprocessableContent());

        assertMoney(creditOf(asha), "100.00");
        appointmentRequest(asha, id).andExpect(jsonPath("$.refunded").value(60.0));
        ClinicChecks.assertConsistent(jdbc);
    }

    @Test
    void refundMustBeAPositiveAmountInWholeCents() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "60.00").get("id").asLong()).get("id").asLong();

        for (String amount : List.of("-5.00", "0", "0.00", "1.005", "1000.01")) {
            refundRequest(doctor, id, amount)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.amount").exists());
        }

        assertMoney(creditOf(asha), "40.00");
        appointmentRequest(asha, id).andExpect(jsonPath("$.refunded").value(0.0));
    }

    @Test
    void cancellingAfterAFullRefundGivesNothingMore() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "60.00").get("id").asLong()).get("id").asLong();
        refundRequest(doctor, id, "60.00").andExpect(status().isCreated());

        cancelRequest(asha, id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.refunded").value(60.0));

        assertMoney(creditOf(asha), "100.00");
        ClinicChecks.assertConsistent(jdbc);
    }

    @Test
    void nothingCanBeRefundedAfterACancellation() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "60.00").get("id").asLong()).get("id").asLong();
        cancelRequest(asha, id).andExpect(status().isOk());

        refundRequest(doctor, id, "1.00").andExpect(status().isUnprocessableContent());

        assertMoney(creditOf(asha), "100.00");
        ClinicChecks.assertConsistent(jdbc);
    }
}
