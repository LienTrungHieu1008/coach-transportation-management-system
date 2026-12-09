package vn.edu.team11.coach.booking.demo;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.filter.OncePerRequestFilter;

import vn.edu.team11.coach.CoachBackendApplication;
import vn.edu.team11.coach.booking.application.PaymentService;
import vn.edu.team11.coach.booking.contract.BookingInputs;
import vn.edu.team11.coach.booking.infrastructure.VnpayGateway;
import vn.edu.team11.coach.booking.infrastructure.VnpayProperties;
import vn.edu.team11.coach.trip.contract.TripQueryPort;
import vn.edu.team11.coach.trip.contract.TripStatus;

import static org.mockito.Mockito.*;

/** Test-classpath runner; never included in the production JAR. */
public final class PaymentApiDemo {
    private PaymentApiDemo() {}

    public static void main(String[] args) {
        var app = new SpringApplication(CoachBackendApplication.class, Inputs.class, Controls.class);
        app.setAllowBeanDefinitionOverriding(true);
        app.setAdditionalProfiles("p09-demo");
        app.run(args);
    }

    public static final class DemoClock extends Clock {
        private final AtomicReference<Instant> time = new AtomicReference<>(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) {
            if (!ZoneOffset.UTC.equals(zone)) throw new IllegalArgumentException("Demo clock uses UTC");
            return this;
        }
        @Override public Instant instant() { return time.get(); }
        public Instant advance(long seconds) { return time.updateAndGet(t -> t.plusSeconds(seconds)); }
    }

    @org.springframework.context.annotation.Profile("p09-demo")
    @TestConfiguration(proxyBeanMethods = false)
    public static class Inputs {
        @Bean(name = "bookingClock") @Primary DemoClock demoClock() { return new DemoClock(); }

        @Bean(destroyMethod = "close")
        DemoVnpayProvider demoProvider(DemoClock clock, @Value("${demo.key}") String key,
                @Value("${demo.provider.port:18090}") int port,
                @Value("${demo.provider.public-url:http://127.0.0.1:18090}") URI publicUrl,
                @Value("${server.port:18089}") int apiPort) throws java.io.IOException {
            return new DemoVnpayProvider(clock, key, port, publicUrl, URI.create("http://127.0.0.1:" + apiPort));
        }

        @Bean @Primary VnpayGateway demoGateway(DemoVnpayProvider provider) {
            var properties = mock(VnpayProperties.class);
            when(properties.configured()).thenReturn(true);
            when(properties.tmnCode()).thenReturn(DemoVnpayProvider.MERCHANT);
            when(properties.hashSecret()).thenReturn(DemoVnpayProvider.SECRET);
            when(properties.paymentUrl()).thenReturn(provider.publicUrl().resolve("/checkout"));
            when(properties.queryUrl()).thenReturn(URI.create("http://127.0.0.1:" + provider.port() + "/query"));
            when(properties.returnUrl()).thenReturn(provider.apiUrl().resolve("/api/v1/payments/vnpay/return"));
            when(properties.timeout()).thenReturn(Duration.ofSeconds(1));
            return new VnpayGateway(properties);
        }

        @Bean BookingInputs.Passengers demoPassengers(JdbcTemplate jdbc) {
            return account -> jdbc.query("select * from identity_account where account_id=? and role='PASSENGER'",
                    (r,n) -> new BookingInputs.Contact(account, r.getString("full_name"), r.getString("email"),
                            r.getString("phone"), true, "PASSENGER"), account).stream().findFirst().orElse(null);
        }

        @Bean BookingInputs.Trips demoTrips(JdbcTemplate jdbc, TripQueryPort queries) {
            return new BookingInputs.Trips() {
                public void lockForBooking(UUID id) { lockTrip(jdbc, id); }
                public BookingInputs.TripFacts getBookingFacts(UUID id, UUID from, UUID to, Instant asOf) {
                    var facts = queries.getSeatAvailabilityFacts(id, from, to, asOf);
                    Long fare = jdbc.queryForObject("""
                            select sum(f.fare_amount_vnd) from leg_fare f
                            join trip t on t.trip_id=f.trip_id
                            join route_stop a on a.route_id=t.route_id and a.stop_id=f.from_stop_id
                            join route_stop b on b.route_id=t.route_id and b.stop_id=f.to_stop_id
                            where f.trip_id=? and a.stop_order>=? and b.stop_order<=?
                            """, Long.class, id, facts.fromStopIndex(), facts.toStopIndex());
                    if (fare == null) throw new IllegalStateException("Missing demo fare");
                    Instant boarding = jdbc.queryForObject("select planned_departure_time from trip_stop where trip_id=? and stop_id=?",
                            java.time.OffsetDateTime.class, id, from).toInstant();
                    Instant alighting = jdbc.queryForObject("select planned_arrival_time from trip_stop where trip_id=? and stop_id=?",
                            java.time.OffsetDateTime.class, id, to).toInstant();
                    return new BookingInputs.TripFacts(facts, boarding, alighting, fare);
                }
            };
        }

        @Bean BookingInputs.PaymentTrips demoPaymentTrips(JdbcTemplate jdbc) {
            return new BookingInputs.PaymentTrips() {
                public void lockForPayment(UUID id) { lockTrip(jdbc, id); }
                public TripStatus paymentStatus(UUID id) {
                    return TripStatus.valueOf(jdbc.queryForObject("select status from trip where trip_id=?", String.class, id));
                }
            };
        }

