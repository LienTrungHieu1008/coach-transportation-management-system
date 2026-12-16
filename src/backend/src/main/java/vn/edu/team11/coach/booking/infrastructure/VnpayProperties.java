package vn.edu.team11.coach.booking.infrastructure;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("booking.vnpay")
public record VnpayProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("") String tmnCode,
        @DefaultValue("") String hashSecret,
        @DefaultValue("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html") URI paymentUrl,
        @DefaultValue("https://sandbox.vnpayment.vn/merchant_webapi/api/transaction") URI queryUrl,
        URI returnUrl,
        @DefaultValue("PT10S") Duration timeout) {

    public VnpayProperties {
        tmnCode = tmnCode == null ? "" : tmnCode;
        hashSecret = hashSecret == null ? "" : hashSecret;
        if (returnUrl != null && returnUrl.toString().isBlank()) returnUrl = null;
        validateUrl(paymentUrl);
        validateUrl(queryUrl);
        if (!isSandboxHost(paymentUrl) || !isSandboxHost(queryUrl)) {
            throw new IllegalArgumentException("VNPay payment and query URLs must use the Sandbox host");
        }
        if (returnUrl != null) validateUrl(returnUrl);
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("VNPay timeout must be positive");
        }
    }

    public boolean configured() {
        return enabled && tmnCode.matches("[A-Za-z0-9]{8}") && !hashSecret.isBlank() && returnUrl != null;
    }

    private static boolean isSandboxHost(URI uri) {
        return "sandbox.vnpayment.vn".equalsIgnoreCase(uri.getHost())
                || "sandbox.vnpaytest.vn".equalsIgnoreCase(uri.getHost());
    }

    private static void validateUrl(URI uri) {
        if (uri == null || uri.getHost() == null || !"https".equals(uri.getScheme())
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("VNPay URLs must use HTTPS without credentials, query or fragment");
        }
    }

    @Override
    public String toString() {
        return "VnpayProperties[enabled=" + enabled + ", configured=" + configured() + "]";
    }
}
