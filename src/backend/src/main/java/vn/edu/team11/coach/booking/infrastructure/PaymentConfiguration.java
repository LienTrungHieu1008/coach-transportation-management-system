package vn.edu.team11.coach.booking.infrastructure;

import java.time.Duration;
import java.time.Clock;
import java.net.URI;

import org.springframework.beans.factory.annotation.Qualifier;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;

import vn.edu.team11.coach.booking.application.PaymentService;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({PaymentConfiguration.Recovery.class, PaymentConfiguration.Refund.class})
public class PaymentConfiguration {

    @ConfigurationProperties("booking.payment.recovery")
    public record Recovery(@DefaultValue("30s") Duration interval, @DefaultValue("20") int batch,
                           @DefaultValue("5m") Duration maxBackoff, @DefaultValue("24h") Duration reviewAfter,
                           @DefaultValue("1h") Duration reviewInterval) {
        public Recovery {
            if (batch < 1 || batch > 100 || invalid(interval) || invalid(maxBackoff) || invalid(reviewAfter)
                    || invalid(reviewInterval) || maxBackoff.compareTo(interval) < 0)
                throw new IllegalArgumentException("Invalid payment recovery settings");
        }
        private static boolean invalid(Duration value) { return value == null || value.isNegative() || value.isZero(); }
    }

    @ConfigurationProperties("booking.vnpay.refund")
    public record Refund(@DefaultValue("false") boolean enabled, URI url, String ip,
                         @DefaultValue("PT10S") Duration timeout) {
        public Refund {
            if (enabled) {
                VnpayProperties.validateUrl(url);
                if (!VnpayProperties.isSandboxHost(url) || ip == null || ip.isBlank()
                        || timeout.isZero() || timeout.isNegative())
                    throw new IllegalArgumentException("VNPay automatic refunds require a Sandbox URL, server IP and positive timeout");
            }
        }
    }

    @Bean
    @ConditionalOnProperty(name = "booking.vnpay.refund.enabled", havingValue = "true")
    RefundJob refundJob(PaymentRepository payments, VnpayGateway gateway, VnpayProperties vnpay, Refund config,
                        PlatformTransactionManager transactions, @Qualifier("bookingClock") Clock clock) {
        return new RefundJob(payments, gateway, vnpay, config, new TransactionTemplate(transactions), clock);
    }

    record RefundJob(PaymentRepository payments, VnpayGateway gateway, VnpayProperties vnpay, Refund config,
                     TransactionTemplate transactions, Clock clock) {
        @Scheduled(fixedDelayString = "${booking.vnpay.refund.interval:PT30S}")
        public void run() {
            if (!vnpay.configured()) return;
            var refund = transactions.execute(status -> payments.claimRefund(clock.instant()));
            if (refund == null) return;
            // Never reclaim a started dispatch, including after an ambiguous network failure or crash.
            try {
                payments.recordRefund(refund.id(), gateway.refund(refund, clock.instant(), config), clock.instant());
            } catch (VnpayGateway.UnavailableException | VnpayGateway.InvalidResultException | IllegalArgumentException failure) {
                LoggerFactory.getLogger(RefundJob.class).warn("VNPay refund requires review, refundId={}", refund.id());
            }
        }
    }

    @Bean
    @ConditionalOnProperty(name = "booking.payment.recovery.enabled", havingValue = "true")
    RecoveryJob paymentRecoveryJob(PaymentService service, Recovery recovery, VnpayProperties vnpay) {
        return new RecoveryJob(service, recovery, vnpay);
    }

    public static class RecoveryJob {
        private final PaymentService service;
        private final Recovery config;
        private final VnpayProperties vnpay;
        RecoveryJob(PaymentService service, Recovery config, VnpayProperties vnpay) {
            this.service = service;
            this.config = config;
            this.vnpay = vnpay;
        }
        @Scheduled(fixedDelayString = "${booking.payment.recovery.interval:PT30S}")
        public void run() {
            if (vnpay.configured()) service.recover(config.batch(), vnpay.timeout(), config.maxBackoff(), config.reviewAfter(), config.reviewInterval());
        }
    }
}
