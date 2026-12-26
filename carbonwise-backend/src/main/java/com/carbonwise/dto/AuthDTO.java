package com.carbonwise.dto;

import lombok.*;

public class AuthDTO {

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LoginRequest {
        private String email;
        private String password;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RegisterRequest {
        private String name;
        private String email;
        private String password;
        private String role;
        private String phone;
        private String city;
        private String address;
        private String meterNumber;
        private Integer householdSize;
        private String companyName;
        private String industryType;
        private String facilityAddress;
        private String firebaseIdToken;

        public RegisterRequest(String name, String email, String password, String role) {
            this.name = name; this.email = email; this.password = password; this.role = role;
        }
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OTPRequest {
        private String email;
        private String otp;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ForgotPasswordRequest {
        private String email;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RefreshTokenRequest {
        private String refreshToken;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class AuthResponse {
        private String token;
        private String refreshToken;
        private String userId;
        private String role;
        private UserDTO user;
    }
}

