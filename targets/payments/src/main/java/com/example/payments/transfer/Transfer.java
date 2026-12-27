package com.example.payments.transfer;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Entity
@Table(name = "transfers")
public class Transfer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long senderAccountId;

    private Long recipientAccountId;

    private BigDecimal amount;

    private String note;

    private String idempotencyKey;

    private Long journalId;

    private Instant createdAt;

    protected Transfer() {
    }

    public Transfer(Long senderAccountId, Long recipientAccountId, BigDecimal amount, String note,
            String idempotencyKey, Long journalId) {
        this.senderAccountId = senderAccountId;
        this.recipientAccountId = recipientAccountId;
        this.amount = amount;
        this.note = note;
        this.idempotencyKey = idempotencyKey;
        this.journalId = journalId;
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public boolean involves(Long accountId) {
        return senderAccountId.equals(accountId) || recipientAccountId.equals(accountId);
    }

    public Long getId() {
        return id;
    }

    public Long getSenderAccountId() {
        return senderAccountId;
    }

    public Long getRecipientAccountId() {
        return recipientAccountId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getNote() {
        return note;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
