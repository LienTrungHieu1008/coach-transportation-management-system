package vn.edu.team11.coach.booking.infrastructure;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "booking.vnpay.enabled=true", "booking.vnpay.tmn-code=", "booking.vnpay.hash-secret=", "booking.vnpay.return-url="})
class VnpayAccessIT {
    @LocalServerPort private int port;
    @Autowired private VnpayProperties properties;
    @Autowired private VnpayGateway gateway;

    @Test
    void missingMerchantCredentialsKeepPublicCallbacksUnavailable() throws Exception {
        assertThat(properties.enabled()).isTrue();
        assertThat(properties.configured()).isFalse();
        var client = HttpClient.newHttpClient();
        var health = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/health"))
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.body()).contains("\"status\":\"UP\"");
        assertThatThrownBy(() -> gateway.verifyNotification(VnpayGatewayTests.callback(), "PAY0001", 250_000))
                .isInstanceOf(VnpayGateway.UnavailableException.class);
        var callback = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port
                + "/api/v1/payments/vnpay/ipn")).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(callback.statusCode()).isEqualTo(200);
        assertThat(callback.body()).contains("\"RspCode\":\"99\"");
        assertThat(callback.headers().firstValue("Cache-Control")).contains("no-store");
        var returned = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port
                + "/api/v1/payments/vnpay/return")).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(returned.statusCode()).isEqualTo(503);
        assertThat(returned.body()).contains("PAYMENT_UNAVAILABLE");
        var privateCallback = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port
                + "/api/v1/payments/vnpay/ipn/private")).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(privateCallback.statusCode()).isEqualTo(401);
    }
}
