package dev.looksfine.platform.interview;

import dev.looksfine.platform.PlatformProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * The interview's model, behind the OpenAI-style chat API that Ollama, Groq and the others all speak. By default
 * it's Qwen 3.5 9B in Ollama on this machine; the URL and model name are config, so nothing a player uses
 * depends on a free cloud endpoint. Answers are forced into a JSON schema, and checked again by the caller.
 */
@Component
public class LocalModel {

    private static final Logger log = LoggerFactory.getLogger(LocalModel.class);

    public static class Unavailable extends Exception {
        public Unavailable(String message) {
            super(message);
        }
    }

    private final PlatformProperties.Interview config;
    private final JsonMapper json;
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5)).build();

    public LocalModel(PlatformProperties properties, JsonMapper json) {
        this.config = properties.interview();
        this.json = json;
    }

    public String name() {
        return config.model();
    }

    public boolean enabled() {
        return config.enabled();
    }

    /** True when the model server answers and has the model, checked quickly so the page can say so. */
    public boolean reachable() {
        if (!config.enabled()) {
            return false;
        }
        try {
            HttpRequest request = authorised(HttpRequest.newBuilder(URI.create(config.url() + "/models")))
                    .timeout(Duration.ofSeconds(3)).GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404 || response.statusCode() == 405) {
                return true;   // a server that doesn't list its models (Cloudflare); a bad model shows up when asking
            }
            return response.statusCode() == 200 && response.body().contains("\"" + config.model() + "\"");
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** One chat call whose answer must match the schema. Returns the parsed JSON object. */
    public JsonNode ask(String system, String user, String schemaName, JsonNode schema, int maxTokens) throws Unavailable {
        if (!config.enabled()) {
            throw new Unavailable("The interview is switched off");
        }
        ObjectNode body = json.createObjectNode();
        body.put("model", config.model());
        body.put("temperature", 0.3);
        body.put("max_tokens", maxTokens);
        if (config.reasoningEffort() != null && !config.reasoningEffort().isBlank()) {
            body.put("reasoning_effort", config.reasoningEffort());
        }
        var messages = body.putArray("messages");
        messages.addObject().put("role", "system").put("content", system);
        messages.addObject().put("role", "user").put("content", user);
        ObjectNode format = body.putObject("response_format");
        format.put("type", "json_schema");
        ObjectNode jsonSchema = format.putObject("json_schema");
        jsonSchema.put("name", schemaName);
        jsonSchema.put("strict", true);
        jsonSchema.set("schema", schema);

        HttpRequest request = authorised(HttpRequest.newBuilder(URI.create(config.url() + "/chat/completions")))
                .timeout(Duration.ofSeconds(config.timeoutSeconds()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        HttpResponse<String> response;
        long started = System.nanoTime();
        log.info("Asking {} for {} ({} characters)", config.model(), schemaName, user.length());
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
            log.info("{} answered {} in {} ms (HTTP {})", config.model(), schemaName,
                    (System.nanoTime() - started) / 1_000_000, response.statusCode());
        } catch (IOException e) {
            log.warn("{} failed after {} ms: {}", config.model(), (System.nanoTime() - started) / 1_000_000, e.toString());
            throw new Unavailable("The interview model isn't answering (" + e.getClass().getSimpleName() + ")");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Unavailable("Interrupted");
        }
        if (response.statusCode() != 200) {
            throw new Unavailable("The model server said HTTP " + response.statusCode());
        }
        JsonNode content = json.readTree(response.body()).path("choices").path(0).path("message").path("content");
        if (!content.isString() || content.asString().isBlank()) {
            throw new Unavailable("The model gave an empty answer");
        }
        try {
            return json.readTree(strip(content.asString()));
        } catch (RuntimeException e) {
            throw new Unavailable("The model's answer wasn't JSON");
        }
    }

    private HttpRequest.Builder authorised(HttpRequest.Builder builder) {
        if (config.apiKey() != null && !config.apiKey().isBlank()) {
            builder.header("Authorization", "Bearer " + config.apiKey());
        }
        return builder;
    }

    /** Drops a thinking block or a ```json fence, in case a model adds one despite the schema. */
    static String strip(String text) {
        String result = text.replaceAll("(?s)<think>.*?</think>", "").strip();
        if (result.startsWith("```")) {
            result = result.replaceAll("(?s)^```[a-z]*\\s*", "").replaceAll("(?s)```\\s*$", "");
        }
        return result.strip();
    }
}
