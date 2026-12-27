package com.example.payments.transfer;

import com.example.payments.ledger.AccountOwner;
import com.example.payments.ledger.AccountRepository;
import com.example.payments.transfer.TransferDtos.Party;
import com.example.payments.transfer.TransferDtos.Receipt;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Turns transfers into receipts, looking up both parties' names in one query. */
@Component
class Receipts {

    private final AccountRepository accounts;
    private final RefundRepository refunds;

    Receipts(AccountRepository accounts, RefundRepository refunds) {
        this.accounts = accounts;
        this.refunds = refunds;
    }

    Receipt of(Transfer transfer) {
        return of(List.of(transfer)).getFirst();
    }

    List<Receipt> of(List<Transfer> transfers) {
        Set<Long> accountIds = new HashSet<>();
        for (Transfer transfer : transfers) {
            accountIds.add(transfer.getSenderAccountId());
            accountIds.add(transfer.getRecipientAccountId());
        }
        Map<Long, AccountOwner> owners = accountIds.isEmpty() ? Map.of()
                : accounts.findOwners(accountIds).stream()
                        .collect(Collectors.toMap(AccountOwner::accountId, Function.identity()));
        return transfers.stream()
                .map(transfer -> new Receipt(
                        transfer.getId(),
                        party(owners.get(transfer.getSenderAccountId())),
                        party(owners.get(transfer.getRecipientAccountId())),
                        transfer.getAmount(),
                        transfer.getNote(),
                        refunds.totalRefunded(transfer.getId()),
                        transfer.getCreatedAt()))
                .toList();
    }

    private static Party party(AccountOwner owner) {
        return owner == null ? null : new Party(owner.displayName(), owner.email());
    }
}
