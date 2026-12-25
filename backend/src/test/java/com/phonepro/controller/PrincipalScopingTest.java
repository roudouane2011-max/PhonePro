package com.phonepro.controller;

import com.phonepro.domain.repository.CustomerRepository;
import com.phonepro.domain.repository.RepairPaymentRepository;
import com.phonepro.domain.repository.RepairTicketPartRepository;
import com.phonepro.domain.repository.RepairTicketPhotoRepository;
import com.phonepro.domain.repository.RepairTicketStatusHistoryRepository;
import com.phonepro.domain.repository.StoreRepository;
import com.phonepro.dto.CreateRepairTicketDto;
import com.phonepro.security.AuthPrincipal;
import com.phonepro.service.RepairService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Phase 0 fix 7: controllers take scoping/actor fields from the
 * authenticated principal. A client-sent foreign store id must have no
 * effect, and the customer blank search must never fall back to findAll().
 */
class PrincipalScopingTest {

    static final UUID STORE_A = UUID.fromString("a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d");
    static final UUID STORE_B = UUID.fromString("b2c3d4e5-f6a7-8b9c-0d1e-2f3a4b5c6d7e");
    static final UUID USER_A = UUID.fromString("00000000-0000-0000-0000-000000000001");

    final AuthPrincipal principal = new AuthPrincipal(USER_A, STORE_A, "admin", "OWNER");

    @Test void customerBlankSearchIsScopedToCallerStore() {
        CustomerRepository customers = mock(CustomerRepository.class);
        when(customers.findByStore_Id(eq(STORE_A), any())).thenReturn(Page.empty());
        CustomerController controller = new CustomerController(customers, mock(StoreRepository.class));

        controller.searchCustomers(principal, STORE_B, "", PageRequest.of(0, 10));

        verify(customers).findByStore_Id(eq(STORE_A), any(Pageable.class));
        verify(customers, never()).findAll(any(Pageable.class));
    }

    @Test void customerQuerySearchIsScopedToCallerStore() {
        CustomerRepository customers = mock(CustomerRepository.class);
        when(customers.searchCustomers(eq(STORE_A), eq("ali"), any())).thenReturn(Page.empty());
        CustomerController controller = new CustomerController(customers, mock(StoreRepository.class));

        controller.searchCustomers(principal, STORE_B, "ali", PageRequest.of(0, 10));

        verify(customers).searchCustomers(eq(STORE_A), eq("ali"), any(Pageable.class));
        verify(customers, never()).searchCustomers(eq(STORE_B), any(), any());
    }

    @Test void repairCreatedWithForeignStoreIdLandsInCallerStore() {
        RepairService repairs = mock(RepairService.class);
        RepairController controller = new RepairController(repairs,
                mock(RepairTicketStatusHistoryRepository.class),
                mock(RepairTicketPartRepository.class),
                mock(RepairPaymentRepository.class),
                mock(RepairTicketPhotoRepository.class));

        CreateRepairTicketDto dto = new CreateRepairTicketDto();
        dto.setStoreId(STORE_B);
        dto.setUserId(UUID.randomUUID());
        controller.createTicket(dto, principal);

        ArgumentCaptor<CreateRepairTicketDto> captor = ArgumentCaptor.forClass(CreateRepairTicketDto.class);
        verify(repairs).createTicket(captor.capture());
        assertEquals(STORE_A, captor.getValue().getStoreId());
        assertEquals(USER_A, captor.getValue().getUserId());
    }
}
