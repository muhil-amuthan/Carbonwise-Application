package com.carbonwise.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SecurityUtilsTest {

    @Test
    void preventsUserFromAccessingAnotherUsersResources() {
        var auth = new UsernamePasswordAuthenticationToken(
            "user-a", null, List.of(new SimpleGrantedAuthority("ROLE_CONSUMER"))
        );
        assertEquals("user-a", SecurityUtils.resolveTargetUserId(auth, null));
        assertEquals("user-a", SecurityUtils.resolveTargetUserId(auth, "user-a"));
        assertThrows(AccessDeniedException.class, () -> SecurityUtils.resolveTargetUserId(auth, "user-b"));
        assertThrows(AccessDeniedException.class, () -> SecurityUtils.requireOwnershipOrAdmin(auth, "user-b"));
    }

    @Test
    void allowsSystemAdminToAccessAnyUsersResources() {
        var admin = new UsernamePasswordAuthenticationToken(
            "admin-1", null, List.of(new SimpleGrantedAuthority("ROLE_SYSTEM_ADMIN"))
        );
        assertEquals("user-b", SecurityUtils.resolveTargetUserId(admin, "user-b"));
        assertDoesNotThrow(() -> SecurityUtils.requireOwnershipOrAdmin(admin, "user-b"));
    }
}
