package vn.edu.team11.coach.trip.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;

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
        "spring.flyway.schemas=a02_real_session_it",
        "spring.flyway.default-schema=a02_real_session_it",
        "spring.datasource.hikari.schema=a02_real_session_it"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminRouteStopSessionIT {
    private static final String PASSWORD = "isolated-a02-test-password";
    @LocalServerPort private int port;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder encoder;
    @Autowired private ObjectMapper json;
    private final HttpClient client = HttpClient.newHttpClient();

    @AfterAll
    void dropOwnedSchema() {
        jdbc.execute("DROP SCHEMA a02_real_session_it CASCADE");
    }

    @Test
    void realAdministratorSessionSecuresRouteStopLifecycle() throws Exception {
        insertAccount("a02.admin@example.invalid", "ADMINISTRATOR");
        insertAccount("a02.passenger@example.invalid", "PASSENGER");
        var bootstrap = get("/api/session/csrf", null);
        String anonymousCookie = cookie(bootstrap);
        String anonymousToken = json.readTree(bootstrap.body()).path("token").asText();
        assertThat(get("/api/v1/admin/stops", null).statusCode()).isEqualTo(401);

        var login = send(request("/api/v1/auth/login", anonymousCookie)
                .header("Content-Type", "application/json")
                .header("X-CSRF-TOKEN", anonymousToken)
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(
                        Map.of("email", "a02.admin@example.invalid", "password", PASSWORD)))).build());
        assertThat(login.statusCode()).isEqualTo(200);
        assertThat(json.readTree(login.body()).path("role").asText()).isEqualTo("ADMINISTRATOR");
        String adminCookie = cookie(login);
        assertThat(json.readTree(get("/api/v1/auth/session", adminCookie).body()).path("role").asText())
                .isEqualTo("ADMINISTRATOR");
        assertThat(get("/api/v1/admin/routes", adminCookie).statusCode()).isEqualTo(200);
        String csrf = json.readTree(get("/api/session/csrf", adminCookie).body()).path("token").asText();

        String stopInput = "{\"name\":\"A\",\"address\":\"A street\"}";
        assertThat(post("/api/v1/admin/stops", adminCookie, null, stopInput).statusCode()).isEqualTo(403);
        assertThat(post("/api/v1/admin/stops", adminCookie, "invalid", stopInput).statusCode()).isEqualTo(403);
        String a = json.readTree(postCreated("/api/v1/admin/stops", adminCookie, csrf, stopInput).body())
                .path("id").asText();
        String b = json.readTree(postCreated("/api/v1/admin/stops", adminCookie, csrf,
                "{\"name\":\"B\",\"address\":\"B street\"}").body()).path("id").asText();
        String route = json.writeValueAsString(Map.of("code", "A02-HTTP", "name", "A to B",
                "stopIds", new String[]{a, b}));
        var created = postCreated("/api/v1/admin/routes", adminCookie, csrf, route);
        assertThat(json.readTree(created.body()).path("stops").get(0).path("order").asInt()).isZero();
        assertThat(json.readTree(created.body()).path("stops").get(1).path("order").asInt()).isEqualTo(1);
        assertThat(json.readTree(get("/api/v1/admin/stops/" + a, adminCookie).body()).path("everUsed").asBoolean())
                .isTrue();
        assertThat(put("/api/v1/admin/stops/" + a, adminCookie, csrf,
                "{\"name\":\"Changed\",\"address\":\"A street\",\"active\":true}").statusCode())
                .isEqualTo(409);
        assertThat(put("/api/v1/admin/stops/" + a, adminCookie, csrf,
                "{\"name\":\"A\",\"address\":\"A street\",\"active\":false}").statusCode())
                .isEqualTo(200);
        assertThat(delete("/api/v1/admin/stops/" + a, adminCookie, csrf).statusCode()).isEqualTo(409);

        var passengerBootstrap = get("/api/session/csrf", null);
        var passengerLogin = send(request("/api/v1/auth/login", cookie(passengerBootstrap))
                .header("Content-Type", "application/json")
                .header("X-CSRF-TOKEN", json.readTree(passengerBootstrap.body()).path("token").asText())
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(
                        Map.of("email", "a02.passenger@example.invalid", "password", PASSWORD)))).build());
        assertThat(passengerLogin.statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/admin/routes", cookie(passengerLogin)).statusCode()).isEqualTo(403);
        assertThat(get("/api/v1/stops", null).statusCode()).isEqualTo(200);

        var logout = send(request("/api/v1/auth/logout", adminCookie).header("X-CSRF-TOKEN", csrf)
                .POST(HttpRequest.BodyPublishers.noBody()).build());
        assertThat(logout.statusCode()).isEqualTo(204);
        assertThat(get("/api/v1/admin/routes", adminCookie).statusCode()).isEqualTo(401);
    }

    private void insertAccount(String email, String role) {
        jdbc.update("INSERT INTO identity_account(account_id,email,password_hash,full_name,phone,role,status) "
                        + "VALUES (?,?,?,?,? ,?,'ACTIVE')",
                UUID.randomUUID(), email, encoder.encode(PASSWORD), role, "0000000000", role);
    }
    private HttpResponse<String> postCreated(String path, String cookie, String csrf, String body) throws Exception {
        var response = post(path, cookie, csrf, body);
        assertThat(response.statusCode()).isEqualTo(201);
        return response;
    }
    private HttpResponse<String> post(String path, String cookie, String csrf, String body) throws Exception {
        var builder = request(path, cookie).header("Content-Type", "application/json");
        if (csrf != null) builder.header("X-CSRF-TOKEN", csrf);
        return send(builder.POST(HttpRequest.BodyPublishers.ofString(body)).build());
    }
    private HttpResponse<String> put(String path, String cookie, String csrf, String body) throws Exception {
        return send(request(path, cookie).header("Content-Type", "application/json")
                .header("X-CSRF-TOKEN", csrf).PUT(HttpRequest.BodyPublishers.ofString(body)).build());
    }
    private HttpResponse<String> delete(String path, String cookie, String csrf) throws Exception {
        return send(request(path, cookie).header("X-CSRF-TOKEN", csrf).DELETE().build());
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
}
