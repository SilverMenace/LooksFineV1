package com.example.clinic.user;

/** A doctor as patients see them when choosing who to book. */
public record DoctorSummary(Long id, String name, String specialty) {
}
