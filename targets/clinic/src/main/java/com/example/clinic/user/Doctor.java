package com.example.clinic.user;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** What a doctor's account has beyond any other user: a specialty. Shares its id with the user. */
@Entity
@Table(name = "doctors")
public class Doctor {

    @Id
    private Long userId;

    private String specialty;

    protected Doctor() {
    }

    public Doctor(Long userId, String specialty) {
        this.userId = userId;
        this.specialty = specialty;
    }

    public Long getUserId() {
        return userId;
    }

    public String getSpecialty() {
        return specialty;
    }
}
