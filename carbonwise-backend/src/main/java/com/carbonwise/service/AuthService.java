package com.carbonwise.service;

import com.carbonwise.dto.AuthDTO;
import com.carbonwise.entity.User;
import com.carbonwise.exception.UnauthorizedException;
import com.carbonwise.exception.UserAlreadyExistsException;
import com.carbonwise.mapper.UserMapper;
import com.carbonwise.repository.UserRepository;
import com.carbonwise.security.JwtUtil;
import com.carbonwise.validation.AuthValidation;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String DEFAULT_SIGNUP_ROLE = "CONSUMER";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final UserMapper userMapper;
    private final AuthValidation authValidation;

    public AuthDTO.AuthResponse login(AuthDTO.LoginRequest request) {
        authValidation.validateLogin(request);
        User user = userRepository.findByEmail(request.getEmail().trim().toLowerCase())
            .orElseThrow(() -> new UnauthorizedException("Invalid email or password."));

        if (!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new UnauthorizedException("Invalid email or password.");
        }

        String token = jwtUtil.generateToken(user.getId(), user.getRole());
        String refreshToken = jwtUtil.generateRefreshToken(user.getId());

        return AuthDTO.AuthResponse.builder()
            .token(token)
            .refreshToken(refreshToken)
            .userId(user.getId())
            .role(user.getRole())
            .user(userMapper.toDTO(user))
            .build();
    }

    public AuthDTO.AuthResponse register(AuthDTO.RegisterRequest request) {
        authValidation.validateRegister(request);
        String normalizedEmail = request.getEmail().trim().toLowerCase();

        // Prevent self-registration privilege escalation (CITY_ADMIN / SYSTEM_ADMIN require admin provisioning).
        String requestedRole = request.getRole() == null ? DEFAULT_SIGNUP_ROLE : request.getRole().trim().toUpperCase();
        if (!DEFAULT_SIGNUP_ROLE.equals(requestedRole)) {
            throw new IllegalArgumentException(
                "Self-registration is only permitted for CONSUMER accounts."
            );
        }

        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new UserAlreadyExistsException("An account with this email already exists. Please login.");
        }

        User user = User.builder()
            .name(request.getName().trim())
            .email(normalizedEmail)
            .password(passwordEncoder.encode(request.getPassword()))
            .role(DEFAULT_SIGNUP_ROLE)
            .isVerified(false)
            .createdAt(LocalDateTime.now())
            .build();

        User saved = userRepository.save(user);

        String token = jwtUtil.generateToken(saved.getId(), saved.getRole());
        String refreshToken = jwtUtil.generateRefreshToken(saved.getId());

        return AuthDTO.AuthResponse.builder()
            .token(token)
            .refreshToken(refreshToken)
            .userId(saved.getId())
            .role(saved.getRole())
            .user(userMapper.toDTO(saved))
            .build();
    }

    public boolean verifyOTP(String email, String otp) {
        // Do not silently mark accounts verified without a real OTP generation/validation store.
        throw new IllegalStateException(
            "OTP verification service is not configured in this environment."
        );
    }

    public void forgotPassword(String email) {
        // Intentionally avoids account enumeration and does not fake email delivery when SMTP is unconfigured.
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email is required");
        }
        throw new IllegalStateException(
            "Password reset email delivery is not configured in this environment."
        );
    }

    public AuthDTO.AuthResponse refreshToken(String refreshToken) {
        if (!jwtUtil.validateRefreshToken(refreshToken)) {
            throw new UnauthorizedException("Invalid or expired refresh token.");
        }
        String userId = jwtUtil.extractUserId(refreshToken);
        User user = userRepository.findById(userId)
            .orElseThrow(() -> new UnauthorizedException("Invalid refresh token."));

        return AuthDTO.AuthResponse.builder()
            .token(jwtUtil.generateToken(user.getId(), user.getRole()))
            .refreshToken(jwtUtil.generateRefreshToken(user.getId()))
            .userId(user.getId())
            .role(user.getRole())
            .user(userMapper.toDTO(user))
            .build();
    }
}
