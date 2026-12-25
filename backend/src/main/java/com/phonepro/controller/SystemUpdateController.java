package com.phonepro.controller;

import com.phonepro.security.AuthPrincipal;
import com.phonepro.service.UpdateService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Map;

/**
 * Remote-update channel endpoints (owner decision 2026-11-19). OWNER-only,
 * enforced exactly like the finance controllers: a technician principal is
 * rejected before any update logic runs.
 */
@RestController
@RequestMapping("/api/v1/system")
@RequiredArgsConstructor
public class SystemUpdateController {

    private final UpdateService updateService;

    private void requireOwner(AuthPrincipal principal) {
        if (principal == null || !principal.isOwner()) {
            throw new AccessDeniedException("Owner access required");
        }
    }

    @GetMapping("/version")
    public Map<String, Object> version(@AuthenticationPrincipal AuthPrincipal principal) {
        requireOwner(principal);
        return Map.of("version", updateService.currentVersion());
    }

    @GetMapping("/update-check")
    public Map<String, Object> updateCheck(@AuthenticationPrincipal AuthPrincipal principal) {
        requireOwner(principal);
        return updateService.checkForUpdate();
    }

    @PostMapping("/update-apply")
    public ResponseEntity<Map<String, Object>> updateApply(@AuthenticationPrincipal AuthPrincipal principal) {
        requireOwner(principal);
        try {
            Map<String, Object> result = updateService.applyUpdate();
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(result);
        } catch (UpdateService.UpdateException ex) {
            return ResponseEntity.status(ex.httpStatus()).body(Map.of("error", ex.code()));
        } catch (IOException ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("error", "IO_ERROR"));
        }
    }

    @GetMapping("/update-status")
    public Map<String, Object> updateStatus(@AuthenticationPrincipal AuthPrincipal principal) {
        requireOwner(principal);
        return updateService.updateStatus();
    }
}
