package com.example.clinic.appointment;

/** The two people an appointment belongs to, looked up without loading the appointment itself. */
public record Parties(Long patientId, Long doctorId) {

    boolean includes(Long userId) {
        return patientId.equals(userId) || doctorId.equals(userId);
    }
}
