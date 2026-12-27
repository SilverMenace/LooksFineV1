package com.example.payments.transfer;

import com.example.payments.ledger.Account;
import com.example.payments.ledger.AccountRepository;
import com.example.payments.ledger.Journal;
import com.example.payments.ledger.Ledger;
import com.example.payments.transfer.TransferDtos.Receipt;
import com.example.payments.transfer.TransferDtos.TransferRequest;
import com.example.payments.user.User;
import com.example.payments.user.UserRepository;
import com.example.payments.web.ApiException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class TransferService {

    private static final int SEARCH_LIMIT = 50;

    private final AccountRepository accounts;
    private final UserRepository users;
    private final TransferRepository transfers;
    private final Ledger ledger;
    private final Receipts receipts;

    public TransferService(AccountRepository accounts, UserRepository users, TransferRepository transfers,
            Ledger ledger, Receipts receipts) {
        this.accounts = accounts;
        this.users = users;
        this.transfers = transfers;
        this.ledger = ledger;
        this.receipts = receipts;
    }

    public record SendResult(Receipt receipt, boolean created) {
    }

    @Transactional
    public SendResult send(Long senderUserId, TransferRequest request, String idempotencyKey) {
        Long senderId = accountIdOf(senderUserId);
        User recipientUser = users.findByEmail(request.to().trim())
                .orElseThrow(() -> ApiException.notFound("Recipient"));
        Long recipientId = accountIdOf(recipientUser.getId());
        if (senderId.equals(recipientId)) {
            throw ApiException.unprocessable("You can't send money to yourself");
        }

        Map<Long, Account> locked = ledger.lock(senderId, recipientId);
        Account sender = locked.get(senderId);
        Account recipient = locked.get(recipientId);

        if (idempotencyKey != null) {
            Optional<Transfer> previous = transfers.findBySenderAccountIdAndIdempotencyKey(senderId, idempotencyKey);
            if (previous.isPresent()) {
                return new SendResult(receipts.of(sameRequestOrThrow(previous.get(), recipientId, request)), false);
            }
        }

        if (!sender.canPay(request.amount())) {
            throw ApiException.unprocessable("Insufficient funds");
        }
        Journal journal = ledger.move(Journal.Kind.TRANSFER, sender, recipient, request.amount());
        Transfer transfer = transfers.save(new Transfer(senderId, recipientId, request.amount(), request.note(),
                idempotencyKey, journal.getId()));
        return new SendResult(receipts.of(transfer), true);
    }

    @Transactional(readOnly = true)
    public Receipt receipt(Long userId, Long transferId) {
        Transfer transfer = transfers.findById(transferId).orElseThrow(() -> ApiException.notFound("Receipt"));
        if (!transfer.involves(accountIdOf(userId))) {
            throw ApiException.notFound("Receipt");
        }
        return receipts.of(transfer);
    }

    @Transactional(readOnly = true)
    public List<Receipt> search(Long userId, String text, LocalDate from, LocalDate to) {
        String pattern = "%" + escapeLike(text == null ? "" : text.trim().toLowerCase()) + "%";
        Instant start = from == null ? Instant.EPOCH : from.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant end = to == null ? Instant.parse("9999-01-01T00:00:00Z")
                : to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        if (!start.isBefore(end)) {
            throw ApiException.badRequest("'from' must not be after 'to'");
        }
        return receipts.of(transfers.search(accountIdOf(userId), pattern, start, end, Limit.of(SEARCH_LIMIT)));
    }

    private Long accountIdOf(Long userId) {
        return accounts.findIdByUserId(userId).orElseThrow(() -> ApiException.notFound("Account"));
    }

    private static Transfer sameRequestOrThrow(Transfer previous, Long recipientId, TransferRequest request) {
        if (!previous.getRecipientAccountId().equals(recipientId)
                || previous.getAmount().compareTo(request.amount()) != 0) {
            throw ApiException.conflict("This idempotency key was already used for a different payment");
        }
        return previous;
    }

    private static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
