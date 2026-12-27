package com.example.clinic.credit;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class CreditAccountTest {

    @Test
    void newAccountStartsEmpty() {
        CreditAccount account = CreditAccount.forPatient(7L);
        assertThat(account.getPatientId()).isEqualTo(7L);
        assertThat(account.getBalance()).isEqualByComparingTo("0.00");
    }

    @Test
    void accountCoversUpToItsBalance() {
        CreditAccount account = CreditAccount.forPatient(7L);
        account.apply(new BigDecimal("25.00"));
        assertThat(account.canCover(new BigDecimal("25.00"))).isTrue();
        assertThat(account.canCover(new BigDecimal("25.01"))).isFalse();
    }

    @Test
    void changesAddUpInBothDirections() {
        CreditAccount account = CreditAccount.forPatient(7L);
        account.apply(new BigDecimal("40.00"));
        account.apply(new BigDecimal("-15.50"));
        assertThat(account.getBalance()).isEqualByComparingTo("24.50");
    }
}
