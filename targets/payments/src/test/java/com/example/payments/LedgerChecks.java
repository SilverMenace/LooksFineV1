package com.example.payments;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The rules a double-entry ledger must always satisfy, checked straight against the database. */
final class LedgerChecks {

    private LedgerChecks() {
    }

    static void assertBalanced(JdbcTemplate jdbc) {
        List<Long> unbalancedJournals = jdbc.queryForList("""
                select journal_id from ledger_entries
                group by journal_id
                having sum(amount) <> 0 or count(*) <> 2
                """, Long.class);
        assertThat(unbalancedJournals).as("journals whose entries don't sum to zero").isEmpty();

        List<Long> driftedAccounts = jdbc.queryForList("""
                select a.id from accounts a
                left join ledger_entries e on e.account_id = a.id
                group by a.id, a.balance
                having a.balance <> coalesce(sum(e.amount), 0)
                """, Long.class);
        assertThat(driftedAccounts).as("accounts whose balance doesn't match their entries").isEmpty();

        List<Long> overdrawn = jdbc.queryForList(
                "select id from accounts where kind = 'USER' and balance < 0", Long.class);
        assertThat(overdrawn).as("overdrawn wallets").isEmpty();
    }
}
