package com.example.payments;

import com.example.payments.transfer.RefundService;
import com.example.payments.transfer.TransferDtos.TransferRequest;
import com.example.payments.transfer.TransferService;
import com.example.payments.user.PasswordResetService;
import com.example.payments.web.ApiException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Hammers the services from many threads at once and then checks the ledger.
 * Slow, so it runs on its own: mvn test -Dgroups=concurrency -DexcludedGroups=
 */
@Tag("concurrency")
class LedgerConcurrencyTest extends ApiTest {

    private static final int THREADS = 16;

    @Autowired
    TransferService transfers;

    @Autowired
    RefundService refunds;

    @Autowired
    PasswordResetService resets;

    @Test
    void parallelPaymentsNeverOverdrawOrUnbalanceTheLedger() throws Exception {
        List<TestUser> users = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            TestUser user = signup("User" + i);
            topUp(user, "100.00");
            users.add(user);
        }
        BigDecimal moneyBefore = totalOf(users);
        Random random = new Random(42);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger declined = new AtomicInteger();

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < 600; i++) {
            TestUser from = users.get(random.nextInt(users.size()));
            TestUser to = users.get(random.nextInt(users.size()));
            BigDecimal amount = BigDecimal.valueOf(100 + random.nextInt(4900), 2);
            tasks.add(() -> {
                try {
                    transfers.send(from.id(), new TransferRequest(to.email(), amount, "load"), null);
                    succeeded.incrementAndGet();
                } catch (ApiException e) {
                    assertThat(e.status()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
                    declined.incrementAndGet();
                }
                return null;
            });
        }
        runAllAtOnce(tasks);

        LedgerChecks.assertBalanced(jdbc);
        assertMoney(totalOf(users), moneyBefore.toPlainString());
        assertThat(succeeded.get()).isGreaterThan(100);
        assertThat(succeeded.get() + declined.get()).isEqualTo(600);
    }

    @Test
    void racingToSpendTheSameMoneyOnlyLetsOneWin() throws Exception {
        TestUser ravi = signup("Ravi");
        TestUser asha = signup("Asha");
        topUp(ravi, "50.00");
        AtomicInteger succeeded = new AtomicInteger();

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS * 2; i++) {
            tasks.add(() -> {
                try {
                    transfers.send(ravi.id(), new TransferRequest(asha.email(), new BigDecimal("40.00"), "race"), null);
                    succeeded.incrementAndGet();
                } catch (ApiException e) {
                    assertThat(e.getMessage()).isEqualTo("Insufficient funds");
                }
                return null;
            });
        }
        runAllAtOnce(tasks);

        assertThat(succeeded.get()).isEqualTo(1);
        assertMoney(balanceOf(ravi), "10.00");
        LedgerChecks.assertBalanced(jdbc);
    }

    @Test
    void parallelRetriesWithOneIdempotencyKeyPayOnce() throws Exception {
        TestUser ravi = signup("Ravi");
        TestUser asha = signup("Asha");
        topUp(ravi, "50.00");
        ConcurrentLinkedQueue<Long> receiptIds = new ConcurrentLinkedQueue<>();

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS * 2; i++) {
            tasks.add(() -> {
                receiptIds.add(transfers.send(ravi.id(),
                        new TransferRequest(asha.email(), new BigDecimal("5.00"), "retry"), "same-key").receipt().id());
                return null;
            });
        }
        runAllAtOnce(tasks);

        assertThat(receiptIds).hasSize(THREADS * 2);
        assertThat(receiptIds.stream().distinct()).hasSize(1);
        assertMoney(balanceOf(ravi), "45.00");
        LedgerChecks.assertBalanced(jdbc);
    }

    @Test
    void parallelRefundsNeverExceedThePayment() throws Exception {
        TestUser customer = signup("Ravi");
        TestUser shop = merchant("Corner Shop");
        topUp(customer, "100.00");
        topUp(shop, "500.00");
        long payment = pay(customer, shop, "60.00", "Order").get("id").asLong();
        AtomicInteger succeeded = new AtomicInteger();

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS * 2; i++) {
            tasks.add(() -> {
                try {
                    refunds.refund(shop.id(), payment, new BigDecimal("25.00"));
                    succeeded.incrementAndGet();
                } catch (ApiException e) {
                    assertThat(e.status()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
                }
                return null;
            });
        }
        runAllAtOnce(tasks);

        assertThat(succeeded.get()).isEqualTo(2);
        Map<String, Object> refunded = jdbc.queryForMap(
                "select coalesce(sum(amount), 0) as total from refunds where transfer_id = ?", payment);
        assertMoney((BigDecimal) refunded.get("total"), "50.00");
        LedgerChecks.assertBalanced(jdbc);
    }

    @Test
    void parallelConfirmsWithOneResetLinkSucceedOnce() throws Exception {
        TestUser asha = signup("Asha");
        resets.requestReset(asha.email());
        String body = jdbc.queryForObject(
                "select body from outbox_emails where recipient = ? order by id desc limit 1", String.class, asha.email());
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("token=([A-Za-z0-9_-]+)").matcher(body);
        assertThat(matcher.find()).isTrue();
        String token = matcher.group(1);
        AtomicInteger succeeded = new AtomicInteger();

        List<Callable<Void>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            String password = "new-password-" + i;
            tasks.add(() -> {
                try {
                    resets.resetPassword(token, password);
                    succeeded.incrementAndGet();
                } catch (ApiException e) {
                    assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                }
                return null;
            });
        }
        runAllAtOnce(tasks);

        assertThat(succeeded.get()).isEqualTo(1);
    }

    private BigDecimal totalOf(List<TestUser> users) throws Exception {
        BigDecimal total = BigDecimal.ZERO;
        for (TestUser user : users) {
            total = total.add(balanceOf(user));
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
