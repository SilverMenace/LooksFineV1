package com.example.payments.ledger;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;

@Entity
@Immutable
@Table(name = "ledger_entries")
public class LedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long journalId;

    private Long accountId;

    private BigDecimal amount;

    protected LedgerEntry() {
    }

    LedgerEntry(Long journalId, Long accountId, BigDecimal amount) {
        this.journalId = journalId;
        this.accountId = accountId;
        this.amount = amount;
    }

    public Long getId() {
        return id;
    }

    public Long getJournalId() {
        return journalId;
    }

    public Long getAccountId() {
        return accountId;
    }

    public BigDecimal getAmount() {
        return amount;
    }
}
