package com.example.clinic.topup;

import com.example.clinic.credit.CreditAccount;
import com.example.clinic.credit.CreditEntry;
import com.example.clinic.credit.CreditLedger;
import com.example.clinic.user.Role;
import com.example.clinic.user.User;
import com.example.clinic.user.UserRepository;
import com.example.clinic.web.ApiException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.DecimalMax;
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
import java.util.Set;

@Service
public class TopUpService {

    public record TopUpEvent(
            @NotBlank @Size(max = 64) String eventId,
            @NotBlank @Email String email,
            @NotNull @DecimalMin("0.01") @DecimalMax("10000.00") @Digits(integer = 5, fraction = 2) BigDecimal amount) {
    }

    public record TopUpResult(String eventId, String status) {
    }

    private final WebhookSignature signature;
    private final JsonMapper json;
    private final Validator validator;
    private final UserRepository users;
    private final TopUpRepository topUps;
    private final CreditLedger ledger;

    public TopUpService(WebhookSignature signature, JsonMapper json, Validator validator, UserRepository users,
            TopUpRepository topUps, CreditLedger ledger) {
        this.signature = signature;
        this.json = json;
        this.validator = validator;
        this.users = users;
        this.topUps = topUps;
        this.ledger = ledger;
    }

    @Transactional
    public TopUpResult handle(byte[] body, String signatureHeader) {
        if (!signature.matches(body, signatureHeader)) {
            throw ApiException.unauthorized("Invalid signature");
        }
        TopUpEvent event = parse(body);
        Long patientId = users.findByEmail(event.email().trim())
                .filter(user -> user.getRole() == Role.PATIENT)
                .map(User::getId)
                .orElseThrow(() -> ApiException.unprocessable("No patient account for this event"));

        // A patient's top-ups run one at a time because of this lock, so the repeat check below can't race.
        CreditAccount credit = ledger.lock(patientId);
        if (topUps.existsByEventId(event.eventId())) {
            return new TopUpResult(event.eventId(), "duplicate");
        }
        CreditEntry entry = ledger.post(credit, CreditEntry.Kind.TOP_UP, event.amount(), null);
        topUps.save(new TopUp(event.eventId(), patientId, event.amount(), entry.getId()));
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
