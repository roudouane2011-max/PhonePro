package com.phonepro.service;

import com.phonepro.domain.model.*;
import com.phonepro.domain.repository.*;
import com.phonepro.dto.CreateSaleDto;
import com.phonepro.dto.CreateSaleItemDto;
import com.phonepro.security.AuthPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
@RequiredArgsConstructor
public class InstallmentService {

    private final InstallmentContractRepository contractRepo;
    private final InstallmentScheduleRepository scheduleRepo;
    private final CustomerRepository customerRepo;
    private final SaleService saleService;
    private final SaleRepository saleRepo;
    private final DocumentNumberService documentNumbers;
    private final FinancialCashService cashService;

    public record CheckoutRequest(
            UUID storeId,
            UUID customerId,
            List<CreateSaleItemDto> items,
            BigDecimal discountAmount,
            BigDecimal taxAmount,
            BigDecimal downPayment,
            int installmentCount,
            boolean vip,
            String vipTier,
            String notes
    ) {}

    public record PayRequest(
            UUID scheduleId,
            BigDecimal amount,
            String paymentMethod
    ) {}

    @Transactional
    public Map<String, Object> checkoutWithInstallment(CheckoutRequest req, AuthPrincipal principal, String ipAddress) {
        if (principal == null) throw new AccessDeniedException("Authentication required");
        UUID storeId = req.storeId() != null ? req.storeId() : principal.storeId();
        if (!storeId.equals(principal.storeId())) throw new AccessDeniedException("Store mismatch");
        if (req.customerId() == null) throw new IllegalArgumentException("الزبون مطلوب في البيع بالتقسيط");
        if (req.installmentCount() < 1 || req.installmentCount() > 60) {
            throw new IllegalArgumentException("عدد الأقساط يجب أن يكون بين 1 و 60");
        }

        Customer customer = customerRepo.findById(req.customerId())
                .filter(c -> storeId.equals(c.getStoreId()))
                .orElseThrow(() -> new IllegalArgumentException("الزبون غير موجود"));

        BigDecimal downPayment = req.downPayment() != null ? req.downPayment().setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        FinancialCashService.validateAmount(downPayment);

        // 1. Execute atomic Sale + Inventory/IMEI deduction
        CreateSaleDto saleDto = new CreateSaleDto();
        saleDto.setStoreId(storeId);
        saleDto.setCustomerId(customer.getId());
        saleDto.setCustomerNameSnapshot(customer.getFullName());
        saleDto.setItems(req.items());
        saleDto.setDiscountAmount(req.discountAmount());
        saleDto.setTaxAmount(req.taxAmount());
        saleDto.setPaidAmount(downPayment);
        saleDto.setPaymentMethod("INSTALLMENT");
        saleDto.setNotes(req.notes());

        Sale sale = saleService.createSale(saleDto, principal, ipAddress);
        BigDecimal total = sale.getTotalAmount().setScale(2, RoundingMode.HALF_UP);
        if (downPayment.compareTo(total) > 0) {
            throw new IllegalArgumentException("الدفعة الأولى لا يمكن أن تتجاوز المبلغ الإجمالي");
        }

        BigDecimal financed = total.subtract(downPayment).setScale(2, RoundingMode.HALF_UP);
        int count = req.installmentCount();
        BigDecimal monthly = financed.compareTo(BigDecimal.ZERO) > 0
                ? financed.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        boolean isVip = req.vip() || customer.isVip();
        String tier = (req.vipTier() != null && !req.vipTier().isBlank())
                ? req.vipTier().trim().toUpperCase()
                : (isVip ? "VIP" : "STANDARD");
        if (isVip && !customer.isVip()) {
            customer.setVip(true);
            customerRepo.save(customer);
        }

        String contractNumber = documentNumbers.nextInstallmentContractNumber();
        Instant now = Instant.now();
        Instant firstDue = now.plus(30, ChronoUnit.DAYS);

        InstallmentContract contract = InstallmentContract.builder()
                .storeId(storeId)
                .contractNumber(contractNumber)
                .saleId(sale.getId())
                .customerId(customer.getId())
                .vip(isVip)
                .vipTier(tier)
                .totalAmount(total)
                .downPayment(downPayment)
                .financedAmount(financed)
                .installmentCount(count)
                .monthlyAmount(monthly)
                .paidAmount(downPayment)
                .remainingAmount(financed)
                .status(financed.signum() == 0 ? "COMPLETED" : "ACTIVE")
                .startDate(now)
                .nextDueDate(financed.signum() == 0 ? null : firstDue)
                .notes(req.notes())
                .createdBy(principal.userId())
                .build();
        InstallmentContract savedContract = contractRepo.save(contract);

        // 2. Generate installment schedule rows (exact decimal sum = financed)
        List<InstallmentSchedule> schedules = new ArrayList<>();
        if (financed.signum() > 0) {
            BigDecimal allocated = BigDecimal.ZERO;
            for (int i = 1; i <= count; i++) {
                BigDecimal dueAmt = (i == count)
                        ? financed.subtract(allocated).setScale(2, RoundingMode.HALF_UP)
                        : monthly;
                allocated = allocated.add(dueAmt);
                schedules.add(scheduleRepo.save(InstallmentSchedule.builder()
                        .contractId(savedContract.getId())
                        .installmentNo(i)
                        .dueDate(now.plus(30L * i, ChronoUnit.DAYS))
                        .dueAmount(dueAmt)
                        .paidAmount(BigDecimal.ZERO)
                        .status("PENDING")
                        .build()));
            }
        }

        // 3. Record down payment cash movement
        if (downPayment.signum() > 0) {
            cashService.recordCash(storeId, principal.userId(), "IN", downPayment, "CASH",
                    "INSTALLMENT_DOWN", savedContract.getId(),
                    "دفعة أولى لعقد التقسيط " + contractNumber);
        }

        return buildContractBundle(savedContract, customer, sale, schedules);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listContracts(UUID storeId, String status, AuthPrincipal principal) {
        if (principal == null || !storeId.equals(principal.storeId())) {
            throw new AccessDeniedException("Store mismatch");
        }
        List<InstallmentContract> contracts = (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status))
                ? contractRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, status.toUpperCase())
                : contractRepo.findByStoreIdOrderByCreatedAtDesc(storeId);

