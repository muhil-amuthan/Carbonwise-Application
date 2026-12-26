package com.carbonwise.service;

import com.carbonwise.dto.AuthDTO;
import com.carbonwise.entity.User;
import com.carbonwise.entity.ConsumerProfile;
import com.carbonwise.entity.IndustryProfile;
import com.carbonwise.repository.ConsumerProfileRepository;
import com.carbonwise.repository.IndustryProfileRepository;
import org.springframework.transaction.annotation.Transactional;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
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
    private final FirebaseIdentityService firebase;
    private final ConsumerProfileRepository consumers;
    private final IndustryProfileRepository industries;

    @Transactional
    public AuthDTO.AuthResponse login(AuthDTO.LoginRequest request) {
        authValidation.validateLogin(request);
        String email = request.getEmail().trim().toLowerCase(Locale.ROOT);
        if (firebase.active()) {
            return signInIdentity(firebase.login(email, request.getPassword()));
        }
        User user = userRepository.findByEmail(email)
            .orElseThrow(() -> new UnauthorizedException("Invalid email or password."));
        if (user.getFirebaseUid() != null || !passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new UnauthorizedException("Invalid email or password.");
        }
        return response(user);
    }

    @Transactional
    public AuthDTO.AuthResponse googleLogin(String idToken) {
        return signInIdentity(firebase.verifyGoogleToken(idToken));
    }

    private AuthDTO.AuthResponse signInIdentity(FirebaseIdentityService.Identity identity) {
        User user = userRepository.findByFirebaseUid(identity.uid())
            .orElseThrow(() -> new com.carbonwise.exception.ResourceNotFoundException("Complete your CarbonWise account profile."));
        if (!user.getEmail().equalsIgnoreCase(identity.email())) {
            throw new UnauthorizedException("Account email changed; contact support to update your profile.");
        }
        user.setIsVerified(identity.verified());
        return response(userRepository.save(user));
    }

    @Transactional
    public AuthDTO.AuthResponse register(AuthDTO.RegisterRequest request) {
        if (request == null) throw new IllegalArgumentException("Registration payload is required");
        boolean google = request.getFirebaseIdToken() != null && !request.getFirebaseIdToken().isBlank();
        if (!google) authValidation.validateRegister(request);
        FirebaseIdentityService.Identity googleIdentity = google ? firebase.verifyGoogleToken(request.getFirebaseIdToken()) : null;
        String email = (google ? googleIdentity.email() : request.getEmail()).trim().toLowerCase(Locale.ROOT);
        String role = request.getRole() == null ? DEFAULT_SIGNUP_ROLE : request.getRole().trim().toUpperCase(Locale.ROOT);
        // Self-registration never grants administrative authority.
        if (!Set.of("USER", "CONSUMER", "INDUSTRIAL").contains(role)) {
            throw new IllegalArgumentException("Select User, Consumer or Industry.");
        }
        String name = required(request.getName(), 100, "Full name");
        String city = required(request.getCity(), 50, "City");
        String phone = optional(request.getPhone(), 20, "Phone");
        String address = null, meter = null, company = null, sector = null, facility = null;
        Integer householdSize = null;
        if ("CONSUMER".equals(role)) {
            address = required(request.getAddress(), 255, "Household address");
            meter = optional(request.getMeterNumber(), 64, "Meter number");
            householdSize = request.getHouseholdSize();
            if (householdSize == null || householdSize < 1 || householdSize > 100) {
                throw new IllegalArgumentException("Household size must be between 1 and 100.");
            }
        } else if ("INDUSTRIAL".equals(role)) {
            company = required(request.getCompanyName(), 120, "Company name");
            sector = required(request.getIndustryType(), 100, "Industry type");
            facility = required(request.getFacilityAddress(), 255, "Facility address");
        }
        if (userRepository.existsByEmail(email)) {
            throw new UserAlreadyExistsException("An account with this email already exists. Please login.");
        }
        boolean firebaseActive = firebase.active();
        FirebaseIdentityService.Identity identity = google ? googleIdentity : firebaseActive ? firebase.register(email, request.getPassword()) : null;
        if (identity != null && !email.equalsIgnoreCase(identity.email())) {
            throw new UnauthorizedException("Account email does not match Firebase.");
        }
        User user = User.builder()
            .name(name).email(email).role(role).phone(phone).city(city)
            .firebaseUid(identity == null ? null : identity.uid())
            // Firebase passwords are never persisted; a random unusable placeholder preserves the existing non-null column.
            .password(passwordEncoder.encode(firebaseActive ? UUID.randomUUID().toString() : request.getPassword()))
            .isVerified(identity != null && identity.verified())
            .createdAt(LocalDateTime.now()).build();
        User saved = userRepository.save(user);
        if ("CONSUMER".equals(role)) {
            consumers.save(ConsumerProfile.builder().userId(saved.getId())
                .address(address).meterNumber(meter).householdSize(householdSize).build());
        } else if ("INDUSTRIAL".equals(role)) {
            industries.save(IndustryProfile.builder().userId(saved.getId())
                .companyName(company).industryType(sector).facilityAddress(facility).build());
        }
        return response(saved);
    }

    private AuthDTO.AuthResponse response(User user) {
        return AuthDTO.AuthResponse.builder()
            .token(jwtUtil.generateToken(user.getId(), user.getRole()))
            .refreshToken(jwtUtil.generateRefreshToken(user.getId()))
            .userId(user.getId()).role(user.getRole()).user(userMapper.toDTO(user)).build();
    }

    private static String required(String value, int max, String label) {
        String result = optional(value, max, label);
        if (result == null) throw new IllegalArgumentException(label + " is required.");
        return result;
    }
    private static String optional(String value, int max, String label) {
        if (value == null || value.isBlank()) return null;
        String clean = value.trim();
        if (clean.length() > max) throw new IllegalArgumentException(label + " must be " + max + " characters or fewer.");
        return clean;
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
        if (firebase.active()) {
            firebase.resetPassword(email.trim().toLowerCase(Locale.ROOT));
            return;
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
