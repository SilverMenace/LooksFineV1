package dev.looksfine.habits.kit;

import java.util.Map;

/**
 * One HTTP request and its response, as shown in the attack replay.
 * Tokens are replaced by "<Name's token>" so the replay is readable and leaks nothing reusable.
 */
public record Exchange(String actor, String method, String path, Map<String, String> requestHeaders,
        String requestBody, int status, String responseBody) {
}
