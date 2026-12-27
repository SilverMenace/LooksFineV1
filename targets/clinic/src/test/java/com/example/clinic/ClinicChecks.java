package com.example.clinic;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The rules the clinic's credit and bookings must always satisfy, checked straight against the database. */
final class ClinicChecks {

    private ClinicChecks() {
    }

    static void assertConsistent(JdbcTemplate jdbc) {
        List<Long> driftedAccounts = jdbc.queryForList("""
                select a.patient_id from credit_accounts a
                left join credit_entries e on e.patient_id = a.patient_id
                group by a.patient_id, a.balance
                having a.balance <> coalesce(sum(e.amount), 0)
                """, Long.class);
        assertThat(driftedAccounts).as("credit accounts whose balance doesn't match their entries").isEmpty();

        List<Long> overdrawn = jdbc.queryForList(
                "select patient_id from credit_accounts where balance < 0", Long.class);
        assertThat(overdrawn).as("overdrawn credit accounts").isEmpty();

        List<Long> unbalancedAppointments = jdbc.queryForList("""
                select a.id from appointments a
                where coalesce((select sum(e.amount) from credit_entries e where e.appointment_id = a.id), 0)
                    <> coalesce((select sum(r.amount) from refunds r where r.appointment_id = a.id), 0) - a.fee
                """, Long.class);
        assertThat(unbalancedAppointments).as("appointments whose credit entries aren't the fee minus the refunds")
                .isEmpty();

        List<Long> overRefunded = jdbc.queryForList("""
                select a.id from appointments a
                where coalesce((select sum(r.amount) from refunds r where r.appointment_id = a.id), 0) > a.fee
                """, Long.class);
        assertThat(overRefunded).as("appointments refunded for more than their fee").isEmpty();

        List<Long> unrefundedCancellations = jdbc.queryForList("""
                select a.id from appointments a
                where a.status = 'CANCELLED'
                  and coalesce((select sum(r.amount) from refunds r where r.appointment_id = a.id), 0) <> a.fee
                """, Long.class);
        assertThat(unrefundedCancellations).as("cancelled appointments that weren't refunded in full").isEmpty();

        List<Long> overbooked = jdbc.queryForList("""
                select s.id from slots s
                where (select count(*) from appointments a where a.slot_id = s.id and a.status = 'BOOKED') > s.capacity
                """, Long.class);
        assertThat(overbooked).as("slots with more bookings than seats").isEmpty();

        List<Long> mismatchedRefunds = jdbc.queryForList("""
                select r.id from refunds r
                join credit_entries e on e.id = r.entry_id
                where e.amount <> r.amount or e.kind <> 'REFUND' or e.appointment_id <> r.appointment_id
                """, Long.class);
        assertThat(mismatchedRefunds).as("refunds that don't match their credit entry").isEmpty();
    }
}
