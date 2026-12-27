package dev.looksfine.platform.auth;

import dev.looksfine.platform.PlatformProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

/** Login sessions: a random token in the player's cookie, and only its SHA-256 hash in the database. */
@Service
public class Sessions {

    private final JdbcClient jdbc;
    private final Duration lifetime;
    private final SecureRandom random = new SecureRandom();

    public Sessions(JdbcClient jdbc, PlatformProperties properties) {
        this.jdbc = jdbc;
        this.lifetime = Duration.ofDays(properties.sessionDays());
    }

    public String start(long playerId) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.sql("insert into sessions (token_hash, player_id, expires_at) values (?, ?, ?)")
                .params(hash(token), playerId, Timestamp.from(Instant.now().plus(lifetime)))
                .update();
        return token;
    }

    public Optional<Player> find(String token) {
        if (token == null || token.length() > 100) {
            return Optional.empty();
        }
        return jdbc.sql("""
                        select p.id, p.name from sessions s join players p on p.id = s.player_id
                        where s.token_hash = ? and s.expires_at > now()""")
                .param(hash(token))
                .query((rs, row) -> new Player(rs.getLong("id"), rs.getString("name")))
                .optional();
    }

    public void end(String token) {
        if (token != null) {
            jdbc.sql("delete from sessions where token_hash = ?").param(hash(token)).update();
        }
    }

    public Duration lifetime() {
        return lifetime;
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
