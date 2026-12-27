package com.example.clinic.appointment;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface AppointmentRepository extends JpaRepository<Appointment, Long> {

    Optional<Appointment> findByPatientIdAndIdempotencyKey(Long patientId, String idempotencyKey);

    boolean existsBySlotIdAndPatientIdAndStatus(Long slotId, Long patientId, Appointment.Status status);

    long countBySlotIdAndStatus(Long slotId, Appointment.Status status);

    @Query("select new com.example.clinic.appointment.Parties(a.patientId, a.doctorId) from Appointment a where a.id = :id")
    Optional<Parties> findParties(Long id);

    @Query("""
            select a from Appointment a
            where a.patientId = :userId or a.doctorId = :userId
            order by a.createdAt desc, a.id desc
            """)
    List<Appointment> findMine(Long userId, Limit limit);
}
