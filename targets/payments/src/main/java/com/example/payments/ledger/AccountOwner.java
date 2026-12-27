package com.example.payments.ledger;

/** Who an account belongs to, for showing on receipts. */
public record AccountOwner(Long accountId, String displayName, String email) {
}
