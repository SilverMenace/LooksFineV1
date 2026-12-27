package com.example.payments.mail;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OutboxRepository extends JpaRepository<OutboxEmail, Long> {

    List<OutboxEmail> findByRecipientOrderByIdDesc(String recipient);
}
