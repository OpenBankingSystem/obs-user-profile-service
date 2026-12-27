package ua.obs.userprofile.audit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Fallback for mapped mutations rejected by HTTP authentication, authorization or binding. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class AuditHttpRejections extends OncePerRequestFilter {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(AuditHttpRejections.class);
    private final AuditTrail trail;
    public AuditHttpRejections(AuditTrail trail) { this.trail = trail; }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        String[] action = mutation(request.getMethod(), path);
        chain.doFilter(request, response);
        int status = response.getStatus();
        if (action == null || status < 400 || Boolean.TRUE.equals(request.getAttribute(AuditAttemptMarker.RECORDED))
                || Boolean.TRUE.equals(request.getAttribute(AuditAttemptMarker.UNCERTAIN))) return;
        Object verified = request.getAttribute(AuditAttemptMarker.ATTRIBUTION);
        String channel = path.startsWith("/api/mobile/") ? "MOBILE" : "WEB";
        AuditContext context = verified instanceof AuditContext identity ? identity : AuditContext.anonymous(channel);
        request.setAttribute(AuditAttemptMarker.RECORDED, Boolean.TRUE);
        try { trail.failure(context, action[0], action[1], null, null, "HTTP_" + status, status < 500); }
        catch (RuntimeException auditError) { LOG.error("Audit HTTP rejection could not be persisted for {}", action[0]); }
    }
    private static String[] mutation(String method, String path) {
        if (!method.equals("PATCH")) return null;
        if (path.equals("/api/web/v1/users/me/contacts") || path.equals("/api/mobile/v1/users/me/contacts")) return new String[] {"USER_PROFILE_UPDATED", "UPDATE"};
        if (path.equals("/api/web/v1/users/me/settings") || path.equals("/api/mobile/v1/users/me/settings")) return new String[] {"USER_SETTINGS_UPDATED", "UPDATE"};
        return null;
    }
}
