package com.phonepro.service;

import com.phonepro.domain.model.*;
import com.phonepro.domain.repository.*;
import com.phonepro.dto.*;
import com.phonepro.security.AuthPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import java.math.BigDecimal;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SaleHardeningTest {
    SaleRepository sales = mock(SaleRepository.class);
    ProductRepository products = mock(ProductRepository.class);
    StockPhoneRepository phones = mock(StockPhoneRepository.class);
    CustomerRepository customers = mock(CustomerRepository.class);
    AuditLogRepository audit = mock(AuditLogRepository.class);
    UserRepository users = mock(UserRepository.class);
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    SaleService service = new SaleService(sales, products, phones, customers, audit, users, jdbc);
    UUID storeId = UUID.randomUUID(), userId = UUID.randomUUID(), productId = UUID.randomUUID();
    AuthPrincipal principal = new AuthPrincipal(userId, storeId, "cashier", "OWNER");
    CreateSaleDto dto; CreateSaleItemDto item; Product product;
    @BeforeEach void setup() {
        when(jdbc.update(anyString())).thenReturn(1);
        when(jdbc.queryForObject(anyString(), eq(Long.class))).thenReturn(1L);
        Store store = Store.builder().id(storeId).build();
        when(users.findById(userId)).thenReturn(Optional.of(User.builder().id(userId).store(store).active(true).build()));
        product = Product.builder().id(productId).store(store).active(true).name("Item").retailPrice(new BigDecimal("12.50")).build();
        when(products.findById(productId)).thenReturn(Optional.of(product));
        when(products.decrementAvailable(productId.toString(), storeId.toString(), 1)).thenReturn(1);
        when(sales.save(any())).thenAnswer(i -> { Sale s = i.getArgument(0); s.setId(UUID.randomUUID()); return s; });
        dto = new CreateSaleDto(); item = new CreateSaleItemDto(); item.setProductId(productId); item.setQuantity(1); dto.setItems(List.of(item));
    }
    @Test void authenticatedIdentityUsedAndStockClaimed() {
        Sale result = service.createSale(dto, principal, "127.0.0.1");
        assertEquals(userId, result.getCashierId()); assertEquals(storeId, result.getStoreId());
        assertEquals(0, result.getTotalAmount().compareTo(new BigDecimal("12.50")));
        verify(products).decrementAvailable(productId.toString(), storeId.toString(), 1);
    }
    @Test void forgedCashierAndStoreRejected() {
        dto.setCashierId(UUID.randomUUID()); assertThrows(AccessDeniedException.class, () -> service.createSale(dto, principal, ""));
        dto.setCashierId(null); dto.setStoreId(UUID.randomUUID()); assertThrows(AccessDeniedException.class, () -> service.createSale(dto, principal, ""));
        verifyNoInteractions(sales);
    }
    @Test void rejectsInvalidPriceAndNegativePayment() {
        item.setUnitPrice(new BigDecimal("1.00")); assertThrows(IllegalArgumentException.class, () -> service.createSale(dto, principal, ""));
        item.setUnitPrice(null); dto.setPaidAmount(new BigDecimal("-1.00")); assertThrows(IllegalArgumentException.class, () -> service.createSale(dto, principal, ""));
        verifyNoInteractions(sales);
    }
    @Test void insufficientStockIsRejected() {
        when(products.decrementAvailable(productId.toString(), storeId.toString(), 1)).thenReturn(0);
        assertThrows(IllegalStateException.class, () -> service.createSale(dto, principal, "")); verifyNoInteractions(sales);
    }
    @Test void phoneMustBeAvailableAndMatchProduct() {
        item.setStockPhoneId(UUID.randomUUID());
        when(phones.claimForSale(eq(item.getStockPhoneId()), eq(storeId), eq(productId), any())).thenReturn(0);
        assertThrows(IllegalStateException.class, () -> service.createSale(dto, principal, ""));
        verify(products, never()).decrementAvailable(any(), any(), anyInt());
    }
    @Test void disabledUserIsRejected() {
        when(users.findById(userId)).thenReturn(Optional.of(User.builder().id(userId).active(false).build()));
        assertThrows(AccessDeniedException.class, () -> service.createSale(dto, principal, "")); verifyNoInteractions(sales);
    }
}
