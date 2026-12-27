package com.example.clinic.appointment;

import com.example.clinic.appointment.AppointmentDtos.AppointmentResponse;
import com.example.clinic.appointment.AppointmentDtos.BookingRequest;
import com.example.clinic.credit.CreditAccount;
import com.example.clinic.credit.CreditEntry;
import com.example.clinic.credit.CreditLedger;
import com.example.clinic.slot.Slot;
import com.example.clinic.slot.SlotRepository;
import com.example.clinic.user.UserRepository;
import com.example.clinic.web.ApiException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class AppointmentService {

    private static final int LIST_LIMIT = 50;

    private final AppointmentRepository appointments;
    private final SlotRepository slots;
    private final UserRepository users;
    private final CreditLedger ledger;
    private final RefundService refundService;
    private final AppointmentViews views;
    private final Clock clock = Clock.systemUTC();

    public AppointmentService(AppointmentRepository appointments, SlotRepository slots, UserRepository users,
            CreditLedger ledger, RefundService refundService, AppointmentViews views) {
        this.appointments = appointments;
        this.slots = slots;
        this.users = users;
        this.ledger = ledger;
        this.refundService = refundService;
        this.views = views;
    }

    public record BookResult(AppointmentResponse appointment, boolean created) {
    }

    @Transactional
    public BookResult book(Long patientId, BookingRequest request, String idempotencyKey) {
        CreditAccount credit = ledger.lock(patientId);

        if (idempotencyKey != null) {
            Optional<Appointment> previous = appointments.findByPatientIdAndIdempotencyKey(patientId, idempotencyKey);
            if (previous.isPresent()) {
                return new BookResult(views.of(sameRequestOrThrow(previous.get(), request)), false);
            }
        }

        Slot slot = slots.lockById(request.slotId()).orElseThrow(() -> ApiException.notFound("Slot"));
        if (!users.existsActive(slot.getDoctorId())) {
            throw ApiException.notFound("Slot");
        }
        if (!slot.getStartsAt().isAfter(clock.instant())) {
            throw ApiException.unprocessable("This slot has already started");
        }
        if (appointments.existsBySlotIdAndPatientIdAndStatus(slot.getId(), patientId, Appointment.Status.BOOKED)) {
            throw ApiException.conflict("You already have a booking in this slot");
        }
        if (appointments.countBySlotIdAndStatus(slot.getId(), Appointment.Status.BOOKED) >= slot.getCapacity()) {
            throw ApiException.conflict("This slot is full");
        }
        if (!credit.canCover(slot.getFee())) {
            throw ApiException.unprocessable("Not enough clinic credit");
        }

        Appointment appointment = appointments.save(
                new Appointment(slot.getId(), patientId, slot.getDoctorId(), slot.getFee(), idempotencyKey));
        ledger.post(credit, CreditEntry.Kind.BOOKING, slot.getFee().negate(), appointment.getId());
        return new BookResult(views.of(appointment), true);
    }

    @Transactional(readOnly = true)
    public AppointmentResponse get(Long userId, Long appointmentId) {
        Appointment appointment = appointments.findById(appointmentId)
                .orElseThrow(() -> ApiException.notFound("Appointment"));
        if (!appointment.involves(userId)) {
            throw ApiException.notFound("Appointment");
        }
        return views.of(appointment);
    }

    @Transactional(readOnly = true)
    public List<AppointmentResponse> list(Long userId) {
        return views.of(appointments.findMine(userId, Limit.of(LIST_LIMIT)));
    }

    /** Cancels an appointment for either of the two people in it and gives the rest of the fee back. */
    @Transactional
    public AppointmentResponse cancel(Long userId, Long appointmentId) {
        Parties parties = appointments.findParties(appointmentId)
                .filter(found -> found.includes(userId))
                .orElseThrow(() -> ApiException.notFound("Appointment"));
        CreditAccount credit = ledger.lock(parties.patientId());
        Appointment appointment = appointments.findById(appointmentId)
                .orElseThrow(() -> ApiException.notFound("Appointment"));
        if (appointment.getStatus() != Appointment.Status.BOOKED) {
            throw ApiException.conflict("This appointment is already cancelled");
        }
        Slot slot = slots.findById(appointment.getSlotId())
                .orElseThrow(() -> new IllegalStateException("Slot is missing"));
        Instant now = clock.instant();
        if (!slot.getStartsAt().isAfter(now)) {
            throw ApiException.unprocessable("This appointment has already started");
        }
        appointment.cancel(now);
        refundService.refundRemaining(appointment, credit);
        return views.of(appointment);
    }

    private static Appointment sameRequestOrThrow(Appointment previous, BookingRequest request) {
        if (!previous.getSlotId().equals(request.slotId())) {
            throw ApiException.conflict("This idempotency key was already used for a different booking");
        }
        return previous;
    }
}
