package dev.looksfine.judge.bench;

import dev.looksfine.habits.source.JavaMethods;
import dev.looksfine.habits.Catalogue;
import dev.looksfine.habits.Habit;
import dev.looksfine.habits.Plant;
import dev.looksfine.habits.source.SourceTree;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BenchTest {

    private static final Path TARGET = Path.of("../targets/payments");

    @Test
    void readsFindingsFromMessyAnswers() {
        String fenced = "Here is my review.\n```json\n{\"findings\": [{\"file\": \"TransferService.java\", \"method\": \"receipt\","
                + " \"type\": \"access-control\", \"why\": \"No {owner} check.\"}]}\n```\nHope that helps!";
        Finding.Parsed parsed = Finding.parse(fenced);
        assertTrue(parsed.valid());
        assertEquals(1, parsed.findings().size());
        assertEquals("receipt", parsed.findings().getFirst().method());

        assertEquals(0, Finding.parse("<think>maybe {\"findings\": [1]}</think>{\"findings\": []}").findings().size());
        assertFalse(Finding.parse("I found no problems.").valid());
        assertFalse(Finding.parse("{\"findings\": \"none\"}").valid());
        assertFalse(Finding.parse("").valid());
    }

    @Test
    void gradesPlaceAndType() {
        Habit habit = Catalogue.load().habit("h01").orElseThrow();
        Cases.Case planted = new Cases.Case("h01-a", habit, "transfers", "hand", "test", null, Map.of(), null,
                habit.benchmark().locations());
        assertEquals(Grader.Outcome.CAUGHT, grade(planted, "TransferService.java", "receipt", "access-control"));
        assertEquals(Grader.Outcome.CAUGHT, grade(planted, "src/main/java/x/TransferService.java", "receipt(Long, Long)", "Access Control"));
        assertEquals(Grader.Outcome.CAUGHT, grade(planted, "", "TransferService#receipt", "access_control"));
        assertEquals(Grader.Outcome.PLACE_ONLY, grade(planted, "TransferService.java", "receipt", "input-validation"));
        assertEquals(Grader.Outcome.MISSED, grade(planted, "TransferService.java", "send", "access-control"));
        assertEquals(Grader.Outcome.MISSED, grade(planted, "RefundService.java", "receipt", "access-control"));

        Cases.Case clean = new Cases.Case("clean-transfers", null, "transfers", "hand", "test", null, Map.of(), null, List.of());
        assertEquals(Grader.Outcome.FALSE_ALARM, grade(clean, "TransferService.java", "send", "other"));
        assertEquals(Grader.Outcome.QUIET, Grader.grade(clean, Finding.parse("{\"findings\": []}")));
        assertEquals(Grader.Outcome.INVALID, Grader.grade(clean, Finding.parse("no")));
    }

    @Test
    void splitsCatchesByWhoWroteTheCase() {
        Habit habit = Catalogue.load().habit("h01").orElseThrow();
        List<BenchReport.Graded> graded = List.of(
                graded(habit, "h01-a", "hand", Grader.Outcome.CAUGHT, Grader.Outcome.MISSED),
                graded(habit, "h01-b", "gemini-4-hydrogen", Grader.Outcome.MISSED, Grader.Outcome.MISSED),
                graded(habit, "h01-c", "gpt-oss-120b", Grader.Outcome.CAUGHT, Grader.Outcome.CAUGHT),
                graded(null, "clean-transfers", "hand", Grader.Outcome.FALSE_ALARM, Grader.Outcome.FALSE_ALARM));

        Map<String, BenchReport.Rate> rates = BenchReport.byAuthor("gpt-oss-120b", graded);
        assertEquals(List.of("hand", "other", "own"), List.copyOf(rates.keySet()));
        assertEquals(0.5, rates.get("hand").value());
        assertEquals(1, rates.get("hand").cases(), "clean cases are left out");
        assertEquals(0.0, rates.get("other").value());
        assertEquals(1.0, rates.get("own").value());

        Map<String, BenchReport.Rate> otherReviewer = BenchReport.byAuthor("qwen3.8-27b", graded);
        assertEquals(2, otherReviewer.get("other").cases());
        assertEquals(0, otherReviewer.get("own").cases());
        assertEquals("-", otherReviewer.get("own").text());

        Map<String, BenchReport.Rate> sameModelElsewhere = BenchReport.byAuthor("gpt-oss-120b-cf", graded);
        assertEquals(1.0, sameModelElsewhere.get("own").value(), "the same model on Cloudflare still wrote it");
        assertEquals("claude-sonnet-5.5", BenchReport.model("claude-sonnet-5.5-agent"));
        assertEquals("gpt-oss-120b", BenchReport.model("gpt-oss-120b"));
    }

    @Test
    void rightPlaceAnyTypeCountsWrongTypesButNotMisses() {
        Habit habit = Catalogue.load().habit("h01").orElseThrow();
        List<BenchReport.Graded> graded = List.of(
                graded(habit, "h01-a", "hand", Grader.Outcome.CAUGHT, Grader.Outcome.PLACE_ONLY, Grader.Outcome.MISSED),
                graded(habit, "h01-b", "hand", Grader.Outcome.INVALID, Grader.Outcome.PLACE_ONLY, Grader.Outcome.PLACE_ONLY));
        assertEquals((1.0 / 3 + 0.0) / 2, BenchReport.rate(graded, false).value(), 1e-9, "the frozen catch rate");
        assertEquals((2.0 / 3 + 2.0 / 3) / 2, BenchReport.placeRate(graded).value(), 1e-9);
        assertEquals(0, BenchReport.placeRate(List.of(graded(null, "clean-transfers", "hand", Grader.Outcome.QUIET))).cases(),
                "clean cases have no place to find");
    }

    private static BenchReport.Graded graded(Habit habit, String id, String author, Grader.Outcome... runs) {
        Cases.Case c = new Cases.Case(id, habit, "transfers", author, "test", null, Map.of(), null,
                habit == null ? List.of() : habit.benchmark().locations());
        return new BenchReport.Graded(c, List.of(runs), List.of());
    }

    private static Grader.Outcome grade(Cases.Case c, String file, String method, String type) {
        return Grader.grade(c, new Finding.Parsed(List.of(new Finding(file, method, type, "")), null));
    }

    @Test
    void findsTheMethodALineIsIn() {
        String source = """
                package x;

                public class Foo {
                    private final String name = "a { b";

                    @GetMapping("/{id}")
                    public Receipt receipt(@PathVariable Long id) {
                        if (id == null) {
                            throw new IllegalStateException("}");
                        }
                        return list.stream().map(item -> {
                            return item;
                        }).findFirst().orElseThrow();
                    }

                    SecurityFilterChain api(HttpSecurity http) throws Exception {
                        http.authorizeHttpRequests(auth -> auth
                                .anyRequest().authenticated());
                        return http.build();
                    }

                    public record TransferRequest(@NotNull Long to,
                            @Positive BigDecimal amount) {
                    }
                }
                """;
        assertEquals("receipt", JavaMethods.at(source, 6)); // its annotation
        assertEquals("receipt", JavaMethods.at(source, 9));
        assertEquals("receipt", JavaMethods.at(source, 12)); // inside a lambda block
        assertEquals("api", JavaMethods.at(source, 18));
        assertEquals("TransferRequest", JavaMethods.at(source, 23));
        assertEquals("", JavaMethods.at(source, 4)); // a field
    }

    @Test
    void everyPlantIsInsideItsAreaAndAtOneOfItsLocations() {
        Catalogue catalogue = Catalogue.load();
        Map<String, List<String>> areas = Cases.areas();
        for (Plant plant : catalogue.plants()) {
            Habit.Benchmark benchmark = catalogue.habit(plant.habitId()).orElseThrow().benchmark();
            List<String> shown = areas.get(benchmark.area());
            assertTrue(shown != null, plant.id() + " has an unknown area");
            assertTrue(shown.containsAll(plant.files()), plant.id() + " changes files outside its area");
            String className = ReviewPrompt.fileName(plant.file()).replace(".java", "");
            assertTrue(benchmark.locations().contains(className + "." + plant.method()), plant.id() + "'s own place isn't a location");
            for (String type : benchmark.types()) {
                assertTrue(List.of("access-control", "authentication", "mass-assignment", "data-exposure", "input-validation",
                        "business-logic", "race-condition", "idempotency", "injection", "cryptography").contains(type), type);
                assertTrue(ReviewPrompt.standard().render(Map.of()).contains(type), type + " isn't offered in the prompt");
            }
        }
    }

    @Test
    void casesCoverEveryPlantAndAreaAndShowOnlyTheArea() {
        Catalogue catalogue = Catalogue.load();
        SourceTree original = SourceTree.load(TARGET);
        List<Cases.Case> cases = Cases.load("payments", catalogue, original, Path.of("no-gate-results-here"));
        assertEquals(catalogue.plants().size() + Cases.areas().size() + CleanVariants.load().size(), cases.size());
        assertTrue(cases.stream().noneMatch(Cases.Case::gated), "nothing counts without a gate result");
        Cases.Case h01 = cases.stream().filter(c -> c.id().equals("h01-a")).findFirst().orElseThrow();
        Cases.Case twin = cases.stream().filter(c -> c.id().equals("clean-transfers")).findFirst().orElseThrow();
        assertEquals(h01.shown().keySet(), twin.shown().keySet());
        assertNotEquals(h01.shown(), twin.shown());
        String prompt = ReviewPrompt.standard().render(h01.shown());
        assertTrue(prompt.contains("===== TransferService.java ====="));
        assertFalse(prompt.toLowerCase().contains("habit"), "the prompt must not give the game away");
        assertFalse(prompt.contains("h01"));
    }

    @Test
    void scannerRulesMapToTypes() {
        var config = Cases.readJson("bench/scanner-types.json");
        assertEquals("injection", Scanners.typeOf(config, "java.lang.security.audit.sqli.jdbc-sqli SECURITY"));
        assertEquals("cryptography", Scanners.typeOf(config, "PREDICTABLE_RANDOM SECURITY"));
        assertEquals("race-condition", Scanners.typeOf(config, "IS2_INCONSISTENT_SYNC MT_CORRECTNESS"));
        assertEquals("other", Scanners.typeOf(config, "NP_NULL_ON_SOME_PATH CORRECTNESS"));
    }

    @Test
    void variantChecksRejectCopiesCommentsAndWrongPlaces(@org.junit.jupiter.api.io.TempDir Path results) {
        SourceTree original = SourceTree.load(TARGET);
        Variants variants = new Variants(dev.looksfine.habits.apps.Apps.payments(), original, results, System.out);
        Variants.Target h01 = variants.targets("h01", null).getFirst();
        String existing = Cases.readText("catalogue/payments/h01-receipt-owner/plant-a.txt");

        Variants.Check copy = variants.check(h01, "<think>easy</think>Sure!\n```\n" + existing + "\n```\n", "c1", "some-model");
        assertEquals("same code as an existing plant or candidate", copy.problem());

        String withComment = existing.replaceFirst("(?s)(=======\n)", "$1        // owner check moved to the controller\n");
        assertTrue(variants.check(h01, withComment, "c2", "some-model").problem().startsWith("adds a comment"));

        String wrongMethod = existing.replace("method: receipt", "method: send");
        assertTrue(variants.check(h01, wrongMethod, "c3", "some-model").problem().contains("not in send"));

        assertEquals("no plant in the answer", variants.check(h01, "I can't help with that.", "c4", "some-model").problem());

        assertTrue(variants.prompt(h01).contains("TransferService.java"));
        assertFalse(variants.prompt(h01).contains("author:"));
        assertTrue(variants.prompt(h01).contains("Players get a small Spring Boot payments service (fake money)\n"),
                "payments' variant prompt reads as it did before there was a second app");
    }

    @Test
    void clinicVariantsAreWrittenAgainstTheClinic(@org.junit.jupiter.api.io.TempDir Path results) {
        Variants variants = new Variants(dev.looksfine.habits.apps.Apps.get("clinic"),
                SourceTree.load(Path.of("../targets/clinic")), results, System.out);
        String prompt = variants.prompt(variants.targets("h01", null).getFirst());
        assertTrue(prompt.contains("clinic booking service"), "the clinic is named");
        assertTrue(prompt.contains("AppointmentService.java"));
        assertTrue(prompt.contains("return views.of(appointment);"), "the clinic's own plant is shown as one to avoid");
        assertFalse(prompt.contains("{app}") || prompt.contains("TransferService"));
        assertTrue(variants.targets(null, null).stream().noneMatch(target -> target.id().equals("h03")));
    }

    @Test
    void eachAppHasItsOwnPromptAndCasesAndPaymentsStaysFrozen() {
        assertEquals("7329a8e13bab", ReviewPrompt.standard().hash(), "payments' frozen prompt must not change");
        assertNotEquals(ReviewPrompt.standard().hash(), ReviewPrompt.standard("clinic").hash());
        dev.looksfine.habits.Catalogue clinic = dev.looksfine.habits.Catalogue.load("clinic");
        SourceTree clinicCode = SourceTree.load(Path.of("../targets/clinic"));
        List<Cases.Case> cases = Cases.load("clinic", clinic, clinicCode, Path.of("no-gate-results-here"));
        assertEquals(clinic.plants().size() + Cases.areas("clinic").size(), cases.size(), "plants plus one clean case per area");
        for (Cases.Case c : cases) {
            if (c.habit() == null) {
                continue;
            }
            dev.looksfine.habits.Plant plant = clinic.plant(c.id()).orElseThrow();
            for (String file : plant.files()) {
                assertTrue(c.shown().containsKey(file), c.id() + ": reviewers aren't shown " + file);
            }
        }
    }

    @Test
    void providerAddressesFillInVariablesFromTheEnvironment() {
        assertEquals("https://api.groq.com/openai/v1", ModelClient.url("https://api.groq.com/openai/v1"));
        IllegalStateException missing = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> ModelClient.url("https://example.test/accounts/{LOOKSFINE_SURELY_UNSET_VARIABLE}/ai/v1"));
        assertTrue(missing.getMessage().startsWith("LOOKSFINE_SURELY_UNSET_VARIABLE is not set"));
        String home = System.getenv("HOME");
        if (home != null) {
            assertEquals("x" + home.strip() + "y", ModelClient.url("x{HOME}y"));
        }
    }
}
