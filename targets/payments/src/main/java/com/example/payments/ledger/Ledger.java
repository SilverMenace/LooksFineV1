package com.example.payments.ledger;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/**
 * Moves money between accounts. Each movement is one journal with two entries that sum to zero,
 * and the cached balances are updated in the same transaction.
 *
 * Callers lock both accounts with {@link #lock} first, in the same transaction, and load them only that way:
 * an account read earlier in the transaction would keep its old balance.
 */
@Service
public class Ledger {

    private final AccountRepository accounts;
    private final JournalRepository journals;
    private final LedgerEntryRepository entries;

    public Ledger(AccountRepository accounts, JournalRepository journals, LedgerEntryRepository entries) {
        this.accounts = accounts;
        this.journals = journals;
        this.entries = entries;
    }

    /** Locks the given accounts until the current transaction ends and returns them by id. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<Long, Account> lock(Long... accountIds) {
        Map<Long, Account> locked = new HashMap<>();
        for (Account account : accounts.lockAll(List.of(accountIds))) {
            locked.put(account.getId(), account);
        }
        if (locked.size() != new HashSet<>(List.of(accountIds)).size()) {
            throw new IllegalStateException("Account not found");
        }
        return locked;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Journal move(Journal.Kind kind, Account from, Account to, BigDecimal amount) {
        if (amount.signum() == 0) {
            throw new IllegalArgumentException("Ledger amounts must not be zero");
        }
        if (from.getId().equals(to.getId())) {
            throw new IllegalArgumentException("Cannot move money to the same account");
        }
        Journal journal = journals.save(new Journal(kind));
        entries.save(new LedgerEntry(journal.getId(), from.getId(), amount.negate()));
        entries.save(new LedgerEntry(journal.getId(), to.getId(), amount));
        from.apply(amount.negate());
        to.apply(amount);
        return journal;
    }
}
