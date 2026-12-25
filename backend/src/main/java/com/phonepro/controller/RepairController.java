package com.phonepro.controller;

import com.phonepro.domain.model.RepairPayment;
import com.phonepro.domain.model.RepairTicket;
import com.phonepro.domain.repository.RepairPaymentRepository;
import com.phonepro.domain.repository.RepairTicketPartRepository;
import com.phonepro.domain.repository.RepairTicketPhotoRepository;
import com.phonepro.domain.repository.RepairTicketStatusHistoryRepository;
import com.phonepro.dto.CreateRepairTicketDto;
import com.phonepro.security.AuthPrincipal;
import com.phonepro.service.RepairService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/repairs")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class RepairController {

    private final RepairService repairService;
    private final RepairTicketStatusHistoryRepository historyRepository;
    private final RepairTicketPartRepository partRepository;
    private final RepairPaymentRepository paymentRepository;
    private final RepairTicketPhotoRepository photoRepository;

    // Phase 0 fix 7: scoping and actor fields come from the authenticated
    // principal, never from the client (client-sent values are accepted for
    // compatibility and overwritten/ignored).
    @PostMapping
    public ResponseEntity<RepairTicket> createTicket(
            @RequestBody CreateRepairTicketDto dto,
            @AuthenticationPrincipal AuthPrincipal principal) {
        dto.setStoreId(AuthPrincipal.requireStoreId(principal));
        dto.setUserId(AuthPrincipal.requireUserId(principal));
        return ResponseEntity.ok(repairService.createTicket(dto));
    }

    @GetMapping
    public ResponseEntity<Page<RepairTicket>> getTickets(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) UUID storeId,
            @RequestParam(required = false) String query,
            Pageable pageable) {
        return ResponseEntity.ok(repairService.searchTickets(AuthPrincipal.requireStoreId(principal), query, pageable));
    }

    @GetMapping("/kanban")
    public ResponseEntity<?> getKanbanBoard(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) UUID storeId) {
        return ResponseEntity.ok(repairService.getKanbanTickets(AuthPrincipal.requireStoreId(principal)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> getTicketDetails(@PathVariable UUID id) {
        RepairTicket ticket = repairService.getTicketById(id);
        var history = historyRepository.findByTicketIdOrderByCreatedAtDesc(id);
        var parts = partRepository.findByTicketId(id);
        var payments = paymentRepository.findByTicketId(id);
        var photos = photoRepository.findByTicketId(id);

        return ResponseEntity.ok(Map.of(
                "ticket", ticket,
                "history", history,
                "parts", parts,
                "payments", payments,
                "photos", photos
        ));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<RepairTicket> updateStatus(
            @PathVariable UUID id,
            @RequestBody Map<String, String> payload,
            @AuthenticationPrincipal AuthPrincipal principal,
            HttpServletRequest request) {
        String newStatus = payload.get("status");
        String notes = payload.getOrDefault("notes", "Changement d'état");
        UUID userId = AuthPrincipal.requireUserId(principal);

        RepairTicket updated = repairService.updateStatus(id, newStatus, notes, userId, request.getRemoteAddr());
        return ResponseEntity.ok(updated);
    }

    @PostMapping("/{id}/parts")
    public ResponseEntity<RepairTicket> addPart(
            @PathVariable UUID id,
            @RequestBody Map<String, Object> payload) {
        UUID productId = UUID.fromString((String) payload.get("productId"));
        int quantity = ((Number) payload.getOrDefault("quantity", 1)).intValue();
        return ResponseEntity.ok(repairService.addPartToTicket(id, productId, quantity));
    }

    @PostMapping("/{id}/payments")
    public ResponseEntity<RepairPayment> addPayment(
            @PathVariable UUID id,
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal AuthPrincipal principal) {
        BigDecimal amount = new BigDecimal(payload.get("amount").toString());
        String type = (String) payload.getOrDefault("paymentType", "FINAL_PAYMENT");
        String method = (String) payload.getOrDefault("paymentMethod", "CASH");
        UUID cashierId = AuthPrincipal.requireUserId(principal);
        String notes = (String) payload.get("notes");

        RepairPayment p = repairService.addPayment(id, amount, type, method, cashierId, notes);
        return ResponseEntity.ok(p);
    }

    @GetMapping("/{id}/passcode")
    public ResponseEntity<Map<String, String>> revealPasscode(
            @PathVariable UUID id,
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) UUID technicianId,
            @RequestParam(defaultValue = "Réparation de l'appareil") String reason,
            HttpServletRequest request) {
        String plaintext = repairService.revealPasscodeForTechnician(id, AuthPrincipal.requireUserId(principal), reason, request.getRemoteAddr());
        return ResponseEntity.ok(Map.of(
                "ticketId", id.toString(),
                "passcodeOrPattern", plaintext
        ));
    }

    @PostMapping(value = "/{id}/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> uploadPhoto(
            @PathVariable UUID id,
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false, defaultValue = "BEFORE_OPEN") String phase,
            @RequestParam(required = false) String notes,
            @RequestParam(required = false) UUID uploadedBy,
            @AuthenticationPrincipal AuthPrincipal principal) {
        try {
            var photo = repairService.saveTicketPhoto(id, phase, notes, AuthPrincipal.requireUserId(principal), file.getBytes(), file.getOriginalFilename());
            return ResponseEntity.ok(photo);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/photos/{photoId}/view")
    public ResponseEntity<Resource> viewPhoto(@PathVariable UUID photoId) {
        var photoOpt = photoRepository.findById(photoId);
        if (photoOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        var photo = photoOpt.get();
        File file = new File(photo.getFilePath());
        if (!file.exists()) {
            return ResponseEntity.notFound().build();
        }
        Resource res = new FileSystemResource(file);
        String contentType = "image/jpeg";
        if (file.getName().toLowerCase().endsWith(".png")) contentType = "image/png";
        else if (file.getName().toLowerCase().endsWith(".webp")) contentType = "image/webp";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, contentType)
                .body(res);
    }

    @GetMapping(value = "/{id}/receipt", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> printReceipt(@PathVariable UUID id) {
        return ResponseEntity.ok(repairService.generateIntakeReceiptHtml(id));
    }
}
