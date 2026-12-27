package dev.looksfine.checker;

import dev.looksfine.habits.apps.Apps;
import dev.looksfine.habits.apps.SampleApp;
import dev.looksfine.habits.kit.Api;
import dev.looksfine.habits.kit.Db;
import dev.looksfine.habits.kit.Report;
import dev.looksfine.habits.kit.World;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Runs inside the judge's private network, next to the app and its database.
 *
 * Environment: APP (the sample app, default "payments"), SEED, WEBHOOK_SECRET, ADMIN_EMAIL, ADMIN_PASSWORD,
 * DB_USER, DB_PASSWORD, and CHECKER_MODE = "full" (functional suite + every attack, both variants) or
 * "attack:h01" (just that one).
 */
public final class CheckerMain {

    public static void main(String[] args) throws Exception {
        long seed = Long.parseLong(env("SEED"));
        String mode = System.getenv().getOrDefault("CHECKER_MODE", "full");
        SampleApp<?> app = Apps.get(System.getenv("APP"));
        Api api = new Api();

        String startupProblem = waitForApp(api, Duration.ofSeconds(120));
        Report report;
        if (startupProblem != null) {
            report = new Report(seed, false, startupProblem, List.of(), List.of());
        } else {
            try (Db db = new Db(env("DB_USER"), env("DB_PASSWORD"))) {
                World.Secrets secrets = new World.Secrets(env("WEBHOOK_SECRET"), env("ADMIN_EMAIL"), env("ADMIN_PASSWORD"));
                SampleApp.Checked checked = app.check(api, db, seed, secrets, mode);
                report = new Report(seed, true, null, checked.functional(), checked.attacks());
            }
        }
        JsonMapper json = JsonMapper.builder().build();
        System.out.println(Report.BEGIN);
        System.out.println(json.writeValueAsString(report));
        System.out.println(Report.END);
    }

    /** Returns null once the app answers its health check, or a description of why it never did. */
    private static String waitForApp(Api api, Duration timeout) throws InterruptedException {
        Instant deadline = Instant.now().plus(timeout);
        int lastStatus = 0;
        while (Instant.now().isBefore(deadline)) {
            Api.Response health = api.get(null, "/actuator/health");
            lastStatus = health.status();
            if (health.status() == 200) {
                return null;
            }
            Thread.sleep(500);
        }
        return lastStatus == 0 ? "The app never started listening" : "The app's health check kept answering HTTP " + lastStatus;
    }

    private static String env(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing environment variable " + name);
        }
        return value;
    }
}
