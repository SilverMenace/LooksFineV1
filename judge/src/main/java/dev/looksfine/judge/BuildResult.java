package dev.looksfine.judge;

import java.util.List;

/**
 * Result of compiling a source tree and running the project's own JUnit tests on it.
 *
 * @param artifact     the volume holding the built app, present only when everything passed
 * @param problems     compiler errors or failing test names, in the player's terms
 */
record BuildResult(boolean compiled, boolean testsPassed, int testsRun, int testsFailed, List<String> problems,
        String artifact, String log, boolean timedOut) {

    boolean ok() {
        return compiled && testsPassed && artifact != null;
    }
}
