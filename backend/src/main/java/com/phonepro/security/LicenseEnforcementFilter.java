package com.phonepro.security;

import com.phonepro.service.LicensingService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;

/** Checks the current locally known license before protected API calls; never contacts the server. */
public final class LicenseEnforcementFilter extends OncePerRequestFilter {
    private final LicensingService licensing;
    public LicenseEnforcementFilter(LicensingService licensing) { this.licensing = licensing; }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if ("OPTIONS".equalsIgnoreCase(request.getMethod()) || !path.startsWith("/api/")
                || path.startsWith("/api/v1/auth/")) {
            chain.doFilter(request, response); return;
        }
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            chain.doFilter(request, response); return; // Spring Security still rejects anonymous requests.
        }
        boolean usable;
        try { usable = principal.storeId() != null && licensing.isLicenceUsable(principal.storeId()); }
        catch (RuntimeException unavailable) {
            response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"status\":503,\"error\":\"LICENSE_STATUS_UNAVAILABLE\"}"); return;
        }
        if (!usable) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"status\":403,\"error\":\"LICENSE_NOT_VALID\"}"); return;
        }
        chain.doFilter(request, response);
    }
}
