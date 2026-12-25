package com.carbonwise.validation;

import com.carbonwise.dto.AuthDTO;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

@Component
public class AuthValidation {

    private static final Pattern EMAIL_PATTERN =
        Pattern.compile("^[\\w.+-]+@[\\w-]+\\.[\\w.-]+$");

    public void validateLogin(AuthDTO.LoginRequest request) {
        if (request == null) throw new IllegalArgumentException("Login payload is required");
        if (request.getEmail() == null || request.getEmail().isBlank()) {
            throw new IllegalArgumentException("Email is required");
        }
        if (request.getPassword() == null || request.getPassword().isBlank()) {
            throw new IllegalArgumentException("Password is required");
        }
    }

    public void validateRegister(AuthDTO.RegisterRequest request) {
        if (request == null) throw new IllegalArgumentException("Registration payload is required");
        if (request.getName() == null || request.getName().isBlank()) {
            throw new IllegalArgumentException("Name is required");
        }
        if (request.getEmail() == null || request.getEmail().isBlank()) {
            throw new IllegalArgumentException("Email is required");
        }
        if (!EMAIL_PATTERN.matcher(request.getEmail().trim()).matches()) {
            throw new IllegalArgumentException("A valid email address is required");
        }
        if (request.getPassword() == null || request.getPassword().length() < 8) {
            throw new IllegalArgumentException("Password must be at least 8 characters");
        }
    }
}
