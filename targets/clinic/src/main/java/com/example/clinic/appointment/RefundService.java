package com.example.clinic.appointment;

import com.example.clinic.appointment.AppointmentDtos.RefundReceipt;
import com.example.clinic.credit.CreditAccount;
import com.example.clinic.credit.CreditEntry;
import com.example.clinic.credit.CreditLedger;
import com.example.clinic.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
public class RefundService {

    private final AppointmentRepository appointments;
    private final RefundRepository refunds;
    private final CreditLedger ledger;

    public RefundService(AppointmentRepository appointments, RefundRepository refunds, CreditLedger ledger) {
        this.appointments = appointments;
        this.refunds = refunds;
        this.ledger = ledger;
    }

    /** A doctor gives back all or part of the fee for one of their appointments, as clinic credit. */
    @Transactional
    public RefundReceipt refund(Long doctorUserId, Long appointmentId, BigDecimal amount) {
        Parties parties = appointments.findParties(appointmentId)
                .filter(found -> found.doctorId().equals(doctorUserId))
                .orElseThrow(() -> ApiException.notFound("Appointment"));
        CreditAccount credit = ledger.lock(parties.patientId());
        Appointment appointment = appointments.findById(appointmentId)
                .orElseThrow(() -> ApiException.notFound("Appointment"));

        BigDecimal alreadyRefunded = refunds.totalRefunded(appointmentId);
        BigDecimal remaining = appointment.getFee().subtract(alreadyRefunded);
        if (remaining.signum() <= 0) {
            throw ApiException.unprocessable("This appointment has already been fully refunded");
        }
        if (amount.compareTo(remaining) > 0) {
            throw ApiException.unprocessable("Refund is larger than what is left to refund");
        }

        Refund refund = issue(appointment, credit, amount);
        return new RefundReceipt(refund.getId(), appointmentId, amount, alreadyRefunded.add(amount),
                refund.getCreatedAt());
    }

    /** Gives back whatever part of the fee has not been refunded yet. Used when an appointment is cancelled. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void refundRemaining(Appointment appointment, CreditAccount credit) {
        BigDecimal remaining = appointment.getFee().subtract(refunds.totalRefunded(appointment.getId()));
        if (remaining.signum() > 0) {
            issue(appointment, credit, remaining);
        }
    }

    private Refund issue(Appointment appointment, CreditAccount credit, BigDecimal amount) {
        CreditEntry entry = ledger.post(credit, CreditEntry.Kind.REFUND, amount, appointment.getId());
        return refunds.save(new Refund(appointment.getId(), amount, entry.getId()));
    }
}
