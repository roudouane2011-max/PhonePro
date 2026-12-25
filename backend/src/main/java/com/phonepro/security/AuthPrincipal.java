package com.phonepro.security;

import org.springframework.security.access.AccessDeniedException;

import java.util.UUID;

/**
 * Authenticated caller of the API.
 * Injected into controllers with @AuthenticationPrincipal.
 */
public record AuthPrincipal(UUID userId, UUID storeId, String username, String role) {

    public boolean isOwner() {
        return JwtService.ROLE_OWNER.equals(role);
    }

    public boolean isTechnician() {
        return JwtService.ROLE_TECHNICIAN.equals(role);
    }

    /**
     * Store of the authenticated caller. Controllers use this instead of
     * any client-sent store id (Phase 0 fix 7): the client value is never
     * trusted for scoping.
     */
    public static UUID requireStoreId(AuthPrincipal principal) {
        if (principal == null || principal.storeId() == null) {
            throw new AccessDeniedException("Authentication required");
        }
        return principal.storeId();
    }

    /**
     * Id of the authenticated caller, for actor fields (cashier, auditor,
     * uploader, technician...) that clients used to supply themselves.
     */
    public static UUID requireUserId(AuthPrincipal principal) {
        if (principal == null || principal.userId() == null) {
            throw new AccessDeniedException("Authentication required");
        }
        return principal.userId();
    }
}
