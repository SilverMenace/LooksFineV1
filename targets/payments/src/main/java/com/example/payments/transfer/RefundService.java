package com.example.payments.transfer;

import com.example.payments.ledger.Account;
import com.example.payments.ledger.AccountRepository;
import com.example.payments.ledger.Journal;
import com.example.payments.ledger.Ledger;
import com.example.payments.transfer.TransferDtos.RefundReceipt;
import com.example.payments.user.Role;
import com.example.payments.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Map;

@Service
public class RefundService {

    private final AccountRepository accounts;
    private final TransferRepository transfers;
    private final RefundRepository refunds;
    private final Ledger ledger;

    public RefundService(AccountRepository accounts, TransferRepository transfers, RefundRepository refunds,
            Ledger ledger) {
        this.accounts = accounts;
        this.transfers = transfers;
        this.refunds = refunds;
        this.ledger = ledger;
    }

    /** Refunds all or part of a payment made to a merchant. */
    @Transactional
    public RefundReceipt refund(Long merchantUserId, Long transferId, BigDecimal requestedAmount) {
        Transfer payment = transfers.findById(transferId).orElseThrow(() -> ApiException.notFound("Payment"));
        Long merchantId = payment.getRecipientAccountId();
        Long customerId = payment.getSenderAccountId();
        if (!merchantId.equals(accounts.findIdByUserId(merchantUserId).orElse(null))) {
            throw ApiException.notFound("Payment");
        }
        boolean paidToMerchant = accounts.findOwner(merchantId)
                .map(owner -> owner.getRole() == Role.MERCHANT)
                .orElse(false);
        if (!paidToMerchant) {
            throw ApiException.unprocessable("Only payments to a merchant can be refunded");
        }

        Map<Long, Account> locked = ledger.lock(merchantId, customerId);
        BigDecimal alreadyRefunded = refunds.totalRefunded(transferId);
        BigDecimal remaining = payment.getAmount().subtract(alreadyRefunded);
        BigDecimal amount = requestedAmount == null ? remaining : requestedAmount;
        if (remaining.signum() <= 0) {
            throw ApiException.unprocessable("This payment has already been fully refunded");
        }
        if (amount.compareTo(remaining) > 0) {
            throw ApiException.unprocessable("Refund is larger than what is left to refund");
        }
        Account merchant = locked.get(merchantId);
        if (!merchant.canPay(amount)) {
            throw ApiException.unprocessable("Insufficient funds");
        }

        Journal journal = ledger.move(Journal.Kind.REFUND, merchant, locked.get(customerId), amount);
        Refund refund = refunds.save(new Refund(transferId, amount, journal.getId()));
        return new RefundReceipt(refund.getId(), transferId, amount, alreadyRefunded.add(amount),
                refund.getCreatedAt());
    }
}
