package vn.edu.team11.coach.identity.api;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(LoginIT.RoleTestConfiguration.class)
class LoginIT {
    private static final UUID ID = UUID.fromString("e63a90ad-3689-4e41-b670-2a9110a816ee");
    private static final String EMAIL = "p02.passenger@example.invalid";
    private static final String PASSWORD = "p02-test-password";
    private static final String HASH = new BCryptPasswordEncoder(4).encode(PASSWORD);
    private static final Instant START = Instant.parse("2026-11-28T00:00:00Z");
    private static final String LOGIN = "/api/v1/auth/login";
    private static final String SESSION = "/api/v1/auth/session";

    @LocalServerPort private int port;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    @MockitoBean(name = "loginClock") private Clock clock;

    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void seedAccount() {
        when(clock.instant()).thenReturn(START);
        jdbc.update("""
                INSERT INTO identity_account (account_id, email, password_hash, full_name, phone, role, status)
                VALUES (?, ?, ?, 'P02 Test Passenger', '0000000000', 'PASSENGER', 'ACTIVE')
                """, ID, EMAIL, HASH);
    }

    @AfterEach
    void removeAccountAndItsAuthenticatedSessions() {
        jdbc.update("DELETE FROM spring_session WHERE principal_name = ?", ID.toString());
        jdbc.update("DELETE FROM identity_account WHERE account_id = ?", ID);
    }

