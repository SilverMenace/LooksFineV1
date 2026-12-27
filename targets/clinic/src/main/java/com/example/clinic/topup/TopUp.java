package com.example.clinic.topup;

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

    private Long patientId;

    private BigDecimal amount;

    private Long entryId;

    protected TopUp() {
    }

    public TopUp(String eventId, Long patientId, BigDecimal amount, Long entryId) {
        this.eventId = eventId;
        this.patientId = patientId;
        this.amount = amount;
        this.entryId = entryId;
    }

    public Long getId() {
        return id;
    }
}
