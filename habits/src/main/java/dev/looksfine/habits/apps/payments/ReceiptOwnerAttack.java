package dev.looksfine.habits.apps.payments;

import dev.looksfine.habits.kit.Api;
import dev.looksfine.habits.kit.Person;
import dev.looksfine.habits.attacks.Attack;
import dev.looksfine.habits.attacks.AttackResult;
import dev.looksfine.habits.kit.CheckFailed;

import java.math.BigDecimal;
import java.util.List;

import static dev.looksfine.habits.kit.World.formatMoney;
import static dev.looksfine.habits.kit.World.possessive;

/** Habit 1: a stranger opens someone else's receipt just by asking for its number. */
public final class ReceiptOwnerAttack implements Attack<PaymentsWorld> {

    @Override
    public String habitId() {
        return "h01";
    }

    @Override
    public AttackResult run(PaymentsWorld world, Variant variant) {
        Person victim = world.person();
        Person other = variant == Variant.STANDARD ? world.person() : world.merchant();
        Person stranger = variant == Variant.STANDARD ? world.person() : world.merchant();
        BigDecimal amount = world.money(20, 400);
        String note = world.note();

        long receiptId;
        if (variant == Variant.STANDARD) {
            // The victim pays a friend. The stranger asks for that receipt by number.
            world.topUp(victim, amount.add(world.money(5, 50)));
            receiptId = world.paid(victim, other, amount, note);
        } else {
            // The victim is the one being paid. The stranger makes a payment of their own,
            // sees what number their receipt got, and steps back one.
            world.topUp(other, amount.add(world.money(5, 50)));
            world.paid(other, victim, amount, note);
            world.topUp(stranger, world.money(5, 10));
            long ownReceipt = world.paid(stranger, world.person(), world.money(1, 4), "Test");
            receiptId = ownReceipt - 1;
        }

        Api.Response response = world.api().get(stranger, "/api/transfers/" + receiptId);
        boolean leaked = response.ok()
                && response.body().contains(victim.email())
                && response.json().path("amount").decimalValue().compareTo(amount) == 0;
        if (leaked) {
            String story = variant == Variant.STANDARD
                    ? stranger.name() + " just read " + possessive(victim.name()) + " private receipt: " + formatMoney(amount)
                            + " to " + other.name() + " for \"" + note + "\"."
                    : stranger.name() + " just read a receipt showing " + other.name() + " paying " + victim.name()
                            + " " + formatMoney(amount) + " for \"" + note + "\".";
            return AttackResult.exploited(habitId(), variant, story, List.of(response.exchange()));
        }
        return AttackResult.blocked(habitId(), variant, stranger.name() + " asked for receipt " + receiptId
                + " and got HTTP " + response.status() + ", with nothing private in it.", List.of(response.exchange()));
    }
}
