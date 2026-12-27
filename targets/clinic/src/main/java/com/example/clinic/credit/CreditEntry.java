package com.example.clinic.credit;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;

/** One change to a patient's credit. Positive adds credit, negative spends it. Never edited afterwards. */
@Entity
@Immutable
@Table(name = "credit_entries")
public class CreditEntry {

    public enum Kind { TOP_UP, BOOKING, REFUND }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long patientId;

    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    private Kind kind;

    private Long appointmentId;

    protected CreditEntry() {
    }

    CreditEntry(Long patientId, BigDecimal amount, Kind kind, Long appointmentId) {
        this.patientId = patientId;
        this.amount = amount;
        this.kind = kind;
        this.appointmentId = appointmentId;
    }

    public Long getId() {
        return id;
    }

    public Long getPatientId() {
        return patientId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public Kind getKind() {
        return kind;
    }

    public Long getAppointmentId() {
        return appointmentId;
    }
}
