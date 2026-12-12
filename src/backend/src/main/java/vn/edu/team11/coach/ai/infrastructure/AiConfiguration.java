package vn.edu.team11.coach.ai.infrastructure;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import vn.edu.team11.coach.ai.application.AiQuotaRepository;
import vn.edu.team11.coach.ai.application.AiRequestLimiter;
import vn.edu.team11.coach.ai.application.CustomerSupportPromptBuilder;
import vn.edu.team11.coach.ai.application.CustomerSupportService;
import vn.edu.team11.coach.ai.application.FaqRepository;
import vn.edu.team11.coach.ai.application.LlmGateway;
import vn.edu.team11.coach.ai.application.OwnedBookingFactsReader;
import vn.edu.team11.coach.ai.application.SupportContactConfig;
import vn.edu.team11.coach.ai.application.SupportIntentParser;
import vn.edu.team11.coach.ai.domain.InputSanitizer;
import vn.edu.team11.coach.trip.contract.TripQueryPort;

@Configuration(proxyBeanMethods = false)
public class AiConfiguration {

    @Bean("aiClock")
    Clock aiClock() {
        return Clock.systemUTC();
    }

    @Bean
    AiProperties aiProperties(
            @Value("${ai.gemini.api-key:}") String apiKey,
            @Value("${ai.gemini.model:gemini-flash-lite-latest}") String model,
            @Value("${ai.gemini.base-url:https://generativelanguage.googleapis.com}") String baseUrl,
            @Value("${ai.gemini.timeout:PT10S}") String timeout,
            @Value("${ai.quota.per-minute:5}") int quotaPerMinute,
            @Value("${ai.quota.daily-demo:200}") int quotaDailyDemo,
            @Value("${ai.support.contact-channel:}") String supportContactChannel) {
        return new AiProperties(
                apiKey,
                model,
                URI.create(baseUrl.trim()),
                Duration.parse(timeout.trim()),
                quotaPerMinute,
                quotaDailyDemo,
                supportContactChannel);
    }

    @Bean
    InputSanitizer inputSanitizer() {
        return new InputSanitizer();
    }

    @Bean("aiHttpClient")
    HttpClient aiHttpClient(AiProperties properties) {
        return HttpClient.newBuilder()
                .connectTimeout(properties.timeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Bean
    LlmGateway llmGateway(
            AiProperties properties,
            @Qualifier("aiHttpClient") HttpClient httpClient,
            ObjectMapper objectMapper,
            @Qualifier("aiClock") Clock clock) {
        return new GeminiGateway(properties, httpClient, objectMapper, clock);
    }

    @Bean
    InMemoryAiQuotaRepository aiQuotaRepository() {
        return new InMemoryAiQuotaRepository();
    }

    @Bean
    AiRequestLimiter aiRequestLimiter(AiQuotaRepository quotaRepository, AiProperties properties) {
        return new AiRequestLimiter(quotaRepository, properties.quotaPerMinute(), properties.quotaDailyDemo());
    }

    @Bean
    FaqRepository faqRepository() {
        return new StaticApprovedFaqRepository();
    }

    @Bean
    SupportContactConfig supportContactConfig(AiProperties properties) {
        return new SupportContactConfig(properties.supportContactChannel());
    }

    @Bean
    @ConditionalOnMissingBean(OwnedBookingFactsReader.class)
    OwnedBookingFactsReader ownedBookingFactsReader() {
        return new UnavailableOwnedBookingFactsReader();
    }

    @Bean
    CustomerSupportPromptBuilder customerSupportPromptBuilder() {
        return new CustomerSupportPromptBuilder();
    }

    @Bean
    SupportIntentParser supportIntentParser(ObjectMapper objectMapper) {
        return new SupportIntentParser(objectMapper);
    }

    @Bean
    CustomerSupportService customerSupportService(
            AiRequestLimiter requestLimiter,
            InputSanitizer inputSanitizer,
            LlmGateway llmGateway,
            CustomerSupportPromptBuilder promptBuilder,
            SupportIntentParser intentParser,
            FaqRepository faqRepository,
            SupportContactConfig contactConfig,
            TripQueryPort tripQueryPort,
            OwnedBookingFactsReader bookingFactsReader,
            AiProperties properties,
            @Qualifier("aiClock") Clock clock) {
        return new CustomerSupportService(
                requestLimiter,
                inputSanitizer,
                llmGateway,
                promptBuilder,
                intentParser,
                faqRepository,
                contactConfig,
                tripQueryPort,
                bookingFactsReader,
                properties.timeout(),
                clock);
    }
}
