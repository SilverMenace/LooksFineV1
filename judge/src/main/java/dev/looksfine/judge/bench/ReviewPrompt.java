package dev.looksfine.judge.bench;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;

/**
 * The one prompt every AI reviewer gets (bench/prompt.txt), followed by the case's files. It asks for a review
 * and never says whether a problem exists. Its fingerprint is saved with every answer.
 */
public final class ReviewPrompt {

    private final String template;

    public ReviewPrompt(String template) {
        this.template = template;
    }

    /** The payments app's frozen prompt. */
    public static ReviewPrompt standard() {
        return standard(dev.looksfine.habits.apps.Apps.DEFAULT);
    }

    /** One app's prompt. Each app's text gives its own hash, so their answers are stored apart. */
    public static ReviewPrompt standard(String app) {
        return new ReviewPrompt(Cases.readText(Cases.resource(app, "prompt.txt")));
    }

    public String render(Map<String, String> files) {
        StringBuilder prompt = new StringBuilder(template.stripTrailing()).append("\n");
        for (Map.Entry<String, String> file : files.entrySet()) {
            prompt.append("\n===== ").append(fileName(file.getKey())).append(" =====\n").append(file.getValue().stripTrailing())
                    .append("\n");
        }
        return prompt.toString();
    }

    /** Fingerprint of the template only (the files are fixed per case). */
    public String hash() {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(template.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 6);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String fileName(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
