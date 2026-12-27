package com.example.payments.mail;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Queues email in the outbox table, in the caller's transaction. */
@Service
public class Mailer {

    private final OutboxRepository outbox;

    public Mailer(OutboxRepository outbox) {
        this.outbox = outbox;
    }

    @Transactional
    public void send(String to, String subject, String body) {
        outbox.save(new OutboxEmail(to, subject, body));
    }
}
