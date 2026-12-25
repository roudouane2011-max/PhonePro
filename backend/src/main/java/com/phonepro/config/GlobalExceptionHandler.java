package com.phonepro.config;

import jakarta.persistence.EntityNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * PHASE 0 - unified error handling.
 *
 * BEFORE: every business error (throw new IllegalArgumentException(...)) became
 *         HTTP 500 with a stack trace, because there was no @ControllerAdvice and
 *         server.error.include-message=always.
 * AFTER:  clean Arabic messages + correct status codes, internals never leaked.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    public record ApiError(Instant timestamp, int status, String error,
                           String message, String path, Map<String, String> details) {
    }

    private ResponseEntity<ApiError> build(HttpStatus status, String message,
                                           HttpServletRequest req, Map<String, String> details) {
        return ResponseEntity.status(status).body(new ApiError(
                Instant.now(), status.value(), status.name(), message,
                req != null ? req.getRequestURI() : null, details));
    }

    // ---- validation ---------------------------------------------------
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> onValidation(MethodArgumentNotValidException ex,
                                                 HttpServletRequest req) {
        Map<String, String> fields = new LinkedHashMap<>();
        for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
            fields.putIfAbsent(fe.getField(), fe.getDefaultMessage());
        }
        String first = fields.values().stream().findFirst().orElse("بيانات غير صالحة");
        return build(HttpStatus.BAD_REQUEST, first, req, fields);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiError> onConstraint(ConstraintViolationException ex,
                                                 HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage(), req, null);
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class,
                       HttpMessageNotReadableException.class})
    public ResponseEntity<ApiError> onMalformedRequest(Exception ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, "الطلب غير مكتمل أو يحتوي بيانات غير صالحة.", req, null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiError> onMissingResource(NoResourceFoundException ex, HttpServletRequest req) {
        return build(HttpStatus.NOT_FOUND, "المسار المطلوب غير موجود.", req, null);
    }

    // ---- business rules ------------------------------------------------
    /** Bad input coming from the client (unknown product, missing field, ...). */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiError> onIllegalArgument(IllegalArgumentException ex,
                                                      HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, safe(ex.getMessage(), "طلب غير صالح"), req, null);
    }

    /** A valid request that breaks a business rule (no stock, blacklisted IMEI, ...). */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ApiError> onIllegalState(IllegalStateException ex,
                                                   HttpServletRequest req) {
        return build(HttpStatus.CONFLICT, safe(ex.getMessage(), "لا يمكن تنفيذ العملية"), req, null);
    }

    @ExceptionHandler(EntityNotFoundException.class)
    public ResponseEntity<ApiError> onNotFound(EntityNotFoundException ex, HttpServletRequest req) {
        return build(HttpStatus.NOT_FOUND, safe(ex.getMessage(), "العنصر المطلوب غير موجود"), req, null);
    }

    /** Unique index violation (duplicate barcode / invoice number ...). */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> onIntegrity(DataIntegrityViolationException ex,
                                                 HttpServletRequest req) {
        String raw = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : "";
        String msg = "تعارض في البيانات: القيمة مكررة أو مرتبطة بسجل آخر.";
        if (raw != null && raw.contains("invoice_number")) msg = "رقم الفاتورة مكرر، يرجى إعادة المحاولة.";
        if (raw != null && raw.contains("uq_stock_phones_imei1")) msg = "هذا الـ IMEI مسجّل بالفعل كجهاز متوفر في المخزن.";
        return build(HttpStatus.CONFLICT, msg, req, null);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiError> onUploadTooBig(MaxUploadSizeExceededException ex,
                                                   HttpServletRequest req) {
        return build(HttpStatus.PAYLOAD_TOO_LARGE, "حجم الملف أكبر من الحد المسموح.", req, null);
    }

    // ---- auth ----------------------------------------------------------
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiError> onAuthentication(AuthenticationException ex,
                                                     HttpServletRequest req) {
        return build(HttpStatus.UNAUTHORIZED, "بيانات الدخول غير صحيحة.", req, null);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> onAccessDenied(AccessDeniedException ex,
                                                   HttpServletRequest req) {
        return build(HttpStatus.FORBIDDEN, "لا تملك صلاحية لهذا الإجراء.", req, null);
    }

    // ---- fallback -------------------------------------------------------
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> onUnexpected(Exception ex, HttpServletRequest req) {
        // log the real cause server-side, never send it to the client
        org.slf4j.LoggerFactory.getLogger(GlobalExceptionHandler.class)
                .error("Unhandled exception on {} {}", req != null ? req.getMethod() : "-",
                        req != null ? req.getRequestURI() : "-", ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR,
                "حدث خطأ غير متوقع. يرجى إعادة المحاولة أو التواصل مع الدعم.", req, null);
    }

    private static String safe(String msg, String fallback) {
        return (msg == null || msg.isBlank()) ? fallback : msg;
    }
}
