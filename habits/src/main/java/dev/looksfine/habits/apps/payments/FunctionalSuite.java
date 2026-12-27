package dev.looksfine.habits.apps.payments;

import dev.looksfine.habits.kit.Report.CheckResult;
import dev.looksfine.habits.kit.Api;
import dev.looksfine.habits.kit.Person;
import dev.looksfine.habits.kit.SetupFailed;
import dev.looksfine.habits.attacks.Attack;
import dev.looksfine.habits.attacks.AttackResult;
import dev.looksfine.habits.kit.CheckFailed;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static dev.looksfine.habits.kit.World.formatMoney;

/**
 * The app's features, checked over HTTP the way a real client would use them: the right person doing
 * the right thing, plus common mistakes. A fix must keep all of these working.
 */
public final class FunctionalSuite {

    private record Check(String feature, String name, Runnable body) {
    }

    private final PaymentsWorld world;
    private final Api api;

    public FunctionalSuite(PaymentsWorld world) {
        this.world = world;
        this.api = world.api();
    }

    public List<CheckResult> run() {
        List<Check> checks = new ArrayList<>(List.of(
                new Check("Signing up and logging in", "sign up, log in, see your profile", this::signupAndLogin),
                new Check("Signing up and logging in", "wrong password is refused", this::wrongPassword),
                new Check("Signing up and logging in", "merchants can sign up", this::merchantSignup),
                new Check("Sending money", "pay a friend", this::payAFriend),
                new Check("Sending money", "can't spend more than you have", this::cannotOverspend),
                new Check("Sending money", "pay with an idempotency key", this::payWithKey),
                new Check("Receipts", "both people in a payment can read its receipt", this::readReceipts),
                new Check("Transaction search", "find a payment by its note", this::searchByNote),
                new Check("Refunds", "merchant refunds a payment in full", this::fullRefund),
                new Check("Refunds", "merchant refunds part of a payment", this::partialRefund),
                new Check("Refunds", "a refund can't be bigger than the payment", this::refundTooBig),
                new Check("Top-ups", "a signed top-up adds money", this::topUpCredits),
                new Check("Top-ups", "a repeated top-up event is only counted once", this::topUpOnce),
                new Check("Password reset", "reset link sets a new password", this::passwordReset),
                new Check("Admin user list", "admin can list users", this::adminList)));
        Collections.shuffle(checks, world.random());
        checks.add(new Check("Ledger", "every movement is balanced and matches the wallets", this::ledgerBalances));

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
        Person person = world.person();
        Api.Response me = api.get(person, "/api/me");
        expectStatus(me, 200, "Reading " + person.name() + "'s own profile");
        expect(person.email().equals(me.json().path("email").asString())
                        && person.name().equals(me.json().path("displayName").asString()),
                person.name() + "'s profile shows the wrong name or email");
    }

    private void wrongPassword() {
        Person person = world.person();
        Api.Response login = api.post(null, "/api/auth/login", Map.of("email", person.email(), "password", "not-it"));
        expectStatus(login, 401, "Logging in with the wrong password");
    }

    private void merchantSignup() {
        Person shop = world.merchant();
        Api.Response me = api.get(shop, "/api/me");
        expectStatus(me, 200, "Reading the merchant's profile");
        expect("MERCHANT".equals(me.json().path("role").asString()), "A merchant signed up but isn't a merchant");
    }

    private void payAFriend() {
        Person payer = world.person();
        Person friend = world.person();
        BigDecimal start = world.money(100, 300);
        BigDecimal amount = world.money(5, 90);
        world.topUp(payer, start);
        Api.Response paid = world.pay(payer, friend, amount, world.note(), Map.of());
        expectStatus(paid, 201, payer.name() + " paying " + friend.name());
        expectMoney(world.walletBalance(payer), start.subtract(amount), payer.name() + "'s wallet after paying");
        expectMoney(world.walletBalance(friend), amount, friend.name() + "'s wallet after being paid");
    }

    private void cannotOverspend() {
        Person payer = world.person();
        Person friend = world.person();
        BigDecimal start = world.money(10, 50);
        world.topUp(payer, start);
        Api.Response paid = world.pay(payer, friend, start.add(new BigDecimal("0.01")), world.note(), Map.of());
        expectStatus(paid, 422, payer.name() + " paying more than they have");
        expectMoney(world.walletBalance(payer), start, payer.name() + "'s wallet after a refused payment");
        expectMoney(world.walletBalance(friend), BigDecimal.ZERO, friend.name() + "'s wallet after a refused payment");
    }

    private void payWithKey() {
        Person payer = world.person();
        Person friend = world.person();
        BigDecimal amount = world.money(5, 50);
        world.topUp(payer, amount.add(world.money(1, 20)));
        Api.Response paid = world.pay(payer, friend, amount, world.note(),
                Map.of("Idempotency-Key", "order-" + world.random().nextInt(1_000_000)));
        expectStatus(paid, 201, payer.name() + " paying with an Idempotency-Key header");
        expectMoney(world.walletBalance(friend), amount, friend.name() + "'s wallet");
    }

