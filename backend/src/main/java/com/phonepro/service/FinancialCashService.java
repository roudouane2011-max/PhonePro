package com.phonepro.service;

import com.phonepro.domain.model.User;
import com.phonepro.domain.repository.UserRepository;
import com.phonepro.security.AuthPrincipal;
import com.phonepro.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FinancialCashService {
    private final JdbcTemplate jdbc;
    private final UserRepository users;

    public AuthPrincipal requireActor(UUID storeId, UUID userId) {
        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof AuthPrincipal)) {
            throw new AccessDeniedException("Authentication required");
        }

        AuthPrincipal principal = (AuthPrincipal) authentication.getPrincipal();
        if (storeId == null || userId == null
                || !storeId.equals(principal.storeId())
                || !userId.equals(principal.userId())) {
            throw new AccessDeniedException("Store or user mismatch");
        }

        User user = users.findById(userId)
                .orElseThrow(() -> new AccessDeniedException("User unavailable"));

        if (!user.isActive() || user.getDeletedAt() != null
                || !storeId.equals(user.getStoreId())
                || !JwtService.roleOf(user).equals(principal.role())) {
            throw new AccessDeniedException("User unavailable or role changed");
        }

        return principal;
    }

    public static void validateAmount(BigDecimal amount) {
        if (amount == null || amount.signum() < 0
                || amount.scale() > 2
                || amount.precision() - amount.scale() > 12) {
            throw new IllegalArgumentException("Invalid monetary amount");
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordPurchaseDebt(
            UUID storeId, UUID userId, UUID purchaseId,
            BigDecimal total, BigDecimal paid) {
        requireActor(storeId, userId);
        FinancialDebtRecorder.record(jdbc, storeId, userId,
                "PURCHASE", purchaseId, total, paid);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordCash(
            UUID storeId,
            UUID userId,
            String direction,
            BigDecimal amount,
            String paymentMethod,
            String sourceType,
            UUID sourceId,
            String description) {

        requireActor(storeId, userId);
        validateAmount(amount);

        if (!"IN".equals(direction) && !"OUT".equals(direction)) {
            throw new IllegalArgumentException("Invalid cash direction");
        }
        if (sourceId == null || sourceType == null || sourceType.isBlank()) {
            throw new IllegalArgumentException("Cash source is required");
        }
        if (paymentMethod == null ||
                !("CASH".equalsIgnoreCase(paymentMethod)
                || "CARD".equalsIgnoreCase(paymentMethod)
                || "BARIDIMOB".equalsIgnoreCase(paymentMethod))) {
            throw new IllegalArgumentException("Unsupported payment method");
        }

        // Electronic payments are not physical cash.
        if (!"CASH".equalsIgnoreCase(paymentMethod) || amount.signum() == 0) {
            return;
        }

        long amountMinor = amount.movePointRight(2).longValueExact();

        jdbc.update(
                "INSERT INTO financial_cash_movements " +
                "(id, store_id, direction, amount_minor, source_type, " +
                "source_id, description, created_by) VALUES (?,?,?,?,?,?,?,?)",
                UUID.randomUUID().toString(),
                storeId.toString(),
                direction,
                amountMinor,
                sourceType,
                sourceId.toString(),
                description,
                userId.toString()
        );
    }
}