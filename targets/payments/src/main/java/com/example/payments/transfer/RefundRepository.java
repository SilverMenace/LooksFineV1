package com.example.payments.transfer;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;

public interface RefundRepository extends JpaRepository<Refund, Long> {

    @Query("select coalesce(sum(r.amount), 0) from Refund r where r.transferId = :transferId")
    BigDecimal sumRefunded(Long transferId);

    default BigDecimal totalRefunded(Long transferId) {
        return sumRefunded(transferId).setScale(2);
    }
}
