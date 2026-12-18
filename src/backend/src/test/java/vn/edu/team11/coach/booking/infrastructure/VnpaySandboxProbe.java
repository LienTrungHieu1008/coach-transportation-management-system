package vn.edu.team11.coach.booking.infrastructure;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

/** Test-classpath probe only; it never writes Booking, Payment or Ticket data. */
public final class VnpaySandboxProbe {
    private VnpaySandboxProbe() { }

    public static void main(String[] args) throws Exception {
        var source = new MapConfigurationPropertySource();
        Map.of("enabled", "VNPAY_ENABLED", "tmn-code", "VNPAY_TMN_CODE", "hash-secret", "VNPAY_HASH_SECRET",
                "payment-url", "VNPAY_PAYMENT_URL", "query-url", "VNPAY_QUERY_URL", "return-url", "VNPAY_RETURN_URL",
                "timeout", "VNPAY_TIMEOUT").forEach((key, name) -> {
                    String value = System.getenv(name);
                    if (value != null && !value.isBlank()) source.put("booking.vnpay." + key, value);
                });
        var properties = new Binder(source).bindOrCreate("booking.vnpay", Bindable.of(VnpayProperties.class));
        var gateway = new VnpayGateway(properties);
        String mode = args.length == 0 ? "check" : args[0];
        switch (mode) {
            case "check" -> {
                System.out.println("PROBE_CONFIG enabled=" + properties.enabled()
                        + " tmnCodeConfigured=" + !properties.tmnCode().isBlank()
                        + " hashSecretConfigured=" + !properties.hashSecret().isBlank()
                        + " returnUrlConfigured=" + (properties.returnUrl() != null)
                        + " configured=" + properties.configured());
                var client = HttpClient.newBuilder().connectTimeout(properties.timeout())
                        .followRedirects(HttpClient.Redirect.NEVER).build();
                try {
                    var response = client.send(HttpRequest.newBuilder(properties.paymentUrl()).timeout(properties.timeout())
                            .method("HEAD", HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.discarding());
                    System.out.println("PROBE_NETWORK tlsReachable=true httpStatus=" + response.statusCode()
                            + " merchantAuthenticated=false ipnVerified=false");
                } catch (IOException failure) {
                    System.out.println("PROBE_NETWORK tlsReachable=false error=" + failure.getClass().getSimpleName()
                            + " merchantAuthenticated=false ipnVerified=false");
                    throw new IllegalStateException("Sandbox network probe failed");
                }
            }
            case "checkout" -> {
                Instant createdAt = Instant.parse(required("VNPAY_PROBE_CREATED_AT"));
                Instant expiresAt = Instant.parse(required("VNPAY_PROBE_EXPIRES_AT"));
                if (!expiresAt.isAfter(Instant.now())) throw new IllegalArgumentException("Probe checkout has expired");
                URI url = gateway.createPaymentUrl(new VnpayGateway.Checkout(required("VNPAY_PROBE_REFERENCE"),
                        Long.parseLong(required("VNPAY_PROBE_AMOUNT_VND")), createdAt, expiresAt, required("VNPAY_PROBE_IP")));
                Files.writeString(Path.of(required("VNPAY_PROBE_OUTPUT")), url.toString(), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                System.out.println("PROBE_CHECKOUT urlWritten=true merchantAccepted=false");
            }
            case "listen" -> {
                if (!properties.configured()) throw new VnpayGateway.UnavailableException();
                int port = Integer.parseInt(System.getenv().getOrDefault("VNPAY_PROBE_PORT", "18081"));
                int seconds = Integer.parseInt(System.getenv().getOrDefault("VNPAY_PROBE_LISTEN_SECONDS", "600"));
                if (seconds <= 0) throw new IllegalArgumentException("Probe listen duration must be positive");
                var server = listen(gateway, required("VNPAY_PROBE_REFERENCE"),
                        Long.parseLong(required("VNPAY_PROBE_AMOUNT_VND")),
                        new InetSocketAddress(System.getenv().getOrDefault("VNPAY_PROBE_BIND", "127.0.0.1"), port));
                System.out.println("PROBE_LISTEN port=" + server.getAddress().getPort() + " persistenceEnabled=false");
                try {
                    new CountDownLatch(1).await(seconds, TimeUnit.SECONDS);
                } finally {
                    server.stop(0);
                }
            }
            case "verify" -> {
                String query = Files.readString(Path.of(required("VNPAY_PROBE_CALLBACK_FILE")), StandardCharsets.UTF_8).strip();
                var result = gateway.verifyNotification(parameters(query), required("VNPAY_PROBE_REFERENCE"),
                        Long.parseLong(required("VNPAY_PROBE_AMOUNT_VND")));
                System.out.println("PROBE_VERIFY signatureVerified=true outcome=" + result.outcome()
                        + " persistenceEnabled=false");
            }
            default -> throw new IllegalArgumentException("Probe mode must be check, checkout, listen or verify");
        }
    }

    static HttpServer listen(VnpayGateway gateway, String reference, long amount, InetSocketAddress address) throws IOException {
        var server = HttpServer.create(address, 0);
        server.createContext("/ipn", exchange -> {
            if (!acceptGet(exchange, "/ipn")) return;
            try {
                var result = gateway.verifyNotification(parameters(exchange.getRequestURI().getRawQuery()), reference, amount);
                System.out.println("PROBE_IPN signatureVerified=true outcome=" + result.outcome() + " persistenceEnabled=false");
                reply(exchange, 200, "{\"RspCode\":\"00\",\"Message\":\"Verified by sandbox probe only\"}");
            } catch (VnpayGateway.InvalidResultException failure) {
                String code = switch (failure.error()) {
                    case AMOUNT_MISMATCH -> "04";
                    case REFERENCE_MISMATCH -> "01";
                    default -> "97";
                };
                System.out.println("PROBE_IPN resultAccepted=false error=" + failure.error());
                reply(exchange, 200, "{\"RspCode\":\"" + code + "\",\"Message\":\"Result rejected\"}");
            } catch (IllegalArgumentException failure) {
                reply(exchange, 200, "{\"RspCode\":\"97\",\"Message\":\"Invalid parameters\"}");
            } catch (VnpayGateway.UnavailableException failure) {
                reply(exchange, 503, "{\"RspCode\":\"99\",\"Message\":\"Probe unavailable\"}");
            }
        });
        server.createContext("/return", exchange -> {
            if (acceptGet(exchange, "/return")) {
                reply(exchange, 200, "{\"status\":\"RETURN_ONLY\",\"paymentVerified\":false}");
            }
        });
        server.start();
        return server;
    }

    private static MultiValueMap<String, String> parameters(String query) {
        var result = new LinkedMultiValueMap<String, String>();
        if (query == null || query.length() > 16_384) throw new IllegalArgumentException("Invalid callback query");
        for (String pair : query.split("&")) {
            String[] parts = pair.split("=", 2);
            result.add(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                    parts.length == 2 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "");
        }
        return result;
    }

    private static boolean acceptGet(HttpExchange exchange, String path) throws IOException {
        if (!path.equals(exchange.getRequestURI().getPath())) {
            reply(exchange, 404, "{}");
            return false;
        }
        if (!"GET".equals(exchange.getRequestMethod())) {
            reply(exchange, 405, "{}");
            return false;
        }
        return true;
    }

    private static void reply(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var stream = exchange.getResponseBody()) { stream.write(bytes); }
        exchange.close();
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing probe configuration: " + name);
        return value;
    }
}
