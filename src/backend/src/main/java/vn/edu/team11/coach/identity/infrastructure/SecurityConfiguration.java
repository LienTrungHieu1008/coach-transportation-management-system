package vn.edu.team11.coach.identity.infrastructure;

import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionFixationProtectionStrategy;
import org.springframework.security.web.context.DelegatingSecurityContextRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;

@Configuration
public class SecurityConfiguration {
    private static final String UPCOMING_DEPARTURES = "/api/v1/staff/upcoming-departures";

    @Bean
    HttpSessionCsrfTokenRepository csrfTokenRepository() {
        var tokens = new HttpSessionCsrfTokenRepository();
        tokens.setHeaderName("X-CSRF-TOKEN");
        return tokens;
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new DelegatingSecurityContextRepository(new RequestAttributeSecurityContextRepository(),
                new HttpSessionSecurityContextRepository());
    }

    @Bean
    SessionAuthenticationStrategy loginSessionStrategy(HttpSessionCsrfTokenRepository tokens) {
        var freshSession = new SessionFixationProtectionStrategy();
        // An authenticated session gets its own JDBC row, separate from anonymous requests.
        freshSession.setMigrateSessionAttributes(false);
        return new CompositeSessionAuthenticationStrategy(List.of(
                freshSession, new CsrfAuthenticationStrategy(tokens)));
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    Clock loginClock() {
        return Clock.systemUTC();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper json,
                                           HttpSessionCsrfTokenRepository tokens,
                                           SecurityContextRepository contexts) throws Exception {
        http.authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/api/health", "/api/session/csrf").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/stops").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/trips").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/trips/{tripId}").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/trips/{tripId}/seat-availability").permitAll()
                        .requestMatchers("/api/v1/admin/routes", "/api/v1/admin/routes/**",
                                "/api/v1/admin/stops", "/api/v1/admin/stops/**",
                                "/api/v1/admin/schedules", "/api/v1/admin/schedules/**",
                                "/api/v1/admin/trips", "/api/v1/admin/trips/**",
                                "/api/v1/admin/trip-generations", "/api/v1/admin/trip-generations/**")
                                .hasRole("ADMINISTRATOR")
                        .requestMatchers(HttpMethod.GET, "/api/v1/payments/vnpay/ipn", "/api/v1/payments/vnpay/return").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/register").anonymous()
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/staff/trips/{tripId}/status").hasRole("STAFF")
                        .requestMatchers(HttpMethod.POST, "/api/v1/ai/trip-recommendations").permitAll()
                        .requestMatchers("/api/v1/admin/bookings", "/api/v1/admin/bookings/**").hasRole("ADMINISTRATOR")
                        .requestMatchers(HttpMethod.POST, "/api/v1/ai/support").permitAll()
                        .requestMatchers(HttpMethod.GET, UPCOMING_DEPARTURES).hasRole("STAFF")
                        .requestMatchers(HttpMethod.HEAD, UPCOMING_DEPARTURES).hasRole("STAFF")
                        .anyRequest().authenticated())
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .securityContext(security -> security.securityContextRepository(contexts))
                .csrf(csrf -> csrf.csrfTokenRepository(tokens))
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(logout -> logout
                        .logoutUrl("/api/v1/auth/logout")
                        .logoutSuccessHandler((request, response, authentication) ->
                                response.setStatus(HttpServletResponse.SC_NO_CONTENT)))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, error) -> {
                            if (UPCOMING_DEPARTURES.equals(request.getRequestURI())) {
                                response.setHeader("Cache-Control", "no-store");
                            }
                            writeError(json, response, 401, "UNAUTHENTICATED", "Authentication is required.");
                        })
                        .accessDeniedHandler((request, response, error) -> {
                            if (UPCOMING_DEPARTURES.equals(request.getRequestURI())) {
                                response.setHeader("Cache-Control", "no-store");
                            }
                            if (error instanceof CsrfException) {
                                writeError(json, response, 403, "CSRF_INVALID", "CSRF token is missing or invalid.");
                            } else {
                                writeError(json, response, 403, "ACCESS_DENIED", "Request is not permitted.");
                            }
                        }));
        return http.build();
    }

    private void writeError(ObjectMapper json, HttpServletResponse response, int status,
                            String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(), Map.of(
                "code", code, "message", message, "fieldErrors", List.of()));
    }
}
