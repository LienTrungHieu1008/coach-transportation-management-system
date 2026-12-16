package vn.edu.team11.coach.booking.infrastructure;

import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import vn.edu.team11.coach.booking.contract.BookingInputs;
import vn.edu.team11.coach.booking.domain.BookingProblem;
import vn.edu.team11.coach.identity.contract.AccountContactQuery;

@Component
public class IdentityBookingContactsAdapter implements BookingInputs.Passengers {
    private final AccountContactQuery accounts;

    public IdentityBookingContactsAdapter(AccountContactQuery accounts) {
        this.accounts = accounts;
    }

    @Override
    public BookingInputs.Contact getContact(UUID accountId) {
        try {
            return accounts.findByAccountId(accountId)
                    .map(contact -> new BookingInputs.Contact(contact.accountId(), contact.fullName(),
                            contact.email(), contact.phone(), contact.active(), contact.role()))
                    .orElse(null);
        } catch (DataAccessException failure) {
            throw new BookingProblem("BOOKING_UNAVAILABLE");
        }
    }
}
