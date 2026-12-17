package vn.edu.team11.coach.booking.application;

import java.time.Instant;
import java.util.Objects;

import vn.edu.team11.coach.booking.domain.CheckInRejection;

/** UC-C01 returned a failure; nothing was written. */
public class CheckInRejectedException extends RuntimeException {
    private final CheckInRejection reason;
    private final transient Instant existingCheckedInAt;

    public CheckInRejectedException(CheckInRejection reason, Instant existingCheckedInAt) {
        super(Objects.requireNonNull(reason, "reason").name());
        this.reason = reason;
        this.existingCheckedInAt = existingCheckedInAt;
    }

    public CheckInRejection reason() {
        return reason;
    }

    /** Time of the existing check-in for ALREADY_CHECKED_IN (UC-S03 A3), otherwise null. */
    public Instant existingCheckedInAt() {
        return existingCheckedInAt;
    }
}
