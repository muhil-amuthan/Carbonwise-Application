package com.carbonwise.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

public final class SecurityUtils {

    private SecurityUtils() {}

    public static String requireAuthenticatedUserId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated() || authentication.getName() == null
                || authentication.getName().isBlank() || "anonymousUser".equals(authentication.getName())) {
            throw new AccessDeniedException("Authentication required");
        }
        return authentication.getName();
    }

    public static boolean isAdmin(Authentication authentication) {
        if (authentication == null) return false;
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            if ("ROLE_SYSTEM_ADMIN".equals(authority.getAuthority())) {
                return true;
            }
        }
        return false;
    }

    public static String resolveTargetUserId(Authentication authentication, String requestedUserId) {
        String authUserId = requireAuthenticatedUserId(authentication);
        if (requestedUserId == null || requestedUserId.isBlank()) {
            return authUserId;
        }
        if (!authUserId.equals(requestedUserId) && !isAdmin(authentication)) {
            throw new AccessDeniedException("You do not have permission to access another user's resources");
        }
        return requestedUserId;
    }

    public static void requireOwnershipOrAdmin(Authentication authentication, String ownerUserId) {
        String authUserId = requireAuthenticatedUserId(authentication);
        if (!authUserId.equals(ownerUserId) && !isAdmin(authentication)) {
            throw new AccessDeniedException("You do not have permission to modify this resource");
        }
    }
}
