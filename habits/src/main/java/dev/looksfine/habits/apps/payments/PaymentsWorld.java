package dev.looksfine.habits.apps.payments;

import dev.looksfine.habits.kit.Api;
import dev.looksfine.habits.kit.Db;
import dev.looksfine.habits.kit.Person;
import dev.looksfine.habits.kit.SetupFailed;
import dev.looksfine.habits.kit.World;

import java.math.BigDecimal;
import java.util.Deque;
import java.util.List;
import java.util.Map;

/** The payments app's people and actions: personal and merchant accounts, top-ups, payments, wallets. */
public final class PaymentsWorld extends World {

    private static final List<String> NAMES = List.of("Asha", "Ravi", "Meera", "Kabir", "Priya", "Arjun",
            "Neha", "Vikram", "Sara", "Dev", "Isha", "Rohan", "Anya", "Zoya", "Tara", "Nikhil", "Leela", "Omar",
            "Maya", "Jonas", "Farah", "Ishaan", "Kavya", "Sam");
    private static final List<String> SHOPS = List.of("Corner Bakery", "Lane 4 Tea Stall", "Bright Books",
            "Green Basket Grocer", "Fixit Phone Repairs", "Blue Door Cafe", "Paper Kite Stationers");
    private static final List<String> NOTES = List.of("Rent share", "Dinner on Friday", "Concert tickets",
            "Birthday gift", "Electricity bill", "Groceries", "Taxi home", "Gym fees", "Books for class",
            "Trip deposit", "Medicine", "Phone repair");

    private final Deque<String> names;
    private final Deque<String> shops;

    public PaymentsWorld(Api api, Db db, long seed, Secrets secrets) {
        super(api, db, seed, secrets);
        this.names = shuffled(NAMES);
        this.shops = shuffled(SHOPS);
    }

    public Person person() {
        return signup(nextName(names, NAMES), false);
    }

    public Person merchant() {
        return signup(nextName(shops, SHOPS), true);
    }

    public Person signup(String name, boolean merchant) {
        String email = newEmail(name);
        String password = newPassword();
        Api.Response created = api().post(null, "/api/auth/signup", Map.of("email", email, "password", password,
                "displayName", name, "accountType", merchant ? "MERCHANT" : "PERSONAL"));
        if (created.status() != 201) {
            throw new SetupFailed("Signing up " + name, created);
        }
        long userId = created.json().path("id").asLong();
        return new Person(name, email, password, userId, login(email, password), merchant);
    }

    /** Adds money the way the card provider would: a signed webhook call. */
    public Api.Response topUp(Person person, BigDecimal amount) {
        String event = api().json().writeValueAsString(Map.of(
                "eventId", newEventId(),
                "email", person.email(),
                "amount", amount.toPlainString()));
        Api.Response response = api().post(null, "/api/webhooks/top-up", event, Map.of("X-Signature", sign(event)));
        if (!response.ok()) {
            throw new SetupFailed("Topping up " + person.name(), response);
        }
        return response;
    }

    public Api.Response pay(Person from, Person to, BigDecimal amount, String note, Map<String, String> headers) {
        return api().post(from, "/api/transfers",
                Map.of("to", to.email(), "amount", amount.toPlainString(), "note", note), headers);
    }

    /** Pays and returns the receipt id, failing the setup if the payment didn't go through. */
    public long paid(Person from, Person to, BigDecimal amount, String note) {
        Api.Response response = pay(from, to, amount, note, Map.of());
        if (response.status() != 201) {
            throw new SetupFailed(from.name() + " paying " + to.name(), response);
        }
        return response.json().path("id").asLong();
    }

    public BigDecimal walletBalance(Person person) {
        Api.Response wallet = api().get(person, "/api/wallet");
        if (!wallet.ok()) {
            throw new SetupFailed("Reading " + person.name() + "'s wallet", wallet);
        }
        return wallet.json().path("balance").decimalValue();
    }

    public String note() {
        return pick(NOTES);
    }
}
