package com.carbonwise.service;

import com.carbonwise.dto.AuthDTO;
import com.carbonwise.entity.User;
import com.carbonwise.entity.ConsumerProfile;
import com.carbonwise.entity.IndustryProfile;
import com.carbonwise.exception.UnauthorizedException;
import com.carbonwise.mapper.UserMapper;
import com.carbonwise.repository.UserRepository;
import com.carbonwise.repository.ConsumerProfileRepository;
import com.carbonwise.repository.IndustryProfileRepository;
import com.carbonwise.security.JwtUtil;
import com.carbonwise.validation.AuthValidation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock private FirebaseIdentityService firebase;
    @Mock private ConsumerProfileRepository consumers;
    @Mock private IndustryProfileRepository industries;
    @Mock
    private JwtUtil jwtUtil;

    @Test
    void registerRejectsAdminPrivilegeEscalation() {
        AuthService service = new AuthService(
            userRepository, new BCryptPasswordEncoder(), jwtUtil, new UserMapper(), new AuthValidation(), firebase, consumers, industries
        );
        AuthDTO.RegisterRequest req = new AuthDTO.RegisterRequest(
            "Attacker", "attacker@example.com", "StrongPass123", "SYSTEM_ADMIN"
        );
        assertThrows(IllegalArgumentException.class, () -> service.register(req));
        verifyNoInteractions(userRepository);
    }

    @Test
    void verifyOtpDoesNotBlindlyVerifyAccount() {
        AuthService service = new AuthService(
            userRepository, new BCryptPasswordEncoder(), jwtUtil, new UserMapper(), new AuthValidation(), firebase, consumers, industries
        );
        assertThrows(IllegalStateException.class, () -> service.verifyOTP("user@example.com", "000000"));
        verifyNoInteractions(userRepository);
    }

    @Test
    void refreshTokenRejectsInvalidOrAccessToken() {
        AuthService service = new AuthService(
            userRepository, new BCryptPasswordEncoder(), jwtUtil, new UserMapper(), new AuthValidation(), firebase, consumers, industries
        );
        when(jwtUtil.validateRefreshToken("access-token")).thenReturn(false);
        assertThrows(UnauthorizedException.class, () -> service.refreshToken("access-token"));
        verifyNoInteractions(userRepository);
    }

    @Test
    void refreshTokenRotatesBothTokensForValidRefreshToken() {
        AuthService service = new AuthService(
            userRepository, new BCryptPasswordEncoder(), jwtUtil, new UserMapper(), new AuthValidation(), firebase, consumers, industries
        );
        User user = User.builder().id("u-1").name("Test").email("t@example.com").password("hash").role("CONSUMER").build();
        when(jwtUtil.validateRefreshToken("refresh-1")).thenReturn(true);
        when(jwtUtil.extractUserId("refresh-1")).thenReturn("u-1");
        when(userRepository.findById("u-1")).thenReturn(Optional.of(user));
        when(jwtUtil.generateToken("u-1", "CONSUMER")).thenReturn("access-2");
        when(jwtUtil.generateRefreshToken("u-1")).thenReturn("refresh-2");

        AuthDTO.AuthResponse resp = service.refreshToken("refresh-1");
        assertEquals("access-2", resp.getToken());
        assertEquals("refresh-2", resp.getRefreshToken());
        assertEquals("u-1", resp.getUserId());
    }

    private AuthService service() {
        return new AuthService(userRepository, new BCryptPasswordEncoder(), jwtUtil,
            new UserMapper(), new AuthValidation(), firebase, consumers, industries);
    }

    private AuthDTO.RegisterRequest request(String role) {
        AuthDTO.RegisterRequest r = new AuthDTO.RegisterRequest("Test", "test@example.invalid", "ExamplePassword123", role);
        r.setCity("Chennai");
        r.setPhone("12345");
        r.setAddress("Test address");
        r.setHouseholdSize(3);
        r.setCompanyName("Example industry");
        r.setIndustryType("Textile");
        r.setFacilityAddress("Test facility");
        return r;
    }

    @Test
    void consumerRegistrationPersistsOnlyConsumerProfile() {
        AuthDTO.RegisterRequest r = request("CONSUMER");
        when(firebase.active()).thenReturn(true);
        when(firebase.register(r.getEmail(), r.getPassword())).thenReturn(new FirebaseIdentityService.Identity("firebase-test", r.getEmail(), false));
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User u = invocation.getArgument(0);
            u.setId("user-test");
            assertEquals("firebase-test", u.getFirebaseUid());
            assertFalse(new BCryptPasswordEncoder().matches(r.getPassword(), u.getPassword()));
            return u;
        });
        AuthDTO.AuthResponse result = service().register(r);
        assertEquals("CONSUMER", result.getRole());
        verify(consumers).save(argThat(p -> p.getUserId().equals("user-test") && p.getHouseholdSize() == 3));
        verifyNoInteractions(industries);
    }

    @Test
    void industrialRegistrationPersistsOnlyIndustryProfile() {
        AuthDTO.RegisterRequest r = request("INDUSTRIAL");
        when(firebase.active()).thenReturn(true);
        when(firebase.register(r.getEmail(), r.getPassword())).thenReturn(new FirebaseIdentityService.Identity("firebase-test", r.getEmail(), true));
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User u = invocation.getArgument(0); u.setId("industry-test"); return u;
        });
        assertEquals("INDUSTRIAL", service().register(r).getRole());
        verify(industries).save(argThat(p -> p.getUserId().equals("industry-test") && p.getCompanyName().equals("Example industry")));
        verifyNoInteractions(consumers);
    }

    @Test
    void generalUserDoesNotWriteRoleSpecificProfile() {
        AuthDTO.RegisterRequest r = request("USER");
        when(firebase.active()).thenReturn(true);
        when(firebase.register(r.getEmail(), r.getPassword())).thenReturn(new FirebaseIdentityService.Identity("firebase-test", r.getEmail(), true));
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User u = invocation.getArgument(0); u.setId("user-test"); return u;
        });
        assertEquals("USER", service().register(r).getRole());
        verifyNoInteractions(consumers, industries);
    }

    @Test
    void incompleteProfileDoesNotCreateFirebaseAccount() {
        AuthDTO.RegisterRequest r = request("INDUSTRIAL");
        r.setCompanyName("");
        assertThrows(IllegalArgumentException.class, () -> service().register(r));
        verifyNoInteractions(firebase, userRepository, consumers, industries);
    }

    @Test
    void googleLoginDoesNotLinkAnUnregisteredFirebaseUidToAnExistingEmail() {
        when(firebase.verifyGoogleToken("token")).thenReturn(new FirebaseIdentityService.Identity("unregistered", "test@example.invalid", true));
        when(userRepository.findByFirebaseUid("unregistered")).thenReturn(Optional.empty());
        assertThrows(com.carbonwise.exception.ResourceNotFoundException.class, () -> service().googleLogin("token"));
        verify(userRepository, never()).findByEmail(anyString());
        verify(userRepository, never()).save(any());
    }
}