        @Bean BookingInputs.CancellationTrips demoCancellationTrips(JdbcTemplate jdbc) {
            return new BookingInputs.CancellationTrips() {
                public void lockForCancellation(UUID id) { lockTrip(jdbc,id); }
                public TripStatus status(UUID id) { return TripStatus.valueOf(jdbc.queryForObject("select status from trip where trip_id=?",String.class,id)); }
                public BookingInputs.CancellationFacts getCancellationFacts(UUID id,UUID stop) {
                    Instant time=jdbc.queryForObject("select planned_departure_time from trip_stop where trip_id=? and stop_id=?",
                            java.time.OffsetDateTime.class,id,stop).toInstant();
                    return new BookingInputs.CancellationFacts(id,stop,time);
                }
            };
        }

        private static void lockTrip(JdbcTemplate jdbc, UUID id) {
            UUID vehicle = jdbc.queryForObject("select vehicle_id from trip where trip_id=? for update", UUID.class, id);
            jdbc.queryForObject("select vehicle_id from vehicle where vehicle_id=? for update", UUID.class, vehicle);
        }

        @Bean ApplicationRunner seedDemo(JdbcTemplate jdbc, PlatformTransactionManager transactions) {
            return args -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
                var bound = org.springframework.jdbc.datasource.DataSourceUtils.getConnection(jdbc.getDataSource());
                try {
                    boolean fresh = !Boolean.TRUE.equals(jdbc.queryForObject(
                            "select to_regclass('payment_attempt') is not null", Boolean.class));
                    if (!Boolean.TRUE.equals(jdbc.queryForObject("select to_regclass('booking_cancellation') is not null", Boolean.class)))
                        new ResourceDatabasePopulator(new ClassPathResource("fixtures/booking_p10_schema_proposal.sql")).populate(bound);
                    if (fresh) new ResourceDatabasePopulator(
                            new ClassPathResource("fixtures/booking_p08_schema_proposal.sql"),
                            new ClassPathResource("fixtures/booking_p09_schema_proposal.sql")).populate(bound);
                    boolean aligned = Boolean.TRUE.equals(jdbc.queryForObject("""
                            select exists(select 1 from information_schema.columns
                                where table_schema=current_schema() and table_name='ticket' and column_name='booking_id')
                            """, Boolean.class));
                    if (!aligned) new ResourceDatabasePopulator(
                            new ClassPathResource("fixtures/booking_p09_contract_upgrade.sql")).populate(bound);
                    if (fresh) new ResourceDatabasePopulator(new ClassPathResource("fixtures/identity_accounts.sql"),
                            new ClassPathResource("fixtures/pa5_trip_demo.sql")).populate(bound);
                    if (!Boolean.TRUE.equals(jdbc.queryForObject(
                            "select exists(select 1 from trip where trip_id='ca190000-0000-4000-8000-000000000701')", Boolean.class)))
                        new ResourceDatabasePopulator(new ClassPathResource("fixtures/booking_p10_demo.sql")).populate(bound);
                } finally {
                    org.springframework.jdbc.datasource.DataSourceUtils.releaseConnection(bound, jdbc.getDataSource());
                }
            });
        }

        @Bean @Order(0) SecurityFilterChain demoSecurity(HttpSecurity http, @Value("${demo.key}") String key) throws Exception {
            if (key.length() < 16) throw new IllegalArgumentException("Demo key must contain at least 16 characters");
            return http.securityMatcher("/__demo/**").authorizeHttpRequests(r -> r.anyRequest().permitAll())
                    .csrf(c -> c.disable()).addFilterBefore(new OncePerRequestFilter() {
                        @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                FilterChain chain) throws java.io.IOException, ServletException {
                            if (!java.security.MessageDigest.isEqual(key.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                                    java.util.Objects.toString(request.getHeader("X-Demo-Key"), "").getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
                                response.sendError(403); return;
                            }
                            response.setHeader("Cache-Control", "no-store");
                            chain.doFilter(request, response);
                        }
                    }, UsernamePasswordAuthenticationFilter.class).build();
        }
    }

    @org.springframework.context.annotation.Profile("p09-demo")
    @RestController
    @RequestMapping("/__demo")
    public static class Controls {
        private final JdbcTemplate jdbc;
        private final DemoClock clock;
        private final PaymentService payments;
        public Controls(JdbcTemplate jdbc, DemoClock clock, PaymentService payments) {
            this.jdbc = jdbc; this.clock = clock; this.payments = payments;
        }
        @PostMapping("/session") public Map<String,String> session(@RequestParam UUID accountId, HttpServletRequest request) {
            if (!Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from identity_account where account_id=? and role='PASSENGER')", Boolean.class, accountId)))
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
            var session = request.getSession();
            request.changeSessionId();
            session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                    new SecurityContextImpl(new UsernamePasswordAuthenticationToken(accountId.toString(), null,
                            List.of(new SimpleGrantedAuthority("ROLE_PASSENGER")))));
            return Map.of("mode", "TEST_SESSION", "accountId", accountId.toString());
        }
        @GetMapping("/catalog") public Map<String,Object> catalog() {
            return Map.of("serverTime", clock.instant(), "trips", jdbc.queryForList("select t.trip_id,v.capacity,v.seat_layout_id from trip t join vehicle v on v.vehicle_id=t.vehicle_id order by t.trip_id"),
                    "stops", jdbc.queryForList("select stop_id,stop_order from route_stop order by stop_order"),
                    "seats", jdbc.queryForList("select physical_seat_id,vehicle_id,seat_code from physical_seat order by physical_seat_id"));
        }
        @PostMapping("/clock") public Map<String,Instant> advance(@RequestParam long seconds) {
            if (seconds < 0 || seconds > 86400) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);
            return Map.of("serverTime", clock.advance(seconds));
        }
        @PostMapping("/recover") public ResponseEntity<Void> recover() {
            payments.recover(20, Duration.ofSeconds(1), Duration.ofMinutes(5), Duration.ofHours(24), Duration.ofHours(1));
            return ResponseEntity.noContent().build();
        }
    }
}