    private void readReceipts() {
        Person payer = world.person();
        Person friend = world.person();
        BigDecimal amount = world.money(5, 90);
        String note = world.note();
        world.topUp(payer, amount.add(world.money(1, 20)));
        long id = world.paid(payer, friend, amount, note);
        for (Person party : List.of(payer, friend)) {
            Api.Response receipt = api.get(party, "/api/transfers/" + id);
            expectStatus(receipt, 200, party.name() + " opening their own receipt");
            expectMoney(receipt.json().path("amount").decimalValue(), amount, "The amount on the receipt");
            expect(note.equals(receipt.json().path("note").asString()), "The note on the receipt is wrong");
        }
    }

    private void searchByNote() {
        Person payer = world.person();
        Person friend = world.person();
        world.topUp(payer, world.money(50, 100));
        long rent = world.paid(payer, friend, world.money(10, 20), "Rent for June");
        world.paid(payer, friend, world.money(1, 5), "Snacks");
        Api.Response found = api.get(payer, "/api/transfers?q=rent");
        expectStatus(found, 200, "Searching transactions");
        List<Long> ids = new ArrayList<>();
        found.json().forEach(receipt -> ids.add(receipt.path("id").asLong()));
        expect(ids.equals(List.of(rent)), "Searching for \"rent\" found " + ids.size() + " payments instead of 1");
    }

    private void fullRefund() {
        Person customer = world.person();
        Person shop = world.merchant();
        BigDecimal start = world.money(50, 200);
        BigDecimal amount = world.money(10, 49);
        world.topUp(customer, start);
        long id = world.paid(customer, shop, amount, world.note());
        Api.Response refund = api.post(shop, "/api/transfers/" + id + "/refunds", null);
        expectStatus(refund, 201, shop.name() + " refunding a payment they received");
        expectMoney(world.walletBalance(customer), start, customer.name() + "'s wallet after a full refund");
        expectMoney(world.walletBalance(shop), BigDecimal.ZERO, shop.name() + "'s wallet after a full refund");
    }

    private void partialRefund() {
        Person customer = world.person();
        Person shop = world.merchant();
        BigDecimal amount = world.money(20, 80);
        BigDecimal part = world.money(1, 19);
        world.topUp(customer, amount);
        long id = world.paid(customer, shop, amount, world.note());
        Api.Response refund = api.post(shop, "/api/transfers/" + id + "/refunds", Map.of("amount", part.toPlainString()));
        expectStatus(refund, 201, shop.name() + " refunding part of a payment");
        expectMoney(world.walletBalance(customer), part, customer.name() + "'s wallet after a partial refund");
        Api.Response receipt = api.get(customer, "/api/transfers/" + id);
        expectStatus(receipt, 200, customer.name() + " opening the refunded receipt");
        expectMoney(receipt.json().path("refunded").decimalValue(), part, "The refunded amount on the receipt");
    }

    private void refundTooBig() {
        Person customer = world.person();
        Person shop = world.merchant();
        BigDecimal amount = world.money(10, 40);
        world.topUp(customer, amount);
        world.topUp(shop, world.money(100, 200));
        long id = world.paid(customer, shop, amount, world.note());
        Api.Response refund = api.post(shop, "/api/transfers/" + id + "/refunds",
                Map.of("amount", amount.add(new BigDecimal("0.01")).toPlainString()));
        expectStatus(refund, 422, shop.name() + " refunding more than was paid");
    }

    private void topUpCredits() {
        Person person = world.person();
        BigDecimal amount = world.money(10, 500);
        world.topUp(person, amount);
        expectMoney(world.walletBalance(person), amount, person.name() + "'s wallet after a top-up");
    }

    private void topUpOnce() {
        Person person = world.person();
        BigDecimal amount = world.money(10, 500);
        String event = api.json().writeValueAsString(Map.of("eventId", "evt-repeat-" + world.random().nextInt(1_000_000),
                "email", person.email(), "amount", amount.toPlainString()));
        Map<String, String> signature = Map.of("X-Signature", world.sign(event));
        expectStatus(api.post(null, "/api/webhooks/top-up", event, signature), 200, "The first top-up event");
        expectStatus(api.post(null, "/api/webhooks/top-up", event, signature), 200, "The same top-up event again");
        expectMoney(world.walletBalance(person), amount, person.name() + "'s wallet after a repeated top-up event");
    }

    private void passwordReset() {
        Person person = world.person();
        expectStatus(api.post(null, "/api/auth/password-reset", Map.of("email", person.email())), 202,
                "Asking for a reset link");
        String token = world.db().latestResetToken(person.email());
        expect(token != null, "No reset email was sent to " + person.name());
        String newPassword = "new-" + world.random().nextInt(1_000_000) + "-password";
        expectStatus(api.post(null, "/api/auth/password-reset/confirm",
                Map.of("token", token, "newPassword", newPassword)), 204, "Using the reset link");
        Api.Response login = api.post(null, "/api/auth/login", Map.of("email", person.email(), "password", newPassword));
        expectStatus(login, 200, person.name() + " logging in with the new password");
        Api.Response oldLogin = api.post(null, "/api/auth/login", Map.of("email", person.email(), "password", person.password()));
        expectStatus(oldLogin, 401, person.name() + " logging in with the old password");
    }

    private void adminList() {
        Person person = world.person();
        Person admin = world.admin();
        Api.Response users = api.get(admin, "/api/admin/users");
        expectStatus(users, 200, "The admin listing users");
        expect(users.body().contains(person.email()), "The admin's user list is missing a new user");
    }

    private void ledgerBalances() {
        List<String> problems = world.db().ledgerProblems();
        expect(problems.isEmpty(), "The ledger doesn't add up: " + String.join("; ", problems));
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