        List<Map<String, Object>> out = new ArrayList<>();
        for (InstallmentContract c : contracts) {
            Customer cust = customerRepo.findById(c.getCustomerId()).orElse(null);
            Sale sale = saleRepo.findById(c.getSaleId()).orElse(null);
            List<InstallmentSchedule> scheds = scheduleRepo.findByContractIdOrderByInstallmentNoAsc(c.getId());
            out.add(buildContractBundle(c, cust, sale, scheds));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getContractDetails(UUID contractId, AuthPrincipal principal) {
        if (principal == null) throw new AccessDeniedException("Authentication required");
        InstallmentContract c = contractRepo.findById(contractId)
                .filter(x -> principal.storeId().equals(x.getStoreId()))
                .orElseThrow(() -> new IllegalArgumentException("عقد التقسيط غير موجود"));
        Customer cust = customerRepo.findById(c.getCustomerId()).orElse(null);
        Sale sale = saleRepo.findById(c.getSaleId()).orElse(null);
        List<InstallmentSchedule> scheds = scheduleRepo.findByContractIdOrderByInstallmentNoAsc(c.getId());
        return buildContractBundle(c, cust, sale, scheds);
    }

    @Transactional
    public Map<String, Object> payInstallment(UUID contractId, PayRequest req, AuthPrincipal principal) {
        if (principal == null) throw new AccessDeniedException("Authentication required");
        InstallmentContract contract = contractRepo.findById(contractId)
                .filter(x -> principal.storeId().equals(x.getStoreId()))
                .orElseThrow(() -> new IllegalArgumentException("عقد التقسيط غير موجود"));

        if ("COMPLETED".equals(contract.getStatus()) || contract.getRemainingAmount().signum() <= 0) {
            throw new IllegalStateException("هذا العقد مسدد بالكامل بالفعل");
        }

        BigDecimal payAmt = req.amount() != null ? req.amount().setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        FinancialCashService.validateAmount(payAmt);
        if (payAmt.signum() <= 0) throw new IllegalArgumentException("مبلغ القسط يجب أن يكون أكبر من 0");
        if (payAmt.compareTo(contract.getRemainingAmount()) > 0) {
            throw new IllegalArgumentException("المبلغ المدفوع أكبر من المتبقي في العقد");
        }

        String method = (req.paymentMethod() != null && !req.paymentMethod().isBlank())
                ? req.paymentMethod().trim().toUpperCase() : "CASH";

        List<InstallmentSchedule> schedules = scheduleRepo.findByContractIdOrderByInstallmentNoAsc(contract.getId());
        BigDecimal remainingToApply = payAmt;

        // If specific schedule targeted, apply to it first; otherwise FIFO oldest unpaid
        if (req.scheduleId() != null) {
            schedules.sort((a, b) -> {
                if (a.getId().equals(req.scheduleId())) return -1;
                if (b.getId().equals(req.scheduleId())) return 1;
                return Integer.compare(a.getInstallmentNo(), b.getInstallmentNo());
            });
        }

        Instant now = Instant.now();
        for (InstallmentSchedule s : schedules) {
            if (remainingToApply.signum() <= 0) break;
            if ("PAID".equals(s.getStatus())) continue;
            BigDecimal schedRem = s.getDueAmount().subtract(s.getPaidAmount()).setScale(2, RoundingMode.HALF_UP);
            if (schedRem.signum() <= 0) continue;

            BigDecimal apply = remainingToApply.min(schedRem);
            s.setPaidAmount(s.getPaidAmount().add(apply).setScale(2, RoundingMode.HALF_UP));
            s.setStatus(s.getPaidAmount().compareTo(s.getDueAmount()) >= 0 ? "PAID" : "PARTIAL");
            s.setPaidAt(now);
            s.setPaymentMethod(method);
            s.setReceivedBy(principal.userId());
            scheduleRepo.save(s);

            remainingToApply = remainingToApply.subtract(apply).setScale(2, RoundingMode.HALF_UP);
        }

        contract.setPaidAmount(contract.getPaidAmount().add(payAmt).setScale(2, RoundingMode.HALF_UP));
        contract.setRemainingAmount(contract.getRemainingAmount().subtract(payAmt).setScale(2, RoundingMode.HALF_UP));
        contract.setUpdatedAt(now);

        // Next due date
        Instant nextDue = schedules.stream()
                .filter(s -> !"PAID".equals(s.getStatus()))
                .map(InstallmentSchedule::getDueDate)
                .min(Instant::compareTo)
                .orElse(null);
        contract.setNextDueDate(nextDue);
        if (contract.getRemainingAmount().signum() <= 0) {
            contract.setRemainingAmount(BigDecimal.ZERO);
            contract.setStatus("COMPLETED");
        }
        contractRepo.save(contract);

        // Record cash movement
        cashService.recordCash(contract.getStoreId(), principal.userId(), "IN", payAmt, method,
                "INSTALLMENT_PAY", UUID.randomUUID(),
                "تحصيل قسط عقد " + contract.getContractNumber());

        Customer cust = customerRepo.findById(contract.getCustomerId()).orElse(null);
        Sale sale = saleRepo.findById(contract.getSaleId()).orElse(null);
        List<InstallmentSchedule> updatedScheds = scheduleRepo.findByContractIdOrderByInstallmentNoAsc(contract.getId());
        return buildContractBundle(contract, cust, sale, updatedScheds);
    }

    private Map<String, Object> buildContractBundle(InstallmentContract c, Customer cust, Sale sale, List<InstallmentSchedule> scheds) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("contract", c);
        map.put("customer", cust);
        map.put("sale", sale);
        map.put("schedules", scheds);
        return map;
    }
}
