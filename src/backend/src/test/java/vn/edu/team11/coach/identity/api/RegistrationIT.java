package vn.edu.team11.coach.identity.api;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Locale;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import vn.edu.team11.coach.identity.infrastructure.PostgresRegistrationAccounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RegistrationIT {
    private static final String REGISTER = "/api/v1/auth/register";
    private static final String EMAIL = "p01.passenger@example.invalid";
    private static final String PASSWORD = "p01-test-password";
    private static final String FULL_NAME = "P01 Test Passenger";
    private static final String PHONE = "0900000001";
    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort private int port;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder passwords;
    @MockitoSpyBean private PostgresRegistrationAccounts accounts;

    @AfterEach
    void removeTestAccount() {
        jdbc.update("""
                DELETE FROM spring_session WHERE principal_name IN (
                    SELECT account_id::text FROM identity_account WHERE lower(email) = lower(?)
                )
                """, EMAIL);
        jdbc.update("DELETE FROM identity_account WHERE lower(email) = lower(?)", EMAIL);
    }

    @Test
    void registrationCreatesAnActivePassengerAndLoginStillRequiresCredentials() throws Exception {
        var guest = bootstrap();

        var registered = post(REGISTER, guest, Map.of(
                "fullName", FULL_NAME, "email", EMAIL, "phone", PHONE, "password", PASSWORD,
                "confirmPassword", PASSWORD, "role", "ADMINISTRATOR"));
        assertThat(registered.statusCode()).isEqualTo(201);
        assertThat(registered.body()).isEmpty();
        var account = jdbc.queryForMap("""
                SELECT full_name, phone, role, status, password_hash FROM identity_account WHERE email = ?
                """, EMAIL);
        assertThat(account).containsEntry("full_name", FULL_NAME).containsEntry("phone", PHONE)
                .containsEntry("role", "PASSENGER").containsEntry("status", "ACTIVE");
        var hash = (String) account.get("password_hash");
        assertThat(hash).isNotEqualTo(PASSWORD);
        assertThat(passwords.matches(PASSWORD, hash)).isTrue();
        assertThat(getSession(guest.cookie()).statusCode()).isEqualTo(401);

        var login = post("/api/v1/auth/login", guest, Map.of("email", EMAIL, "password", PASSWORD));
        assertThat(login.statusCode()).isEqualTo(200);
        assertThat(json.readTree(login.body()).path("role").asText()).isEqualTo("PASSENGER");
        var sessionCookie = login.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        assertThat(sessionCookie).isNotEqualTo(guest.cookie());
        assertThat(getSession(sessionCookie).statusCode()).isEqualTo(200);
    }

    @Test
    void duplicateEmailWithDifferentCasePreservesTheOriginalAccount() throws Exception {
        var guest = bootstrap();
        assertThat(post(REGISTER, guest, registration(EMAIL, PASSWORD, PASSWORD)).statusCode()).isEqualTo(201);
        var before = jdbc.queryForMap("""
                SELECT account_id, email, password_hash, full_name, phone, role, status
                FROM identity_account WHERE lower(email) = lower(?)
                """, EMAIL);

        var duplicate = post(REGISTER, guest,
                registration(EMAIL.toUpperCase(Locale.ROOT), "other-password", "other-password"));
        assertThat(duplicate.statusCode()).isEqualTo(409);
        var error = json.readTree(duplicate.body());
        assertThat(error.path("code").asText()).isEqualTo("EMAIL_ALREADY_REGISTERED");
        assertThat(error.path("fieldErrors").path(0).path("field").asText()).isEqualTo("email");
        assertThat(jdbc.queryForList("""
                SELECT account_id, email, password_hash, full_name, phone, role, status
                FROM identity_account WHERE lower(email) = lower(?)
                """, EMAIL)).containsExactly(before);
    }

    @Test
    void mismatchedPasswordsReturnAFieldErrorAndCreateNoAccount() throws Exception {
        var rejected = post(REGISTER, bootstrap(), registration(EMAIL, PASSWORD, "different-password"));
        assertThat(rejected.statusCode()).isEqualTo(400);
        var error = json.readTree(rejected.body());
        assertThat(error.path("code").asText()).isEqualTo("INVALID_REGISTRATION_INPUT");
        assertThat(error.path("fieldErrors").size()).isEqualTo(1);
        assertThat(error.path("fieldErrors").path(0).path("field").asText()).isEqualTo("confirmPassword");
        assertThat(error.path("fieldErrors").path(0).path("message").asText()).isNotBlank();
        assertThat(jdbc.queryForList("SELECT account_id FROM identity_account WHERE lower(email) = lower(?)", EMAIL))
                .isEmpty();
    }

    @Test
    void storageFailureReturnsAnErrorWithoutCreatingAnAccount() throws Exception {
        doThrow(new DataAccessResourceFailureException("simulated database failure"))
                .when(accounts).insertPassenger(any(), anyString(), anyString(), anyString(), anyString());

        var rejected = post(REGISTER, bootstrap(), registration(EMAIL, PASSWORD, PASSWORD));
        assertThat(rejected.statusCode()).isEqualTo(503);
        assertThat(json.readTree(rejected.body()).path("code").asText()).isEqualTo("REGISTRATION_UNAVAILABLE");
        assertThat(rejected.body()).doesNotContain("simulated database failure");
        assertThat(jdbc.queryForList("SELECT account_id FROM identity_account WHERE lower(email) = lower(?)", EMAIL))
                .isEmpty();
    }

    @Test
    void authenticatedPassengerCannotRegisterAnotherAccount() throws Exception {
        var guest = bootstrap();
        assertThat(post(REGISTER, guest, registration(EMAIL, PASSWORD, PASSWORD)).statusCode()).isEqualTo(201);
        var login = post("/api/v1/auth/login", guest, Map.of("email", EMAIL, "password", PASSWORD));
        assertThat(login.statusCode()).isEqualTo(200);
        var cookie = login.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        var csrf = send(request("/api/session/csrf").header("Cookie", cookie).GET().build());
        assertThat(csrf.statusCode()).isEqualTo(200);
        var authenticated = new GuestSession(cookie, json.readTree(csrf.body()).path("token").asText());
        var rejected = post(REGISTER, authenticated, registration(EMAIL, PASSWORD, PASSWORD));
        assertThat(rejected.statusCode()).isEqualTo(403);
        assertThat(json.readTree(rejected.body()).path("code").asText()).isEqualTo("ACCESS_DENIED");
    }

    @Test
    void missingOrInvalidCsrfIsForbidden() throws Exception {
        var guest = bootstrap();
        var body = json.writeValueAsString(registration(EMAIL, PASSWORD, PASSWORD));
        var missing = send(request(REGISTER).header("Cookie", guest.cookie())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build());
        var invalid = post(REGISTER, new GuestSession(guest.cookie(), "invalid"), registration(EMAIL, PASSWORD, PASSWORD));
        for (var rejected : java.util.List.of(missing, invalid)) {
            assertThat(rejected.statusCode()).isEqualTo(403);
            assertThat(json.readTree(rejected.body()).path("code").asText()).isEqualTo("CSRF_INVALID");
        }
    }

    @Test
    void invalidFieldsAreRejected() throws Exception {
        var guest = bootstrap();
        for (String field : java.util.List.of("fullName", "email", "phone", "password", "confirmPassword")) {
            var input = new java.util.HashMap<>(registration(EMAIL, PASSWORD, PASSWORD));
            input.remove(field);
            assertInvalidField(guest, input, field);
        }
        assertInvalidField(guest, registration("not-an-email", PASSWORD, PASSWORD), "email");
        assertInvalidField(guest, registration(EMAIL, "é".repeat(37), "é".repeat(37)), "password");
        assertThat(jdbc.queryForList("SELECT account_id FROM identity_account WHERE lower(email) = lower(?)", EMAIL))
                .isEmpty();
    }

    private void assertInvalidField(GuestSession guest, Map<String, String> input, String field) throws Exception {
        var rejected = post(REGISTER, guest, input);
        assertThat(rejected.statusCode()).isEqualTo(400);
        var errors = json.readTree(rejected.body()).path("fieldErrors");
        var fields = new java.util.ArrayList<String>();
        errors.forEach(error -> fields.add(error.path("field").asText()));
        assertThat(fields).contains(field);
    }

    private Map<String, String> registration(String email, String password, String confirmation) {
        return Map.of("fullName", FULL_NAME, "email", email, "phone", PHONE, "password", password,
                "confirmPassword", confirmation);
    }

    private GuestSession bootstrap() throws Exception {
        var csrf = send(request("/api/session/csrf").GET().build());
        assertThat(csrf.statusCode()).isEqualTo(200);
        var cookie = csrf.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        return new GuestSession(cookie, json.readTree(csrf.body()).path("token").asText());
    }

    private HttpResponse<String> getSession(String cookie) throws Exception {
        return send(request("/api/v1/auth/session").header("Cookie", cookie).GET().build());
    }

    private HttpResponse<String> post(String path, GuestSession guest, Map<String, String> body)
            throws Exception {
        return send(request(path).header("Cookie", guest.cookie()).header("X-CSRF-TOKEN", guest.token())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private record GuestSession(String cookie, String token) { }
}
