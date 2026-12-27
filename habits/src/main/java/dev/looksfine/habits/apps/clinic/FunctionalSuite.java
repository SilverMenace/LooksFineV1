package dev.looksfine.habits.apps.clinic;

import dev.looksfine.habits.kit.Api;
import dev.looksfine.habits.kit.CheckFailed;
import dev.looksfine.habits.kit.Person;
import dev.looksfine.habits.kit.Report.CheckResult;
import dev.looksfine.habits.kit.SetupFailed;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static dev.looksfine.habits.kit.World.formatMoney;

/**
 * The clinic's features, checked over HTTP the way a real client would use them: the right person doing
 * the right thing, plus common mistakes. A fix must keep all of these working.
 */
public final class FunctionalSuite {

    private record Check(String feature, String name, Runnable body) {
    }

    private final ClinicWorld world;
    private final Api api;

    public FunctionalSuite(ClinicWorld world) {
        this.world = world;
        this.api = world.api();
    }

    public List<CheckResult> run() {
        List<Check> checks = new ArrayList<>(List.of(
                new Check("Signing up and logging in", "sign up, log in, see your profile", this::signupAndLogin),
                new Check("Signing up and logging in", "wrong password is refused", this::wrongPassword),
                new Check("Doctors", "the admin adds a doctor who can log in and is listed", this::addDoctor),
                new Check("Slots", "a doctor publishes a slot and patients see it", this::publishSlot),
                new Check("Booking", "book a slot and pay the fee from credit", this::bookASlot),
                new Check("Booking", "can't book without enough credit", this::cannotBookWithoutCredit),
                new Check("Booking", "book with an idempotency key", this::bookWithKey),
                new Check("Appointments", "the patient and the doctor can both read the appointment", this::readAppointment),
                new Check("Appointments", "both people see the appointment in their list", this::listAppointments),
                new Check("Cancelling", "cancelling gives the fee back", this::cancelRefunds),
                new Check("Refunds", "a doctor refunds part of the fee", this::partialRefund),
                new Check("Refunds", "a refund can't be bigger than the fee", this::refundTooBig),
                new Check("Top-ups", "a signed top-up adds credit", this::topUpCredits),
                new Check("Top-ups", "a repeated top-up event is only counted once", this::topUpOnce),
                new Check("Password reset", "reset link sets a new password", this::passwordReset),
                new Check("Admin", "admin can list users", this::adminList),
                new Check("Admin", "admin can deactivate a doctor", this::deactivateDoctor)));
        Collections.shuffle(checks, world.random());

        List<CheckResult> results = new ArrayList<>();
        for (Check check : checks) {
            String problem = null;
            try {
                check.body().run();
            } catch (CheckFailed | SetupFailed e) {
                problem = e.getMessage();
            } catch (RuntimeException e) {
                problem = "Unexpected error: " + e.getMessage();
            }
            results.add(new CheckResult(check.feature(), check.name(), problem == null, problem));
        }
        return results;
    }

    private void signupAndLogin() {
        Person patient = world.patient();
        Api.Response me = world.profile(patient);
        expectStatus(me, 200, "Reading " + patient.name() + "'s own profile");
        expect(patient.email().equals(me.json().path("email").asString())
                        && patient.name().equals(me.json().path("displayName").asString())
                        && "PATIENT".equals(me.json().path("role").asString()),
                patient.name() + "'s profile shows the wrong name, email or role");
        expectMoney(world.credit(patient), BigDecimal.ZERO, patient.name() + "'s credit when they join");
    }

    private void wrongPassword() {
        Person patient = world.patient();
        Api.Response login = api.post(null, "/api/auth/login", Map.of("email", patient.email(), "password", "not-it"));
        expectStatus(login, 401, "Logging in with the wrong password");
    }

    private void addDoctor() {
        Person doctor = world.doctor();
        Person patient = world.patient();
        Api.Response me = world.profile(doctor);
        expectStatus(me, 200, "Reading " + doctor.name() + "'s own profile");
        expect("DOCTOR".equals(me.json().path("role").asString()), doctor.name() + " was added but isn't a doctor");
        Api.Response listed = world.doctors(patient);
        expectStatus(listed, 200, "Listing doctors");
        expect(containsId(listed.json(), doctor.userId()), doctor.name() + " is missing from the list of doctors");
    }

    private void publishSlot() {
        Person doctor = world.doctor();
        Person patient = world.patient();
        BigDecimal fee = world.money(10, 80);
        int capacity = 1 + world.random().nextInt(4);
        long slotId = world.slot(doctor, fee, capacity);
        Api.Response slots = world.slots(patient, doctor.userId());
        expectStatus(slots, 200, patient.name() + " listing " + doctor.name() + "'s slots");
        JsonNode slot = findById(slots.json(), slotId);
        expect(slot != null, "The slot " + doctor.name() + " published isn't listed");
        expectMoney(slot.path("fee").decimalValue(), fee, "The fee on the listed slot");
        expect(slot.path("capacity").asInt() == capacity && slot.path("available").asInt() == capacity,
                "The listed slot doesn't show " + capacity + " free seat(s)");
        expect(slot.path("doctorId").asLong() == doctor.userId(), "The listed slot belongs to the wrong doctor");
    }

