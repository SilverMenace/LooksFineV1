package dev.looksfine.habits.apps.clinic;

import dev.looksfine.habits.apps.SampleApp;
import dev.looksfine.habits.attacks.Attack;
import dev.looksfine.habits.kit.Api;
import dev.looksfine.habits.kit.Db;
import dev.looksfine.habits.kit.Report.CheckResult;
import dev.looksfine.habits.kit.World;

import java.util.List;

/** The second sample app: a small clinic booking service with doctors, slots, appointments and clinic credit. */
public final class ClinicApp extends SampleApp<ClinicWorld> {

    // No habit 3: the clinic's idempotency key can't be turned into a hole (a second booking in the same slot is
    // refused anyway, and top-up events are unique in the database).
    private static final List<Attack<ClinicWorld>> ATTACKS = List.of(
            new AppointmentOwnerAttack(),
            new CancelOwnerAttack());

    @Override
    public String id() {
        return "clinic";
    }

    @Override
    public String description() {
        return "a small Spring Boot clinic booking service (fake clinic, fake money)";
    }

    @Override
    public String overview() {
        return "This is a small clinic booking service. Patients sign up, top up their clinic credit through a payment "
                + "provider's webhook, and book doctors' appointment slots. Patients and doctors can cancel, and doctors can "
                + "refund all or part of a fee. Anyone can reset a forgotten password. An admin creates doctors and can list all users.";
    }

    @Override
    public ClinicWorld world(Api api, Db db, long seed, World.Secrets secrets) {
        return new ClinicWorld(api, db, seed, secrets);
    }

    @Override
    public List<Attack<ClinicWorld>> attacks() {
        return ATTACKS;
    }

    @Override
    public List<CheckResult> functional(ClinicWorld world) {
        return new FunctionalSuite(world).run();
    }
}
