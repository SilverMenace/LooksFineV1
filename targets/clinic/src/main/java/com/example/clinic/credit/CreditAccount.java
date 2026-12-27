package com.example.clinic.credit;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/** A patient's clinic credit: fake money they top up and spend on booking fees. */
@Entity
@Table(name = "credit_accounts")
public class CreditAccount {

    @Id
    private Long patientId;

    private BigDecimal balance;

    protected CreditAccount() {
    }

    public static CreditAccount forPatient(Long patientId) {
        CreditAccount account = new CreditAccount();
        account.patientId = patientId;
        account.balance = BigDecimal.ZERO.setScale(2);
        return account;
    }

    public Long getPatientId() {
        return patientId;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public boolean canCover(BigDecimal amount) {
        return balance.compareTo(amount) >= 0;
    }

    void apply(BigDecimal change) {
        balance = balance.add(change);
    }
}
