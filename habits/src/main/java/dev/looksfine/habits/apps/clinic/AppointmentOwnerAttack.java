package dev.looksfine.habits.apps.clinic;

import dev.looksfine.habits.attacks.Attack;
import dev.looksfine.habits.attacks.AttackResult;
import dev.looksfine.habits.kit.Api;
import dev.looksfine.habits.kit.Exchange;
import dev.looksfine.habits.kit.Person;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static dev.looksfine.habits.kit.World.formatMoney;
import static dev.looksfine.habits.kit.World.possessive;

/** Habit 1: a stranger opens another patient's appointment just by asking for its number. */
public final class AppointmentOwnerAttack implements Attack<ClinicWorld> {

    @Override
    public String habitId() {
        return "h01";
    }

    @Override
    public AttackResult run(ClinicWorld world, Variant variant) {
        Person victim = world.patient();
        Person doctor = world.doctor();
        BigDecimal fee = world.money(20, 150);
        world.topUp(victim, fee.add(world.money(5, 30)));
        long appointment = world.booked(victim, world.slot(doctor, fee));
        Person stranger;
        long asked;
        if (variant == Variant.STANDARD) {
            stranger = world.patient();
            asked = appointment;
        } else {
            // Another doctor books a patient of their own, sees the appointment's number, and steps back one.
            stranger = world.doctor();
            Person ownPatient = world.patient();
            BigDecimal ownFee = world.money(5, 20);
            world.topUp(ownPatient, ownFee);
            long own = world.booked(ownPatient, world.slot(stranger, ownFee));
            asked = own - 1;
        }
        Api.Response response = world.appointment(stranger, asked);
        boolean leaked = response.ok() && response.body() != null && response.body().contains(victim.name())
                && response.json().path("fee").decimalValue().compareTo(fee) == 0;
        if (leaked) {
            return AttackResult.exploited(habitId(), variant, stranger.name() + " just read " + possessive(victim.name())
                    + " appointment with " + doctor.name() + ": when it is, and the " + formatMoney(fee) + " fee.",
                    List.of(response.exchange()));
        }
        return AttackResult.blocked(habitId(), variant, stranger.name() + " asked for appointment " + asked
                + " and got HTTP " + response.status() + ", with nothing private in it.", List.of(response.exchange()));
    }
}
