package com.toadzip.backend.global.exception;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import com.toadzip.backend.global.exception.ErrorResponse.ValidationError;

@RestControllerAdvice
public class GlobalExceptionAdvice {

    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalExceptionAdvice.class);

    private static final String VALIDATION_FAILED = "VALIDATION_FAILED";

    private static final String INVALID_REQUEST = "INVALID_REQUEST";

    private static final String METHOD_NOT_ALLOWED = "METHOD_NOT_ALLOWED";

    private static final String UNSUPPORTED_MEDIA_TYPE = "UNSUPPORTED_MEDIA_TYPE";

    private static final String RESOURCE_NOT_FOUND = "RESOURCE_NOT_FOUND";

    private static final String INTERNAL_SERVER_ERROR = "INTERNAL_SERVER_ERROR";

    private static final String ADMIN_DATA_STALE = "ADMIN_DATA_STALE";

    private final List<ConstraintViolationTranslator> constraintViolationTranslators;

    public GlobalExceptionAdvice(List<ConstraintViolationTranslator> constraintViolationTranslators) {
        this.constraintViolationTranslators = constraintViolationTranslators;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleMethodArgumentNotValid(
            MethodArgumentNotValidException exception,
            HttpServletRequest request
    ) {
        List<ValidationError> errors = exception.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(this::validationErrorOf)
                .toList();
        return validationFailed(errors, request);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ErrorResponse> handleHandlerMethodValidation(
            HandlerMethodValidationException exception,
            HttpServletRequest request
    ) {
        List<ValidationError> errors = exception.getParameterValidationResults()
                .stream()
                .flatMap(this::validationErrorsOf)
                .toList();
        return validationFailed(errors, request);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleMethodArgumentTypeMismatch(
            MethodArgumentTypeMismatchException exception,
            HttpServletRequest request
    ) {
        ValidationError error = new ValidationError(exception.getName(), "형식이 올바르지 않습니다.");
        return validationFailed(List.of(error), request);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErrorResponse> handleMissingServletRequestParameter(
            MissingServletRequestParameterException exception,
            HttpServletRequest request
    ) {
        ValidationError error = new ValidationError(exception.getParameterName(), "필수 값입니다.");
        return validationFailed(List.of(error), request);
    }

    /** 요청 DTO가 역직렬화 중에 던진 도메인 예외는 JSON 예외에 감싸여 오므로, 원인을 찾아 그 예외의 오류 코드로 응답한다. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleHttpMessageNotReadable(
            HttpMessageNotReadableException exception,
            HttpServletRequest request
    ) {
        for (Throwable cause = exception.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof BusinessException business) {
                return handleBusiness(business, request);
            }
        }
        return response(
                HttpStatus.BAD_REQUEST,
                INVALID_REQUEST,
                "요청 본문을 읽을 수 없습니다.",
                request
        );
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleHttpRequestMethodNotSupported(
            HttpRequestMethodNotSupportedException exception,
            HttpServletRequest request
    ) {
        return response(
                HttpStatus.METHOD_NOT_ALLOWED,
                METHOD_NOT_ALLOWED,
                "지원하지 않는 HTTP 메서드입니다.",
                request
        );
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleHttpMediaTypeNotSupported(
            HttpMediaTypeNotSupportedException exception,
            HttpServletRequest request
    ) {
        return response(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                UNSUPPORTED_MEDIA_TYPE,
                "지원하지 않는 미디어 타입입니다.",
                request
        );
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNoResourceFound(
            NoResourceFoundException exception,
            HttpServletRequest request
    ) {
        return response(
                HttpStatus.NOT_FOUND,
                RESOURCE_NOT_FOUND,
                "요청한 리소스를 찾을 수 없습니다.",
                request
        );
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ErrorResponse> handleBusiness(BusinessException exception, HttpServletRequest request) {
        ErrorCode errorCode = exception.errorCode();
        logExpectedException(errorCode.status(), errorCode.name(), request);
        ErrorResponse errorResponse = new ErrorResponse(errorCode.name(), exception.getMessage(),
                RequestTraceIdResolver.resolve(request), exception.errors());
        return ResponseEntity.status(errorCode.status()).headers(exception.headers()).body(errorResponse);
    }

    /**
     * 관리자 데이터를 다른 화면이 먼저 바꿨다. 다시 조회하면 풀리는 충돌이라 규칙 위반(ADMIN_DATA_CONFLICT)과 code를 나눈다.
     * code는 DataChangeErrorCode.ADMIN_DATA_STALE과 같아야 한다. 화면이 두 경로를 같은 충돌로 안내한다.
     */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> handleOptimisticLockingFailure(
            ObjectOptimisticLockingFailureException exception,
            HttpServletRequest request
    ) {
        return response(HttpStatus.CONFLICT, ADMIN_DATA_STALE, "데이터가 변경되었습니다. 새로 조회한 뒤 다시 시도해 주세요.", request);
    }

    /**
     * 교착·잠금 획득 실패로 DB가 되돌린 쓰기다. 관리자 저장은 상대 쓰기가 값을 바꿨을 수 있어 같은 충돌로 안내한다. 사용자 화면은
     * 409를 받으면 설정이 바뀐 것으로 보고 같은 요청의 재시도를 버리므로, 사용자 API는 예상하지 못한 오류로 둔다.
     */
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> handlePessimisticLockingFailure(
            PessimisticLockingFailureException exception,
            HttpServletRequest request
    ) {
        if (!request.getRequestURI().startsWith("/api/admin/")) {
            return handleUnexpectedException(exception, request);
        }
        LOGGER.warn("event=database.lock.failed method={} uri={}", request.getMethod(), request.getRequestURI(), exception);
        return response(HttpStatus.CONFLICT, ADMIN_DATA_STALE, "데이터가 변경되었습니다. 새로 조회한 뒤 다시 시도해 주세요.", request);
    }

    /**
     * 저장 전 확인을 함께 통과한 동시 요청은 DB 제약이 막는다. 그 제약을 둔 기능이 거절 사유로 바꿔 주면 그대로 답하고,
     * 어느 기능도 바꾸지 않는 제약 위반은 예상하지 못한 오류다.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDataIntegrityViolation(
            DataIntegrityViolationException exception,
            HttpServletRequest request
    ) {
        return constraintViolationTranslators.stream()
                .flatMap(translator -> translator.translate(exception).stream())
                .findFirst()
                .map(rejection -> handleBusiness(rejection, request))
                .orElseGet(() -> handleUnexpectedException(exception, request));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpectedException(
            Exception exception,
            HttpServletRequest request
    ) {
        String traceId = RequestTraceIdResolver.resolve(request);
        logUnexpectedException(exception, request);
        ErrorResponse errorResponse = new ErrorResponse(
                INTERNAL_SERVER_ERROR,
                "서버 내부 오류가 발생했습니다.",
                traceId
        );
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorResponse);
    }

    private ResponseEntity<ErrorResponse> validationFailed(
            List<ValidationError> errors,
            HttpServletRequest request
    ) {
        logExpectedException(HttpStatus.BAD_REQUEST, VALIDATION_FAILED, request);
        ErrorResponse errorResponse = new ErrorResponse(
                VALIDATION_FAILED,
                "요청값이 올바르지 않습니다.",
                RequestTraceIdResolver.resolve(request),
                errors
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorResponse);
    }

    private ResponseEntity<ErrorResponse> response(
            HttpStatus status,
            String code,
            String message,
            HttpServletRequest request
    ) {
        logExpectedException(status, code, request);
        ErrorResponse errorResponse = new ErrorResponse(code, message, RequestTraceIdResolver.resolve(request));
        return ResponseEntity.status(status).body(errorResponse);
    }

    private void logExpectedException(HttpStatus status, String code, HttpServletRequest request) {
        LOGGER.warn(
                "event=http.request.rejected result=failure errorCode={} method={} uri={} status={}",
                code,
                request.getMethod(),
                request.getRequestURI(),
                status.value()
        );
    }

    private void logUnexpectedException(Exception exception, HttpServletRequest request) {
        LOGGER.error(
                "event=http.request.failed result=failure errorCode={} method={} uri={} status={}",
                INTERNAL_SERVER_ERROR,
                request.getMethod(),
                request.getRequestURI(),
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                exception
        );
    }

    private ValidationError validationErrorOf(FieldError error) {
        if (error.isBindingFailure()) {
            return new ValidationError(error.getField(), "형식이 올바르지 않습니다.");
        }
        return new ValidationError(error.getField(), publicReason(error.getDefaultMessage()));
    }

    // 제약 붙은 파라미터와 함께 받은 @ModelAttribute·@RequestBody의 오류도 여기로 오므로, DTO 안의 필드 경로를 쓴다.
    private Stream<ValidationError> validationErrorsOf(ParameterValidationResult result) {
        if (result instanceof ParameterErrors errors) {
            return Stream.concat(
                    errors.getFieldErrors().stream().map(this::validationErrorOf),
                    errors.getGlobalErrors().stream().map(error -> new ValidationError(
                            parameterNameOf(result), publicReason(error.getDefaultMessage())))
            );
        }
        return result.getResolvableErrors().stream()
                .map(error -> new ValidationError(parameterNameOf(result), publicReason(error.getDefaultMessage())));
    }

    private String parameterNameOf(ParameterValidationResult result) {
        String parameterName = result.getMethodParameter().getParameterName();
        if (parameterName != null) {
            return parameterName;
        }
        return "arg" + result.getMethodParameter().getParameterIndex();
    }

    private String publicReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return "올바르지 않은 값입니다.";
        }
        if (reason.endsWith(".")) {
            return reason;
        }
        return reason + ".";
    }

}
