package dev.looksfine.judge;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs the docker command line. The judge is the only part of LooksFine that does this.
 * Output is capped at {@value #MAX_OUTPUT_BYTES} bytes (the start and the end are kept), so a container that
 * prints forever can't fill memory.
 */
public final class Docker {

    static final int MAX_OUTPUT_BYTES = 512 * 1024;

    public record Result(int exitCode, String output, boolean timedOut, boolean truncated) {
        public boolean ok() {
            return exitCode == 0 && !timedOut;
        }
    }

    public Result run(Duration timeout, String... args) {
        return run(timeout, List.of(args));
    }

    public Result run(Duration timeout, List<String> args) {
        List<String> command = new ArrayList<>();
        command.add("docker");
        command.addAll(args);
        Process process;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not run docker. Is Docker running?", e);
        }
        CappedReader reader = new CappedReader(process.getInputStream());
        Thread readerThread = Thread.ofVirtual().start(reader);
        boolean finished;
        try {
            finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(10, TimeUnit.SECONDS);
            }
            readerThread.join(Duration.ofSeconds(10));
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running docker", e);
        }
        return new Result(finished ? process.exitValue() : -1, reader.text(), !finished, reader.truncated);
    }

    /** Runs a docker command that must succeed, and returns its trimmed output. */
    String must(Duration timeout, String... args) {
        Result result = run(timeout, args);
        if (!result.ok()) {
            throw new IllegalStateException("docker " + String.join(" ", args).replaceAll("-e \\S+=\\S+", "-e ...")
                    + " failed: " + (result.timedOut() ? "timed out" : result.output().strip()));
        }
        return result.output().strip();
    }

    /**
     * Keeps the first {@value #HEAD_BYTES} bytes (where the first error usually is) and the last bytes up to
     * the cap (where summaries are), and drops the middle.
     */
    private static final class CappedReader implements Runnable {
        private static final int HEAD_BYTES = 128 * 1024;
        private static final int TAIL_BYTES = MAX_OUTPUT_BYTES - HEAD_BYTES;

        private final InputStream in;
        private final java.io.ByteArrayOutputStream head = new java.io.ByteArrayOutputStream();
        private byte[] tail = new byte[0];
        private volatile boolean truncated;

        CappedReader(InputStream in) {
            this.in = in;
        }

        @Override
        public void run() {
            java.io.ByteArrayOutputStream rest = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            try {
                int read;
                while ((read = in.read(chunk)) != -1) {
                    int toHead = Math.min(read, HEAD_BYTES - head.size());
                    head.write(chunk, 0, toHead);
                    if (read > toHead) {
                        rest.write(chunk, toHead, read - toHead);
                        if (rest.size() > 2 * TAIL_BYTES) {
                            byte[] all = rest.toByteArray();
                            rest.reset();
                            rest.write(all, all.length - TAIL_BYTES, TAIL_BYTES);
                            truncated = true;
                        }
                    }
                }
            } catch (IOException ignored) {
                // The process was killed; keep what we have.
            }
            byte[] all = rest.toByteArray();
            if (all.length > TAIL_BYTES) {
                truncated = true;
                all = java.util.Arrays.copyOfRange(all, all.length - TAIL_BYTES, all.length);
            }
            tail = all;
        }

        String text() {
            String start = head.toString(StandardCharsets.UTF_8);
            String end = new String(tail, StandardCharsets.UTF_8);
            return truncated ? start + "\n... (output cut here) ...\n" + end : start + end;
        }
    }
}
