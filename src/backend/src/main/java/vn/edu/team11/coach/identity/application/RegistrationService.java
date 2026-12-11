package vn.edu.team11.coach.identity.application;

import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class RegistrationService {
    private final RegistrationAccounts accounts;
    private final PasswordEncoder passwords;

    public RegistrationService(RegistrationAccounts accounts, PasswordEncoder passwords) {
        this.accounts = accounts;
        this.passwords = passwords;
    }

    public boolean register(String fullName, String email, String phone, String password) {
        return accounts.insertPassenger(UUID.randomUUID(), fullName, email, phone, passwords.encode(password));
    }
}
