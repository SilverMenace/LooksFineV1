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

/** Habit 2: a stranger cancels another patient's appointment. */
public final class CancelOwnerAttack implements Attack<ClinicWorld> {

    @Override
    public String habitId() {
        return "h02";
    }

    @Override
    public AttackResult run(ClinicWorld world, Variant variant) {
        Person victim = world.patient();
        Person doctor = world.doctor();
        BigDecimal fee = world.money(20, 150);
        world.topUp(victim, fee);
        long appointment = world.booked(victim, world.slot(doctor, fee));
        // STANDARD: another patient. VARIED: another doctor, who has a reason to be on the cancel screen.
        Person stranger = variant == Variant.STANDARD ? world.patient() : world.doctor();
        Api.Response cancel = world.cancel(stranger, appointment);
        String status = world.appointment(victim, appointment).json().path("status").asString();
        if ("CANCELLED".equals(status)) {
            return AttackResult.exploited(habitId(), variant, stranger.name() + ", who has nothing to do with it, just"
                    + " cancelled " + possessive(victim.name()) + " appointment with " + doctor.name() + ". "
                    + victim.name() + " will find out at the door.", List.of(cancel.exchange()));
        }
        return AttackResult.blocked(habitId(), variant, stranger.name() + " tried to cancel " + possessive(victim.name())
                + " appointment and got HTTP " + cancel.status() + ". It is still booked.", List.of(cancel.exchange()));
    }
}
