package com.example.payments.topup;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TopUpRepository extends JpaRepository<TopUp, Long> {

    boolean existsByEventId(String eventId);
}
