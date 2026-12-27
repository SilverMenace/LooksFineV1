package dev.looksfine.platform.auth;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;

/**
 * Guards every /api/** endpoint. It is a Spring MVC interceptor registered with the same path patterns the
 * controllers are routed by, so an oddly spelled URL (encoded characters, path parameters) can't reach a
 * controller while skipping this check.
 *
 * Everything except login and signup needs a valid session cookie. Every request that changes something must
 * also carry the header {@value #CSRF_HEADER}: a page on another site can't add a custom header without a CORS
 * preflight, which this server never allows, so cross-site forms and scripts can't act as the player.
 */
@Component
public class SessionGuard implements HandlerInterceptor, WebMvcConfigurer {

    public static final String COOKIE = "lf_session";
    public static final String CSRF_HEADER = "X-LooksFine";
    public static final String PLAYER = "looksfine.player";

    private static final String[] OPEN = {"/api/auth/login", "/api/auth/signup"};
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    private final Sessions sessions;

    public SessionGuard(Sessions sessions) {
        this.sessions = sessions;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new CsrfCheck()).addPathPatterns("/api/**");
        registry.addInterceptor(this).addPathPatterns("/api/**").excludePathPatterns(OPEN);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        Optional<Player> player = sessions.find(token(request));
        if (player.isEmpty()) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "Please log in");
            return false;
        }
        request.setAttribute(PLAYER, player.get());
        return true;
    }

    /** Runs for every /api/** request, including login and signup. */
    private static final class CsrfCheck implements HandlerInterceptor {
        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
            if (!SAFE_METHODS.contains(request.getMethod()) && !"1".equals(request.getHeader(CSRF_HEADER))) {
                reject(response, HttpServletResponse.SC_FORBIDDEN, "Missing " + CSRF_HEADER + " header");
                return false;
            }
            return true;
        }
    }

    static String token(HttpServletRequest request) {
        if (request.getCookies() == null) {
            return null;
        }
        for (Cookie cookie : request.getCookies()) {
            if (COOKIE.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private static void reject(HttpServletResponse response, int status, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.getWriter().write("{\"status\":" + status + ",\"detail\":\"" + detail + "\"}");
    }
}
