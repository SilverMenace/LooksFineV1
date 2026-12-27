package dev.looksfine.habits.apps.clinic;

import dev.looksfine.habits.kit.Api;
import dev.looksfine.habits.kit.Db;
import dev.looksfine.habits.kit.Person;
import dev.looksfine.habits.kit.SetupFailed;
import dev.looksfine.habits.kit.World;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Deque;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The clinic app's people and actions: patients, doctors, slots, bookings, credit and refunds. */
public final class ClinicWorld extends World {

    private static final List<String> PATIENTS = List.of("Asha", "Ravi", "Meera", "Kabir", "Priya", "Arjun",
            "Neha", "Vikram", "Sara", "Dev", "Isha", "Rohan", "Anya", "Zoya", "Tara", "Nikhil", "Leela", "Omar",
            "Maya", "Jonas", "Farah", "Ishaan", "Kavya", "Sam");
    private static final List<String> DOCTORS = List.of("Dr Mehta", "Dr Rao", "Dr Iyer", "Dr Banerjee",
            "Dr Khan", "Dr Fernandes", "Dr Menon", "Dr Kapoor", "Dr Nair", "Dr Sethi", "Dr Joshi", "Dr Bose");
    private static final List<String> SPECIALTIES = List.of("General practice", "Dermatology", "Paediatrics",
            "Cardiology", "Orthopaedics", "ENT", "Dentistry", "Ophthalmology");

    private final Deque<String> patients;
    private final Deque<String> doctors;
    private Person admin;

    public ClinicWorld(Api api, Db db, long seed, Secrets secrets) {
        super(api, db, seed, secrets);
        this.patients = shuffled(PATIENTS);
        this.doctors = shuffled(DOCTORS);
    }

    /** The admin, logged in once and reused (admin() itself logs in every time). */
    public Person adminSession() {
        if (admin == null) {
            admin = admin();
        }
        return admin;
    }

    public Person patient() {
        return signup(nextName(patients, PATIENTS));
    }

    public Person signup(String name) {
        String email = newEmail(name);
        String password = newPassword();
        Api.Response created = api().post(null, "/api/auth/signup",
                Map.of("email", email, "password", password, "displayName", name));
        if (created.status() != 201) {
            throw new SetupFailed("Signing up " + name, created);
        }
        long userId = created.json().path("id").asLong();
        return new Person(name, email, password, userId, login(email, password), false);
    }

    /** A doctor with a random specialty. Doctors only come from the admin API. */
    public Person doctor() {
        return doctor(nextName(doctors, DOCTORS), pick(SPECIALTIES));
    }

    public Person doctor(String name, String specialty) {
        String email = newEmail(name);
        String password = newPassword();
        Api.Response created = api().post(adminSession(), "/api/admin/doctors", Map.of("email", email,
                "password", password, "displayName", name, "specialty", specialty));
        if (created.status() != 201) {
            throw new SetupFailed("Creating " + name, created);
        }
        long userId = created.json().path("id").asLong();
        return new Person(name, email, password, userId, login(email, password), false);
    }

    /** Adds clinic credit the way the card provider would: a signed webhook call. */
    public Api.Response topUp(Person patient, BigDecimal amount) {
        String event = api().json().writeValueAsString(Map.of(
                "eventId", newEventId(),
                "email", patient.email(),
                "amount", amount.toPlainString()));
        Api.Response response = api().post(null, "/api/webhooks/top-up", event, Map.of("X-Signature", sign(event)));
        if (!response.ok()) {
            throw new SetupFailed("Topping up " + patient.name(), response);
        }
        return response;
    }

    public BigDecimal credit(Person patient) {
        Api.Response credit = api().get(patient, "/api/credit");
        if (!credit.ok()) {
            throw new SetupFailed("Reading " + patient.name() + "'s credit", credit);
        }
        return credit.json().path("balance").decimalValue();
    }

    /** A time one to five weeks out, on a five minute mark, different every call. */
    public Instant newStart() {
        return Instant.now().plus(Duration.ofDays(7 + random().nextInt(28)))
                .plus(Duration.ofMinutes(5L * random().nextInt(200))).truncatedTo(ChronoUnit.SECONDS);
    }

    /** Publishes a slot and returns the response, whatever it was. */
    public Api.Response publishSlot(Person doctor, BigDecimal fee, int capacity, Instant startsAt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("startsAt", startsAt.toString());
        body.put("durationMinutes", pick(List.of(15, 20, 30, 45, 60)));
        body.put("capacity", capacity);
        body.put("fee", fee.toPlainString());
        return api().post(doctor, "/api/slots", body);
    }

    /** Publishes a one-seat slot and returns its id. */
    public long slot(Person doctor, BigDecimal fee) {
        return slot(doctor, fee, 1);
    }

    public long slot(Person doctor, BigDecimal fee, int capacity) {
        Api.Response published = publishSlot(doctor, fee, capacity, newStart());
        if (published.status() != 201) {
            throw new SetupFailed(doctor.name() + " publishing a slot", published);
        }
        return published.json().path("id").asLong();
    }

    /** The upcoming slots, all of them or one doctor's. */
    public Api.Response slots(Person viewer, Long doctorId) {
        return api().get(viewer, doctorId == null ? "/api/slots" : "/api/slots?doctorId=" + doctorId);
    }

    public Api.Response doctors(Person viewer) {
        return api().get(viewer, "/api/doctors");
    }

    public Api.Response book(Person patient, long slotId, Map<String, String> headers) {
        return api().post(patient, "/api/appointments", Map.of("slotId", slotId), headers);
    }

    public Api.Response book(Person patient, long slotId) {
        return book(patient, slotId, Map.of());
    }

    /** Books and returns the appointment id, failing the setup if the booking didn't go through. */
    public long booked(Person patient, long slotId) {
        Api.Response response = book(patient, slotId);
        if (response.status() != 201) {
            throw new SetupFailed(patient.name() + " booking a slot", response);
        }
        return response.json().path("id").asLong();
    }

    public Api.Response appointment(Person who, long appointmentId) {
        return api().get(who, "/api/appointments/" + appointmentId);
    }

    public Api.Response appointments(Person who) {
        return api().get(who, "/api/appointments");
    }

    public Api.Response cancel(Person who, long appointmentId) {
        return api().post(who, "/api/appointments/" + appointmentId + "/cancel", null);
    }

    public Api.Response refund(Person doctor, long appointmentId, BigDecimal amount) {
        return api().post(doctor, "/api/appointments/" + appointmentId + "/refunds",
                Map.of("amount", amount.toPlainString()));
    }

    public Api.Response profile(Person who) {
        return api().get(who, "/api/me");
    }

    public Api.Response users(Person admin) {
        return api().get(admin, "/api/admin/users");
    }

    public Api.Response deactivate(Person admin, long doctorId) {
        return api().post(admin, "/api/admin/doctors/" + doctorId + "/deactivate", null);
    }

    /** A fresh Idempotency-Key header value (at most 64 characters). */
    public Map<String, String> newKey() {
        return Map.of("Idempotency-Key", "booking-" + HexFormat.of().toHexDigits(random().nextLong()));
    }
}
