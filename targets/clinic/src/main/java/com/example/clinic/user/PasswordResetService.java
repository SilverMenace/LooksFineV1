package com.example.clinic.user;

import com.example.clinic.ClinicProperties;
import com.example.clinic.mail.Mailer;
import com.example.clinic.web.ApiException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

@Service
public class PasswordResetService {

    private static final Duration TOKEN_LIFETIME = Duration.ofMinutes(30);

    private final UserRepository users;
    private final PasswordResetTokenRepository tokens;
    private final PasswordEncoder passwordEncoder;
    private final Mailer mailer;
    private final ClinicProperties properties;
    private final SecureRandom random = new SecureRandom();
    private final Clock clock = Clock.systemUTC();

    public PasswordResetService(UserRepository users, PasswordResetTokenRepository tokens,
            PasswordEncoder passwordEncoder, Mailer mailer, ClinicProperties properties) {
        this.users = users;
        this.tokens = tokens;
        this.passwordEncoder = passwordEncoder;
        this.mailer = mailer;
        this.properties = properties;
    }

    /** Always succeeds from the caller's point of view, so it can't be used to discover accounts. */
    @Transactional
    public void requestReset(String email) {
        users.findByEmail(email.trim()).filter(User::isActive).ifPresent(user -> {
            byte[] bytes = new byte[32];
            random.nextBytes(bytes);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            tokens.retireAll(user.getId(), clock.instant());
            tokens.save(new PasswordResetToken(user.getId(), sha256(token), clock.instant().plus(TOKEN_LIFETIME)));
            mailer.send(user.getEmail(), "Reset your password",
                    "Use this link within 30 minutes to choose a new password: "
                            + properties.resetLinkBase() + "?token=" + token);
        });
    }

    @Transactional
    public void resetPassword(String token, String newPassword) {
        PasswordRules.requireFits(newPassword);
        Instant now = clock.instant();
        PasswordResetToken resetToken = tokens.findByTokenHash(sha256(token))
                .filter(candidate -> candidate.isUsable(now))
                .orElseThrow(() -> ApiException.badRequest("Reset link is invalid or has expired"));
        User user = users.lockById(resetToken.getUserId())
                .filter(User::isActive)
                .orElseThrow(() -> ApiException.badRequest("Reset link is invalid or has expired"));
        user.changePassword(passwordEncoder.encode(newPassword));
        resetToken.markUsed(now);
        tokens.retireAll(user.getId(), now);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
