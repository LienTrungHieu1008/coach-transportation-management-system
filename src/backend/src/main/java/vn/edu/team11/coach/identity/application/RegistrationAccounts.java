package vn.edu.team11.coach.identity.application;

import java.util.UUID;

public interface RegistrationAccounts {
    boolean insertPassenger(UUID id, String fullName, String email, String phone, String passwordHash);
}
