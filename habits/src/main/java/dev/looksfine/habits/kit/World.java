package dev.looksfine.habits.kit;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * What every check and attack needs, whatever the app: the API, the database, fresh random data and the
 * admin login. Each sample app extends it with its own people and actions (PaymentsWorld, ClinicWorld).
 * Everything random comes from one seeded Random, so every run is different but repeatable.
 */
public abstract class World {

    /** The secrets the judge gives the app, which the checker needs too. */
    public record Secrets(String webhookSecret, String adminEmail, String adminPassword) {
    }

    private final Api api;
    private final Db db;
    private final Random random;
    private final Secrets secrets;

    protected World(Api api, Db db, long seed, Secrets secrets) {
        this.api = api;
        this.db = db;
        this.random = new Random(seed);
        this.secrets = secrets;
    }

    public Api api() {
        return api;
    }

    public Db db() {
        return db;
    }

    public Random random() {
        return random;
    }

    public Person admin() {
        Api.Response login = api.post(null, "/api/auth/login",
                Map.of("email", secrets.adminEmail(), "password", secrets.adminPassword()));
        if (!login.ok()) {
            throw new SetupFailed("Admin login", login);
        }
        return new Person("Admin", secrets.adminEmail(), secrets.adminPassword(), -1, login.json().path("token").asString(), false);
    }

    public String login(String email, String password) {
        Api.Response login = api.post(null, "/api/auth/login", Map.of("email", email, "password", password));
        if (!login.ok()) {
            throw new SetupFailed("Logging in", login);
        }
        return login.json().path("token").asString();
    }

    /** A fresh email address for someone called name. */
    protected String newEmail(String name) {
        return name.toLowerCase().replaceAll("[^a-z0-9]", "") + "." + HexFormat.of().toHexDigits(random.nextInt()) + "@mail.test";
    }

    protected String newPassword() {
        return "pw-" + HexFormat.of().toHexDigits(random.nextLong());
    }

    /** A new provider event id for a webhook call. */
    public String newEventId() {
        return "evt-" + HexFormat.of().toHexDigits(random.nextLong());
    }

    /** A random amount between min and max whole units, with random cents. */
    public BigDecimal money(int minWhole, int maxWhole) {
        int cents = minWhole * 100 + random.nextInt((maxWhole - minWhole) * 100 + 1);
        return BigDecimal.valueOf(cents, 2);
    }

    public <T> T pick(List<T> items) {
        return items.get(random.nextInt(items.size()));
    }

    /** The webhook signature header value for a body, as the payment provider would send it. */
    public String sign(String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secrets.webhookSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** "Asha's", but "Bright Books'". */
    public static String possessive(String name) {
        return name.endsWith("s") ? name + "'" : name + "'s";
    }

    public static String formatMoney(BigDecimal amount) {
        return "₹" + amount.setScale(2).toPlainString();
    }

    protected Deque<String> shuffled(List<String> items) {
        List<String> copy = new ArrayList<>(items);
        Collections.shuffle(copy, random);
        return new ArrayDeque<>(copy);
    }

    /** The next name from a shuffled pool, starting a new shuffle when it runs out. */
    protected String nextName(Deque<String> pool, List<String> all) {
        if (pool.isEmpty()) {
            pool.addAll(shuffled(all));
        }
        return pool.pop();
    }
}
