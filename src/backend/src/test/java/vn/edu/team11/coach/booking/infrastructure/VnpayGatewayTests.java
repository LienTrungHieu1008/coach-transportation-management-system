package vn.edu.team11.coach.booking.infrastructure;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.TreeMap;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import static org.assertj.core.api.Assertions.*;

class VnpayGatewayTests {
    static final String SECRET = "sandbox-test-secret";
    static final Instant NOW = Instant.parse("2026-11-29T05:00:00Z");
    private final VnpayGateway gateway = new VnpayGateway(properties(true, SECRET));

    @Test
    void checkoutMatchesIndependentUtf8SignatureAndVietnamTimeVector() {
        var uri = gateway.createPaymentUrl(new VnpayGateway.Checkout("PAY0001", 250_000,
                NOW, NOW.plusSeconds(600), "127.0.0.1"));
        assertThat(uri.toString()).isEqualTo("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?"
                + "vnp_Amount=25000000&vnp_Command=pay&vnp_CreateDate=20261129120000&vnp_CurrCode=VND"
                + "&vnp_ExpireDate=20261129121000&vnp_IpAddr=127.0.0.1&vnp_Locale=vn"
                + "&vnp_OrderInfo=Payment+PAY0001&vnp_OrderType=other"
                + "&vnp_ReturnUrl=https%3A%2F%2Fmerchant.example%2Freturn&vnp_TmnCode=TESTCODE"
                + "&vnp_TxnRef=PAY0001&vnp_Version=2.1.0&vnp_SecureHash="
                + "26896ecc223c8a914fb833c0d89060d8c6a5f483747d4ba65461177f9f90fd44151"
                + "cee446c14d23aee4fe19b9e319863273c27c7ce46775c0c552b1db8fd0935");
        assertThat(uri.toString()).doesNotContain(SECRET);
    }

    @Test
    void verifiesIndependentUnicodeCallbackVectorWithoutChangingInput() {
        var callback = callback();
        var original = new LinkedMultiValueMap<>(callback);
        var result = gateway.verifyNotification(callback, "PAY0001", 250_000);
        assertThat(result.outcome()).isEqualTo(VnpayGateway.Outcome.SUCCEEDED);
        assertThat(result.reference()).isEqualTo("PAY0001");
        assertThat(result.amountVnd()).isEqualTo(250_000);
        assertThat(result.transactionNo()).isEqualTo("12345678");
        assertThat(result.paidAt()).isEqualTo(NOW);
        assertThat(callback).isEqualTo(original);
        callback.set("vnp_SecureHash", callback.getFirst("vnp_SecureHash").toUpperCase());
        assertThat(gateway.verifyNotification(callback, "PAY0001", 250_000)).isEqualTo(result);
    }

    @Test
    void rejectsTamperingMalformedSignaturesAndRepeatedParameters() {
        for (String field : List.of("vnp_Amount", "vnp_TxnRef", "vnp_TmnCode", "vnp_ResponseCode")) {
            var modified = callback();
            modified.set(field, "changed");
            assertThatThrownBy(() -> gateway.verifyNotification(modified, "PAY0001", 250_000))
                    .isInstanceOf(VnpayGateway.InvalidResultException.class);
        }
        for (String hash : List.of("", "not-hex", "0".repeat(128))) {
            var modified = callback();
            modified.set("vnp_SecureHash", hash);
            assertThatThrownBy(() -> gateway.verifyNotification(modified, "PAY0001", 250_000))
                    .isInstanceOf(VnpayGateway.InvalidResultException.class);
        }
        for (String field : List.of("vnp_Amount", "vnp_SecureHash", "vnp_OrderInfo")) {
            var modified = callback();
            modified.add(field, modified.getFirst(field));
            assertThatThrownBy(() -> gateway.verifyNotification(modified, "PAY0001", 250_000))
                    .isInstanceOf(VnpayGateway.InvalidResultException.class);
        }
    }

    @Test
    void validSignatureDoesNotBypassStoredAmountReferenceOrMerchantChecks() {
        assertThatThrownBy(() -> gateway.verifyNotification(callback(), "PAY0002", 250_000))
                .isInstanceOf(VnpayGateway.InvalidResultException.class);
        assertThatThrownBy(() -> gateway.verifyNotification(callback(), "PAY0001", 250_001))
                .isInstanceOf(VnpayGateway.InvalidResultException.class);
        var otherMerchant = new VnpayGateway(new VnpayProperties(true, "OTHER123", SECRET,
                properties(true, SECRET).paymentUrl(), properties(true, SECRET).queryUrl(),
                properties(true, SECRET).returnUrl(), Duration.ofSeconds(10)));
        assertThatThrownBy(() -> otherMerchant.verifyNotification(callback(), "PAY0001", 250_000))
                .isInstanceOf(VnpayGateway.InvalidResultException.class);
    }

