package vn.edu.team11.coach.booking.infrastructure;

import java.net.InetAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonParser;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.util.MultiValueMap;

public final class VnpayGateway {
    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("uuuuMMddHHmmss")
            .withResolverStyle(ResolverStyle.STRICT);
    private final VnpayProperties properties;
    private final HttpClient http;
    private final ObjectMapper json = new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);

    public VnpayGateway(VnpayProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.http = HttpClient.newBuilder().connectTimeout(properties.timeout()).followRedirects(HttpClient.Redirect.NEVER).build();
    }

    public void requireAvailable() { requireConfigured(); }

    public VerifiedResult query(String reference, long amountVnd, Instant checkoutCreatedAt, Instant asOf, String ip) {
        requireConfigured();
        validateReference(reference);
        var fields = new TreeMap<String, String>();
        fields.put("vnp_RequestId", java.util.UUID.randomUUID().toString().replace("-", ""));
        fields.put("vnp_Version", "2.1.0");
        fields.put("vnp_Command", "querydr");
        fields.put("vnp_TmnCode", properties.tmnCode());
        fields.put("vnp_TxnRef", reference);
        fields.put("vnp_TransactionDate", TIMESTAMP.format(checkoutCreatedAt.atZone(VIETNAM)));
        fields.put("vnp_CreateDate", TIMESTAMP.format(asOf.atZone(VIETNAM)));
        validateIp(ip);
        fields.put("vnp_IpAddr", ip);
        fields.put("vnp_OrderInfo", "Query " + reference);
        fields.put("vnp_SecureHash", HexFormat.of().formatHex(sign(join(fields, "vnp_RequestId", "vnp_Version",
                "vnp_Command", "vnp_TmnCode", "vnp_TxnRef", "vnp_TransactionDate", "vnp_CreateDate", "vnp_IpAddr", "vnp_OrderInfo"))));
        try {
            Map<String, String> result = post(properties.queryUrl(), properties.timeout(), fields);
            String checksum = result.get("vnp_SecureHash");
            String data = join(result, "vnp_ResponseId", "vnp_Command", "vnp_ResponseCode", "vnp_Message", "vnp_TmnCode",
                    "vnp_TxnRef", "vnp_Amount", "vnp_BankCode", "vnp_PayDate", "vnp_TransactionNo", "vnp_TransactionType",
                    "vnp_TransactionStatus", "vnp_OrderInfo", "vnp_PromotionCode", "vnp_PromotionAmount");
            if (checksum == null || !checksum.matches("[0-9a-fA-F]{128}")
                    || !MessageDigest.isEqual(sign(data), HexFormat.of().parseHex(checksum))) throw invalid(ResultError.INVALID_SIGNATURE);
            if (!"querydr".equals(result.get("vnp_Command")) || !properties.tmnCode().equals(result.get("vnp_TmnCode")))
                throw invalid(ResultError.INVALID_MERCHANT);
            if (!reference.equals(result.get("vnp_TxnRef"))) throw invalid(ResultError.REFERENCE_MISMATCH);
            if (!"00".equals(result.get("vnp_ResponseCode"))) throw new UnavailableException();
            if (!Long.toString(providerAmount(amountVnd)).equals(result.get("vnp_Amount"))) throw invalid(ResultError.AMOUNT_MISMATCH);
            return result(result, reference, amountVnd, true);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new UnavailableException();
        } catch (java.io.IOException failure) {
            throw new UnavailableException();
        }
    }

    public record RefundResult(String outcome, String transactionNo, String providerStatus) {}

    RefundResult refund(PaymentRepository.RefundDispatch refund, Instant asOf, PaymentConfiguration.Refund config) {
        requireConfigured();
        validateReference(refund.reference());
        validateIp(config.ip());
        String requestId = refund.id().toString().replace("-", "");
        var fields = new TreeMap<String, String>();
        fields.put("vnp_RequestId", requestId);
        fields.put("vnp_Version", "2.1.0");
        fields.put("vnp_Command", "refund");
        fields.put("vnp_TmnCode", properties.tmnCode());
        fields.put("vnp_TransactionType", "03");
        fields.put("vnp_TxnRef", refund.reference());
        fields.put("vnp_Amount", Long.toString(providerAmount(refund.amount())));
        fields.put("vnp_TransactionNo", refund.originalTransactionNo());
        fields.put("vnp_TransactionDate", TIMESTAMP.format(refund.checkoutCreatedAt().atZone(VIETNAM)));
        fields.put("vnp_CreateBy", "BusTrip");
        fields.put("vnp_CreateDate", TIMESTAMP.format(asOf.atZone(VIETNAM)));
        fields.put("vnp_IpAddr", config.ip());
        fields.put("vnp_OrderInfo", "Refund " + requestId);
        fields.put("vnp_SecureHash", HexFormat.of().formatHex(sign(join(fields, "vnp_RequestId", "vnp_Version",
                "vnp_Command", "vnp_TmnCode", "vnp_TransactionType", "vnp_TxnRef", "vnp_Amount", "vnp_TransactionNo",
                "vnp_TransactionDate", "vnp_CreateBy", "vnp_CreateDate", "vnp_IpAddr", "vnp_OrderInfo"))));
        try {
            var result = post(config.url(), config.timeout(), fields);
            verifyRefundSignature(result);
            for (String key : new String[]{"vnp_Command", "vnp_TmnCode", "vnp_TxnRef", "vnp_Amount",
                    "vnp_TransactionType", "vnp_OrderInfo"}) {
                if (!fields.get(key).equals(result.get(key))) throw invalid(ResultError.INVALID_PARAMETERS);
            }
            required(result, "vnp_ResponseId", "[A-Za-z0-9]{1,32}");
            String responseCode = required(result, "vnp_ResponseCode", "[0-9]{2}");
            String status = required(result, "vnp_TransactionStatus", "[0-9]{2}");
            if ("00".equals(responseCode) && "00".equals(status)) {
                String transactionNo = required(result, "vnp_TransactionNo", "[1-9][0-9]{0,14}");
                if (transactionNo.equals(refund.originalTransactionNo())) throw invalid(ResultError.INVALID_PARAMETERS);
                LocalDateTime.parse(required(result, "vnp_PayDate", "[0-9]{14}"), TIMESTAMP);
                return new RefundResult("Completed", transactionNo, status);
            }
            if ("09".equals(status) && ("00".equals(responseCode) || "95".equals(responseCode))) {
                return new RefundResult("Failed", null, status);
            }
            return new RefundResult("Pending", null, status.equals("05") || status.equals("06") ? status : "Review");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new UnavailableException();
        } catch (java.io.IOException | java.time.DateTimeException failure) {
            throw new UnavailableException();
        }
    }

    private void verifyRefundSignature(Map<String, String> result) {
        String checksum = required(result, "vnp_SecureHash", "[0-9a-fA-F]{128}");
        String signed = join(result, "vnp_ResponseId", "vnp_Command", "vnp_ResponseCode", "vnp_Message", "vnp_TmnCode",
                "vnp_TxnRef", "vnp_Amount", "vnp_BankCode", "vnp_PayDate", "vnp_TransactionNo", "vnp_TransactionType",
                "vnp_TransactionStatus", "vnp_OrderInfo");
        if (!MessageDigest.isEqual(sign(signed), HexFormat.of().parseHex(checksum))) throw invalid(ResultError.INVALID_SIGNATURE);
    }

    private Map<String, String> post(URI url, java.time.Duration timeout, Map<String, String> fields)
            throws java.io.IOException, InterruptedException {
        var request = HttpRequest.newBuilder(url).timeout(timeout)
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(fields))).build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200 || response.body().length() > 65536) throw new UnavailableException();
        return json.readValue(response.body(), new TypeReference<Map<String, String>>() {});
    }

    private static String join(Map<String, String> fields, String... keys) {
        return java.util.Arrays.stream(keys).map(key -> Objects.toString(fields.get(key), "")).collect(Collectors.joining("|"));
    }

    public URI createPaymentUrl(Checkout checkout) {
        requireConfigured();
        Objects.requireNonNull(checkout, "checkout");
        validateReference(checkout.reference());
        long amount = providerAmount(checkout.amountVnd());
        Objects.requireNonNull(checkout.createdAt(), "createdAt");
        Objects.requireNonNull(checkout.expiresAt(), "expiresAt");
        if (!checkout.expiresAt().isAfter(checkout.createdAt())) {
            throw new IllegalArgumentException("Checkout expiry must follow creation");
        }
        String createdAt = TIMESTAMP.format(checkout.createdAt().atZone(VIETNAM));
        String expiresAt = TIMESTAMP.format(checkout.expiresAt().atZone(VIETNAM));
        if (expiresAt.compareTo(createdAt) <= 0) {
            throw new IllegalArgumentException("Checkout must remain valid at second precision");
        }
        validateIp(checkout.ipAddress());
        var fields = new TreeMap<String, String>();
        fields.put("vnp_Version", "2.1.0");
        fields.put("vnp_Command", "pay");
        fields.put("vnp_TmnCode", properties.tmnCode());
        fields.put("vnp_Amount", Long.toString(amount));
        fields.put("vnp_CurrCode", "VND");
        fields.put("vnp_TxnRef", checkout.reference());
        fields.put("vnp_OrderInfo", "Payment " + checkout.reference());
        fields.put("vnp_OrderType", "other");
        fields.put("vnp_Locale", "vn");
        fields.put("vnp_ReturnUrl", properties.returnUrl().toString());
        fields.put("vnp_IpAddr", checkout.ipAddress());
        fields.put("vnp_CreateDate", createdAt);
        fields.put("vnp_ExpireDate", expiresAt);
        String data = canonical(fields);
        return URI.create(properties.paymentUrl() + "?" + data + "&vnp_SecureHash="
                + HexFormat.of().formatHex(sign(data)));
    }

    public VerifiedResult verifyNotification(MultiValueMap<String, String> parameters,
                                              String expectedReference, long expectedAmountVnd) {
        requireConfigured();
        validateReference(expectedReference);
        long expectedAmount = providerAmount(expectedAmountVnd);
        var fields = verifiedFields(parameters);
        if (!expectedReference.equals(fields.get("vnp_TxnRef"))) throw invalid(ResultError.REFERENCE_MISMATCH);
        String amount = required(fields, "vnp_Amount", "[0-9]{1,12}");
        if (Long.parseLong(amount) != expectedAmount) throw invalid(ResultError.AMOUNT_MISMATCH);
        return result(fields, expectedReference, expectedAmountVnd, false);
    }

    public void verifyAuthenticity(MultiValueMap<String, String> parameters) { verifiedFields(parameters); }

    private TreeMap<String, String> verifiedFields(MultiValueMap<String, String> parameters) {
        requireConfigured();
        if (parameters == null) throw invalid(ResultError.INVALID_PARAMETERS);
        var fields = new TreeMap<String, String>();
        parameters.forEach((key, values) -> {
            if (key != null && key.startsWith("vnp_")) {
                if (values == null || values.size() != 1 || values.getFirst() == null) {
                    throw invalid(ResultError.INVALID_PARAMETERS);
                }
                if (!values.getFirst().isEmpty()) fields.put(key, values.getFirst());
            }
        });
        String suppliedHash = fields.remove("vnp_SecureHash");
        fields.remove("vnp_SecureHashType");
        if (suppliedHash == null || !suppliedHash.matches("[0-9a-fA-F]{128}")
                || !MessageDigest.isEqual(sign(canonical(fields)), HexFormat.of().parseHex(suppliedHash))) {
            throw invalid(ResultError.INVALID_SIGNATURE);
        }
        if (!properties.tmnCode().equals(fields.get("vnp_TmnCode"))) throw invalid(ResultError.INVALID_MERCHANT);
        if (fields.containsKey("vnp_CurrCode") && !"VND".equals(fields.get("vnp_CurrCode")))
            throw invalid(ResultError.INVALID_PARAMETERS);
        return fields;
    }

    private static VerifiedResult result(Map<String, String> fields, String expectedReference, long expectedAmountVnd, boolean query) {
        String response = required(fields, "vnp_ResponseCode", "[0-9]{2}");
        String status = required(fields, "vnp_TransactionStatus", "[0-9]{2}");
        Outcome outcome = Outcome.PENDING;
        if ("00".equals(response) && "00".equals(status)) outcome = Outcome.SUCCEEDED;
        else if ("02".equals(status) && "24".equals(response)) outcome = Outcome.CANCELLED;
        else if ("02".equals(status) && (query || !"00".equals(response))) outcome = Outcome.FAILED;
        String transactionNo = fields.get("vnp_TransactionNo");
        Instant paidAt = null;
        if (outcome == Outcome.SUCCEEDED) {
            transactionNo = required(fields, "vnp_TransactionNo", "[0-9]{1,15}");
            if (Long.parseLong(transactionNo) == 0) throw invalid(ResultError.INVALID_PARAMETERS);
            transactionNo = Long.toString(Long.parseLong(transactionNo));
            try {
                paidAt = LocalDateTime.parse(required(fields, "vnp_PayDate", "[0-9]{14}"), TIMESTAMP)
                        .atZone(VIETNAM).toInstant();
            } catch (java.time.DateTimeException invalidDate) {
                throw invalid(ResultError.INVALID_PARAMETERS);
            }
        }
        return new VerifiedResult(expectedReference, expectedAmountVnd, transactionNo, outcome, paidAt, response, status);
    }

    private void requireConfigured() {
        if (!properties.configured()) throw new UnavailableException();
    }

    private byte[] sign(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(properties.hashSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("VNPay signature algorithm unavailable");
        }
    }

    private static String canonical(Map<String, String> fields) {
        return fields.entrySet().stream().map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
                .collect(Collectors.joining("&"));
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static long providerAmount(long amountVnd) {
        if (amountVnd <= 0 || amountVnd > 9_999_999_999L) {
            throw new IllegalArgumentException("VNPay amount must be positive and fit 12 provider digits");
        }
        return Math.multiplyExact(amountVnd, 100);
    }

    private static void validateReference(String reference) {
        if (reference == null || !reference.matches("[A-Za-z0-9]{1,100}")) {
            throw new IllegalArgumentException("Invalid VNPay reference");
        }
    }

    private static void validateIp(String ip) {
        if (ip == null || !(ip.contains(":") && ip.matches("[0-9a-fA-F:.]+")
                || ip.matches("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}"))) {
            throw new IllegalArgumentException("VNPay IP address must be a literal address");
        }
        try {
            InetAddress.getByName(ip);
        } catch (UnknownHostException invalidIp) {
            throw new IllegalArgumentException("Invalid VNPay IP address");
        }
    }

    private static String required(Map<String, String> fields, String name, String pattern) {
        String value = fields.get(name);
        if (value == null || !value.matches(pattern)) throw invalid(ResultError.INVALID_PARAMETERS);
        return value;
    }

    private static InvalidResultException invalid(ResultError error) {
        return new InvalidResultException(error);
    }

    public record Checkout(String reference, long amountVnd, Instant createdAt, Instant expiresAt, String ipAddress) { }
    public record VerifiedResult(String reference, long amountVnd, String transactionNo, Outcome outcome,
                                 Instant paidAt, String responseCode, String transactionStatus) { }
    public enum Outcome { PENDING, SUCCEEDED, FAILED, CANCELLED }
    public enum ResultError { INVALID_SIGNATURE, INVALID_PARAMETERS, INVALID_MERCHANT, REFERENCE_MISMATCH, AMOUNT_MISMATCH }

    public static final class InvalidResultException extends RuntimeException {
        private final ResultError error;
        private InvalidResultException(ResultError error) {
            super("VNPay result rejected: " + error.name());
            this.error = error;
        }
        public ResultError error() { return error; }
    }

    public static final class UnavailableException extends RuntimeException {
        public UnavailableException() { super("VNPay Sandbox is disabled or not configured"); }
    }
}
