package ua.obs.userprofile.interfaces.http.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import ua.obs.userprofile.application.AuthenticationRejected;
import ua.obs.userprofile.application.Caller;
import ua.obs.userprofile.application.ClientAuthentication;
import ua.obs.userprofile.application.ClientChannel;
import ua.obs.userprofile.application.DependencyUnavailable;
import ua.obs.userprofile.audit.AuditAttemptMarker;
import ua.obs.userprofile.interfaces.http.exception.ClientHttpFailure;

/**
 * Resolves exactly one Bearer token with Auth on every client route; nothing else identifies the person. A PATCH
 * additionally needs one Idempotency-Key and a body of at most 64 KiB, chunked or not.
 */
final class BearerAuthenticationFilter extends OncePerRequestFilter {
    static final String[] ROUTES = {"/api/web/v1/users/me", "/api/web/v1/users/me/**", "/api/mobile/v1/users/me",
            "/api/mobile/v1/users/me/**"};
    private static final String WEB = "/api/web/v1/users/me";
    private static final String MOBILE = "/api/mobile/v1/users/me";
    private static final int MAX_BODY = 65536;
    private final ClientAuthentication authentication;
    private final boolean enabled;

    BearerAuthenticationFilter(ClientAuthentication authentication, boolean enabled) {
        this.authentication = authentication;
        this.enabled = enabled;
    }

    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getServletPath();
        boolean web = path.equals(WEB) || path.startsWith(WEB + "/");
        boolean mobile = path.equals(MOBILE) || path.startsWith(MOBILE + "/");
        if (!web && !mobile) {
            chain.doFilter(request, response);
            return;
        }
        response.setHeader("Cache-Control", "no-store");
        var headers = Collections.list(request.getHeaders("Authorization"));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer ")) {
            ErrorResponses.write(response, 401, "AUTHENTICATION_REQUIRED");
            return;
        }
        String token = headers.getFirst().substring(7);
        if (token.isBlank() || token.length() > 8192 || token.chars().anyMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c))) {
            ErrorResponses.write(response, 401, "INVALID_ACCESS_TOKEN");
            return;
        }
        try {
            var client = authenticate(token, mobile ? ClientChannel.MOBILE : ClientChannel.WEB);
            request.setAttribute(AuditAttemptMarker.ATTRIBUTION, client.auditContext());
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(client, null, List.of()));
            SecurityContextHolder.setContext(context);
            chain.doFilter(request.getMethod().equals("PATCH") ? bounded(request) : request, response);
        } catch (ClientHttpFailure failure) {
            ErrorResponses.write(response, failure.status(), failure.code());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private Caller.Client authenticate(String token, ClientChannel channel) {
        if (!enabled) throw new ClientHttpFailure(503, "CLIENT_API_DISABLED");
        try {
            return authentication.authenticate(token, channel);
        } catch (AuthenticationRejected rejected) {
            throw new ClientHttpFailure(401, rejected.code());
        } catch (DependencyUnavailable unavailable) {
            throw new ClientHttpFailure(503, unavailable.code());
        }
    }

    private static HttpServletRequest bounded(HttpServletRequest request) throws IOException {
        var keys = Collections.list(request.getHeaders("Idempotency-Key"));
        if (keys.size() != 1 || keys.getFirst().isBlank() || keys.getFirst().length() > 128
                || keys.getFirst().chars().anyMatch(Character::isISOControl)) throw new ClientHttpFailure(400, "INVALID_IDEMPOTENCY_KEY");
        if (request.getContentLengthLong() > MAX_BODY) throw new ClientHttpFailure(413, "REQUEST_TOO_LARGE");
        byte[] bytes = request.getInputStream().readNBytes(MAX_BODY + 1);
        if (bytes.length > MAX_BODY) throw new ClientHttpFailure(413, "REQUEST_TOO_LARGE");
        return new BufferedRequest(request, bytes);
    }
}
