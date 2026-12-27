package dev.looksfine.judge.bench;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.PrintStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Sends one prompt to one model through the OpenAI-compatible chat API that Groq, Gemini, NVIDIA, OpenRouter
 * and Ollama all offer. Free endpoints are slow and flaky, so it paces itself to the provider's limits, waits
 * long, and retries with growing waits. When even that fails it gives up with {@link Unavailable}, and the
 * caller stops: finished answers are already saved, so the next run carries on from there.
 */
public final class ModelClient {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Duration REQUEST_TIMEOUT = Duration.ofMinutes(6);
    private static final List<Duration> WAITS = List.of(Duration.ofSeconds(20), Duration.ofSeconds(40),
            Duration.ofSeconds(80), Duration.ofSeconds(160), Duration.ofSeconds(320));

    /** A reviewer from bench/reviewers.json. */
    public record Model(String name, String provider, String url, String keyVariable, String model, int maxTokens,
            int perMinute, int tokensPerMinute) {

        public static Model named(String name) {
            JsonNode config = Cases.readJson("bench/reviewers.json");
            JsonNode reviewer = config.path("reviewers").path(name);
            if (reviewer.isMissingNode()) {
                throw new IllegalStateException("No reviewer called " + name + ". Known: "
                        + config.path("reviewers").propertyNames());
            }
            String provider = reviewer.path("provider").asString();
            JsonNode p = config.path("providers").path(provider);
            return new Model(name, provider, p.path("url").asString(), p.path("key").asString(""),
                    reviewer.path("model").asString(), reviewer.path("maxTokens").asInt(4000),
                    p.path("perMinute").asInt(10), p.path("tokensPerMinute").asInt(0));
        }

        public static List<String> names() {
            return List.copyOf(Cases.readJson("bench/reviewers.json").path("reviewers").propertyNames());
        }
    }

    /** One answer: the text, the provider's raw response, and how long it took. */
    public record Answer(String text, JsonNode response, int status, double seconds, int attempts) {
    }

    /** The provider couldn't give an answer even after every retry, or refused the request outright. */
    public static final class Unavailable extends Exception {
        public Unavailable(String message) {
            super(message);
        }
    }

    private final Model model;
    private final String key;
    private final PrintStream out;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build();
    private final Deque<Instant> recentRequests = new ArrayDeque<>();
    private final Deque<long[]> recentTokens = new ArrayDeque<>();

    public ModelClient(Model model, PrintStream out) {
        this.model = model;
        this.out = out;
        String value = model.keyVariable().isEmpty() ? "" : System.getenv(model.keyVariable());
        if (!model.keyVariable().isEmpty() && (value == null || value.isBlank())) {
            throw new IllegalStateException(model.keyVariable() + " is not set. Put it in .env (see .env.example).");
        }
        this.key = value == null ? "" : value.strip();
        url(model.url());
    }

    /**
     * A provider's address with any {VARIABLE} filled in from the environment (Cloudflare puts the account id in
     * the path). Done per request, so the filled-in address is never saved with the results.
     */
    static String url(String template) {
        java.util.regex.Matcher variable = java.util.regex.Pattern.compile("\\{([A-Z0-9_]+)}").matcher(template);
        StringBuilder url = new StringBuilder();
        while (variable.find()) {
            String value = System.getenv(variable.group(1));
            if (value == null || value.isBlank()) {
                throw new IllegalStateException(variable.group(1) + " is not set. Put it in .env (see .env.example).");
            }
            variable.appendReplacement(url, java.util.regex.Matcher.quoteReplacement(value.strip()));
        }
        return variable.appendTail(url).toString();
    }