    @Test
    void unavailableConfigurationNeverBuildsCheckoutOrVerifiesSuccessAndDoesNotLeakSecret() {
        for (var properties : List.of(properties(false, SECRET), properties(true, ""))) {
            var unconfigured = new VnpayGateway(properties);
            assertThatThrownBy(() -> unconfigured.createPaymentUrl(checkout(250_000, NOW.plusSeconds(600))))
                    .isInstanceOf(VnpayGateway.UnavailableException.class).hasMessageNotContaining(SECRET);
            assertThatThrownBy(() -> unconfigured.verifyNotification(callback(), "PAY0001", 250_000))
                    .isInstanceOf(VnpayGateway.UnavailableException.class);
            assertThat(properties.toString()).doesNotContain(SECRET);
        }
    }

    @Test
    void rejectsUnrepresentableAmountsExpiredCheckoutAndInvalidConfiguration() {
        for (long amount : new long[] {0, -1, Long.MAX_VALUE, 10_000_000_000L}) {
            assertThatThrownBy(() -> gateway.createPaymentUrl(checkout(amount, NOW.plusSeconds(600))))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> gateway.createPaymentUrl(checkout(250_000, NOW)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VnpayProperties(true, "TESTCODE", SECRET,
                URI.create("http://sandbox.vnpayment.vn/payment"), properties(true, SECRET).queryUrl(),
                properties(true, SECRET).returnUrl(), Duration.ofSeconds(10)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining(SECRET);
        assertThatThrownBy(() -> new VnpayProperties(false, "", "", properties(true, SECRET).paymentUrl(),
                properties(true, SECRET).queryUrl(), null, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({"24,02,CANCELLED", "05,02,FAILED", "00,01,PENDING", "00,02,PENDING", "99,99,PENDING"})
    void verifiedUnknownOrInconsistentOutcomesCannotBecomeSuccessful(String response, String status,
                                                                     VnpayGateway.Outcome outcome) throws Exception {
        var callback = callback();
        callback.set("vnp_ResponseCode", response);
        callback.set("vnp_TransactionStatus", status);
        callback.remove("vnp_PayDate");
        callback.remove("vnp_TransactionNo");
        signCallback(callback);
        var result = gateway.verifyNotification(callback, "PAY0001", 250_000);
        assertThat(result.outcome()).isEqualTo(outcome);
        assertThat(result.paidAt()).isNull();
    }

    @Test
    void successNeedsARealTransactionNumberAndStrictPaymentDate() throws Exception {
        for (String date : List.of("20260230120000", "20261129129900", "")) {
            var callback = callback();
            callback.set("vnp_PayDate", date);
            signCallback(callback);
            assertThatThrownBy(() -> gateway.verifyNotification(callback, "PAY0001", 250_000))
                    .isInstanceOf(VnpayGateway.InvalidResultException.class);
        }
        var callback = callback();
        callback.set("vnp_TransactionNo", "0");
        signCallback(callback);
        assertThatThrownBy(() -> gateway.verifyNotification(callback, "PAY0001", 250_000))
                .isInstanceOf(VnpayGateway.InvalidResultException.class);
    }

    @Test
    void sandboxConfigurationRejectsProductionOrUnrelatedPaymentHosts() {
        assertThatThrownBy(() -> new VnpayProperties(true, "TESTCODE", SECRET,
                URI.create("https://pay.vnpay.vn/vpcpay.html"), properties(true, SECRET).queryUrl(),
                properties(true, SECRET).returnUrl(), Duration.ofSeconds(10)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static void signCallback(MultiValueMap<String, String> callback) throws Exception {
        var fields = new TreeMap<>(callback.toSingleValueMap());
        fields.remove("vnp_SecureHash");
        String data = fields.entrySet().stream().filter(entry -> !entry.getValue().isEmpty())
                .map(entry -> URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
        var mac = Mac.getInstance("HmacSHA512");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
        callback.set("vnp_SecureHash", HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8))));
    }

    static VnpayProperties properties(boolean enabled, String secret) {
        return new VnpayProperties(enabled, "TESTCODE", secret,
                URI.create("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html"),
                URI.create("https://sandbox.vnpayment.vn/merchant_webapi/api/transaction"),
                URI.create("https://merchant.example/return"), Duration.ofSeconds(10));
    }

    private VnpayGateway.Checkout checkout(long amount, Instant expiresAt) {
        return new VnpayGateway.Checkout("PAY0001", amount, NOW, expiresAt, "127.0.0.1");
    }

    static MultiValueMap<String, String> callback() {
        var fields = new LinkedHashMap<>(Map.of(
                "vnp_Amount", "25000000", "vnp_BankCode", "NCB", "vnp_OrderInfo", "Thanh toán vé A B",
                "vnp_PayDate", "20261129120000", "vnp_ResponseCode", "00", "vnp_TmnCode", "TESTCODE",
                "vnp_TransactionNo", "12345678", "vnp_TransactionStatus", "00", "vnp_TxnRef", "PAY0001"));
        fields.put("vnp_SecureHash", "9e4c57b2c7e285fff0457d6cfe02891466125d24aa34038ea698cf0baf35079802"
                + "c1583c3b395eaeecc8ebbe838afea61a72aae38842848a495fe62eefb374de");
        var parameters = new LinkedMultiValueMap<String, String>();
        fields.forEach(parameters::add);
        return parameters;
    }
}
