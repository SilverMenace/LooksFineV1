package com.example.clinic.appointment;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Entity
@Table(name = "appointments")
public class Appointment {

    public enum Status { BOOKED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long slotId;

    private Long patientId;

    private Long doctorId;

    private BigDecimal fee;

    @Enumerated(EnumType.STRING)
    private Status status;

    private String idempotencyKey;

    private Instant createdAt;

    private Instant cancelledAt;

    protected Appointment() {
    }

    public Appointment(Long slotId, Long patientId, Long doctorId, BigDecimal fee, String idempotencyKey) {
        this.slotId = slotId;
        this.patientId = patientId;
        this.doctorId = doctorId;
        this.fee = fee;
        this.status = Status.BOOKED;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public boolean involves(Long userId) {
        return patientId.equals(userId) || doctorId.equals(userId);
    }

    public void cancel(Instant now) {
        this.status = Status.CANCELLED;
        this.cancelledAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    public Long getId() {
        return id;
    }

    public Long getSlotId() {
        return slotId;
    }

    public Long getPatientId() {
        return patientId;
    }

    public Long getDoctorId() {
        return doctorId;
    }

    public BigDecimal getFee() {
        return fee;
    }

    public Status getStatus() {
        return status;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