    public Answer ask(String prompt) throws Unavailable, InterruptedException {
        ObjectNode body = JSON.createObjectNode();
        body.put("model", model.model());
        body.put("max_tokens", model.maxTokens());
        body.putArray("messages").addObject().put("role", "user").put("content", prompt);
        String json = JSON.writeValueAsString(body);
        long estimatedTokens = prompt.length() / 4 + model.maxTokens();

        String lastProblem = "";
        for (int attempt = 1; attempt <= WAITS.size() + 1; attempt++) {
            pace(estimatedTokens);
            Instant start = Instant.now();
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url(model.url()) + "/chat/completions"))
                    .timeout(REQUEST_TIMEOUT).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json));
            if (!key.isEmpty()) {
                request.header("Authorization", "Bearer " + key);
            }
            Duration wait = attempt <= WAITS.size() ? WAITS.get(attempt - 1) : Duration.ZERO;
            try {
                HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
                double seconds = Duration.between(start, Instant.now()).toMillis() / 1000.0;
                int status = response.statusCode();
                if (status == 200) {
                    JsonNode parsed = parseOrNull(response.body());
                    JsonNode choice = parsed == null ? null : parsed.path("choices").path(0);
                    if (choice != null && choice.path("message").isObject()) {
                        // No text (e.g. finish_reason "length": the model spent every token thinking) is still the
                        // model's answer. It is saved and graded as invalid, not retried.
                        return new Answer(choice.path("message").path("content").asString(""), parsed, status, seconds, attempt);
                    }
                    lastProblem = "200 but no answer in the response";
                } else if (status == 429 || status == 408 || status >= 500) {
                    lastProblem = status + " " + shortError(response.body());
                    wait = longer(wait, retryAfter(response));
                } else {
                    throw new Unavailable(model.name() + " refused the request: " + status + " " + shortError(response.body()));
                }
            } catch (IOException e) {
                lastProblem = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
            }
            if (attempt <= WAITS.size()) {
                out.println("      " + model.name() + ": " + lastProblem + "; waiting " + wait.toSeconds() + " s (try "
                        + attempt + " of " + (WAITS.size() + 1) + ")");
                Thread.sleep(wait.toMillis());
            }
        }
        throw new Unavailable(model.name() + " is not answering (" + lastProblem + ")");
    }

    /** Waits until another request fits in the provider's per-minute limits. */
    private void pace(long tokens) throws InterruptedException {
        while (true) {
            Instant now = Instant.now();
            Instant minuteAgo = now.minusSeconds(60);
            while (!recentRequests.isEmpty() && recentRequests.peekFirst().isBefore(minuteAgo)) {
                recentRequests.removeFirst();
            }
            while (!recentTokens.isEmpty() && recentTokens.peekFirst()[0] < minuteAgo.toEpochMilli()) {
                recentTokens.removeFirst();
            }
            long tokensUsed = recentTokens.stream().mapToLong(entry -> entry[1]).sum();
            boolean requestsOk = recentRequests.size() < model.perMinute();
            boolean tokensOk = model.tokensPerMinute() <= 0 || recentTokens.isEmpty()
                    || tokensUsed + tokens <= model.tokensPerMinute();
            if (requestsOk && tokensOk) {
                recentRequests.addLast(now);
                recentTokens.addLast(new long[] {now.toEpochMilli(), tokens});
                return;
            }
            Thread.sleep(1000);
        }
    }

    private static Duration retryAfter(HttpResponse<String> response) {
        return response.headers().firstValue("retry-after").map(value -> {
            try {
                return Duration.ofSeconds(Math.min(600, Long.parseLong(value.strip())));
            } catch (NumberFormatException e) {
                return Duration.ZERO;
            }
        }).orElse(Duration.ZERO);
    }

    private static Duration longer(Duration a, Duration b) {
        return a.compareTo(b) >= 0 ? a : b;
    }

    private static JsonNode parseOrNull(String body) {
        try {
            return JSON.readTree(body);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The provider's error message, short, from either {"error":{"message"}} or [{"error":...}] shapes. */
    static String shortError(String body) {
        JsonNode parsed = parseOrNull(body);
        String message = null;
        if (parsed != null) {
            JsonNode error = parsed.isArray() ? parsed.path(0).path("error") : parsed.path("error");
            message = error.isString() ? error.asString() : error.path("message").asString(null);
            if (message == null) {
                message = parsed.path("detail").asString(null);
            }
        }
        if (message == null) {
            message = body == null ? "" : body;
        }
        message = message.replaceAll("\\s+", " ").strip();
        return message.length() > 160 ? message.substring(0, 160) + "..." : message;
    }
}
