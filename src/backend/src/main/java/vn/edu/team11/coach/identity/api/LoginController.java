package vn.edu.team11.coach.identity.api;

import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticatedPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.team11.coach.identity.application.LoginService;
import vn.edu.team11.coach.identity.application.LoginService.Identity;

@RestController
@RequestMapping("/api/v1/auth")
public class LoginController {
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final int BCRYPT_PASSWORD_MAX_BYTES = 72;

    private final LoginService loginService;
    private final SessionAuthenticationStrategy sessions;
    private final SecurityContextRepository contexts;

    public LoginController(LoginService loginService, SessionAuthenticationStrategy sessions,
                           SecurityContextRepository contexts) {
        this.loginService = loginService;
        this.sessions = sessions;
        this.contexts = contexts;
    }

    @PostMapping("/login")
    ResponseEntity<?> login(@RequestBody(required = false) JsonNode body, HttpServletRequest request,
                            HttpServletResponse response) {
        if (request.getUserPrincipal() != null) {
            return error(409, "ALREADY_AUTHENTICATED", "An authenticated session already exists.");
        }
        String email = body == null ? "" : body.path("email").textValue();
        String password = body == null ? null : body.path("password").textValue();
        email = email == null ? "" : email.strip();
        var fieldErrors = new ArrayList<FieldError>(2);
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) {
            fieldErrors.add(new FieldError("email", "Enter a valid email address."));
        }
        if (password == null || password.isBlank()
                || password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_PASSWORD_MAX_BYTES) {
            fieldErrors.add(new FieldError("password", "Enter a password no longer than 72 UTF-8 bytes."));
        }
        if (!fieldErrors.isEmpty()) {
            return invalidLoginInput(fieldErrors);
        }

        var result = loginService.authenticate(email, password);
        if (result.retryAfterSeconds() > 0) {
            return ResponseEntity.status(429).cacheControl(CacheControl.noStore())
                    .header(HttpHeaders.RETRY_AFTER, Long.toString(result.retryAfterSeconds()))
                    .body(new LoginError("LOGIN_RESTRICTED", "Too many attempts. Try again later.", List.of()));
        }
        if (result.identity() == null) {
            return error(401, "LOGIN_FAILED", "Unable to sign in with those credentials.");
        }

        var identity = result.identity();
        var principal = new SessionPrincipal(identity.accountId(), identity.fullName(), identity.role());
        var authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + identity.role())));

        sessions.onAuthentication(authentication, request, response);
        request.getSession().setMaxInactiveInterval("PASSENGER".equals(identity.role()) ? 1800 : 900);
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);

        return account(principal);
    }

    @GetMapping("/session")
    ResponseEntity<?> session(@AuthenticationPrincipal SessionPrincipal principal) {
        if (principal == null) {
            return error(401, "UNAUTHENTICATED", "Authentication is required.");
        }
        return account(principal);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<LoginError> invalidLoginInput() {
        return invalidLoginInput(List.of());
    }

    private ResponseEntity<LoginError> invalidLoginInput(List<FieldError> fieldErrors) {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                .body(new LoginError("INVALID_CREDENTIALS_INPUT", "Enter a valid email and password.", fieldErrors));
    }

    private ResponseEntity<Identity> account(SessionPrincipal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Identity(principal.accountId(), principal.fullName(), principal.role()));
    }

    private ResponseEntity<LoginError> error(int status, String code, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new LoginError(code, message, List.of()));
    }

    private record LoginError(String code, String message, List<FieldError> fieldErrors) {}

    private record FieldError(String field, String message) {}

    private record SessionPrincipal(UUID accountId, String fullName, String role)
            implements AuthenticatedPrincipal, Serializable {
        @Override
        public String getName() {
            return accountId.toString();
        }
    }
}
