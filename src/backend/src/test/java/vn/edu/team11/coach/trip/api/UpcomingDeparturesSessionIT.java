package vn.edu.team11.coach.trip.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.flyway.schemas=s01_real_session_it",
        "spring.flyway.default-schema=s01_real_session_it",
        "spring.datasource.hikari.schema=s01_real_session_it"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UpcomingDeparturesSessionIT {
    private static final String ENDPOINT = "/api/v1/staff/upcoming-departures";
    private static final String PASSWORD = "isolated-s01-test-password";

    @LocalServerPort private int port;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder encoder;
    @Autowired private ObjectMapper json;

    private final HttpClient client = HttpClient.newHttpClient();

    @AfterAll
    void dropOwnedSchema() {
        jdbc.execute("DROP SCHEMA IF EXISTS s01_real_session_it CASCADE");
    }

    @Test
    void realP02SessionsEnforceStaffRoleTimeoutAndErrorEnvelopes() throws Exception {
        UUID staffId = insertAccount("s01.staff@example.invalid", "STAFF");
        insertAccount("s01.passenger@example.invalid", "PASSENGER");
        insertAccount("s01.admin@example.invalid", "ADMINISTRATOR");

        // Unauthenticated and invalid session cookies -> 401 UNAUTHENTICATED + no-store
        assertErrorResponse(get(ENDPOINT, null), 401, "UNAUTHENTICATED");
        assertErrorResponse(get(ENDPOINT, "SESSION=invalid-session-id"), 401, "UNAUTHENTICATED");

        // Staff login -> 900s timeout, 200 on GET/HEAD + no-store
        String staffCookie = login("s01.staff@example.invalid", "STAFF");
        Integer staffTimeout = jdbc.queryForObject(
                "SELECT max_inactive_interval FROM spring_session WHERE principal_name = ?",
                Integer.class, staffId.toString());
        assertThat(staffTimeout).isEqualTo(900);

        HttpResponse<String> staffGet = get(ENDPOINT, staffCookie);
        assertThat(staffGet.statusCode()).isEqualTo(200);
        assertThat(staffGet.headers().firstValue("Cache-Control")).hasValue("no-store");
        JsonNode body = json.readTree(staffGet.body());
        assertThat(body.path("items").isArray()).isTrue();
        assertThat(body.has("filters")).isTrue();
        assertThat(body.has("serverTime")).isTrue();

        HttpResponse<String> staffHead = head(ENDPOINT, staffCookie);
        assertThat(staffHead.statusCode()).isEqualTo(200);
        assertThat(staffHead.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(staffHead.body()).isEmpty();

        // Passenger & Administrator -> 403 ACCESS_DENIED + no-store on GET and HEAD
        String passengerCookie = login("s01.passenger@example.invalid", "PASSENGER");
        assertErrorResponse(get(ENDPOINT, passengerCookie), 403, "ACCESS_DENIED");
        assertHeadRejected(head(ENDPOINT, passengerCookie), 403);

        String adminCookie = login("s01.admin@example.invalid", "ADMINISTRATOR");
        assertErrorResponse(get(ENDPOINT, adminCookie), 403, "ACCESS_DENIED");
        assertHeadRejected(head(ENDPOINT, adminCookie), 403);

        // Expired Staff session (15-minute timeout elapsed) -> 401 UNAUTHENTICATED + no-store
        expireSession(staffId, 900);
        assertErrorResponse(get(ENDPOINT, staffCookie), 401, "UNAUTHENTICATED");
        assertHeadRejected(head(ENDPOINT, staffCookie), 401);

        // Re-login then logout -> 401 UNAUTHENTICATED + no-store
        String freshStaffCookie = login("s01.staff@example.invalid", "STAFF");
        String csrf = json.readTree(get("/api/session/csrf", freshStaffCookie).body()).path("token").asText();
        HttpResponse<String> logout = send(request("/api/v1/auth/logout", freshStaffCookie)
                .header("X-CSRF-TOKEN", csrf)
                .POST(HttpRequest.BodyPublishers.noBody()).build());
        assertThat(logout.statusCode()).isEqualTo(204);
        assertErrorResponse(get(ENDPOINT, freshStaffCookie), 401, "UNAUTHENTICATED");
    }

    private UUID insertAccount(String email, String role) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO identity_account(account_id,email,password_hash,full_name,phone,role,status) "
                        + "VALUES (?,?,?,?,?,?,'ACTIVE')",
                id, email, encoder.encode(PASSWORD), role + " User", "0000000000", role);
        return id;
    }

    private String login(String email, String expectedRole) throws Exception {
        HttpResponse<String> bootstrap = get("/api/session/csrf", null);
        assertThat(bootstrap.statusCode()).isEqualTo(200);
        String anonymousCookie = cookie(bootstrap);
        String csrfToken = json.readTree(bootstrap.body()).path("token").asText();

        HttpResponse<String> response = send(request("/api/v1/auth/login", anonymousCookie)
                .header("Content-Type", "application/json")
                .header("X-CSRF-TOKEN", csrfToken)
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(
                        Map.of("email", email, "password", PASSWORD)))).build());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(json.readTree(response.body()).path("role").asText()).isEqualTo(expectedRole);
        return cookie(response);
    }

    private void expireSession(UUID principalId, int timeoutSeconds) {
        long expiredAccess = System.currentTimeMillis() - (timeoutSeconds + 1L) * 1000;
        assertThat(jdbc.update(
                "UPDATE spring_session SET last_access_time = ?, expiry_time = ? WHERE principal_name = ?",
                expiredAccess, expiredAccess + timeoutSeconds * 1000L, principalId.toString())).isEqualTo(1);
    }

    private void assertErrorResponse(HttpResponse<String> response, int expectedStatus, String expectedCode)
            throws Exception {
        assertThat(response.statusCode()).isEqualTo(expectedStatus);
        assertThat(response.headers().firstValue("Cache-Control")).hasValue("no-store");
        JsonNode body = json.readTree(response.body());
        assertThat(body.path("code").asText()).isEqualTo(expectedCode);
        assertThat(body.path("message").asText()).isNotBlank();
        assertThat(body.path("fieldErrors").isArray()).isTrue();
    }

    private void assertHeadRejected(HttpResponse<String> response, int expectedStatus) {
        assertThat(response.statusCode()).isEqualTo(expectedStatus);
        assertThat(response.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(response.body()).isEmpty();
    }

    private HttpResponse<String> get(String path, String cookie) throws Exception {
        return send(request(path, cookie).GET().build());
    }

    private HttpResponse<String> head(String path, String cookie) throws Exception {
        return send(request(path, cookie).HEAD().build());
    }

    private HttpRequest.Builder request(String path, String cookie) {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (cookie != null) {
            builder.header("Cookie", cookie);
        }
        return builder;
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String cookie(HttpResponse<String> response) {
        return response.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
    }
}
