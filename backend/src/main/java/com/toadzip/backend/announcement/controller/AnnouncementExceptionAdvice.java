package com.toadzip.backend.announcement.controller;

import com.toadzip.backend.announcement.dto.response.CorrectionDraftConflictResponse;
import com.toadzip.backend.announcement.exception.AnnouncementNotFoundException;
import com.toadzip.backend.announcement.exception.CorrectionDraftConflictException;
import com.toadzip.backend.announcement.exception.CorrectionDraftTooLargeException;
import com.toadzip.backend.announcement.exception.AnnouncementImportDuplicatedException;
import com.toadzip.backend.announcement.exception.InvalidAnnouncementImportException;
import com.toadzip.backend.announcement.exception.InvalidAnnouncementCursorException;
import com.toadzip.backend.announcement.exception.InvalidAnnouncementPdfException;
import com.toadzip.backend.announcement.exception.InvalidAnnouncementRequestException;
import com.toadzip.backend.announcement.exception.InvalidRegionCodeException;
import com.toadzip.backend.announcement.exception.AnnouncementEligibilityUnavailableException;
import com.toadzip.backend.announcement.exception.PdfExtractionInProgressException;
import com.toadzip.backend.announcement.exception.PdfExtractionJobNotFoundException;
import com.toadzip.backend.global.exception.ErrorResponse;
import com.toadzip.backend.global.exception.RequestTraceIdResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class AnnouncementExceptionAdvice {

    private static final String INVALID_REQUEST = "INVALID_REQUEST";
    private static final String INVALID_REQUEST_MESSAGE = "요청 값을 확인해 주세요.";
    private static final String INVALID_CURSOR = "INVALID_CURSOR";
    private static final String INVALID_CURSOR_MESSAGE = "커서 값을 확인해 주세요.";
    private static final String INVALID_REGION_CODE = "INVALID_REGION_CODE";
    private static final String INVALID_REGION_CODE_MESSAGE = "지역 코드를 확인해 주세요.";
    private static final String ANNOUNCEMENT_NOT_FOUND = "ANNOUNCEMENT_NOT_FOUND";
    private static final String ANNOUNCEMENT_NOT_FOUND_MESSAGE = "모집 공고를 찾을 수 없습니다.";
    private static final String ANNOUNCEMENT_IMPORT_INVALID = "ANNOUNCEMENT_IMPORT_INVALID";
    private static final String ANNOUNCEMENT_IMPORT_DUPLICATED = "ANNOUNCEMENT_IMPORT_DUPLICATED";
    private static final String ANNOUNCEMENT_PDF_INVALID = "ANNOUNCEMENT_PDF_INVALID";
    private static final String PDF_EXTRACTION_IN_PROGRESS = "ANNOUNCEMENT_PDF_EXTRACTION_IN_PROGRESS";
    private static final String ELIGIBILITY_UNAVAILABLE = "ANNOUNCEMENT_ELIGIBILITY_UNAVAILABLE";
    private static final String PDF_EXTRACTION_JOB_NOT_FOUND = "ANNOUNCEMENT_PDF_EXTRACTION_JOB_NOT_FOUND";
    private static final String CORRECTION_DRAFT_CONFLICT = "ANNOUNCEMENT_CORRECTION_DRAFT_CONFLICT";
    private static final String CORRECTION_DRAFT_TOO_LARGE = "ANNOUNCEMENT_CORRECTION_DRAFT_TOO_LARGE";

    @ExceptionHandler(CorrectionDraftConflictException.class)
    public ResponseEntity<CorrectionDraftConflictResponse> handleCorrectionDraftConflict(
            CorrectionDraftConflictException exception,
            HttpServletRequest request
    ) {
        CorrectionDraftConflictResponse response = new CorrectionDraftConflictResponse(
                CORRECTION_DRAFT_CONFLICT,
                exception.getMessage(),
                traceIdOf(request),
                exception.currentRevision(),
                exception.currentUpdatedAt()
        );
        return ResponseEntity.status(HttpStatus.CONFLICT).body(response);
    }

    @ExceptionHandler(CorrectionDraftTooLargeException.class)
    public ResponseEntity<ErrorResponse> handleCorrectionDraftTooLarge(
            CorrectionDraftTooLargeException exception,
            HttpServletRequest request
    ) {
        ErrorResponse response = new ErrorResponse(
                CORRECTION_DRAFT_TOO_LARGE,
                exception.getMessage(),
                traceIdOf(request)
        );
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(response);
    }

    @ExceptionHandler(InvalidAnnouncementPdfException.class)
    public ResponseEntity<ErrorResponse> handleInvalidAnnouncementPdf(
            InvalidAnnouncementPdfException exception,
            HttpServletRequest request
    ) {
        return badRequest(ANNOUNCEMENT_PDF_INVALID, exception.getMessage(), request);
    }

    /** 화면은 이 코드를 받으면 이유를 보이고 신청자격 없이 공개할지 묻는다. */
    @ExceptionHandler(AnnouncementEligibilityUnavailableException.class)
    public ResponseEntity<ErrorResponse> handleEligibilityUnavailable(
            AnnouncementEligibilityUnavailableException exception,
            HttpServletRequest request
    ) {
        ErrorResponse response = new ErrorResponse(ELIGIBILITY_UNAVAILABLE, exception.getMessage(), traceIdOf(request));
        return ResponseEntity.status(HttpStatus.CONFLICT).body(response);
    }

    @ExceptionHandler(PdfExtractionInProgressException.class)
    public ResponseEntity<ErrorResponse> handlePdfExtractionInProgress(
            PdfExtractionInProgressException exception,
            HttpServletRequest request
    ) {
        ErrorResponse response = new ErrorResponse(
                PDF_EXTRACTION_IN_PROGRESS,
                exception.getMessage(),
                traceIdOf(request)
        );
        return ResponseEntity.status(HttpStatus.CONFLICT).body(response);
    }

    @ExceptionHandler(PdfExtractionJobNotFoundException.class)
    public ResponseEntity<ErrorResponse> handlePdfExtractionJobNotFound(
            PdfExtractionJobNotFoundException exception,
            HttpServletRequest request
    ) {
        ErrorResponse response = new ErrorResponse(
                PDF_EXTRACTION_JOB_NOT_FOUND,
                exception.getMessage(),
                traceIdOf(request)
        );
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(response);
    }

    @ExceptionHandler(InvalidAnnouncementRequestException.class)
    public ResponseEntity<ErrorResponse> handleInvalidRequest(HttpServletRequest request) {
        return badRequest(INVALID_REQUEST, INVALID_REQUEST_MESSAGE, request);
    }

    @ExceptionHandler(InvalidAnnouncementCursorException.class)
    public ResponseEntity<ErrorResponse> handleInvalidCursor(HttpServletRequest request) {
        return badRequest(INVALID_CURSOR, INVALID_CURSOR_MESSAGE, request);
    }

    @ExceptionHandler(InvalidRegionCodeException.class)
    public ResponseEntity<ErrorResponse> handleInvalidRegionCode(HttpServletRequest request) {
        return badRequest(INVALID_REGION_CODE, INVALID_REGION_CODE_MESSAGE, request);
    }

    @ExceptionHandler(AnnouncementNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleAnnouncementNotFound(HttpServletRequest request) {
        ErrorResponse response = new ErrorResponse(
                ANNOUNCEMENT_NOT_FOUND,
                ANNOUNCEMENT_NOT_FOUND_MESSAGE,
                traceIdOf(request)
        );
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(response);
    }

    @ExceptionHandler(InvalidAnnouncementImportException.class)
    public ResponseEntity<ErrorResponse> handleInvalidAnnouncementImport(
            InvalidAnnouncementImportException exception,
            HttpServletRequest request
    ) {
        return badRequest(ANNOUNCEMENT_IMPORT_INVALID, exception.getMessage(), request);
    }

    @ExceptionHandler(AnnouncementImportDuplicatedException.class)
    public ResponseEntity<ErrorResponse> handleDuplicatedAnnouncementImport(
            AnnouncementImportDuplicatedException exception,
            HttpServletRequest request
    ) {
        ErrorResponse response = new ErrorResponse(
                ANNOUNCEMENT_IMPORT_DUPLICATED,
                exception.getMessage(),
                traceIdOf(request)
        );
        return ResponseEntity.status(HttpStatus.CONFLICT).body(response);
    }

    private ResponseEntity<ErrorResponse> badRequest(
            String code,
            String message,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorResponse(code, message, traceIdOf(request)));
    }

    private String traceIdOf(HttpServletRequest request) {
        return RequestTraceIdResolver.resolve(request);
    }
}
