package com.carbonwise.service;

import com.carbonwise.dto.AuthDTO;
import com.carbonwise.entity.User;
import com.carbonwise.exception.UnauthorizedException;
import com.carbonwise.mapper.UserMapper;
import com.carbonwise.repository.UserRepository;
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

    @Mock
    private JwtUtil jwtUtil;

    @Test
    void registerRejectsAdminPrivilegeEscalation() {
        AuthService service = new AuthService(
            userRepository, new BCryptPasswordEncoder(), jwtUtil, new UserMapper(), new AuthValidation()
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
            userRepository, new BCryptPasswordEncoder(), jwtUtil, new UserMapper(), new AuthValidation()
        );
        assertThrows(IllegalStateException.class, () -> service.verifyOTP("user@example.com", "000000"));
        verifyNoInteractions(userRepository);
    }

    @Test
    void refreshTokenRejectsInvalidOrAccessToken() {
        AuthService service = new AuthService(
            userRepository, new BCryptPasswordEncoder(), jwtUtil, new UserMapper(), new AuthValidation()
        );
        when(jwtUtil.validateRefreshToken("access-token")).thenReturn(false);
        assertThrows(UnauthorizedException.class, () -> service.refreshToken("access-token"));
        verifyNoInteractions(userRepository);
    }

    @Test
    void refreshTokenRotatesBothTokensForValidRefreshToken() {
        AuthService service = new AuthService(
            userRepository, new BCryptPasswordEncoder(), jwtUtil, new UserMapper(), new AuthValidation()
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
}
