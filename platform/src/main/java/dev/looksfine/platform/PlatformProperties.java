package dev.looksfine.platform;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("looksfine")
public record PlatformProperties(String targets, int huntUnlocksAfter, double cleanRoundChance, int sessionDays,
        Interview interview) {

    /** The follow-up interview's model. Switched off, the game works the same, without the interview. */
    public record Interview(boolean enabled, String url, String model, String apiKey, String reasoningEffort,
            int timeoutSeconds) {
    }
}
