package com.phonepro.service;

import com.phonepro.domain.model.FlexyOperator;
import com.phonepro.domain.model.FlexyTransaction;
import com.phonepro.domain.repository.FlexyOperatorRepository;
import com.phonepro.domain.repository.FlexyTransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class FlexyService {

    private final FlexyOperatorRepository operatorRepository;
    private final FlexyTransactionRepository transactionRepository;

    public List<FlexyOperator> getOperators(UUID storeId) {
        return operatorRepository.findByStoreId(storeId);
    }

    @Transactional
    public FlexyTransaction topupOperatorBalance(UUID storeId, String operatorCode, BigDecimal amount, UUID cashierId) {
        FlexyOperator operator = operatorRepository.findByStoreIdAndOperatorCode(storeId, operatorCode)
                .orElseThrow(() -> new IllegalArgumentException("Opérateur introuvable: " + operatorCode));

        BigDecimal newBalance = operator.getCurrentBalance().add(amount);
        operator.setCurrentBalance(newBalance);
        operatorRepository.save(operator);

        FlexyTransaction tx = FlexyTransaction.builder()
                .storeId(storeId)
                .operator(operator)
                .amount(amount)
                .commissionEarned(BigDecimal.ZERO)
                .balanceAfter(newBalance)
                .transactionType("TOPUP_BALANCE")
                .cashierId(cashierId)
                .build();

        return transactionRepository.save(tx);
    }

    @Transactional
    public FlexyTransaction sellFlexy(UUID storeId, String operatorCode, String phoneNumber, BigDecimal amount, UUID cashierId) {
        FlexyOperator operator = operatorRepository.findByStoreIdAndOperatorCode(storeId, operatorCode)
                .orElseThrow(() -> new IllegalArgumentException("Opérateur introuvable: " + operatorCode));

        if (operator.getCurrentBalance().compareTo(amount) < 0) {
            throw new IllegalStateException("Solde Flexy insuffisant pour " + operator.getName() + " (Solde actuel: " + operator.getCurrentBalance() + " DZD)");
        }

        BigDecimal newBalance = operator.getCurrentBalance().subtract(amount);
        operator.setCurrentBalance(newBalance);
        operatorRepository.save(operator);

        // Commission earned = amount * (commission_pct / 100)
        BigDecimal commission = amount.multiply(operator.getCommissionPct())
                .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);

        FlexyTransaction tx = FlexyTransaction.builder()
                .storeId(storeId)
                .operator(operator)
                .phoneNumber(phoneNumber)
                .amount(amount)
                .commissionEarned(commission)
                .balanceAfter(newBalance)
                .transactionType("SELL_FLEXY")
                .cashierId(cashierId)
                .build();

        log.info("Flexy sold: {} DZD for {} via {} - New Balance: {}", amount, phoneNumber, operatorCode, newBalance);
        return transactionRepository.save(tx);
    }

    public Page<FlexyTransaction> getTransactions(UUID storeId, Pageable pageable) {
        return transactionRepository.findByStoreIdOrderByCreatedAtDesc(storeId, pageable);
    }
}
