package vn.edu.team11.coach.booking.infrastructure;

import java.time.Duration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;

import vn.edu.team11.coach.booking.application.PaymentService;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PaymentConfiguration.Recovery.class)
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
