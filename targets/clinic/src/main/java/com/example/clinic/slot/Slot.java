package com.example.clinic.slot;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/** A time a doctor can be booked. Up to {@code capacity} patients can hold an appointment in it. */
@Entity
@Table(name = "slots")
public class Slot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long doctorId;

    private Instant startsAt;

    private int durationMinutes;

    private int capacity;

    private BigDecimal fee;

    protected Slot() {
    }

    public Slot(Long doctorId, Instant startsAt, int durationMinutes, int capacity, BigDecimal fee) {
        this.doctorId = doctorId;
        this.startsAt = startsAt;
        this.durationMinutes = durationMinutes;
        this.capacity = capacity;
        this.fee = fee;
    }

    public Long getId() {
        return id;
    }

    public Long getDoctorId() {
        return doctorId;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public int getDurationMinutes() {
        return durationMinutes;
    }

    public int getCapacity() {
        return capacity;
    }

    public BigDecimal getFee() {
        return fee;
    }
}