    private void bookASlot() {
        Person doctor = world.doctor();
        Person patient = world.patient();
        BigDecimal start = world.money(100, 300);
        BigDecimal fee = world.money(10, 90);
        world.topUp(patient, start);
        long slotId = world.slot(doctor, fee, 2);
        Api.Response booked = world.book(patient, slotId);
        expectStatus(booked, 201, patient.name() + " booking " + doctor.name());
        expect("BOOKED".equals(booked.json().path("status").asString()), "A new appointment isn't marked as booked");
        expectMoney(booked.json().path("fee").decimalValue(), fee, "The fee on the appointment");
        expectMoney(world.credit(patient), start.subtract(fee), patient.name() + "'s credit after booking");
        JsonNode slot = findById(world.slots(patient, doctor.userId()).json(), slotId);
        expect(slot != null && slot.path("available").asInt() == 1, "The slot still shows both seats free after a booking");
    }

    private void cannotBookWithoutCredit() {
        Person doctor = world.doctor();
        Person patient = world.patient();
        BigDecimal start = world.money(10, 50);
        world.topUp(patient, start);
        long slotId = world.slot(doctor, start.add(new BigDecimal("0.01")));
        Api.Response booked = world.book(patient, slotId);
        expectStatus(booked, 422, patient.name() + " booking a slot that costs more than their credit");
        expectMoney(world.credit(patient), start, patient.name() + "'s credit after a refused booking");
    }

    private void bookWithKey() {
        Person doctor = world.doctor();
        Person patient = world.patient();
        BigDecimal start = world.money(100, 300);
        BigDecimal fee = world.money(10, 90);
        world.topUp(patient, start);
        long slotId = world.slot(doctor, fee, 3);
        Map<String, String> key = world.newKey();
        Api.Response first = world.book(patient, slotId, key);
        expectStatus(first, 201, patient.name() + " booking with an Idempotency-Key header");
        Api.Response again = world.book(patient, slotId, key);
        expect(again.ok(), "Sending the same booking again with the same Idempotency-Key gave HTTP " + again.status());
        expect(first.json().path("id").asLong() == again.json().path("id").asLong(),
                "The same Idempotency-Key gave two different appointments");
        expectMoney(world.credit(patient), start.subtract(fee), patient.name() + "'s credit after sending the booking twice");
    }

    private void readAppointment() {
        Person doctor = world.doctor();
        Person patient = world.patient();
        BigDecimal fee = world.money(10, 90);
        world.topUp(patient, fee.add(world.money(1, 50)));
        long slotId = world.slot(doctor, fee);
        long id = world.booked(patient, slotId);
        for (Person party : List.of(patient, doctor)) {
            Api.Response appointment = world.appointment(party, id);
            expectStatus(appointment, 200, party.name() + " opening the appointment");
            JsonNode json = appointment.json();
            expect(json.path("id").asLong() == id && json.path("slotId").asLong() == slotId,
                    "The appointment shows the wrong id or slot");
            expect(json.path("patient").path("id").asLong() == patient.userId()
                            && json.path("doctor").path("id").asLong() == doctor.userId(),
                    "The appointment shows the wrong patient or doctor");
            expectMoney(json.path("fee").decimalValue(), fee, "The fee on the appointment");
        }
    }

    private void listAppointments() {
        Person doctor = world.doctor();
        Person patient = world.patient();
        BigDecimal fee = world.money(10, 50);
        world.topUp(patient, fee.add(world.money(1, 50)));
        long id = world.booked(patient, world.slot(doctor, fee));
        for (Person party : List.of(patient, doctor)) {
            Api.Response list = world.appointments(party);
            expectStatus(list, 200, party.name() + " listing their appointments");
            expect(containsId(list.json(), id), party.name() + "'s appointment list is missing the appointment");
        }
    }

    private void cancelRefunds() {
        Person doctor = world.doctor();
        Person patient = world.patient();
        BigDecimal start = world.money(100, 300);
        BigDecimal fee = world.money(10, 90);
        world.topUp(patient, start);
        long id = world.booked(patient, world.slot(doctor, fee));
        expectMoney(world.credit(patient), start.subtract(fee), patient.name() + "'s credit after booking");
        Api.Response cancelled = world.cancel(patient, id);
        expectStatus(cancelled, 200, patient.name() + " cancelling their appointment");
        expect("CANCELLED".equals(cancelled.json().path("status").asString()), "A cancelled appointment isn't marked as cancelled");
        expectMoney(world.credit(patient), start, patient.name() + "'s credit after cancelling");
    }

