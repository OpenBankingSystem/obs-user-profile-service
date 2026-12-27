package ua.obs.userprofile.interfaces.http.security;

import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

/** The client Auth resolved for this request. A controller never reads a user ID from the request itself. */
@Documented
@Target(PARAMETER)
@Retention(RUNTIME)
@AuthenticationPrincipal(errorOnInvalidType = true)
public @interface CurrentClient {
}
