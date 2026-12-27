package dev.looksfine.habits.source;

/**
 * Which of the sample app's files a player may see. Players see the tests that run by default, so "all tests
 * pass" means something they can check. Tests tagged to run only on request (JUnit {@code @Tag}: the parallel
 * and safety tests) are the judge's: they say in plain words what each guard is for, which would point at the
 * hole. They still run in {@code test-app} and against the original in the gate.
 */
public final class PlayerFiles {

    private PlayerFiles() {
    }

    /** True if a project file (path relative to the project, text as read) must stay out of a player's round. */
    public static boolean hidden(String path, String text) {
        return path.startsWith("src/test/") && text.contains("@Tag(");
    }
}
