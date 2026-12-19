package vn.edu.team11.coach.trip.application;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import vn.edu.team11.coach.trip.contract.TripSearchCriteria;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static vn.edu.team11.coach.trip.TripSearchTestData.*;

/** Checks the Spring proxy boundary without a caller transaction or database. */
@SpringJUnitConfig(TripAiReadTransactionTest.Config.class)
class TripAiReadTransactionTest {
    @Autowired private TripAiReadService service;
    @Autowired private StopCatalogueRepository stops;
    @Autowired private VehicleTypeRepository types;
    @Autowired private TripSearchRepository search;
    @Autowired private TripDetailsRepository details;

    @Test void eachEntryOpensReadOnlyRepeatableReadTransactionBeforeRepositoryExecution() {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
        var repositoryCalls = new AtomicInteger();
        when(stops.findServedStops()).thenAnswer(invocation -> {
            assertTransaction();
            repositoryCalls.incrementAndGet();
            return List.of();
        });
        when(types.findSupportedTypes()).thenAnswer(invocation -> {
            assertTransaction();
            repositoryCalls.incrementAndGet();
            return List.of();
        });
        when(search.load(any(), eq(NOW))).thenAnswer(invocation -> {
            assertTransaction();
            repositoryCalls.incrementAndGet();
            return new TripSearchModels.ReadData(true, true, true, List.of());
        });
        when(details.load(DAY)).thenAnswer(invocation -> {
            assertTransaction();
            repositoryCalls.incrementAndGet();
            return Optional.of(vn.edu.team11.coach.trip.TripDetailsTestData.complete());
        });

        service.getSearchCatalog();
        service.findSellableTrips(new TripSearchCriteria(A, C, DATE, null, null, null, null), 5);
        service.findUpcomingSellableTrips(null, null, null, 5);
        service.getPublicTripFacts(DAY);

        assertThat(repositoryCalls).hasValue(5);
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
    }

    private static void assertTransaction() {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
        assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
        assertThat(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel())
                .isEqualTo(Isolation.REPEATABLE_READ.value());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    static class Config {
        @Bean PlatformTransactionManager transactionManager() {
            return new AbstractPlatformTransactionManager() {
                @Override protected Object doGetTransaction() { return new Object(); }
                @Override protected void doBegin(Object transaction, TransactionDefinition definition) { }
                @Override protected void doCommit(DefaultTransactionStatus status) { }
                @Override protected void doRollback(DefaultTransactionStatus status) { }
            };
        }
        @Bean StopCatalogueRepository stopCatalogueRepository() { return mock(StopCatalogueRepository.class); }
        @Bean VehicleTypeRepository vehicleTypeRepository() { return mock(VehicleTypeRepository.class); }
        @Bean TripSearchRepository tripSearchRepository() { return mock(TripSearchRepository.class); }
        @Bean TripDetailsRepository tripDetailsRepository() { return mock(TripDetailsRepository.class); }
        @Bean("tripSearchClock") Clock tripSearchClock() { return Clock.fixed(NOW, ZoneOffset.UTC); }
        @Bean TripAiReadService tripAiReadService(TripSearchRepository search, TripDetailsRepository details,
                StopCatalogueRepository stops, VehicleTypeRepository types, Clock tripSearchClock) {
            return new TripAiReadService(search, details, stops, types, tripSearchClock);
        }
    }
}
