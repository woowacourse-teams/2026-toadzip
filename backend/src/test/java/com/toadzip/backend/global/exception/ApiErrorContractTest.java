package com.toadzip.backend.global.exception;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.attachment.exception.AttachmentUnavailableException;
import com.toadzip.backend.announcement.exception.AnnouncementNotFoundException;
import com.toadzip.backend.announcement.exception.InvalidAnnouncementCursorException;
import com.toadzip.backend.announcement.exception.InvalidAnnouncementRequestException;
import com.toadzip.backend.announcement.registration.exception.AnnouncementImportDuplicatedException;
import com.toadzip.backend.announcement.registration.exception.InvalidAnnouncementImportException;
import com.toadzip.backend.correction.apply.exception.AnnouncementEligibilityUnavailableException;
import com.toadzip.backend.correction.draft.exception.CorrectionDraftTooLargeException;
import com.toadzip.backend.correction.extraction.exception.InvalidAnnouncementPdfException;
import com.toadzip.backend.correction.extraction.exception.PdfExtractionInProgressException;
import com.toadzip.backend.correction.extraction.exception.PdfExtractionJobNotFoundException;
import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.datachange.exception.AdminDataStaleException;
import com.toadzip.backend.datachange.exception.AdminDataTrashedException;
import com.toadzip.backend.eligibility.exception.EligibilityConflictException;
import com.toadzip.backend.eligibility.exception.EligibilityNotFoundException;
import com.toadzip.backend.eligibility.exception.InvalidEligibilityException;
import com.toadzip.backend.feedback.exception.FeedbackTargetNotFoundException;
import com.toadzip.backend.housing.exception.AdminHousingComplexNotFoundException;
import com.toadzip.backend.housing.exception.HousingComplexNotFoundException;
import com.toadzip.backend.housing.exception.InvalidComplexCursorException;
import com.toadzip.backend.housing.exception.InvalidComplexRequestException;
import com.toadzip.backend.housing.exception.InvalidMapBoundsException;
import com.toadzip.backend.ingest.exception.DataPipelineExecutionNotFoundException;
import com.toadzip.backend.ingest.exception.IngestServiceKeyMissingException;
import com.toadzip.backend.ingest.exception.InvalidIngestRequestException;
import com.toadzip.backend.ingest.exception.RetiredIngestOperationException;
import com.toadzip.backend.ingest.failure.exception.IngestFailureReviewNotFoundException;
import com.toadzip.backend.ingest.lh.collection.repository.external.LhAnnouncementUnavailableException;
import com.toadzip.backend.interest.exception.BookmarkTargetUnavailableException;
import com.toadzip.backend.interest.exception.BookmarkUserMissingException;
import com.toadzip.backend.interest.exception.InvalidNotificationInterestException;
import com.toadzip.backend.interest.exception.NotificationInterestConflictException;
import com.toadzip.backend.interest.exception.NotificationMemberMissingException;
import com.toadzip.backend.interest.exception.NotificationSettingsConflictException;
import com.toadzip.backend.location.exception.AddressLookupException;
import com.toadzip.backend.notification.device.exception.NotificationDeviceConflictException;
import com.toadzip.backend.notification.exception.InvalidNotificationRequestException;
import com.toadzip.backend.notification.exception.NotificationNotFoundException;
import com.toadzip.backend.privacy.exception.PrivacyErrorCode;
import com.toadzip.backend.privacy.exception.PrivacyException;
import com.toadzip.backend.region.exception.InvalidRegionCodeException;
import com.toadzip.backend.search.exception.InvalidSearchRequestException;
import com.toadzip.backend.search.exception.LocationSearchUnavailableException;
import com.toadzip.backend.streetview.exception.InvalidStreetViewRequestException;
import com.toadzip.backend.streetview.exception.StreetViewCollectionException;
import com.toadzip.backend.streetview.exception.StreetViewCollectionException.Reason;
import com.toadzip.backend.streetview.exception.StreetViewPolicyUnavailableException;
import com.toadzip.backend.user.exception.AdminRoleRevokedException;
import com.toadzip.backend.user.exception.AdminUserNotFoundException;
import com.toadzip.backend.user.exception.SelfAdminRevokeException;
import com.toadzip.backend.writeownership.exception.WriteOwnershipUnavailableException;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 도메인 예외가 API 오류 응답(상태·코드·문구·헤더)으로 바뀌는 계약을 등록된 Advice 전체를 거쳐 고정한다.
 * 프론트가 상태와 code로 화면을 나누므로, 예외 처리 구조를 바꿔도 이 표는 그대로 통과해야 한다.
 */
