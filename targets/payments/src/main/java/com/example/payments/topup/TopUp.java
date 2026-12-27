package com.example.payments.topup;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "top_ups")
public class TopUp {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String eventId;

    private Long accountId;

    private BigDecimal amount;

    private Long journalId;

    protected TopUp() {
    }

    public TopUp(String eventId, Long accountId, BigDecimal amount, Long journalId) {
        this.eventId = eventId;
        this.accountId = accountId;
        this.amount = amount;
        this.journalId = journalId;
    }

    public Long getId() {
        return id;
    }
}
