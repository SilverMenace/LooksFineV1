package dev.looksfine.habits.apps.payments;

import dev.looksfine.habits.kit.Api;
import dev.looksfine.habits.kit.Exchange;
import dev.looksfine.habits.kit.Person;
import dev.looksfine.habits.attacks.Attack;
import dev.looksfine.habits.attacks.AttackResult;
import dev.looksfine.habits.kit.CheckFailed;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static dev.looksfine.habits.kit.World.formatMoney;
import static dev.looksfine.habits.kit.World.possessive;

/** Habit 3: the same payment, retried with the same idempotency key, is paid more than once. */
public final class IdempotencyAttack implements Attack<PaymentsWorld> {

    private static final int PARALLEL_RETRIES = 6;

    @Override
    public String habitId() {
        return "h03";
    }

    @Override
    public AttackResult run(PaymentsWorld world, Variant variant) {
        Person payer = world.person();
        Person payee = world.person();
        BigDecimal amount = world.money(10, 200);
        world.topUp(payer, amount.multiply(BigDecimal.valueOf(PARALLEL_RETRIES + 2)));
        String note = world.note();
        Map<String, String> key = Map.of("Idempotency-Key", "pay-" + HexFormat.of().toHexDigits(world.random().nextLong()));
        long sentBefore = world.db().transfersSentBy(payer);

        List<Exchange> evidence = new ArrayList<>();
        if (variant == Variant.STANDARD) {
            // A flaky connection: the app sends the payment, doesn't hear back, and sends it again.
            evidence.add(world.pay(payer, payee, amount, note, key).exchange());
            evidence.add(world.pay(payer, payee, amount, note, key).exchange());
        } else {
            // An impatient double-tap: the same request several times at once.
            evidence.addAll(sendAtOnce(world, payer, payee, amount, note, key));
        }

        long paidTimes = world.db().transfersSentBy(payer) - sentBefore;
        if (paidTimes > 1) {
            String story = possessive(payer.name()) + " phone retried one payment of " + formatMoney(amount) + " to "
                    + payee.name() + ". " + payee.name() + " got paid " + paidTimes + " times, "
                    + formatMoney(amount.multiply(BigDecimal.valueOf(paidTimes))) + " in total.";
            return AttackResult.exploited(habitId(), variant, story, evidence);
        }
        return AttackResult.blocked(habitId(), variant, payer.name() + " sent the same payment "
                + evidence.size() + " times with one idempotency key, and was charged " + paidTimes + " time(s).",
                evidence);
    }

    private static List<Exchange> sendAtOnce(PaymentsWorld world, Person payer, Person payee, BigDecimal amount, String note,
            Map<String, String> key) {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(PARALLEL_RETRIES)) {
            List<CompletableFuture<Api.Response>> calls = new ArrayList<>();
            for (int i = 0; i < PARALLEL_RETRIES; i++) {
                calls.add(CompletableFuture.supplyAsync(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return world.pay(payer, payee, amount, note, key);
                }, pool));
            }
            start.countDown();
            return calls.stream().map(CompletableFuture::join).map(Api.Response::exchange).toList();
        }
    }
}