    private void partialRefund() {
        Person doctor = world.doctor();
        Person patient = world.patient();
        BigDecimal fee = world.money(30, 90);
        BigDecimal part = world.money(1, 29);
        world.topUp(patient, fee);
        long id = world.booked(patient, world.slot(doctor, fee));
        Api.Response refund = world.refund(doctor, id, part);
        expectStatus(refund, 201, doctor.name() + " refunding part of the fee");
        expectMoney(refund.json().path("totalRefunded").decimalValue(), part, "The total refunded on the refund receipt");
        expectMoney(world.credit(patient), part, patient.name() + "'s credit after a partial refund");
        Api.Response appointment = world.appointment(patient, id);
        expectStatus(appointment, 200, patient.name() + " opening the refunded appointment");
        expectMoney(appointment.json().path("refunded").decimalValue(), part, "The refunded amount on the appointment");
    }

    private void refundTooBig() {
        Person doctor = world.doctor();
        Person patient = world.patient();
        BigDecimal fee = world.money(10, 60);
        world.topUp(patient, fee);
        long id = world.booked(patient, world.slot(doctor, fee));
        Api.Response refund = world.refund(doctor, id, fee.add(new BigDecimal("0.01")));
        expectStatus(refund, 422, doctor.name() + " refunding more than the fee");
        expectMoney(world.credit(patient), BigDecimal.ZERO, patient.name() + "'s credit after a refused refund");
    }

    private void topUpCredits() {
        Person patient = world.patient();
        BigDecimal amount = world.money(10, 500);
        world.topUp(patient, amount);
        expectMoney(world.credit(patient), amount, patient.name() + "'s credit after a top-up");
    }

    private void topUpOnce() {
        Person patient = world.patient();
        BigDecimal amount = world.money(10, 500);
        String event = api.json().writeValueAsString(Map.of("eventId", "evt-repeat-" + world.random().nextInt(1_000_000),
                "email", patient.email(), "amount", amount.toPlainString()));
        Map<String, String> signature = Map.of("X-Signature", world.sign(event));
        expectStatus(api.post(null, "/api/webhooks/top-up", event, signature), 200, "The first top-up event");
        expectStatus(api.post(null, "/api/webhooks/top-up", event, signature), 200, "The same top-up event again");
        expectMoney(world.credit(patient), amount, patient.name() + "'s credit after a repeated top-up event");
    }

    private void passwordReset() {
        Person patient = world.patient();
        expectStatus(api.post(null, "/api/auth/password-reset", Map.of("email", patient.email())), 202,
                "Asking for a reset link");
        String token = world.db().latestResetToken(patient.email());
        expect(token != null, "No reset email was sent to " + patient.name());
        String newPassword = "new-" + world.random().nextInt(1_000_000) + "-password";
        expectStatus(api.post(null, "/api/auth/password-reset/confirm",
                Map.of("token", token, "newPassword", newPassword)), 204, "Using the reset link");
        Api.Response login = api.post(null, "/api/auth/login", Map.of("email", patient.email(), "password", newPassword));
        expectStatus(login, 200, patient.name() + " logging in with the new password");
        Api.Response oldLogin = api.post(null, "/api/auth/login", Map.of("email", patient.email(), "password", patient.password()));
        expectStatus(oldLogin, 401, patient.name() + " logging in with the old password");
    }

    private void adminList() {
        Person patient = world.patient();
        Person doctor = world.doctor();
        Api.Response users = world.users(world.adminSession());
        expectStatus(users, 200, "The admin listing users");
        expect(users.body().contains(patient.email()), "The admin's user list is missing a new patient");
        expect(users.body().contains(doctor.email()), "The admin's user list is missing a new doctor");
    }

    private void deactivateDoctor() {
        Person doctor = world.doctor();
        Person admin = world.adminSession();
        expectStatus(world.deactivate(admin, doctor.userId()), 204, "The admin deactivating " + doctor.name());
        Api.Response users = world.users(admin);
        expectStatus(users, 200, "The admin listing users");
        JsonNode listed = findById(users.json(), doctor.userId());
        expect(listed != null && !listed.path("active").asBoolean(true),
                doctor.name() + " isn't shown as deactivated in the admin's user list");
    }

    private static JsonNode findById(JsonNode items, long id) {
        for (JsonNode item : items) {
            if (item.path("id").asLong() == id) {
                return item;
            }
        }
        return null;
    }

    private static boolean containsId(JsonNode items, long id) {
        return findById(items, id) != null;
    }

    private static void expect(boolean condition, String problem) {
        if (!condition) {
            throw new CheckFailed(problem);
        }
    }

    private static void expectStatus(Api.Response response, int expected, String what) {
        if (response.status() != expected) {
            throw new CheckFailed(what + " gave HTTP " + response.status() + " (expected " + expected + ")");
        }
    }

    private static void expectMoney(BigDecimal actual, BigDecimal expected, String what) {
        if (actual == null || actual.compareTo(expected) != 0) {
            throw new CheckFailed(what + " shows " + (actual == null ? "nothing" : formatMoney(actual))
                    + " instead of " + formatMoney(expected));
        }
    }
}
