package vn.edu.team11.coach.identity.api;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.team11.coach.identity.application.RegistrationService;

@RestController
public class RegistrationController {
    private final RegistrationService registrations;

    public RegistrationController(RegistrationService registrations) {
        this.registrations = registrations;
    }

    @PostMapping("/api/v1/auth/register")
    ResponseEntity<?> register(@RequestBody(required = false) JsonNode body) {
        String fullName = text(body, "fullName").strip();
        String email = text(body, "email").strip();
        String phone = text(body, "phone").strip();
        String password = text(body, "password");
        String confirmPassword = text(body, "confirmPassword");

        var errors = new ArrayList<FieldError>();
        if (fullName.isEmpty()) errors.add(new FieldError("fullName", "Nhập họ tên."));
        if (!CredentialInput.validEmail(email)) errors.add(new FieldError("email", "Nhập email hợp lệ."));
        if (phone.isEmpty()) errors.add(new FieldError("phone", "Nhập số điện thoại."));
        if (!CredentialInput.validPassword(password)) {
            errors.add(new FieldError("password", "Nhập mật khẩu có độ dài tối đa 72 byte UTF-8."));
        }
        if (confirmPassword.isBlank() || !password.equals(confirmPassword)) {
            errors.add(new FieldError("confirmPassword", "Xác nhận mật khẩu phải khớp."));
        }
        if (!errors.isEmpty()) {
            return invalidInput(errors);
        }
        if (!registrations.register(fullName, email, phone, password)) {
            return ResponseEntity.status(409).cacheControl(CacheControl.noStore())
                    .body(new RegistrationError("EMAIL_ALREADY_REGISTERED", "Email đã được đăng ký.",
                            List.of(new FieldError("email", "Dùng email khác hoặc đăng nhập."))));
        }
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<RegistrationError> malformedInput() {
        return invalidInput(List.of());
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<RegistrationError> storageUnavailable() {
        return ResponseEntity.status(503).cacheControl(CacheControl.noStore())
                .body(new RegistrationError("REGISTRATION_UNAVAILABLE",
                        "Chưa thể lưu tài khoản. Vui lòng thử lại sau.", List.of()));
    }

    private static String text(JsonNode body, String field) {
        if (body == null) return "";
        String value = body.path(field).textValue();
        return value == null ? "" : value;
    }

    private static ResponseEntity<RegistrationError> invalidInput(List<FieldError> fields) {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                .body(new RegistrationError("INVALID_REGISTRATION_INPUT", "Kiểm tra lại thông tin đăng ký.", fields));
    }

    private record RegistrationError(String code, String message, List<FieldError> fieldErrors) { }
    private record FieldError(String field, String message) { }
}
