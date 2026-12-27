package ua.obs.userprofile.interfaces.http.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import ua.obs.userprofile.application.ClientAuthentication;

/** Stateless Bearer-only chain: no sessions, cookies, Basic or form login. Everything off the client routes is denied. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class ClientHttpSecurity {
    @Bean UserDetailsService noBasicAuthenticationUsers() {
        return username -> {
            throw new UsernameNotFoundException("Unsupported authentication mechanism");
        };
    }

    @Bean SecurityFilterChain clientChain(HttpSecurity http, ClientAuthentication authentication,
            @Value("${profile.http.enabled:false}") boolean enabled) throws Exception {
        return http.csrf(c -> c.disable()).cors(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(c -> c.disable()).formLogin(c -> c.disable()).httpBasic(c -> c.disable()).logout(c -> c.disable())
                .headers(Customizer.withDefaults())
                .authorizeHttpRequests(r -> r.requestMatchers("/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness")
                        .permitAll().requestMatchers(BearerAuthenticationFilter.ROUTES).authenticated().anyRequest().denyAll())
                .exceptionHandling(e -> e.authenticationEntryPoint((req, res, ex) -> ErrorResponses.write(res, 401, "AUTHENTICATION_REQUIRED"))
                        .accessDeniedHandler((req, res, ex) -> ErrorResponses.write(res, 403, "ACCESS_DENIED")))
                .addFilterBefore(new BearerAuthenticationFilter(authentication, enabled), AnonymousAuthenticationFilter.class).build();
    }
}
