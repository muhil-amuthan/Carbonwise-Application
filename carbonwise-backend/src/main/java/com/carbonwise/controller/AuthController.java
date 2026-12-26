package com.carbonwise.controller;

import com.carbonwise.dto.AuthDTO;
import com.carbonwise.service.AuthService;
import com.carbonwise.service.FirebaseIdentityService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final FirebaseIdentityService firebase;

    @GetMapping("/firebase/config")
    public ResponseEntity<Map<String, String>> firebaseConfig() {
        return ResponseEntity.ok(firebase.webConfig());
    }

    @PostMapping("/firebase/login")
    public ResponseEntity<AuthDTO.AuthResponse> firebaseLogin(@RequestBody Map<String, String> request) {
        return ResponseEntity.ok(authService.googleLogin(request.get("idToken")));
    }

    @PostMapping("/login")
    public ResponseEntity<AuthDTO.AuthResponse> login(@RequestBody AuthDTO.LoginRequest request) {
        return ResponseEntity.ok(authService.login(request));
    }

    @PostMapping("/register")
    public ResponseEntity<AuthDTO.AuthResponse> register(@RequestBody AuthDTO.RegisterRequest request) {
        return ResponseEntity.ok(authService.register(request));
    }

    @PostMapping("/verifyOTP")
    public ResponseEntity<Boolean> verifyOTP(@RequestBody AuthDTO.OTPRequest request) {
        return ResponseEntity.ok(authService.verifyOTP(request.getEmail(), request.getOtp()));
    }

    @PostMapping("/forgotPassword")
    public ResponseEntity<Void> forgotPassword(@RequestBody AuthDTO.ForgotPasswordRequest request) {
        authService.forgotPassword(request.getEmail());
        return ResponseEntity.ok().build();
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthDTO.AuthResponse> refreshToken(@RequestBody Map<String, String> request) {
        String token = request.get("refreshToken");
        if (token == null || token.isBlank()) {
            token = request.get("token");
        }
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Refresh token is required");
        }
        return ResponseEntity.ok(authService.refreshToken(token));
    }
}

