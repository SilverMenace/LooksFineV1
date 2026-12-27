package dev.looksfine.habits.apps.payments;

import dev.looksfine.habits.apps.SampleApp;
import dev.looksfine.habits.attacks.Attack;
import dev.looksfine.habits.kit.Api;
import dev.looksfine.habits.kit.Db;
import dev.looksfine.habits.kit.Report.CheckResult;
import dev.looksfine.habits.kit.World;

import java.util.List;

/** The first sample app: a small payments service with wallets, transfers, refunds and card top-ups. */
public final class PaymentsApp extends SampleApp<PaymentsWorld> {

    private static final List<Attack<PaymentsWorld>> ATTACKS = List.of(
            new ReceiptOwnerAttack(),
            new RefundOwnerAttack(),
            new IdempotencyAttack());

    @Override
    public String id() {
        return "payments";
    }

    @Override
    public String description() {
        return "a small Spring Boot payments service (fake money)";
    }

    @Override
    public String overview() {
        return "This is a small payments service. People sign up, top up their wallet through a card provider's webhook, "
                + "send money to each other and pay merchants. Merchants can refund payments. Anyone can search their own "
                + "transactions and reset a forgotten password. An admin can list all users.";
    }

    @Override
    public PaymentsWorld world(Api api, Db db, long seed, World.Secrets secrets) {
        return new PaymentsWorld(api, db, seed, secrets);
    }

    @Override
    public List<Attack<PaymentsWorld>> attacks() {
        return ATTACKS;
    }

    @Override
    public List<CheckResult> functional(PaymentsWorld world) {
        return new FunctionalSuite(world).run();
    }
}
