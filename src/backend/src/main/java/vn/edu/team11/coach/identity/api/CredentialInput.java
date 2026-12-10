package vn.edu.team11.coach.identity.api;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

final class CredentialInput {
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final int BCRYPT_PASSWORD_MAX_BYTES = 72;

    private CredentialInput() { }

    static boolean validEmail(String email) {
        return email.length() <= 254 && EMAIL.matcher(email).matches();
    }

    static boolean validPassword(String password) {
        return password != null && !password.isBlank()
                && password.getBytes(StandardCharsets.UTF_8).length <= BCRYPT_PASSWORD_MAX_BYTES;
    }
}
