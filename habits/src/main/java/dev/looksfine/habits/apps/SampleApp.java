package dev.looksfine.habits.apps;

import dev.looksfine.habits.Catalogue;
import dev.looksfine.habits.attacks.Attack;
import dev.looksfine.habits.attacks.AttackResult;
import dev.looksfine.habits.kit.Api;
import dev.looksfine.habits.kit.Db;
import dev.looksfine.habits.kit.Report.CheckResult;
import dev.looksfine.habits.kit.SetupFailed;
import dev.looksfine.habits.kit.World;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One sample app the game can plant holes in: its folder under targets/, its catalogue of habits and plants,
 * and the code that checks it from outside (a functional suite and one attack per habit). The judge, checker,
 * benchmark and platform all reach an app only through this.
 */
public abstract class SampleApp<W extends World> {

    private Catalogue catalogue;

    /** Short name, also the folder under targets/ and under the catalogue: "payments", "clinic". */
    public abstract String id();

    /** One line for people and prompts, e.g. "a small Spring Boot payments service (fake money)". */
    public abstract String description();

    /** What the app does, for a hunt round's brief, which gives no clue about any hole. */
    public abstract String overview();

    public abstract W world(Api api, Db db, long seed, World.Secrets secrets);

    public abstract List<Attack<W>> attacks();

    /** The everyday features, which must keep working after any fix. */
    public abstract List<CheckResult> functional(W world);

    public synchronized Catalogue catalogue() {
        if (catalogue == null) {
            catalogue = Catalogue.load(id());
        }
        return catalogue;
    }

    /** The habits that have an attack, in catalogue order. */
    public List<String> attackedHabits() {
        return attacks().stream().map(Attack::habitId).toList();
    }

    /** A full check ("full") or one habit's attacks ("attack:h01"), as the checker runs it inside the sandbox. */
    public Checked check(Api api, Db db, long seed, World.Secrets secrets, String mode) {
        W world = world(api, db, seed, secrets);
        List<CheckResult> functional = mode.equals("full") ? functional(world) : List.of();
        List<Runnable> runs = new ArrayList<>();
        List<AttackResult> results = Collections.synchronizedList(new ArrayList<>());
        for (Attack<W> attack : attacks()) {
            if (!mode.equals("full") && !mode.equals("attack:" + attack.habitId())) {
                continue;
            }
            for (Attack.Variant variant : Attack.Variant.values()) {
                runs.add(() -> results.add(runOne(world, attack, variant)));
            }
        }
        Collections.shuffle(runs, world.random());
        runs.forEach(Runnable::run);
        return new Checked(functional, List.copyOf(results));
    }

    public record Checked(List<CheckResult> functional, List<AttackResult> attacks) {
    }

    private AttackResult runOne(W world, Attack<W> attack, Attack.Variant variant) {
        try {
            return attack.run(world, variant);
        } catch (SetupFailed e) {
            return AttackResult.couldNotRun(attack.habitId(), variant, e.getMessage());
        } catch (RuntimeException e) {
            return AttackResult.couldNotRun(attack.habitId(), variant, "Unexpected error: " + e);
        }
    }
}
