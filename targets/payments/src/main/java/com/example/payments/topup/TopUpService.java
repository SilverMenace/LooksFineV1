package com.example.payments.topup;

import com.example.payments.ledger.Account;
import com.example.payments.ledger.AccountRepository;
import com.example.payments.ledger.Journal;
import com.example.payments.ledger.Ledger;
import com.example.payments.user.UserRepository;
import com.example.payments.web.ApiException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

@Service
public class TopUpService {

    static final String CLEARING_ACCOUNT = "top-up-clearing";

    public record TopUpEvent(
            @NotBlank @Size(max = 64) String eventId,
            @NotBlank @Email String email,
            @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal amount) {
    }

    public record TopUpResult(String eventId, String status) {
    }

    private final WebhookSignature signature;
    private final JsonMapper json;
    private final Validator validator;
    private final UserRepository users;
    private final AccountRepository accounts;
    private final TopUpRepository topUps;
    private final Ledger ledger;

    public TopUpService(WebhookSignature signature, JsonMapper json, Validator validator, UserRepository users,
            AccountRepository accounts, TopUpRepository topUps, Ledger ledger) {
        this.signature = signature;
        this.json = json;
        this.validator = validator;
        this.users = users;
        this.accounts = accounts;
        this.topUps = topUps;
        this.ledger = ledger;
    }

    @Transactional
    public TopUpResult handle(byte[] body, String signatureHeader) {
        if (!signature.matches(body, signatureHeader)) {
            throw ApiException.unauthorized("Invalid signature");
        }
        TopUpEvent event = parse(body);
        Long accountId = users.findByEmail(event.email())
                .flatMap(user -> accounts.findIdByUserId(user.getId()))
                .orElseThrow(() -> ApiException.unprocessable("No account for " + event.email()));
        Long clearingId = accounts.findSystemAccountId(CLEARING_ACCOUNT)
                .orElseThrow(() -> new IllegalStateException("Clearing account is missing"));

        // Every top-up locks the clearing account, so checking for a repeat here can't race.
        Map<Long, Account> locked = ledger.lock(clearingId, accountId);
        if (topUps.existsByEventId(event.eventId())) {
            return new TopUpResult(event.eventId(), "duplicate");
        }
        Journal journal = ledger.move(Journal.Kind.TOP_UP, locked.get(clearingId), locked.get(accountId),
                event.amount());
        topUps.save(new TopUp(event.eventId(), accountId, event.amount(), journal.getId()));
        return new TopUpResult(event.eventId(), "credited");
    }

    private TopUpEvent parse(byte[] body) {
        TopUpEvent event;
        try {
            event = json.readValue(body, TopUpEvent.class);
        } catch (JacksonException e) {
            throw ApiException.badRequest("Event could not be read");
        }
        Set<ConstraintViolation<TopUpEvent>> violations = validator.validate(event);
        if (!violations.isEmpty()) {
            throw ApiException.badRequest("Event is invalid");
        }
        return event;
    }
}
