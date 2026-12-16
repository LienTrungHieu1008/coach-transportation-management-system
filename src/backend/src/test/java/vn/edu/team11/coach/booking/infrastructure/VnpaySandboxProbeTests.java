package vn.edu.team11.coach.booking.infrastructure;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class VnpaySandboxProbeTests {
    @Test
    void realHttpProbeVerifiesIpnButReturnCannotClaimPaymentSuccess() throws Exception {
        var gateway = new VnpayGateway(VnpayGatewayTests.properties(true, VnpayGatewayTests.SECRET));
        var server = VnpaySandboxProbe.listen(gateway, "PAY0001", 250_000,
                new InetSocketAddress("127.0.0.1", 0));
        var client = HttpClient.newHttpClient();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        String query = VnpayGatewayTests.callback().entrySet().stream()
                .map(entry -> entry.getKey() + "=" + URLEncoder.encode(entry.getValue().getFirst(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        try {
            for (int i = 0; i < 2; i++) {
                var ipn = client.send(HttpRequest.newBuilder(URI.create(base + "/ipn?" + query)).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                assertThat(ipn.statusCode()).isEqualTo(200);
                assertThat(ipn.body()).contains("\"RspCode\":\"00\"");
            }
            var forged = client.send(HttpRequest.newBuilder(URI.create(base + "/ipn?" + query
                    + "&vnp_Amount=25000000")).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(forged.body()).contains("\"RspCode\":\"97\"");
            var returned = client.send(HttpRequest.newBuilder(URI.create(base + "/return?" + query)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(returned.body()).isEqualTo("{\"status\":\"RETURN_ONLY\",\"paymentVerified\":false}");
            var write = client.send(HttpRequest.newBuilder(URI.create(base + "/ipn"))
                    .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(write.statusCode()).isEqualTo(405);
            var nested = client.send(HttpRequest.newBuilder(URI.create(base + "/ipn/private")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(nested.statusCode()).isEqualTo(404);
        } finally {
            server.stop(0);
        }
    }
}