@WebMvcTest(ApiErrorContractTest.ThrowingController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(ApiErrorContractTest.ThrowingController.class)
class ApiErrorContractTest {

    private static final String SAME_AS_EXCEPTION = null;
    private static final String VALIDATION_MESSAGE = "요청값이 올바르지 않습니다.";

    private static Supplier<RuntimeException> next;

    @Autowired
    private MockMvc mockMvc;

    static Stream<Arguments> contracts() {
        return Stream.of(
                contract(() -> new AdminDataInvalidException("값 규칙 위반"), 400, "INVALID_REQUEST", SAME_AS_EXCEPTION),
                contract(() -> new AdminDataConflictException("규칙 위반"), 409, "ADMIN_DATA_CONFLICT", SAME_AS_EXCEPTION),
                contract(() -> new AdminDataStaleException("다시 조회"), 409, "ADMIN_DATA_STALE", SAME_AS_EXCEPTION),
                contract(() -> new AdminDataTrashedException("복구 후 수정"), 409, "ADMIN_DATA_TRASHED", SAME_AS_EXCEPTION),
                contract(() -> new ObjectOptimisticLockingFailureException(String.class, 1L), 409, "ADMIN_DATA_STALE",
                        "데이터가 변경되었습니다. 새로 조회한 뒤 다시 시도해 주세요."),
                contract(AdminHousingComplexNotFoundException::new, 404, "HOUSING_COMPLEX_NOT_FOUND",
                        SAME_AS_EXCEPTION),
                contract(AdminRoleRevokedException::new, 403, "ACCESS_DENIED", SAME_AS_EXCEPTION),
                contract(AdminUserNotFoundException::new, 404, "USER_NOT_FOUND", "회원을 찾을 수 없습니다."),
                contract(() -> new AnnouncementEligibilityUnavailableException("신청자격 없음", null), 409,
                        "ANNOUNCEMENT_ELIGIBILITY_UNAVAILABLE", SAME_AS_EXCEPTION),
                contract(AnnouncementImportDuplicatedException::new, 409, "ANNOUNCEMENT_IMPORT_DUPLICATED",
                        SAME_AS_EXCEPTION),
                contract(AnnouncementNotFoundException::new, 404, "ANNOUNCEMENT_NOT_FOUND", "모집 공고를 찾을 수 없습니다."),
                contract(BookmarkTargetUnavailableException::new, 404, "BOOKMARK_TARGET_UNAVAILABLE", SAME_AS_EXCEPTION),
                contract(BookmarkUserMissingException::new, 401, "UNAUTHORIZED", SAME_AS_EXCEPTION),
                contract(CorrectionDraftTooLargeException::new, 413, "ANNOUNCEMENT_CORRECTION_DRAFT_TOO_LARGE",
                        SAME_AS_EXCEPTION),
                contract(() -> new DataPipelineExecutionNotFoundException("실행 없음"), 404,
                        "DATA_PIPELINE_EXECUTION_NOT_FOUND", SAME_AS_EXCEPTION),
                contract(EligibilityConflictException::new, 409, "BASIC_COMPARISON_CONFLICT", SAME_AS_EXCEPTION),
                contract(EligibilityNotFoundException::new, 404, "BASIC_COMPARISON_NOT_FOUND", SAME_AS_EXCEPTION),
                contract(() -> new InvalidEligibilityException("형식 오류"), 400, "BASIC_COMPARISON_INVALID",
                        SAME_AS_EXCEPTION),
                contract(HousingComplexNotFoundException::new, 404, "COMPLEX_NOT_FOUND", SAME_AS_EXCEPTION),
                contract(IngestFailureReviewNotFoundException::new, 404, "INGEST_FAILURE_REVIEW_NOT_FOUND",
                        SAME_AS_EXCEPTION),
                contract(IngestServiceKeyMissingException::new, 503, "INGEST_SERVICE_KEY_MISSING", SAME_AS_EXCEPTION),
                contract(InvalidAnnouncementCursorException::new, 400, "INVALID_CURSOR", "커서 값을 확인해 주세요."),
                contract(InvalidAnnouncementImportException::new, 400, "ANNOUNCEMENT_IMPORT_INVALID", SAME_AS_EXCEPTION),
                contract(() -> new InvalidAnnouncementPdfException("PDF 아님"), 400, "ANNOUNCEMENT_PDF_INVALID",
                        SAME_AS_EXCEPTION),
                contract(InvalidAnnouncementRequestException::new, 400, "INVALID_REQUEST", "요청 값을 확인해 주세요."),
                contract(InvalidComplexCursorException::new, 400, "INVALID_CURSOR", SAME_AS_EXCEPTION),
                contract(InvalidComplexRequestException::new, 400, "INVALID_REQUEST", SAME_AS_EXCEPTION),
                contract(() -> new InvalidIngestRequestException("수집 요청 오류"), 400, "INVALID_INGEST_REQUEST",
                        SAME_AS_EXCEPTION),
                contract(InvalidMapBoundsException::new, 400, "INVALID_MAP_BOUNDS", SAME_AS_EXCEPTION),
                contract(InvalidNotificationInterestException::new, 400, "INVALID_NOTIFICATION_INTEREST",
                        SAME_AS_EXCEPTION),
                contract(InvalidRegionCodeException::new, 400, "INVALID_REGION_CODE", SAME_AS_EXCEPTION),
                contract(() -> new InvalidSearchRequestException("검색어 오류"), 400, "INVALID_SEARCH_REQUEST",
                        SAME_AS_EXCEPTION),
                contract(() -> new AddressLookupException("주소 API 키 없음", true), 503, "ADDRESS_LOOKUP_UNAVAILABLE",
                        SAME_AS_EXCEPTION),
                contract(() -> new AddressLookupException("검색어 오류", false), 400, "INVALID_ADDRESS_KEYWORD",
                        SAME_AS_EXCEPTION),
                contract(() -> new LhAnnouncementUnavailableException("LH 응답 없음"), 503, "LH_ANNOUNCEMENT_UNAVAILABLE",
                        SAME_AS_EXCEPTION),
                contract(LocationSearchUnavailableException::new, 503, "LOCATION_SEARCH_UNAVAILABLE", SAME_AS_EXCEPTION),
                contract(NotificationInterestConflictException::new, 409, "NOTIFICATION_INTEREST_CONFLICT",
                        SAME_AS_EXCEPTION),
                contract(NotificationMemberMissingException::new, 401, "UNAUTHORIZED", SAME_AS_EXCEPTION),
                contract(NotificationSettingsConflictException::new, 409, "NOTIFICATION_SETTINGS_CONFLICT",
                        SAME_AS_EXCEPTION),
                contract(PdfExtractionInProgressException::new, 409, "ANNOUNCEMENT_PDF_EXTRACTION_IN_PROGRESS",
                        SAME_AS_EXCEPTION),
                contract(PdfExtractionJobNotFoundException::new, 404, "ANNOUNCEMENT_PDF_EXTRACTION_JOB_NOT_FOUND",
                        SAME_AS_EXCEPTION),
                contract(RetiredIngestOperationException::complexRefinement, 410, "INGEST_OPERATION_RETIRED",
                        SAME_AS_EXCEPTION),
                contract(SelfAdminRevokeException::new, 409, "SELF_ADMIN_REVOKE", SAME_AS_EXCEPTION),
                contract(StreetViewPolicyUnavailableException::new, 503, "STREET_VIEW_POLICY_UNAVAILABLE",
                        SAME_AS_EXCEPTION),
                contract(() -> new StreetViewCollectionException(Reason.PAYLOAD_TOO_LARGE), 413,
                        "STREET_VIEW_EVENT_PAYLOAD_TOO_LARGE", SAME_AS_EXCEPTION),
                contract(() -> new StreetViewCollectionException(Reason.ATTEMPT_CONFLICT), 409,
                        "STREET_VIEW_EVENT_ATTEMPT_CONFLICT", SAME_AS_EXCEPTION),
                contract(() -> new WriteOwnershipUnavailableException("수집 실행 중"), 409, "INGEST_ALREADY_RUNNING",
                        SAME_AS_EXCEPTION)
        );
    }

    static Stream<Arguments> noStoreContracts() {
        return Stream.of(
                contract(InvalidNotificationRequestException::new, 400, "INVALID_NOTIFICATION_REQUEST",
                        SAME_AS_EXCEPTION),
                contract(NotificationDeviceConflictException::new, 409, "NOTIFICATION_DEVICE_CONFLICT",
                        SAME_AS_EXCEPTION),
                contract(NotificationNotFoundException::new, 404, "NOTIFICATION_NOT_FOUND", SAME_AS_EXCEPTION),
                attachment(AttachmentUnavailableException.Reason.NOT_FOUND, 404, "ATTACHMENT_NOT_FOUND"),
                attachment(AttachmentUnavailableException.Reason.UNSUPPORTED_SOURCE, 422, "ATTACHMENT_UNSUPPORTED_SOURCE"),
                attachment(AttachmentUnavailableException.Reason.NOT_PDF, 422, "ATTACHMENT_NOT_PDF"),
                attachment(AttachmentUnavailableException.Reason.TOO_LARGE, 413, "ATTACHMENT_TOO_LARGE"),
                attachment(AttachmentUnavailableException.Reason.BUSY, 503, "ATTACHMENT_BUSY"),
                attachment(AttachmentUnavailableException.Reason.UPSTREAM_FAILURE, 502, "ATTACHMENT_UPSTREAM_FAILURE"),
                privacy(PrivacyErrorCode.INVALID_PRIVACY_CHOICE, 400),
                privacy(PrivacyErrorCode.UNAUTHORIZED, 401),
                privacy(PrivacyErrorCode.FORBIDDEN, 403),
                privacy(PrivacyErrorCode.ANALYTICS_CONSENT_REQUIRED, 403),
                privacy(PrivacyErrorCode.PRIVACY_NOTICE_NOT_FOUND, 404),
                privacy(PrivacyErrorCode.PRIVACY_COMMAND_CONFLICT, 409),
                privacy(PrivacyErrorCode.PRIVACY_CONTEXT_REQUIRED, 409),
                privacy(PrivacyErrorCode.PRIVACY_NOTICE_CHANGED, 409),
                privacy(PrivacyErrorCode.PRIVACY_REVISION_CONFLICT, 409),
                privacy(PrivacyErrorCode.PRIVACY_SUBJECT_CHANGED, 409)
        );
    }

    @ParameterizedTest(name = "{1} {2}")
    @MethodSource("contracts")
    void 도메인_예외를_정해진_상태와_코드로_응답한다(Supplier<RuntimeException> exception, int status, String code,
            String message) throws Exception {
        perform(exception, "/test/contract", status, code, message)
                .andExpect(header().doesNotExist("Cache-Control"))
                .andExpect(header().doesNotExist("Retry-After"));
    }

    @ParameterizedTest(name = "{1} {2}")
    @MethodSource("noStoreContracts")
    void 개인정보와_알림_오류는_캐시하지_않게_응답한다(Supplier<RuntimeException> exception, int status, String code,
            String message) throws Exception {
        perform(exception, "/test/contract", status, code, message)
                .andExpect(header().string("Cache-Control", containsString("no-store")));
    }

    @Test
    void 거리뷰_접수_한도와_용량_초과는_다시_시도할_시점을_알려_준다() throws Exception {
        perform(() -> new StreetViewCollectionException(Reason.RATE_LIMIT), "/test/contract", 429,
                "STREET_VIEW_EVENT_RATE_LIMITED", SAME_AS_EXCEPTION)
                .andExpect(header().string("Retry-After", "1"));
        perform(() -> new StreetViewCollectionException(Reason.CAPACITY), "/test/contract", 503,
                "STREET_VIEW_EVENT_COLLECTION_UNAVAILABLE", SAME_AS_EXCEPTION)
                .andExpect(header().string("Retry-After", "60"));
    }

    @Test
    void 피드백_대상과_거리뷰_요청_오류는_필드_오류_목록으로_응답한다() throws Exception {
        FeedbackTargetNotFoundException feedback = new FeedbackTargetNotFoundException();
        perform(() -> feedback, "/test/contract", 400, "VALIDATION_FAILED", VALIDATION_MESSAGE)
                .andExpect(jsonPath("$.errors[0].field").value("relatedId"))
                .andExpect(jsonPath("$.errors[0].reason").value("의견을 남길 공고나 단지를 찾을 수 없습니다."));
        perform(() -> new InvalidStreetViewRequestException("heading", "방향을 확인해 주세요."), "/test/contract", 400,
                "VALIDATION_FAILED", VALIDATION_MESSAGE)
                .andExpect(jsonPath("$.errors[0].field").value("heading"))
                .andExpect(jsonPath("$.errors[0].reason").value("방향을 확인해 주세요."));
    }

    @Test
    void 잘못된_인자는_도메인_기능_예외가_아니면_어느_API에서도_500으로_응답한다() throws Exception {
        perform(() -> new IllegalArgumentException("내부 오류"), "/test/contract", 500, "INTERNAL_SERVER_ERROR",
                "서버 내부 오류가 발생했습니다.");
    }

    @Test
    void 잠금_실패는_관리자_API에서만_충돌로_응답하고_사용자_API에서는_500으로_응답한다() throws Exception {
        perform(() -> new CannotAcquireLockException("교착"), "/api/admin/test/contract", 409, "ADMIN_DATA_STALE",
                "데이터가 변경되었습니다. 새로 조회한 뒤 다시 시도해 주세요.");
        perform(() -> new CannotAcquireLockException("교착"), "/test/contract", 500, "INTERNAL_SERVER_ERROR",
                "서버 내부 오류가 발생했습니다.");
    }

    private ResultActions perform(Supplier<RuntimeException> exception, String path, int status, String code,
            String message) throws Exception {
        RuntimeException thrown = exception.get();
        next = () -> thrown;
        String expectedMessage = message == null ? thrown.getMessage() : message;
        return mockMvc.perform(get(path))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.message").value(expectedMessage))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    private static Arguments contract(Supplier<RuntimeException> exception, int status, String code, String message) {
        return Arguments.of(exception, status, code, message);
    }

    private static Arguments attachment(AttachmentUnavailableException.Reason reason, int status, String code) {
        return contract(() -> new AttachmentUnavailableException(reason), status, code, "첨부파일을 불러오지 못했습니다.");
    }

    private static Arguments privacy(PrivacyErrorCode code, int status) {
        return contract(() -> new PrivacyException(code, "개인정보 요청 오류"), status, code.name(), SAME_AS_EXCEPTION);
    }

    @RestController
    static class ThrowingController {
        @GetMapping({"/test/contract", "/api/admin/test/contract"})
        void fail() {
            throw next.get();
        }
    }
}
