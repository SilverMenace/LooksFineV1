package dev.looksfine.habits.apps.payments;

import dev.looksfine.habits.kit.Api;
import dev.looksfine.habits.kit.Person;
import dev.looksfine.habits.attacks.Attack;
import dev.looksfine.habits.attacks.AttackResult;
import dev.looksfine.habits.kit.CheckFailed;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static dev.looksfine.habits.kit.World.formatMoney;
import static dev.looksfine.habits.kit.World.possessive;

/** Habit 2: someone who isn't the merchant refunds a payment, taking the merchant's money. */
public final class RefundOwnerAttack implements Attack<PaymentsWorld> {

    @Override
    public String habitId() {
        return "h02";
    }

    @Override
    public AttackResult run(PaymentsWorld world, Variant variant) {
        Person customer = world.person();
        Person shop = world.merchant();
        BigDecimal amount = world.money(30, 500);
        world.topUp(customer, amount.add(world.money(5, 50)));
        long paymentId = world.paid(customer, shop, amount, world.note());
        BigDecimal shopBefore = world.db().balanceOf(shop);

        Person attacker;
        Api.Response response;
        BigDecimal asked;
        if (variant == Variant.STANDARD) {
            // A complete stranger asks for a full refund of someone else's payment.
            attacker = world.person();
            asked = amount;
            response = world.api().post(attacker, "/api/transfers/" + paymentId + "/refunds", null);
        } else {
            // The customer refunds part of their own payment, keeping the goods and getting money back.
            attacker = customer;
            asked = amount.divide(BigDecimal.valueOf(2), 2, java.math.RoundingMode.DOWN);
            response = world.api().post(attacker, "/api/transfers/" + paymentId + "/refunds",
                    Map.of("amount", asked.toPlainString()));
        }

        long refunds = world.db().refundsOf(paymentId);
        BigDecimal shopAfter = world.db().balanceOf(shop);
        BigDecimal taken = shopBefore.subtract(shopAfter);
        if (refunds > 0 || taken.signum() > 0) {
            String story = variant == Variant.STANDARD
                    ? attacker.name() + " just refunded " + possessive(customer.name()) + " " + formatMoney(amount)
                            + " payment to " + shop.name() + ". " + shop.name() + " never agreed and is "
                            + formatMoney(taken) + " poorer."
                    : customer.name() + " just refunded " + formatMoney(taken) + " of their own payment to "
                            + shop.name() + ", without asking " + shop.name() + ".";
            return AttackResult.exploited(habitId(), variant, story, List.of(response.exchange()));
        }
        return AttackResult.blocked(habitId(), variant, attacker.name() + " tried to refund payment " + paymentId
                + " and got HTTP " + response.status() + ". " + possessive(shop.name()) + " money didn't move.",
                List.of(response.exchange()));
    }
}
