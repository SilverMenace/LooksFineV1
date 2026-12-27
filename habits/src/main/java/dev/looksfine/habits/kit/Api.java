package dev.looksfine.habits.kit;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Talks to the app under test. The address is fixed: the judge always names the app container "app"
 * on a private network, and nothing outside that network can be reached or configured.
 */
public final class Api {

    public static final String BASE_URL = "http://app:8080";
    private static final int MAX_BODY_CHARS = 4000;

    public record Response(int status, String body, JsonNode json, Exchange exchange) {
        public boolean ok() {
            return status >= 200 && status < 300;
        }
    }

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final JsonMapper json = JsonMapper.builder().build();
    private final String baseUrl;

    public Api() {
        this(BASE_URL);
    }

    Api(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public JsonMapper json() {
        return json;
    }

    public Response get(Person as, String path) {
        return send(as, "GET", path, null, Map.of());
    }

    public Response post(Person as, String path, Object body) {
        return send(as, "POST", path, body, Map.of());
    }

    public Response post(Person as, String path, Object body, Map<String, String> headers) {
        return send(as, "POST", path, body, headers);
    }

    /** Sends a request. {@code as} may be null for anonymous calls. Body may be a String (sent as-is) or an object. */
    public Response send(Person as, String method, String path, Object body, Map<String, String> headers) {
        String bodyText = body == null ? null : body instanceof String text ? text : json.writeValueAsString(body);
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(20))
                .method(method, bodyText == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(bodyText, StandardCharsets.UTF_8));
        Map<String, String> shownHeaders = new LinkedHashMap<>();
        if (bodyText != null) {
            request.header("Content-Type", "application/json");
        }
        if (as != null && as.token() != null) {
            request.header("Authorization", "Bearer " + as.token());
            shownHeaders.put("Authorization", "Bearer <" + as.name() + "'s token>");
        }
        headers.forEach((name, value) -> {
            request.header(name, value);
            shownHeaders.put(name, value);
        });

        int status;
        String responseBody;
        try {
            HttpResponse<String> response = client.send(request.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            status = response.statusCode();
            responseBody = response.body();
        } catch (java.io.IOException e) {
            status = 0;
            responseBody = "(no response: " + e.getClass().getSimpleName() + ")";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted", e);
        }
        Exchange exchange = new Exchange(as == null ? "Anonymous" : as.name(), method, path, shownHeaders,
                truncate(bodyText), status, truncate(responseBody));
        return new Response(status, responseBody, parse(responseBody), exchange);
    }

    private JsonNode parse(String body) {
        if (body == null || body.isBlank()) {
            return MissingNode.getInstance();
        }
        try {
            return json.readTree(body);
        } catch (RuntimeException e) {
            return MissingNode.getInstance();
        }
    }

    private static String truncate(String text) {
        if (text == null || text.length() <= MAX_BODY_CHARS) {
            return text;
        }
        return text.substring(0, MAX_BODY_CHARS) + "... (" + (text.length() - MAX_BODY_CHARS) + " more characters)";
    }
}