    @Test
    void activePassengerCanLogIn() throws Exception {
        var bootstrap = bootstrap();
        var existingSessions = jdbc.queryForList("SELECT primary_id FROM spring_session", String.class);
        var login = login(bootstrap, EMAIL.toUpperCase(Locale.ROOT), PASSWORD);
        assertThat(login.statusCode()).isEqualTo(200);
        assertThat(json.readTree(login.body())).isEqualTo(json.valueToTree(
                Map.of("accountId", ID.toString(), "fullName", "P02 Test Passenger", "role", "PASSENGER")));

        var authenticatedCookie = cookie(login);
        assertThat(authenticatedCookie).isNotEqualTo(bootstrap.cookie());
        assertThat(existingSessions).doesNotContain(jdbc.queryForObject(
                "SELECT primary_id FROM spring_session WHERE principal_name = ?", String.class, ID.toString()));
        var restored = get(SESSION, authenticatedCookie);
        assertThat(restored.statusCode()).isEqualTo(200);
        assertThat(restored.body()).isEqualTo(login.body());
        assertThat(get(SESSION, bootstrap.cookie()).statusCode()).isEqualTo(401);
        assertThat(get(SESSION, null).statusCode()).isEqualTo(401);
        assertThat(login(new Bootstrap(authenticatedCookie, bootstrap.token()), EMAIL, PASSWORD).statusCode())
                .isEqualTo(403);
        assertThat(get("/api/session/csrf", authenticatedCookie).statusCode()).isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PASSENGER", "STAFF", "ADMINISTRATOR"})
    void logoutInvalidatesAuthenticatedSession(String role) throws Exception {
        jdbc.update("UPDATE identity_account SET role = ? WHERE account_id = ?", role, ID);
        var signedIn = login(bootstrap(), EMAIL, PASSWORD);
        assertThat(signedIn.statusCode()).isEqualTo(200);

        var sessionCookie = cookie(signedIn);
        assertThat(get(SESSION, sessionCookie).statusCode()).isEqualTo(200);
        if ("STAFF".equals(role)) {
            assertThat(get("/api/private/login-role-probe", sessionCookie).statusCode()).isEqualTo(200);
        }

        var csrf = get("/api/session/csrf", sessionCookie);
        assertThat(csrf.statusCode()).isEqualTo(200);
        var token = json.readTree(csrf.body()).path("token").asText();

        var signedOut = logout(sessionCookie, token);
        assertThat(signedOut.statusCode()).isEqualTo(204);
        assertThat(get(SESSION, sessionCookie).statusCode()).isEqualTo(401);
        if ("STAFF".equals(role)) {
            assertThat(get("/api/private/login-role-probe", sessionCookie).statusCode()).isEqualTo(401);
        }
    }

    @Test
    void logoutRejectsMissingOrInvalidCsrfWithoutEndingTheSession() throws Exception {
        var signedIn = login(bootstrap(), EMAIL, PASSWORD);
        assertThat(signedIn.statusCode()).isEqualTo(200);
        var sessionCookie = cookie(signedIn);

        assertCsrfRejected(logout(sessionCookie, null));
        assertThat(get(SESSION, sessionCookie).statusCode()).isEqualTo(200);
        assertCsrfRejected(logout(sessionCookie, "incorrect-token"));
        assertThat(get(SESSION, sessionCookie).statusCode()).isEqualTo(200);
    }

    @Test
    void logoutWithExpiredSessionRecoversWithFreshGuestCsrf() throws Exception {
        var signedIn = login(bootstrap(), EMAIL, PASSWORD);
        assertThat(signedIn.statusCode()).isEqualTo(200);
        var expiredCookie = cookie(signedIn);
        var csrf = get("/api/session/csrf", expiredCookie);
        assertThat(csrf.statusCode()).isEqualTo(200);
        var expiredToken = json.readTree(csrf.body()).path("token").asText();
        expireSession(1800);

        assertCsrfRejected(logout(expiredCookie, expiredToken));
        assertThat(get(SESSION, expiredCookie).statusCode()).isEqualTo(401);

        var guestCsrf = get("/api/session/csrf", expiredCookie);
        assertThat(guestCsrf.statusCode()).isEqualTo(200);
        var guestCookie = cookie(guestCsrf);
        var guestToken = json.readTree(guestCsrf.body()).path("token").asText();
        assertThat(guestCookie).isNotEqualTo(expiredCookie);
        assertThat(get(SESSION, guestCookie).statusCode()).isEqualTo(401);
        assertThat(logout(guestCookie, guestToken).statusCode()).isEqualTo(204);
    }

    @Test
    void invalidCredentialsAndDisabledAccountAreRejected() throws Exception {
        var bootstrap = bootstrap();
        var wrong = login(bootstrap, EMAIL, "incorrect");
        var unknown = login(bootstrap, "unknown@example.invalid", PASSWORD);
        jdbc.update("UPDATE identity_account SET status = 'DISABLED' WHERE account_id = ?", ID);
        var disabled = login(bootstrap, EMAIL, PASSWORD);
        assertThat(List.of(wrong.statusCode(), unknown.statusCode(), disabled.statusCode())).containsOnly(401);
        assertThat(unknown.body()).isEqualTo(wrong.body());
        assertThat(disabled.body()).isEqualTo(wrong.body());
        assertThat(get(SESSION, bootstrap.cookie()).statusCode()).isEqualTo(401);
    }

    @Test
    void authenticatedSessionCannotLogInAgain() throws Exception {
        var originalLogin = login(bootstrap(), EMAIL, PASSWORD);
        assertThat(originalLogin.statusCode()).isEqualTo(200);
        var authenticatedCookie = cookie(originalLogin);
        var refreshedCsrf = get("/api/session/csrf", authenticatedCookie);
        assertThat(refreshedCsrf.statusCode()).isEqualTo(200);
        var token = json.readTree(refreshedCsrf.body()).path("token").asText();

        var duplicate = login(new Bootstrap(authenticatedCookie, token), EMAIL, PASSWORD);
        assertThat(duplicate.statusCode()).isEqualTo(409);
        assertThat(json.readTree(duplicate.body()).path("code").asText()).isEqualTo("ALREADY_AUTHENTICATED");
        assertThat(get(SESSION, authenticatedCookie).statusCode()).isEqualTo(200);
    }

    @Test
    void invalidCredentialsInputHasStructuredFieldErrors() throws Exception {
        var bootstrap = bootstrap();
        var invalidEmail = login(bootstrap, "not-an-email", PASSWORD);
        assertThat(invalidEmail.statusCode()).isEqualTo(400);
        var emailError = json.readTree(invalidEmail.body()).path("fieldErrors");
        assertThat(emailError.size()).isEqualTo(1);
        assertThat(emailError.path(0).path("field").asText()).isEqualTo("email");
        assertThat(emailError.path(0).path("message").asText()).isNotBlank();
        var missingPassword = send(loginRequest(bootstrap, Map.of("email", EMAIL)));
        assertThat(missingPassword.statusCode()).isEqualTo(400);
        var passwordError = json.readTree(missingPassword.body()).path("fieldErrors");
        assertThat(passwordError.size()).isEqualTo(1);
        assertThat(passwordError.path(0).path("field").asText()).isEqualTo("password");
        assertThat(passwordError.path(0).path("message").asText()).isNotBlank();
        var malformed = send(request(LOGIN, bootstrap.cookie()).header("Content-Type", "application/json")
                .header("X-CSRF-TOKEN", bootstrap.token())
                .POST(HttpRequest.BodyPublishers.ofString("{")).build());
        assertThat(malformed.statusCode()).isEqualTo(400);
        assertThat(json.readTree(malformed.body()).path("code").asText()).isEqualTo("INVALID_CREDENTIALS_INPUT");
    }

    @Test
    void missingOrInvalidCsrfReturnsItsOwnErrorCode() throws Exception {
        var bootstrap = bootstrap();
        for (var attempt : List.of(new Bootstrap(bootstrap.cookie(), null),
                new Bootstrap(bootstrap.cookie(), "incorrect-token"))) {
            assertCsrfRejected(login(attempt, EMAIL, PASSWORD));
        }
    }

    @ParameterizedTest
    @CsvSource({"PASSENGER,1800", "STAFF,900", "ADMINISTRATOR,900"})
    void roleSetsInactivityTimeoutAndExpiredSessionIsRejected(String role, int seconds) throws Exception {
        jdbc.update("UPDATE identity_account SET role = ? WHERE account_id = ?", role, ID);
        var login = login(bootstrap(), EMAIL, PASSWORD);
        assertThat(login.statusCode()).isEqualTo(200);
        assertThat(json.readTree(login.body()).path("role").asText()).isEqualTo(role);
        var roleProbe = get("/api/private/login-role-probe", cookie(login));
        assertThat(roleProbe.statusCode()).isEqualTo("STAFF".equals(role) ? 200 : 403);
        if (roleProbe.statusCode() == 403) {
            assertThat(json.readTree(roleProbe.body()).path("code").asText()).isEqualTo("ACCESS_DENIED");
        }
        assertThat(jdbc.queryForObject("SELECT max_inactive_interval FROM spring_session WHERE principal_name = ?",
                Integer.class, ID.toString())).isEqualTo(seconds);
        expireSession(seconds);
        assertThat(get(SESSION, cookie(login)).statusCode()).isEqualTo(401);
    }

    @Test
    void windowAndSuccessResetTheFailureCount() throws Exception {
        var bootstrap = bootstrap();
        for (int attempt = 0; attempt < 4; attempt++) {
            assertThat(login(bootstrap, EMAIL, "incorrect").statusCode()).isEqualTo(401);
        }
        when(clock.instant()).thenReturn(START.plusSeconds(901));
        assertThat(login(bootstrap, EMAIL, "incorrect").statusCode()).isEqualTo(401);
        for (int attempt = 0; attempt < 3; attempt++) {
            assertThat(login(bootstrap, EMAIL, "incorrect").statusCode()).isEqualTo(401);
        }
        assertThat(login(bootstrap, EMAIL, PASSWORD).statusCode()).isEqualTo(200);
        assertThat(login(bootstrap(), EMAIL, "incorrect").statusCode()).isEqualTo(401);
    }

    @Test
    void concurrentFailuresShareOneRestrictionAcrossSessions() throws Exception {
        var requests = new ArrayList<HttpRequest>();
        for (int attempt = 0; attempt < 5; attempt++) {
            requests.add(loginRequest(bootstrap(), Map.of("email", EMAIL, "password", "incorrect")));
        }
        var responses = requests.stream().map(request -> client.sendAsync(request, HttpResponse.BodyHandlers.ofString()))
                .toList();
        assertThat(responses.stream().map(CompletableFuture::join).map(HttpResponse::statusCode).toList())
                .containsExactlyInAnyOrder(401, 401, 401, 401, 429);
        var bootstrap = bootstrap();
        var restricted = login(bootstrap, EMAIL, PASSWORD);
        assertThat(restricted.statusCode()).isEqualTo(429);
        assertThat(restricted.headers().firstValue("Retry-After")).hasValue("300");
        assertThat(get(SESSION, bootstrap.cookie()).statusCode()).isEqualTo(401);
        when(clock.instant()).thenReturn(START.plusSeconds(299));
        assertThat(login(bootstrap, EMAIL, PASSWORD).headers().firstValue("Retry-After")).hasValue("1");
        when(clock.instant()).thenReturn(START.plusSeconds(300));
        assertThat(login(bootstrap, EMAIL, PASSWORD).statusCode()).isEqualTo(200);
    }

    private Bootstrap bootstrap() throws Exception {
        var response = get("/api/session/csrf", null);
        assertThat(response.statusCode()).isEqualTo(200);
        return new Bootstrap(cookie(response), json.readTree(response.body()).path("token").asText());
    }

    private HttpResponse<String> logout(String sessionCookie, String token) throws Exception {
        var builder = request("/api/v1/auth/logout", sessionCookie);
        if (token != null) {
            builder.header("X-CSRF-TOKEN", token);
        }
        return send(builder.POST(HttpRequest.BodyPublishers.noBody()).build());
    }

    private void assertCsrfRejected(HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(json.readTree(response.body()).path("code").asText()).isEqualTo("CSRF_INVALID");
    }

    private void expireSession(int timeoutSeconds) {
        long expiredAccess = System.currentTimeMillis() - (timeoutSeconds + 1L) * 1000;
        assertThat(jdbc.update(
                "UPDATE spring_session SET last_access_time = ?, expiry_time = ? WHERE principal_name = ?",
                expiredAccess, expiredAccess + timeoutSeconds * 1000L, ID.toString())).isEqualTo(1);
    }

    private HttpResponse<String> login(Bootstrap bootstrap, String email, String password) throws Exception {
        return send(loginRequest(bootstrap, Map.of("email", email, "password", password)));
    }

    private HttpRequest loginRequest(Bootstrap bootstrap, Map<String, String> body) throws Exception {
        var builder = request(LOGIN, bootstrap.cookie()).header("Content-Type", "application/json");
        if (bootstrap.token() != null) {
            builder.header("X-CSRF-TOKEN", bootstrap.token());
        }
        return builder.POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
    }

    private HttpResponse<String> get(String path, String cookie) throws Exception {
        return send(request(path, cookie).GET().build());
    }

    private HttpRequest.Builder request(String path, String cookie) {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        return cookie == null ? builder : builder.header("Cookie", cookie);
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String cookie(HttpResponse<String> response) {
        return response.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
    }

    private record Bootstrap(String cookie, String token) {}

    @TestConfiguration
    @EnableMethodSecurity
    @Import(RoleProbe.class)
    static class RoleTestConfiguration {}

    @RestController
    @TestComponent
    static class RoleProbe {
        @GetMapping("/api/private/login-role-probe")
        @PreAuthorize("hasRole('STAFF')")
        String staffOnly() {
            return "staff";
        }
    }
}
