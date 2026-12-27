package dev.looksfine.judge;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/** Asks the player questions on the terminal. Returns null when there is no one to ask. */
final class Prompt {

    private final BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    private final PrintStream out;
    private final boolean interactive;

    Prompt(PrintStream out, boolean interactive) {
        this.out = out;
        this.interactive = interactive;
    }

    String ask(String question, String previous) {
        if (!interactive) {
            return previous;
        }
        out.print(question + (previous == null ? "" : " [Enter keeps: " + previous + "]") + "\n> ");
        out.flush();
        try {
            String line = in.readLine();
            if (line == null || line.isBlank()) {
                return previous;
            }
            return line.strip();
        } catch (IOException e) {
            return previous;
        }
    }

    boolean confirm(String question) {
        if (!interactive) {
            return true;
        }
        String answer = ask(question + " (y/n)", null);
        return answer != null && answer.toLowerCase().startsWith("y");
    }
}
