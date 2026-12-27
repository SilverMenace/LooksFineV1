package com.example.payments.ledger;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "journals")
public class Journal {

    public enum Kind { TRANSFER, REFUND, TOP_UP }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    private Kind kind;

    protected Journal() {
    }

    Journal(Kind kind) {
        this.kind = kind;
    }

    public Long getId() {
        return id;
    }

    public Kind getKind() {
        return kind;
    }
}
