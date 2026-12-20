package vn.edu.team11.coach.booking.infrastructure;

import javax.sql.DataSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.team11.coach.booking.application.BookingHistoryService;
import vn.edu.team11.coach.booking.application.BookingHoldService;
import vn.edu.team11.coach.booking.contract.BookingInputs;
import vn.edu.team11.coach.booking.contract.BookingQueryPort;
import vn.edu.team11.coach.booking.contract.BookingReadException;
import vn.edu.team11.coach.booking.domain.BookingSelection;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.flyway.schemas=booking_p06_test","spring.flyway.default-schema=booking_p06_test",
        "spring.datasource.hikari.schema=booking_p06_test","booking.expiry.cleanup.enabled=false","booking.payment.recovery.enabled=false"})
@Import(BookingHoldIT.Inputs.class)
@AutoConfigureMockMvc
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BookingHistoryIT {
    static final String PAX="aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1";
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder encoder;
    @Autowired MockMvc mvc;
    @Autowired BookingHistoryService history;
    @Autowired BookingQueryPort port;
    @Autowired BookingHoldService holds;
    @Autowired PlatformTransactionManager transactions;
    @MockitoSpyBean TripBookingHistoryAdapter trips;
    @MockitoBean VnpayGateway gateway;
    @MockitoBean(name="bookingClock") Clock clock;
    static final UUID STAFF=UUID.fromString("ca190000-0000-4000-8000-000000000801");
    static final UUID ACCOUNT=UUID.fromString(PAX);
    static final UUID OTHER=UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa2");
    static final UUID TRIP=UUID.fromString("11111111-1111-4111-8111-111111111111");
    static final UUID A=UUID.fromString("22222222-2222-4222-8222-222222222222");
    static final UUID C=UUID.fromString("99999999-9999-4999-8999-999999999999");
    static final Instant NOW=Instant.parse("2026-11-19T00:08:00Z");
    static final BookingQueryPort.Requester REQUESTER=new BookingQueryPort.Requester(ACCOUNT,"PASSENGER");

    @BeforeEach void seed() {
        jdbc.execute("truncate identity_account,route,stop,vehicle cascade");
        new ResourceDatabasePopulator(new ClassPathResource("fixtures/identity_accounts.sql"),
                new ClassPathResource("fixtures/trip_demo.sql")).execute(dataSource);
        jdbc.update("insert into identity_account values (?,?,?,?,?,?,?)",STAFF,"p06.staff@example.invalid","!DISABLED_TEST","Test Staff","0000000002","STAFF","DISABLED");
        when(clock.instant()).thenReturn(NOW);
    }
    @AfterEach void noGatewayCalls() { verifyNoInteractions(gateway); }

    UUID booking(UUID account, int count) {
        var seats=jdbc.queryForList("select physical_seat_id from physical_seat where physical_seat_id not in (select physical_seat_id from booking_seat) order by physical_seat_id limit ?",UUID.class,count);
        var selection=new BookingSelection(TRIP,A,C,seats.stream().map(id -> new BookingSelection.Seat(id,"Traveller "+id)).toList());
        return holds.create(account,selection,count*250000L,UUID.randomUUID()).booking().bookingId();
    }
    UUID money(UUID id) {
        UUID attempt=UUID.randomUUID(), transaction=UUID.randomUUID();
        jdbc.update("""
                insert into payment_attempt(attempt_id,booking_id,passenger_account_id,request_key,reference,ordinal,
                    amount_vnd,status,created_at,expires_at,ip_address,next_query_at)
                select ?,booking_id,passenger_account_id,?,?,1,total_amount_vnd,'Succeeded',hold_created_at,expires_at,'127.0.0.1',hold_created_at
                from booking where booking_id=?
                """,attempt,UUID.randomUUID(),attempt.toString(),id);
        jdbc.update("""
                insert into payment_transaction(transaction_id,attempt_id,provider_transaction_id,amount_vnd,paid_at,verified_at)
                select ?,attempt_id,'123456789',amount_vnd,created_at,created_at from payment_attempt where attempt_id=?
                """,transaction,attempt);
        return transaction;
    }
    void confirm(UUID id) {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            UUID payment=money(id);
            jdbc.update("update booking set status='Confirmed',fulfilled_by_transaction_id=? where booking_id=?",payment,id);
            jdbc.update("update seat_allocation set kind='Confirmed',expires_at=null where booking_id=?",id);
            for (var seat:jdbc.queryForList("select booking_seat_id from booking_seat where booking_id=?",UUID.class,id)) {
                UUID ticket=UUID.randomUUID();
                jdbc.update("""
                        insert into ticket(ticket_id,booking_seat_id,ticket_code,status,issued_at,booking_id,trip_id,physical_seat_id)
                        select ?,s.booking_seat_id,?,'Valid',b.hold_created_at,b.booking_id,b.trip_id,s.physical_seat_id
                        from booking_seat s join booking b using(booking_id) where s.booking_seat_id=?
                        """,ticket,"TK-"+ticket.toString().replace("-","").toUpperCase(),seat);
            }
        });
    }


    @AfterAll void close() { jdbc.execute("drop schema booking_p06_test cascade"); }

    @ParameterizedTest
    @ValueSource(strings = {"Scheduled", "Completed"})
    void authenticatedHistoryReadsTripFactsAndPreservesBookingSnapshot(String tripStatus) throws Exception {
        UUID id = booking(ACCOUNT, 1);
        confirm(id);
        var owner = login(ACCOUNT);
        var other = login(OTHER);
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        String url = "/api/v1/bookings/" + id;
        var before = json.readTree(mvc.perform(get(url).cookie(owner))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        when(clock.instant()).thenReturn(Instant.parse("2026-11-20T01:45:00Z"));
        jdbc.update("update trip set status=? where trip_id=(select trip_id from booking where booking_id=?)",
                tripStatus, id);
        jdbc.update("""
                update trip_stop
                set planned_arrival_time=planned_arrival_time + interval '5 minutes',
                    planned_departure_time=planned_departure_time + interval '5 minutes'
                where trip_id=(select trip_id from booking where booking_id=?)
                """, id);

        mvc.perform(get("/api/v1/bookings").cookie(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].bookingId").value(id.toString()))
                .andExpect(jsonPath("$.items[0].journey.routeName").value("Demo Route A-B-C"))
                .andExpect(jsonPath("$.items[0].journey.fromStopName").value("Demo Stop A"))
                .andExpect(jsonPath("$.items[0].journey.toStopName").value("Demo Stop C"));
        var after = json.readTree(mvc.perform(get(url).cookie(owner))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.booking.journey.routeName").value("Demo Route A-B-C"))
                .andExpect(jsonPath("$.booking.journey.fromStopName").value("Demo Stop A"))
                .andExpect(jsonPath("$.booking.journey.toStopName").value("Demo Stop C"))
                .andExpect(jsonPath("$.seats[0].ticket.status").value("Valid"))
                .andReturn().getResponse().getContentAsString());
        for (String path : List.of("/booking/boardingTime", "/booking/alightingTime",
                "/seats/0/label", "/seats/0/fareAmountVnd")) {
            assertThat(before.at(path).isMissingNode()).isFalse();
            assertThat(after.at(path)).isEqualTo(before.at(path));
        }

        var foreign = mvc.perform(get(url).cookie(other)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_INACCESSIBLE"))
                .andReturn().getResponse().getContentAsString();
        var missing = mvc.perform(get("/api/v1/bookings/" + UUID.randomUUID()).cookie(other))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(foreign).isEqualTo(missing);
    }

    jakarta.servlet.http.Cookie login(UUID account) throws Exception {
        jdbc.update("update identity_account set status='ACTIVE', password_hash=? where account_id=?", encoder.encode("test-password"), account);
        String email = jdbc.queryForObject("select email from identity_account where account_id=?", String.class, account);
        var csrf = mvc.perform(get("/api/session/csrf")).andReturn().getResponse();
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var token = json.readTree(csrf.getContentAsString());
        var response = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/auth/login")
                .cookie(csrf.getCookie("SESSION"))
                .header(token.get("headerName").asText(), token.get("token").asText())
                .contentType("application/json")
                .content(json.writeValueAsString(Map.of("email", email, "password", "test-password"))))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getCookie("SESSION")).isNotNull();
        return response.getCookie("SESSION");
    }

    @Test void emptyHistoryIsVerifiedAndNotCached() throws Exception {
        mvc.perform(get("/api/v1/bookings").with(user(PAX).roles("PASSENGER")))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.totalItems").value(0));
    }
    @Test void privateHistoryRejectsAnonymousAndOtherRoles() throws Exception {
        mvc.perform(get("/api/v1/bookings")).andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(get("/api/v1/bookings").with(user(PAX).roles("STAFF")))
                .andExpect(status().isForbidden()).andExpect(header().string("Cache-Control","no-store"));
    }
    @Test void queryAndIdValidationIsStrict() throws Exception {
        for (String query : new String[]{"page=-1","size=0","size=101","page=0&page=1","accountId="+PAX,"size=1.5"})
            mvc.perform(get("/api/v1/bookings?"+query).with(user(PAX).roles("PASSENGER")))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get("/api/v1/bookings/not-a-uuid").with(user(PAX).roles("PASSENGER")))
                .andExpect(status().isBadRequest());
    }
    @Test void ownedHistoryAndTwoTicketsUseSnapshots() throws Exception {
        UUID id=booking(ACCOUNT,2); confirm(id);
        jdbc.update("update booking set contact_phone=? where booking_id=?", "0900000012",id);
        var before=history.detail(REQUESTER,id);
        jdbc.update("update identity_account set full_name='Changed contact' where account_id=?",ACCOUNT);
        jdbc.update("update vehicle set is_active=false");
        jdbc.update("update trip set status='Completed'");
        var after=history.detail(REQUESTER,id);
        assertThat(after).isEqualTo(before);
        assertThat(after.contactPhone()).isEqualTo("0900000012");
        assertThat(after.booking().paymentStatus()).isEqualTo("Succeeded");
        assertThat(after.booking().boardingTime().getOffset().getTotalSeconds()).isEqualTo(7*3600);
        assertThat(after.seats()).hasSize(2).extracting(s -> s.ticket().ticketCode()).doesNotHaveDuplicates();
        mvc.perform(get("/api/v1/bookings/"+id).with(user(PAX).roles("PASSENGER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.seats.length()").value(2))
                .andExpect(jsonPath("$.booking.journey.fromStopName").value("Demo Stop A"))
                .andExpect(jsonPath("$.booking.journey.toStopName").value("Demo Stop C"))
                .andExpect(jsonPath("$.booking.seatCount").value(2))
                .andExpect(jsonPath("$.booking.paymentStatus").value("Succeeded"))
                .andExpect(jsonPath("$.seats[0].ticket.status").value("Valid"));
    }

    @Test void foreignAndMissingAreIndistinguishableAndDoNotReadTrip() throws Exception {
        UUID id=booking(OTHER,1);
        String foreign=mvc.perform(get("/api/v1/bookings/"+id).with(user(PAX).roles("PASSENGER")))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        String missing=mvc.perform(get("/api/v1/bookings/"+UUID.randomUUID()).with(user(PAX).roles("PASSENGER")))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(foreign).isEqualTo(missing).doesNotContain(id.toString());
        assertThat(history.list(REQUESTER,0,20).items()).isEmpty();
        verifyNoInteractions(trips);
    }

    @Test void pagingIsOwnedStableAndDoesNotMultiplyRowsBySeats() {
        booking(OTHER,1); booking(ACCOUNT,2); booking(ACCOUNT,1);
        var expected=jdbc.queryForList("select booking_id from booking where passenger_account_id=? order by hold_created_at desc,booking_id desc",UUID.class,ACCOUNT);
        var first=history.list(REQUESTER,0,1); var second=history.list(REQUESTER,1,1);
        assertThat(first.totalItems()).isEqualTo(2);
        assertThat(List.of(first.items().getFirst().bookingId(),second.items().getFirst().bookingId())).isEqualTo(expected);
        assertThat(history.list(REQUESTER,Integer.MAX_VALUE,100).items()).isEmpty();
        assertThat(history.list(REQUESTER,0,20).items()).hasSize(2);
    }

    @Test void historyFiltersBeforePaginationAtExpiryBoundary() throws Exception {
        UUID expired = booking(ACCOUNT, 1);
        UUID confirmed = booking(ACCOUNT, 1);
        booking(OTHER, 1);
        jdbc.update("update booking set status='Confirmed' where booking_id=?", confirmed);
        when(clock.instant()).thenReturn(NOW.plusSeconds(600));

        mvc.perform(get("/api/v1/bookings?status=Closed&size=1").with(user(PAX).roles("PASSENGER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.items[0].bookingId").value(expired.toString()));
        assertThat(history.list(REQUESTER, 0, 1, "Confirmed").items().getFirst().bookingId()).isEqualTo(confirmed);
        assertThat(history.list(REQUESTER, 0, 1, "Pending").items()).isEmpty();
        mvc.perform(get("/api/v1/bookings?status=Closed&status=Pending").with(user(PAX).roles("PASSENGER")))
                .andExpect(status().isBadRequest());
    }

    @Test void expiryReadDoesNotChangeBookingOrCreateTicket() {
        UUID id=booking(ACCOUNT,1);
        when(clock.instant()).thenReturn(NOW.plusSeconds(600));
        var result=history.detail(REQUESTER,id);
        assertThat(result.booking().bookingStatus()).isEqualTo("Pending");
        assertThat(result.seats().getFirst().ticket()).isNull();
        assertThat(jdbc.queryForObject("select status from booking where booking_id=?",String.class,id)).isEqualTo("Pending");
        assertThat(jdbc.queryForObject("select count(*) from ticket",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from seat_allocation where released_at is null",Integer.class)).isEqualTo(1);
    }

    @Test void lateMoneyDoesNotBecomeTicketAndRefundsStaySeparate() {
        UUID id=booking(ACCOUNT,1); UUID source=money(id);
        jdbc.update("update booking set status='Expired' where booking_id=?",id);
        jdbc.update("insert into refund_request(refund_id,booking_id,source_transaction_id,requested_amount_vnd,reason,status,created_at,idempotency_key) values(?,?,?,250000,'LATE','Pending',?,'LATE')",
                UUID.randomUUID(),id,source,NOW.atOffset(java.time.ZoneOffset.UTC));
        jdbc.update("insert into reconciliation_case(reconciliation_id,attempt_id,source_transaction_id,reason,status,created_at) select ?,attempt_id,?,'LATE','ReviewRequired',created_at from payment_attempt where booking_id=?",
                UUID.randomUUID(),source,id);
        var result=history.detail(REQUESTER,id);
        assertThat(result.booking().paymentStatus()).isEqualTo("Succeeded");
        assertThat(result.booking().refundStatuses()).containsExactly("Pending");
        assertThat(result.booking().reconciliationStatuses()).containsExactly("ReviewRequired");
        assertThat(result.seats().getFirst().ticket()).isNull();
    }

    @Test void checkedInThenCancelledTicketKeepsItsHistory() {
        UUID id=booking(ACCOUNT,1); confirm(id);
        jdbc.update("update ticket set status='CheckedIn',checked_in_at=issued_at,checked_in_by_staff_id=? where booking_id=?",STAFF,id);
        assertThat(history.detail(REQUESTER,id).seats().getFirst().ticket().status()).isEqualTo("CheckedIn");
        jdbc.update("update booking set status='Cancelled' where booking_id=?",id);
        jdbc.update("update ticket set status='Cancelled' where booking_id=?",id);
        var ticket=history.detail(REQUESTER,id).seats().getFirst().ticket();
        assertThat(ticket.status()).isEqualTo("Cancelled");
        assertThat(ticket.checkedInAt()).isEqualTo(NOW);
    }

    @Test void unknownPaymentIsNotHiddenByPendingOrConvertedToSuccess() {
        UUID id=booking(ACCOUNT,1); money(id);
        jdbc.update("delete from payment_transaction");
        jdbc.update("update payment_attempt set status='Pending',result_unknown=true");
        assertThat(history.detail(REQUESTER,id).booking().paymentStatus()).isEqualTo("Unknown");
        jdbc.update("update payment_attempt set result_unknown=false");
        assertThat(history.detail(REQUESTER,id).booking().paymentStatus()).isEqualTo("Pending");
        jdbc.update("update payment_attempt set status='Failed'");
        assertThat(history.detail(REQUESTER,id).booking().paymentStatus()).isEqualTo("Failed");
    }

    @Test void portEnforcesOwnershipAndExcludesPersonalAndTicketData() {
        UUID id=booking(ACCOUNT,2); confirm(id);
        String reference=jdbc.queryForObject("select booking_reference from booking where booking_id=?",String.class,id);
        var facts=port.getOwnedBookingFacts(reference.toLowerCase(),REQUESTER);
        assertThat(facts.seats()).hasSize(2);
        assertThat(facts.toString()).doesNotContain("Traveller", "TK-", "@", "0901234567",ACCOUNT.toString());
        assertThatThrownBy(() -> port.getOwnedBookingFacts(reference,null)).isInstanceOf(BookingReadException.class).hasMessage("LOGIN_REQUIRED");
        assertThatThrownBy(() -> port.getOwnedBookingFacts(reference,new BookingQueryPort.Requester(OTHER,"PASSENGER")))
                .hasMessage("BOOKING_INACCESSIBLE");
        assertThatThrownBy(() -> port.getOwnedBookingFacts(reference,new BookingQueryPort.Requester(ACCOUNT,"STAFF")))
                .hasMessage("ACCESS_DENIED");
    }

    @Test void missingHistoricalSnapshotsOrTripFactsAreUnavailable() throws Exception {
        UUID id=booking(ACCOUNT,1);
        doReturn(java.util.Map.of()).when(trips).getHistoryFacts(anyList());
        mvc.perform(get("/api/v1/bookings/"+id).with(user(PAX).roles("PASSENGER")))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("BOOKING_HISTORY_UNAVAILABLE"));
        jdbc.update("update booking set creation_request_key=null,creation_payload_hash=null,boarding_time=null where booking_id=?",id);
        assertThatThrownBy(() -> history.detail(REQUESTER,id)).hasMessage("BOOKING_HISTORY_UNAVAILABLE");
    }

    @Test void sqlFailureIsUnavailableInsteadOfEmptyHistory() throws Exception {
        booking(ACCOUNT,1);
        jdbc.execute("alter table ticket rename to ticket_unavailable");
        try {
            mvc.perform(get("/api/v1/bookings").with(user(PAX).roles("PASSENGER")))
                    .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("BOOKING_HISTORY_UNAVAILABLE"))
                    .andExpect(header().string("Cache-Control","no-store"));
        } finally { jdbc.execute("alter table ticket_unavailable rename to ticket"); }
    }

    @Test void concurrentConfirmationReturnsOneConsistentSnapshot() throws Exception {
        UUID id=booking(ACCOUNT,2);
        var readStarted=new CountDownLatch(1); var committed=new CountDownLatch(1);
        doAnswer(invocation -> {
            readStarted.countDown();
            if (!committed.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("Writer timed out");
            List<BookingInputs.JourneyKey> keys=invocation.getArgument(0);
            return keys.stream().collect(Collectors.toMap(k -> k,k -> new BookingInputs.Journey(k,"Route","A","C")));
        }).when(trips).getHistoryFacts(anyList());
        try (var workers=Executors.newSingleThreadExecutor()) {
            var reading=workers.submit(() -> history.detail(REQUESTER,id));
            try {
                assertThat(readStarted.await(10,TimeUnit.SECONDS)).isTrue();
                confirm(id);
            } finally { committed.countDown(); }
            var before=reading.get(10,TimeUnit.SECONDS);
            assertThat(before.booking().bookingStatus()).isEqualTo("Pending");
            assertThat(before.booking().paymentStatus()).isNull();
            assertThat(before.seats()).allMatch(s -> s.ticket()==null);
        }
        var after=history.detail(REQUESTER,id);
        assertThat(after.booking().bookingStatus()).isEqualTo("Confirmed");
        assertThat(after.seats()).allMatch(s -> s.ticket()!=null);
    }

    @ParameterizedTest
    @ValueSource(strings={"cancel","check-in"})
    void concurrentTicketChangeKeepsTheReadSnapshot(String action) throws Exception {
        UUID id=booking(ACCOUNT,2); confirm(id);
        var readStarted=new CountDownLatch(1); var committed=new CountDownLatch(1);
        doAnswer(invocation -> {
            readStarted.countDown();
            if (!committed.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("Writer timed out");
            List<BookingInputs.JourneyKey> keys=invocation.getArgument(0);
            return keys.stream().collect(Collectors.toMap(k -> k,k -> new BookingInputs.Journey(k,"Route","A","C")));
        }).when(trips).getHistoryFacts(anyList());
        try (var workers=Executors.newSingleThreadExecutor()) {
            var reading=workers.submit(() -> history.detail(REQUESTER,id));
            try {
                assertThat(readStarted.await(10,TimeUnit.SECONDS)).isTrue();
                new TransactionTemplate(transactions).executeWithoutResult(tx -> {
                    if (action.equals("cancel")) {
                        jdbc.update("update booking set status='Cancelled' where booking_id=?",id);
                        jdbc.update("update ticket set status='Cancelled' where booking_id=?",id);
                    } else {
                        jdbc.update("update ticket set status='CheckedIn',checked_in_at=issued_at,checked_in_by_staff_id=? where booking_id=?",STAFF,id);
                    }
                });
            } finally { committed.countDown(); }
            var before=reading.get(10,TimeUnit.SECONDS);
            assertThat(before.booking().bookingStatus()).isEqualTo("Confirmed");
            assertThat(before.seats()).allMatch(s -> s.ticket().status().equals("Valid"));
        }
        assertThat(history.detail(REQUESTER,id).seats()).allMatch(s -> s.ticket().status().equals(action.equals("cancel")?"Cancelled":"CheckedIn"));
    }

    @Test void overnightBoardingUsesStoredLocalDateAndTime() {
        UUID id=booking(ACCOUNT,1);
        jdbc.update("update booking set boarding_time='2026-11-19T17:30:00Z',alighting_time='2026-11-19T20:00:00Z' where booking_id=?",id);
        var result=history.detail(REQUESTER,id);
        assertThat(result.booking().boardingTime().toString()).isEqualTo("2026-11-20T00:30+07:00");
        assertThat(result.booking().alightingTime().toString()).isEqualTo("2026-11-20T03:00+07:00");
    }

    @Test void missingProductionTripAdapterFailsExplicitly() {
        UUID id=booking(ACCOUNT,1);
        var empty=new org.springframework.beans.factory.support.DefaultListableBeanFactory().getBeanProvider(BookingInputs.HistoryTrips.class);
        var service=new BookingHistoryService(new BookingRepository(jdbc),new PaymentRepository(jdbc),empty,Clock.fixed(NOW,java.time.ZoneOffset.UTC));
        assertThatThrownBy(() -> service.detail(REQUESTER,id)).hasMessage("BOOKING_HISTORY_UNAVAILABLE");
    }

}
