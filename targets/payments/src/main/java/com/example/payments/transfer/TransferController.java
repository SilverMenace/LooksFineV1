package com.example.payments.transfer;

import com.example.payments.security.TokenService;
import com.example.payments.transfer.TransferDtos.Receipt;
import com.example.payments.transfer.TransferDtos.RefundReceipt;
import com.example.payments.transfer.TransferDtos.RefundRequest;
import com.example.payments.transfer.TransferDtos.TransferRequest;
import com.example.payments.web.ApiException;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/transfers")
public class TransferController {

    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 64;

    private final TransferService transferService;
    private final RefundService refundService;

    public TransferController(TransferService transferService, RefundService refundService) {
        this.transferService = transferService;
        this.refundService = refundService;
    }

    @PostMapping
    public ResponseEntity<Receipt> send(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody TransferRequest request,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
        if (idempotencyKey != null && (idempotencyKey.isBlank() || idempotencyKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH)) {
            throw ApiException.badRequest("Idempotency-Key must be 1 to 64 characters");
        }
        TransferService.SendResult result = transferService.send(TokenService.userId(jwt), request, idempotencyKey);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.receipt());
    }

    @GetMapping("/{id}")
    public Receipt receipt(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return transferService.receipt(TokenService.userId(jwt), id);
    }

    @GetMapping
    public List<Receipt> search(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return transferService.search(TokenService.userId(jwt), q, from, to);
    }

    @PostMapping("/{id}/refunds")
    @ResponseStatus(HttpStatus.CREATED)
    public RefundReceipt refund(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @Valid @RequestBody(required = false) RefundRequest request) {
        return refundService.refund(TokenService.userId(jwt), id, request == null ? null : request.amount());
    }
}
