package com.example.clinic.credit;

import com.example.clinic.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * Changes patients' credit. Each change is one entry in the audit list, and the cached balance is updated in
 * the same transaction.
 *
 * Callers lock the account with {@link #lock} first, in the same transaction, and load it only that way:
 * an account read earlier in the transaction would keep its old balance.
 */
@Service
public class CreditLedger {

    private final CreditAccountRepository accounts;
    private final CreditEntryRepository entries;

    public CreditLedger(CreditAccountRepository accounts, CreditEntryRepository entries) {
        this.accounts = accounts;
        this.entries = entries;
    }

    /** Locks a patient's account until the current transaction ends. */
    @Transactional(propagation = Propagation.MANDATORY)
    public CreditAccount lock(Long patientId) {
        return accounts.lockByPatientId(patientId).orElseThrow(() -> ApiException.notFound("Credit account"));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public CreditEntry post(CreditAccount account, CreditEntry.Kind kind, BigDecimal amount, Long appointmentId) {
        if (amount.signum() == 0) {
            throw new IllegalArgumentException("Credit amounts must not be zero");
        }
        CreditEntry entry = entries.save(new CreditEntry(account.getPatientId(), amount, kind, appointmentId));
        account.apply(amount);
        return entry;
    }
}
