package com.carbonwise.controller;

import com.carbonwise.dto.UserDTO;
import com.carbonwise.entity.User;
import com.carbonwise.exception.ResourceNotFoundException;
import com.carbonwise.mapper.UserMapper;
import com.carbonwise.repository.UserRepository;
import com.carbonwise.repository.ConsumerProfileRepository;
import com.carbonwise.repository.IndustryProfileRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import com.carbonwise.security.SecurityUtils;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/user")
@RequiredArgsConstructor
public class UserProfileController {

    private final UserRepository userRepository;
    private final UserMapper userMapper;
    private final ConsumerProfileRepository consumers;
    private final IndustryProfileRepository industries;

    @Data
    public static class ProfileUpdateRequest {
        private String name;
        private String phone;
        private String city;
    }

    @GetMapping("/profile")
    public ResponseEntity<UserDTO> getProfile(Authentication authentication) {
        String userId = SecurityUtils.requireAuthenticatedUserId(authentication);
        User user = userRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return ResponseEntity.ok(userMapper.toDTO(user));
    }

    @GetMapping("/account-details")
    public ResponseEntity<Map<String, Object>> getAccountDetails(Authentication authentication) {
        String userId = SecurityUtils.requireAuthenticatedUserId(authentication);
        User user = userRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("user", userMapper.toDTO(user));
        if ("CONSUMER".equals(user.getRole())) consumers.findById(userId).ifPresent(profile -> result.put("consumer", profile));
        if ("INDUSTRIAL".equals(user.getRole())) industries.findById(userId).ifPresent(profile -> result.put("industry", profile));
        return ResponseEntity.ok(result);
    }

    /**
     * Updates strictly user-editable profile fields (name, phone, city).
     * Never modifies email, role, password, or isVerified.
     */
    @PutMapping("/profile")
    public ResponseEntity<UserDTO> updateProfile(
            @RequestBody ProfileUpdateRequest request,
            Authentication authentication) {
        String userId = SecurityUtils.requireAuthenticatedUserId(authentication);
        User user = userRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (request == null) {
            throw new IllegalArgumentException("Profile update body is required");
        }
        if (request.getName() != null) {
            String trimmed = request.getName().trim();
            if (trimmed.isEmpty() || trimmed.length() > 100) {
                throw new IllegalArgumentException("name must be between 1 and 100 characters");
            }
            user.setName(trimmed);
        }
        if (request.getPhone() != null) {
            String trimmed = request.getPhone().trim();
            if (trimmed.length() > 20) {
                throw new IllegalArgumentException("phone must be 20 characters or fewer");
            }
            user.setPhone(trimmed.isEmpty() ? null : trimmed);
        }
        if (request.getCity() != null) {
            String trimmed = request.getCity().trim();
            if (trimmed.length() > 50) {
                throw new IllegalArgumentException("city must be 50 characters or fewer");
            }
            user.setCity(trimmed.isEmpty() ? null : trimmed);
        }
        return ResponseEntity.ok(userMapper.toDTO(userRepository.save(user)));
    }
}
