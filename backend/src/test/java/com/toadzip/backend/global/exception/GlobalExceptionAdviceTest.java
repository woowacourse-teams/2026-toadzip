package com.toadzip.backend.global.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(GlobalExceptionAdviceTest.TestController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({GlobalExceptionAdviceTest.TestController.class, GlobalExceptionAdviceTest.TestConstraintTranslator.class})
class GlobalExceptionAdviceTest {

    @Autowired
    private MockMvc mockMvc;

    private Logger logger;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void attachLogAppender() {
        logger = (Logger) LoggerFactory.getLogger(GlobalExceptionAdvice.class);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detachLogAppender() {
        logger.detachAppender(appender);
        appender.stop();
    }

    @Test
    void DTO의_모든_필드_검증_실패를_오류_목록으로_반환한다() throws Exception {
        mockMvc.perform(post("/test/errors")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "",
                                  "sourceUrl": ""
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("요청값이 올바르지 않습니다."))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[?(@.field == 'title')].reason").value("필수 값입니다."))
                .andExpect(jsonPath("$.errors[?(@.field == 'sourceUrl')].reason").value("필수 값입니다."));
    }

    @Test
    void ModelAttribute_변환_실패는_내부_타입_정보_없이_안전한_형식_오류로_반환한다() throws Exception {
        mockMvc.perform(get("/test/errors/binding")
                        .param("amount", "not-a-long"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("요청값이 올바르지 않습니다."))
                .andExpect(jsonPath("$.traceId").value(matchesPattern(".*\\S.*")))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("amount"))
                .andExpect(jsonPath("$.errors[0].reason").value("형식이 올바르지 않습니다."))
                .andExpect(content().string(not(containsString("java."))))
                .andExpect(content().string(not(containsString("org.springframework"))))
                .andExpect(content().string(not(containsString("com.toadzip"))))
                .andExpect(content().string(not(containsString("Failed to convert"))))
                .andExpect(content().string(not(containsString("For input string"))));
    }

    @Test
    void 읽을_수_없는_JSON은_내부_파싱_정보를_노출하지_않는다() throws Exception {
        mockMvc.perform(post("/test/errors")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("요청 본문을 읽을 수 없습니다."))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(jsonPath("$.errors").doesNotExist());
    }

    @Test
    void 지원하지_않는_HTTP_메서드는_405_오류_계약으로_반환한다() throws Exception {
        mockMvc.perform(put("/test/errors")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.message").value("지원하지 않는 HTTP 메서드입니다."))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void 지원하지_않는_미디어_타입은_415_오류_계약으로_반환한다() throws Exception {
        mockMvc.perform(post("/test/errors")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("plain text"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"))
                .andExpect(jsonPath("$.message").value("지원하지 않는 미디어 타입입니다."))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void 필수_요청_파라미터_누락을_필드_검증_오류로_반환한다() throws Exception {
        mockMvc.perform(get("/test/errors/required"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("요청값이 올바르지 않습니다."))
                .andExpect(jsonPath("$.errors[0].field").value("requiredCode"))
                .andExpect(jsonPath("$.errors[0].reason").value("필수 값입니다."));
    }

    @Test
    void 존재하지_않는_경로는_404_오류_계약으로_반환한다() throws Exception {
        mockMvc.perform(get("/test/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("요청한 리소스를 찾을 수 없습니다."))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void 예상하지_못한_오류는_내부_예외_메시지를_노출하지_않는다() throws Exception {
        mockMvc.perform(get("/test/errors/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"))
                .andExpect(jsonPath("$.message").value("서버 내부 오류가 발생했습니다."))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(content().string(not(containsString("database password"))));
    }

    @Test
    void 예상한_요청_예외는_오류코드와_함께_WARN으로_기록한다() throws Exception {
        mockMvc.perform(post("/test/errors")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid"))
                .andExpect(status().isBadRequest());

        assertThat(appender.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage())
                    .contains("event=http.request.rejected")
                    .contains("result=failure")
                    .contains("errorCode=INVALID_REQUEST")
                    .contains("method=POST")
                    .contains("uri=/test/errors")
                    .contains("status=400");
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    @Test
    void 기능이_거절_사유로_바꾼_제약_위반은_그_오류코드로_응답하고_바꾸지_않은_제약_위반은_서버_오류로_둔다() throws Exception {
        mockMvc.perform(get("/test/errors/translated-constraint"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEST_CONFLICT"))
                .andExpect(jsonPath("$.message").value("이미 처리된 요청입니다."))
                .andExpect(content().string(not(containsString("duplicate key"))));
        mockMvc.perform(get("/test/errors/other-constraint"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"))
                .andExpect(content().string(not(containsString("duplicate key"))));
    }

    @Test
    void 도메인_예외는_오류코드의_상태와_code로_응답하고_WARN으로_기록한다() throws Exception {
        mockMvc.perform(get("/test/errors/business"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEST_CONFLICT"))
                .andExpect(jsonPath("$.message").value("이미 처리된 요청입니다."));

        assertThat(appender.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage())
                    .contains("event=http.request.rejected")
                    .contains("errorCode=TEST_CONFLICT")
                    .contains("uri=/test/errors/business")
                    .contains("status=409");
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    @Test
    void 예상하지_못한_예외는_오류코드와_스택트레이스를_ERROR로_기록한다() throws Exception {
        mockMvc.perform(get("/test/errors/unexpected"))
                .andExpect(status().isInternalServerError());

        assertThat(appender.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getFormattedMessage())
                    .contains("event=http.request.failed")
                    .contains("result=failure")
                    .contains("errorCode=INTERNAL_SERVER_ERROR")
                    .contains("method=GET")
                    .contains("uri=/test/errors/unexpected")
                    .contains("status=500");
            assertThat(event.getThrowableProxy()).isNotNull();
            assertThat(event.getThrowableProxy().getClassName())
                    .isEqualTo(IllegalStateException.class.getName());
        });
    }

    @Test
    void 인증_제공자_장애는_안전한_500_오류_계약으로_반환한다() throws Exception {
        mockMvc.perform(get("/test/errors/authentication-service"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"))
                .andExpect(jsonPath("$.message").value("서버 내부 오류가 발생했습니다."))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(content().string(not(containsString("database unavailable"))));
    }
    @Test
    void 제약_파라미터와_함께_받은_ModelAttribute의_검증_실패는_DTO_필드_경로로_반환한다() throws Exception {
        mockMvc.perform(get("/test/errors/binding-with-parameter")
                        .param("size", "0")
                        .param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[?(@.field == 'size')].reason").value("1 이상이어야 합니다."))
                .andExpect(jsonPath("$.errors[?(@.field == 'page')].reason").value("0 이상이어야 합니다."));
    }

    @Test
    void 제약_파라미터와_함께_받은_ModelAttribute의_변환_실패는_내부_타입_정보_없이_반환한다() throws Exception {
        mockMvc.perform(get("/test/errors/binding-with-parameter")
                        .param("size", "not-an-int"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("size"))
                .andExpect(jsonPath("$.errors[0].reason").value("형식이 올바르지 않습니다."))
                .andExpect(content().string(not(containsString("java."))));
    }

    @RestController
    @RequestMapping("/test/errors")
    static class TestController {

        @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
        void validate(@Valid @RequestBody TestRequest request) {
        }

        @GetMapping("/required")
        void requireParameter(@RequestParam String requiredCode) {
        }

        @GetMapping("/binding")
        void bind(@Valid @ModelAttribute BindingRequest request) {
        }

        @GetMapping("/binding-with-parameter")
        void bindWithParameter(@Valid @ModelAttribute PageRequest request,
                @RequestParam(defaultValue = "0") @Min(value = 0, message = "0 이상이어야 합니다.") int page) {
        }

        @GetMapping("/business")
        void failWithBusinessRule() {
            throw new TestBusinessException();
        }

        @GetMapping("/translated-constraint")
        void failWithTranslatedConstraint() {
            throw new DataIntegrityViolationException("could not execute statement", new IllegalStateException(
                    "ERROR: duplicate key value violates unique constraint \"uk_test\""));
        }

        @GetMapping("/other-constraint")
        void failWithOtherConstraint() {
            throw new DataIntegrityViolationException("could not execute statement", new IllegalStateException(
                    "ERROR: duplicate key value violates unique constraint \"uk_other\""));
        }

        @GetMapping("/unexpected")
        void failUnexpectedly() {
            throw new IllegalStateException("database password must not be exposed");
        }

        @GetMapping("/authentication-service")
        void failAuthenticationService() {
            throw new AuthenticationServiceException("database unavailable");
        }
    }

    /** 자기 제약(uk_test) 위반만 거절 사유로 바꾸는 기능 쪽 번역기. */
    static class TestConstraintTranslator implements ConstraintViolationTranslator {
        @Override
        public Optional<BusinessException> translate(DataIntegrityViolationException violation) {
            return violation.getMostSpecificCause().getMessage().contains("\"uk_test\"")
                    ? Optional.of(new TestBusinessException()) : Optional.empty();
        }
    }

    record TestRequest(
            @NotBlank(message = "필수 값입니다.") String title,
            @NotBlank(message = "필수 값입니다.") String sourceUrl
    ) {
    }

    record BindingRequest(Long amount) {
    }

    record PageRequest(@Min(value = 1, message = "1 이상이어야 합니다.") Integer size) {
    }

    enum TestErrorCode implements ErrorCode {
        TEST_CONFLICT;

        @Override
        public HttpStatus status() {
            return HttpStatus.CONFLICT;
        }
    }

    static class TestBusinessException extends BusinessException {
        TestBusinessException() {
            super(TestErrorCode.TEST_CONFLICT, "이미 처리된 요청입니다.");
        }
    }
}
