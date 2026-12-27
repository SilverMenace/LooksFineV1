package dev.looksfine.platform.auth;

import dev.looksfine.platform.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

/** A simple name-and-password login, as the plan allows for Step 2. */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public record Credentials(
            @NotBlank @Size(min = 2, max = 40) @Pattern(regexp = "[\\p{L}\\p{N} ._-]+", message = "may use letters, numbers, spaces, . _ -") String name,
            @NotBlank @Size(min = 8, max = 72) String password) {
    }

    private final JdbcClient jdbc;
    private final Sessions sessions;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();

    public AuthController(JdbcClient jdbc, Sessions sessions) {
        this.jdbc = jdbc;
        this.sessions = sessions;
    }

    @PostMapping("/signup")
    public ResponseEntity<Player> signup(@Valid @RequestBody Credentials credentials) {
        long id;
        try {
            id = jdbc.sql("insert into players (name, password_hash) values (?, ?) returning id")
                    .params(credentials.name().strip(), passwords.encode(credentials.password()))
                    .query(Long.class).single();
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("That name is taken");
        }
        return withSession(new Player(id, credentials.name().strip()), HttpStatus.CREATED);
    }

    @PostMapping("/login")
    public ResponseEntity<Player> login(@Valid @RequestBody Credentials credentials) {
        record Row(long id, String name, String hash) {
        }
        Optional<Row> row = jdbc.sql("select id, name, password_hash from players where lower(name) = lower(?)")
                .param(credentials.name().strip())
                .query((rs, n) -> new Row(rs.getLong(1), rs.getString(2), rs.getString(3)))
                .optional();
        if (row.isEmpty() || !passwords.matches(credentials.password(), row.get().hash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Name or password is wrong");
        }
        return withSession(new Player(row.get().id(), row.get().name()), HttpStatus.OK);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        sessions.end(SessionGuard.token(request));
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", 0).toString()).build();
    }

    @GetMapping("/me")
    public Player me(Player player) {
        return player;
    }

    private ResponseEntity<Player> withSession(Player player, HttpStatus status) {
        String token = sessions.start(player.id());
        return ResponseEntity.status(status)
                .header(HttpHeaders.SET_COOKIE, cookie(token, sessions.lifetime().toSeconds()).toString())
                .body(player);
    }

    private static ResponseCookie cookie(String value, long maxAgeSeconds) {
        return ResponseCookie.from(SessionGuard.COOKIE, value)
                .httpOnly(true).sameSite("Strict").path("/").maxAge(maxAgeSeconds).build();
    }
}
