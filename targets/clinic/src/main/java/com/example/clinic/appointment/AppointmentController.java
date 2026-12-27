package com.example.clinic.appointment;

import com.example.clinic.appointment.AppointmentDtos.AppointmentResponse;
import com.example.clinic.appointment.AppointmentDtos.BookingRequest;
import com.example.clinic.appointment.AppointmentDtos.RefundReceipt;
import com.example.clinic.appointment.AppointmentDtos.RefundRequest;
import com.example.clinic.security.TokenService;
import com.example.clinic.web.ApiException;
import jakarta.validation.Valid;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/appointments")
public class AppointmentController {

    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 64;

    private final AppointmentService appointmentService;
    private final RefundService refundService;

    public AppointmentController(AppointmentService appointmentService, RefundService refundService) {
        this.appointmentService = appointmentService;
        this.refundService = refundService;
    }

    @PostMapping
    public ResponseEntity<AppointmentResponse> book(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody BookingRequest request,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
        if (idempotencyKey != null && (idempotencyKey.isBlank() || idempotencyKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH)) {
            throw ApiException.badRequest("Idempotency-Key must be 1 to 64 characters");
        }
        AppointmentService.BookResult result = appointmentService.book(TokenService.userId(jwt), request, idempotencyKey);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.appointment());
    }

    @GetMapping("/{id}")
    public AppointmentResponse appointment(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return appointmentService.get(TokenService.userId(jwt), id);
    }

    @GetMapping
    public List<AppointmentResponse> mine(@AuthenticationPrincipal Jwt jwt) {
        return appointmentService.list(TokenService.userId(jwt));
    }

    @PostMapping("/{id}/cancel")
    public AppointmentResponse cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return appointmentService.cancel(TokenService.userId(jwt), id);
    }

    @PostMapping("/{id}/refunds")
    @ResponseStatus(HttpStatus.CREATED)
    public RefundReceipt refund(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @Valid @RequestBody RefundRequest request) {
        return refundService.refund(TokenService.userId(jwt), id, request.amount());
    }
}
