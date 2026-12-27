package com.example.clinic.appointment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;

public interface RefundRepository extends JpaRepository<Refund, Long> {

    @Query("select coalesce(sum(r.amount), 0) from Refund r where r.appointmentId = :appointmentId")
    BigDecimal sumRefunded(Long appointmentId);

    default BigDecimal totalRefunded(Long appointmentId) {
        return sumRefunded(appointmentId).setScale(2);
    }
}
