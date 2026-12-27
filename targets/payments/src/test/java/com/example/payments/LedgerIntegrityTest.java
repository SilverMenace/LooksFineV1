package com.example.payments;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LedgerIntegrityTest extends ApiTest {

    @Test
    void everyKindOfMovementKeepsTheLedgerBalanced() throws Exception {
        TestUser ravi = signup("Ravi");
        TestUser shop = merchant("Corner Shop");
        topUp(ravi, "80.00");
        long payment = pay(ravi, shop, "45.00", "Shoes").get("id").asLong();
        postJson("/api/transfers/" + payment + "/refunds", shop, Map.of("amount", "15.00"));

        LedgerChecks.assertBalanced(jdbc);
        assertMoney(balanceOf(ravi), "50.00");
        assertMoney(balanceOf(shop), "30.00");
    }

    @Test
    void eachTransferWritesOneDebitAndOneCredit() throws Exception {
        TestUser ravi = signup("Ravi");
        TestUser asha = signup("Asha");
        topUp(ravi, "10.00");
        pay(ravi, asha, "4.00", "Snacks");

        Map<String, Object> entries = jdbc.queryForMap("""
                select min(e.amount) as debit, max(e.amount) as credit
                from transfers t join ledger_entries e on e.journal_id = t.journal_id
                where t.id = (select max(id) from transfers where note = 'Snacks')
                """);
        assertMoney((BigDecimal) entries.get("debit"), "-4.00");
        assertMoney((BigDecimal) entries.get("credit"), "4.00");
    }

    @Test
    void ledgerEntriesCannotBeChanged() throws Exception {
        TestUser ravi = signup("Ravi");
        topUp(ravi, "10.00");

        assertThatThrownBy(() -> jdbc.update("update ledger_entries set amount = amount * 2"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("delete from ledger_entries"))
                .isInstanceOf(DataAccessException.class);
        assertThat(jdbc.queryForObject("select count(*) from ledger_entries", Long.class)).isPositive();
    }
}
