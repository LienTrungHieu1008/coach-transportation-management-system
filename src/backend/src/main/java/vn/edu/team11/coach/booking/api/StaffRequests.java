package vn.edu.team11.coach.booking.api;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;

import vn.edu.team11.coach.booking.application.StaffLookupKey;

/** Structural validation for Staff endpoints; business rules stay in the application/domain layers. */
final class StaffRequests {
    static final String STAFF_AUTHORITY = "ROLE_STAFF";
    private static final Pattern CODE = Pattern.compile("[A-Za-z0-9-]{1,64}");
    private static final Pattern PHONE = Pattern.compile("\\+?[0-9]{8,15}");
    private static final Pattern PHONE_SEPARATORS = Pattern.compile("[\\s.\\-]");

    private StaffRequests() {
    }

    /** Requires an authenticated Staff session whose principal name is the Staff accountId. */
    static UUID requireStaff(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated() || authentication.getAuthorities()
                .stream().noneMatch(authority -> STAFF_AUTHORITY.equals(authority.getAuthority()))) {
            throw new StaffAccessDeniedException();
        }
        try {
            var name = authentication.getName();
            var id = UUID.fromString(name);
            if (!id.toString().equalsIgnoreCase(name)) {
                throw new StaffAccessDeniedException();
            }
            return id;
        } catch (IllegalArgumentException | NullPointerException failure) {
            throw new StaffAccessDeniedException();
        }
    }

    /** Exactly one of bookingReference, ticketCode or contactPhone (BR-S02-01); no other parameters. */
    static StaffLookupKey lookupKey(MultiValueMap<String, String> query) {
        var unknown = query.keySet().stream()
                .filter(name -> Arrays.stream(StaffLookupKey.Kind.values()).map(StaffRequests::parameter)
                        .noneMatch(name::equals))
                .sorted()
                .map(name -> new InvalidStaffRequestException.Field(name, "Tham số không được hỗ trợ"))
                .toList();
        if (!unknown.isEmpty()) {
            throw new InvalidStaffRequestException(unknown);
        }
        var present = new ArrayList<StaffLookupKey.Kind>();
        for (var kind : StaffLookupKey.Kind.values()) {
            if (query.containsKey(parameter(kind))) {
                present.add(kind);
            }
        }
        if (present.size() != 1) {
            throw new InvalidStaffRequestException(List.of(new InvalidStaffRequestException.Field("lookup",
                    "Nhập đúng một trong: mã Booking, mã vé hoặc số điện thoại liên hệ")));
        }
        var kind = present.getFirst();
        var field = parameter(kind);
        var values = query.get(field);
        if (values == null || values.size() != 1 || values.getFirst() == null) {
            throw InvalidStaffRequestException.field(field, "Chỉ cung cấp một giá trị");
        }
        var value = values.getFirst().strip();
        return switch (kind) {
            case BOOKING_REFERENCE -> new StaffLookupKey(kind, code(value, field));
            case TICKET_CODE -> new StaffLookupKey(kind, code(value, field));
            case CONTACT_PHONE -> new StaffLookupKey(kind, phone(value, field));
        };
    }

    /** Booking reference or Ticket code: 1-64 of [A-Za-z0-9-], matched case-insensitively. */
    static String code(String value, String field) {
        if (value == null || !CODE.matcher(value).matches()) {
            throw InvalidStaffRequestException.field(field, "Mã chỉ gồm chữ, số hoặc dấu gạch nối, tối đa 64 ký tự");
        }
        return value.toUpperCase(Locale.ROOT);
    }

    static UUID uuid(String value, String field) {
        try {
            var id = UUID.fromString(value);
            if (!id.toString().equalsIgnoreCase(value)) {
                throw InvalidStaffRequestException.field(field, "Cung cấp một UUID đúng định dạng chuẩn");
            }
            return id;
        } catch (IllegalArgumentException | NullPointerException failure) {
            throw InvalidStaffRequestException.field(field, "Cung cấp một UUID đúng định dạng chuẩn");
        }
    }

    private static String phone(String value, String field) {
        var normalized = PHONE_SEPARATORS.matcher(value).replaceAll("");
        if (!PHONE.matcher(normalized).matches()) {
            throw InvalidStaffRequestException.field(field, "Số điện thoại gồm 8-15 chữ số, có thể bắt đầu bằng +");
        }
        return normalized;
    }

    private static String parameter(StaffLookupKey.Kind kind) {
        return switch (kind) {
            case BOOKING_REFERENCE -> "bookingReference";
            case TICKET_CODE -> "ticketCode";
            case CONTACT_PHONE -> "contactPhone";
        };
    }

    static final class StaffAccessDeniedException extends RuntimeException {
        StaffAccessDeniedException() {
            super("Staff access required");
        }
    }

    static final class InvalidStaffRequestException extends RuntimeException {
        private final List<Field> fields;

        InvalidStaffRequestException(List<Field> fields) {
            super("Invalid Staff request");
            this.fields = List.copyOf(fields);
        }

        static InvalidStaffRequestException field(String field, String message) {
            return new InvalidStaffRequestException(List.of(new Field(field, message)));
        }

        List<Field> fields() {
            return fields;
        }

        record Field(String field, String message) {
        }
    }
}
