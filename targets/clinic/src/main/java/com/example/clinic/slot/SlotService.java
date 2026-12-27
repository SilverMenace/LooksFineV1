package com.example.clinic.slot;

import com.example.clinic.appointment.Appointment;
import com.example.clinic.appointment.AppointmentRepository;
import com.example.clinic.slot.SlotDtos.PublishSlotRequest;
import com.example.clinic.slot.SlotDtos.SlotResponse;
import com.example.clinic.user.Doctor;
import com.example.clinic.user.DoctorRepository;
import com.example.clinic.user.User;
import com.example.clinic.user.UserRepository;
import com.example.clinic.web.ApiException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class SlotService {

    private static final int LIST_LIMIT = 50;
    private static final Duration MAX_ADVANCE = Duration.ofDays(180);

    private final SlotRepository slots;
    private final DoctorRepository doctors;
    private final UserRepository users;
    private final AppointmentRepository appointments;
    private final Clock clock = Clock.systemUTC();

    public SlotService(SlotRepository slots, DoctorRepository doctors, UserRepository users,
            AppointmentRepository appointments) {
        this.slots = slots;
        this.doctors = doctors;
        this.users = users;
        this.appointments = appointments;
    }

    @Transactional
    public SlotResponse publish(Long doctorUserId, PublishSlotRequest request) {
        if (!doctors.existsById(doctorUserId)) {
            throw ApiException.notFound("Doctor");
        }
        Instant now = clock.instant();
        Instant startsAt = request.startsAt().truncatedTo(ChronoUnit.MICROS);
        if (!startsAt.isAfter(now)) {
            throw ApiException.unprocessable("A slot must start in the future");
        }
        if (startsAt.isAfter(now.plus(MAX_ADVANCE))) {
            throw ApiException.unprocessable("Slots can be published up to 180 days ahead");
        }
        int capacity = request.capacity() == null ? 1 : request.capacity();
        Slot slot = slots.save(new Slot(doctorUserId, startsAt, request.durationMinutes(), capacity,
                request.fee().setScale(2)));
        return responses(List.of(slot)).getFirst();
    }

    /** Slots that haven't started yet, soonest first, for doctors who are still taking bookings. */
    @Transactional(readOnly = true)
    public List<SlotResponse> upcoming(Long doctorId) {
        Instant now = clock.instant();
        List<Slot> found = doctorId == null
                ? slots.findOpen(now, Limit.of(LIST_LIMIT))
                : slots.findOpenByDoctor(doctorId, now, Limit.of(LIST_LIMIT));
        return responses(found);
    }

    private List<SlotResponse> responses(List<Slot> found) {
        Set<Long> doctorIds = new HashSet<>();
        for (Slot slot : found) {
            doctorIds.add(slot.getDoctorId());
        }
        Map<Long, User> names = doctorIds.isEmpty() ? Map.of()
                : users.findAllById(doctorIds).stream().collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, Doctor> profiles = doctorIds.isEmpty() ? Map.of()
                : doctors.findAllById(doctorIds).stream()
                        .collect(Collectors.toMap(Doctor::getUserId, Function.identity()));
        return found.stream()
                .map(slot -> new SlotResponse(
                        slot.getId(),
                        slot.getDoctorId(),
                        names.get(slot.getDoctorId()).getDisplayName(),
                        profiles.get(slot.getDoctorId()).getSpecialty(),
                        slot.getStartsAt(),
                        slot.getDurationMinutes(),
                        slot.getCapacity(),
                        slot.getCapacity() - (int) appointments.countBySlotIdAndStatus(slot.getId(),
                                Appointment.Status.BOOKED),
                        slot.getFee()))
                .toList();
    }
}
