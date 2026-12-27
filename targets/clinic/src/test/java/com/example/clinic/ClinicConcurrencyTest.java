package com.example.clinic;

import com.example.clinic.appointment.AppointmentDtos.BookingRequest;
import com.example.clinic.appointment.AppointmentService;
import com.example.clinic.appointment.RefundService;
import com.example.clinic.topup.TopUpService;
import com.example.clinic.user.PasswordResetService;
import com.example.clinic.web.ApiException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Hammers the services from many threads at once and then checks the books.
 * Slow, so it runs on its own: mvn test -Dgroups=concurrency -DexcludedGroups=
 */
@Tag("concurrency")
class ClinicConcurrencyTest extends ApiTest {

    private static final int THREADS = 16;
    private static final Pattern TOKEN = Pattern.compile("token=([A-Za-z0-9_-]+)");

    @Autowired
    AppointmentService appointments;

    @Autowired
    RefundService refunds;

    @Autowired
    TopUpService topUps;

    @Autowired
    PasswordResetService resets;

    @Test
    void parallelBookingsNeverOverbookASlot() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        long slotId = publishSlot(doctor, Instant.now().plus(Duration.ofDays(2)), 30, 3, "40.00").get("id").asLong();
        List<TestUser> patients = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            TestUser patient = patient("Patient" + i);
            topUp(patient, "100.00");
            patients.add(patient);
        }
        AtomicInteger booked = new AtomicInteger();
        AtomicInteger turnedAway = new AtomicInteger();

        List<Callable<Void>> tasks = new ArrayList<>();
        for (TestUser patient : patients) {
            tasks.add(() -> {
                try {
                    appointments.book(patient.id(), new BookingRequest(slotId), null);
                    booked.incrementAndGet();
                } catch (ApiException e) {
                    assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
                    turnedAway.incrementAndGet();
                }
                return null;
            });
        }
        runAllAtOnce(tasks);

        assertThat(booked.get()).isEqualTo(3);
        assertThat(turnedAway.get()).isEqualTo(9);
        Long taken = jdbc.queryForObject(
                "select count(*) from appointments where slot_id = ? and status = 'BOOKED'", Long.class, slotId);
        assertThat(taken).isEqualTo(3L);
        assertMoney(totalCreditOf(patients), "1080.00");
        ClinicChecks.assertConsistent(jdbc);
    }

    @Test
    void racingToSpendTheSameCreditOnlyLetsOneWin() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "50.00");
        List<Long> slotIds = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            slotIds.add(publishSlot(doctor, Instant.now().plus(Duration.ofDays(2 + i)), 30, 1, "40.00").get("id").asLong());
        }
        AtomicInteger succeeded = new AtomicInteger();

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS * 2; i++) {
            long slotId = slotIds.get(i % slotIds.size());
            tasks.add(() -> {
                try {
                    appointments.book(asha.id(), new BookingRequest(slotId), null);
                    succeeded.incrementAndGet();
                } catch (ApiException e) {
                    assertThat(e.status()).isIn(HttpStatus.UNPROCESSABLE_CONTENT, HttpStatus.CONFLICT);
                }
                return null;
            });
        }
        runAllAtOnce(tasks);

        assertThat(succeeded.get()).isEqualTo(1);
        assertMoney(creditOf(asha), "10.00");
        ClinicChecks.assertConsistent(jdbc);
    }

    @Test
    void parallelRetriesWithOneIdempotencyKeyBookOnce() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long slotId = publishSlot(doctor, Instant.now().plus(Duration.ofDays(2)), 30, 5, "20.00").get("id").asLong();
        ConcurrentLinkedQueue<Long> appointmentIds = new ConcurrentLinkedQueue<>();

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS * 2; i++) {
            tasks.add(() -> {
                appointmentIds.add(appointments.book(asha.id(), new BookingRequest(slotId), "same-key")
                        .appointment().id());
                return null;
            });
        }
        runAllAtOnce(tasks);

        assertThat(appointmentIds).hasSize(THREADS * 2);
        assertThat(appointmentIds.stream().distinct()).hasSize(1);
        assertMoney(creditOf(asha), "80.00");
        ClinicChecks.assertConsistent(jdbc);
    }

    @Test
    void oneKeyUsedForTwoDifferentSlotsAtOnceBooksOnlyOne() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long first = publishSlot(doctor, Instant.now().plus(Duration.ofDays(2)), 30, 1, "20.00").get("id").asLong();
        long second = publishSlot(doctor, Instant.now().plus(Duration.ofDays(3)), 30, 1, "20.00").get("id").asLong();

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            long slotId = i % 2 == 0 ? first : second;
            tasks.add(() -> {
                try {
                    appointments.book(asha.id(), new BookingRequest(slotId), "same-key");
                } catch (ApiException e) {
                    assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
                }
                return null;
            });
        }
        runAllAtOnce(tasks);

        assertThat(appointmentIds(asha)).hasSize(1);
        assertMoney(creditOf(asha), "80.00");
        ClinicChecks.assertConsistent(jdbc);
    }

    @Test
    void parallelRefundsNeverExceedTheFee() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "60.00").get("id").asLong()).get("id").asLong();
        AtomicInteger succeeded = new AtomicInteger();

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS * 2; i++) {
            tasks.add(() -> {
                try {
                    refunds.refund(doctor.id(), id, new BigDecimal("25.00"));
                    succeeded.incrementAndGet();
                } catch (ApiException e) {
                    assertThat(e.status()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
                }
                return null;
            });
        }
        runAllAtOnce(tasks);

        assertThat(succeeded.get()).isEqualTo(2);
        BigDecimal refunded = jdbc.queryForObject(
                "select coalesce(sum(amount), 0) from refunds where appointment_id = ?", BigDecimal.class, id);
        assertMoney(refunded, "50.00");
        assertMoney(creditOf(asha), "90.00");
        ClinicChecks.assertConsistent(jdbc);
    }

    @Test
    void parallelCancellationsRefundOnce() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "60.00").get("id").asLong()).get("id").asLong();
        AtomicInteger cancelled = new AtomicInteger();

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            Long caller = i % 2 == 0 ? asha.id() : doctor.id();
            tasks.add(() -> {
                try {
                    appointments.cancel(caller, id);
                    cancelled.incrementAndGet();
                } catch (ApiException e) {
                    assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
                }
                return null;
            });
        }
        runAllAtOnce(tasks);

        assertThat(cancelled.get()).isEqualTo(1);
        assertMoney(creditOf(asha), "100.00");
        ClinicChecks.assertConsistent(jdbc);
    }

    @Test
    void parallelDeliveriesOfOneTopUpEventCreditOnce() throws Exception {
        TestUser asha = patient("Asha");
        String event = json.writeValueAsString(Map.of(
                "eventId", "evt-parallel-" + UUID.randomUUID(), "email", asha.email(), "amount", "30.00"));
        byte[] body = event.getBytes(StandardCharsets.UTF_8);
        String signature = sign(event);
        AtomicInteger credited = new AtomicInteger();

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            tasks.add(() -> {
                if ("credited".equals(topUps.handle(body, signature).status())) {
                    credited.incrementAndGet();
                }
                return null;
            });
        }
        runAllAtOnce(tasks);

        assertThat(credited.get()).isEqualTo(1);
        assertMoney(creditOf(asha), "30.00");
        ClinicChecks.assertConsistent(jdbc);
    }

    @Test
    void parallelUsesOfOneResetLinkChangeThePasswordOnce() throws Exception {
        TestUser asha = patient("Asha");
        postJson("/api/auth/password-reset", Map.of("email", asha.email())).andExpect(status().isAccepted());
        String token = latestResetToken(asha.email());
        AtomicInteger changed = new AtomicInteger();

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            String newPassword = "new-password-" + i;
            tasks.add(() -> {
                try {
                    resets.resetPassword(token, newPassword);
                    changed.incrementAndGet();
                } catch (ApiException e) {
                    assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                }
                return null;
            });
        }
        runAllAtOnce(tasks);

        assertThat(changed.get()).isEqualTo(1);
        Integer sessionVersion = jdbc.queryForObject(
                "select session_version from users where id = ?", Integer.class, asha.id());
        assertThat(sessionVersion).isEqualTo(1);
    }

    private String latestResetToken(String email) {
        List<String> bodies = jdbc.queryForList(
                "select body from outbox_emails where recipient = ? order by id desc", String.class, email);
        assertThat(bodies).isNotEmpty();
        Matcher matcher = TOKEN.matcher(bodies.getFirst());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private BigDecimal totalCreditOf(List<TestUser> patients) throws Exception {
        BigDecimal total = BigDecimal.ZERO;
        for (TestUser patient : patients) {
            total = total.add(creditOf(patient));
        }
        return total;
    }

    /** Starts every task at the same moment and fails if any of them threw something unexpected. */
    private static void runAllAtOnce(List<Callable<Void>> tasks) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(THREADS)) {
            List<Future<Void>> futures = new ArrayList<>();
            for (Callable<Void> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            for (Future<Void> future : futures) {
                future.get(2, TimeUnit.MINUTES);
            }
        }
    }
}
