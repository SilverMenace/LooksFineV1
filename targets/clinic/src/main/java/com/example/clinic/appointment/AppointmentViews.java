package com.example.clinic.appointment;

import com.example.clinic.appointment.AppointmentDtos.AppointmentResponse;
import com.example.clinic.appointment.AppointmentDtos.Party;
import com.example.clinic.slot.Slot;
import com.example.clinic.slot.SlotRepository;
import com.example.clinic.user.User;
import com.example.clinic.user.UserRepository;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Turns appointments into responses, looking up the slots and both people's names in one query each. */
@Component
class AppointmentViews {

    private final SlotRepository slots;
    private final UserRepository users;
    private final RefundRepository refunds;

    AppointmentViews(SlotRepository slots, UserRepository users, RefundRepository refunds) {
        this.slots = slots;
        this.users = users;
        this.refunds = refunds;
    }

    AppointmentResponse of(Appointment appointment) {
        return of(List.of(appointment)).getFirst();
    }

    List<AppointmentResponse> of(List<Appointment> appointments) {
        Set<Long> slotIds = new HashSet<>();
        Set<Long> userIds = new HashSet<>();
        for (Appointment appointment : appointments) {
            slotIds.add(appointment.getSlotId());
            userIds.add(appointment.getDoctorId());
            userIds.add(appointment.getPatientId());
        }
        Map<Long, Slot> slotsById = slotIds.isEmpty() ? Map.of()
                : slots.findAllById(slotIds).stream().collect(Collectors.toMap(Slot::getId, Function.identity()));
        Map<Long, User> usersById = userIds.isEmpty() ? Map.of()
                : users.findAllById(userIds).stream().collect(Collectors.toMap(User::getId, Function.identity()));
        return appointments.stream()
                .map(appointment -> {
                    Slot slot = slotsById.get(appointment.getSlotId());
                    return new AppointmentResponse(
                            appointment.getId(),
                            appointment.getStatus(),
                            slot.getId(),
                            slot.getStartsAt(),
                            slot.getDurationMinutes(),
                            party(usersById.get(appointment.getDoctorId())),
                            party(usersById.get(appointment.getPatientId())),
                            appointment.getFee(),
                            refunds.totalRefunded(appointment.getId()),
                            appointment.getCreatedAt());
                })
                .toList();
    }

    private static Party party(User user) {
        return new Party(user.getId(), user.getDisplayName());
    }
}
