package ua.obs.userprofile.interfaces.http.security;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

/** Error bodies written by filters, before Spring MVC; same shape as the controller advice. */
final class ErrorResponses {
    private ErrorResponses() { }

    static void write(HttpServletResponse response, int status, String code) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setHeader("Cache-Control", "no-store");
        if (status == 401) response.setHeader("WWW-Authenticate", "Bearer");
        response.getWriter().write("{\"code\":\"" + code + "\"}");
    }
}
