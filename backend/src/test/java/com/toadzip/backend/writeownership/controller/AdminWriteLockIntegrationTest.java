package com.toadzip.backend.writeownership.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.notification.NotificationFixtures;
import com.toadzip.backend.writeownership.repository.WriteOwnershipLock;
import jakarta.persistence.EntityManager;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * 관리자 쓰기 API는 수집·정제가 쓰기 잠금을 쥐고 있으면 핸들러 본문에서 409로 거부하고, 서비스 예외로 끝나도 잠금을 놓아야 한다.
 * 잠금은 mock이 아니라 실제 {@link WriteOwnershipLock}이다.
 */
@SpringBootTest(properties = "spring.main.web-application-type=servlet")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
// 품질 비교 원천·확인 테이블은 JPA 엔티티가 없어 테스트 스키마에 없으므로 마이그레이션으로 만든다.
@Sql("/db/migration/V20261016_01__quality_comparison_workflow.sql")
@Sql(statements = {"DROP TABLE IF EXISTS admin_comparison_checks", "DROP TABLE IF EXISTS admin_comparison_sources"},
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class AdminWriteLockIntegrationTest {

    private static final long CURRENT_VERSION = 0;
    private static final long STALE_VERSION = 99;
    private static final String TOKEN = "a".repeat(64);
    private static final Rejection CONFLICT = new Rejection(409, "ADMIN_DATA_CONFLICT");
    private static final Rejection STALE = new Rejection(409, "ADMIN_DATA_STALE");
    private static final Set<RequestMethod> WRITE_METHODS =
            Set.of(RequestMethod.POST, RequestMethod.PUT, RequestMethod.PATCH, RequestMethod.DELETE);

    /** @WriteLocked를 붙이지 않은 관리자 쓰기 핸들러와 그 이유. */
    private static final Map<String, String> NO_LOCK_REQUIRED = Map.ofEntries(
            Map.entry("AdminAnnouncementController#registerAnnouncement",
                    "새 공고 행을 만들고 고른 단지는 findByIdForUpdate로 잠근다. 정제와 같은 단지에 같은 이름 주택형을 "
                            + "함께 만드는 경쟁은 4-1 주택형 이름 불변식 회수 때 다시 본다"),
            Map.entry("AdminAnnouncementImportController#validate",
                    "읽기 검증만 하고 저장하지 않는다"),
            Map.entry("AdminAnnouncementImportController#register",
                    "새 공고 행을 만들고 고른 단지는 findByIdForUpdate로 잠근다. 정제와 같은 단지에 같은 이름 주택형을 "
                            + "함께 만드는 경쟁은 4-1 주택형 이름 불변식 회수 때 다시 본다"),
            Map.entry("AdminAuthenticationController#logout",
                    "세션 로그아웃으로 수집 데이터와 무관"),
            Map.entry("AdminFeedbackController#process",
                    "사용자 피드백 처리로 수집 데이터와 무관"),
            Map.entry("AdminHousingComplexController#registerHousingComplex",
                    "새 단지 행만 만들고 기존 수집 데이터는 고치지 않는다"),
            Map.entry("AdminUserManagementController#grantAdmin",
                    "사용자 권한 변경으로 수집 데이터와 무관"),
            Map.entry("AdminUserManagementController#revokeAdmin",
                    "사용자 권한 변경으로 수집 데이터와 무관"),
            Map.entry("AnnouncementJsonCorrectionController#preview",
                    "미리보기만 하고 저장하지 않는다"),
            Map.entry("AnnouncementPdfExtractionController#request",
                    "추출 작업 행만 만든다. 공고에 반영하는 PdfPublicationService가 쓰기 잠금을 직접 잡는다"),
            Map.entry("AnnouncementPdfExtractionController#requestAttachment",
                    "추출 작업 행만 만든다. 공고에 반영하는 PdfPublicationService가 쓰기 잠금을 직접 잡는다"),
            Map.entry("AnnouncementPdfExtractionController#cancel",
                    "추출 작업 행만 바꾼다. 공고에 반영하는 PdfPublicationService가 쓰기 잠금을 직접 잡는다"),
            Map.entry("AutoRunSettingController#change",
                    "자동 실행 운영 설정으로 수집 데이터와 무관"),
            Map.entry("CorrectionDraftController#save",
                    "보정 초안 저장으로 공고 데이터는 바꾸지 않는다"),
            Map.entry("CorrectionDraftController#delete",
                    "보정 초안 삭제로 공고 데이터는 바꾸지 않는다"),
            Map.entry("DataPipelineController#start",
                    "DataPipelineExecutionService가 실행 잠금을 직접 잡는다"),
            Map.entry("DataPipelineController#stop",
                    "수집·정제가 잠금을 쥔 실행 중에 불러야 하므로 잠그지 않고 중지 요청만 기록한다"),
            Map.entry("EligibilityRuleSetController#save",
                    "신청자격 규칙 테이블만 쓰고 공고 계보 행 잠금과 초안 FOR UPDATE·버전 확인으로 동시 수정을 막는다"),
            Map.entry("EligibilityRuleSetController#copy",
                    "신청자격 규칙 테이블만 쓰고 공고 계보 행 잠금과 초안 FOR UPDATE로 동시 수정을 막는다"),
            Map.entry("EligibilityRuleSetController#fromExtraction",
                    "추출 결과로 신청자격 규칙을 저장하고 공개할 수 있으면 공개한다. save·publish와 같은 행 잠금을 쓴다"),
            Map.entry("EligibilityRuleSetController#validate",
                    "검증만 하고 저장하지 않는다"),
            Map.entry("EligibilityRuleSetController#publish",
                    "신청자격 규칙 테이블만 쓰고 공고 계보 행을 잠근 뒤 공개 가능 여부와 초안 버전을 다시 확인한다"),
            Map.entry("LhAnnouncementCollectionController#collectCatalog",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("LhAnnouncementCollectionController#collectDetails",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("LhHousingTypeHouseholdEnrichmentController#enrichAll",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("LhHousingTypeHouseholdEnrichmentController#saveComplexLink",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("LhHousingTypeHouseholdEnrichmentController#releaseComplexLink",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("LhHousingTypeHouseholdEnrichmentController#saveTargetDecision",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("LhHousingTypeHouseholdEnrichmentController#releaseTargetDecision",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("LhLeaseCatalogCollectionController#collect",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("LocationSummaryImportController#importMatches",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("MyHomeAnnouncementCollectionController#collect",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("MyHomeComplexCollectionController#collect",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("MyHomeComplexMappingController#mapAll",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("MyHomeComplexMergeController#preview",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("MyHomeComplexMergeController#merge",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("MyHomeComplexMergeController#revert",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("MyHomeInitialRegistrationController#refresh",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("MyHomeInitialRegistrationController#supplementInformation",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("MyHomeInitialRegistrationController#supplementLocation",
                    "IngestExecutionLockInterceptor가 /api/admin/ingest/** POST에서 잠금을 잡는다"),
            Map.entry("MyHomeInitialRegistrationController#register",
                    "인터셉터가 우회하고 DataPipelineExecutionService가 실행 잠금을 직접 잡는다"),
            Map.entry("MyHomeInitialRegistrationController#retry",
                    "인터셉터가 우회하고 DataPipelineExecutionService가 실행 잠금을 직접 잡는다"),
            Map.entry("StreetViewPolicyController#update",
                    "로드뷰 운영 정책으로 수집 데이터와 무관"),
            Map.entry("SupplyCorrectionController#preview",
                    "미리보기만 하고 저장하지 않는다"),
            Map.entry("SupplyCorrectionController#complexResolutions",
                    "후보 조회만 하고 저장하지 않는다")
    );

    @Autowired private MockMvc mvc;
    @Autowired private WriteOwnershipLock lock;
    @Autowired private EntityManager entities;
    @Autowired private JdbcTemplate jdbc;
    @Autowired @Qualifier("requestMappingHandlerMapping") private RequestMappingHandlerMapping handlerMapping;

    private Ids ids;

    @BeforeEach
    void fixture() {
        var fixtures = new NotificationFixtures(entities, jdbc);
        var complex = fixtures.complex("11140", "1114010100");
        var type = HousingType.createByAdmin(complex, UUID.randomUUID().toString(), "26",
                new BigDecimal("26.4673"), null, 10);
        entities.persist(type);
        entities.flush();
        ids = new Ids(complex.getId(), type.getId(), fixtures.announcement().getId(),
                fixtures.announcement().getId(), CURRENT_VERSION);
    }

    @ParameterizedTest
    @MethodSource("writeEndpoints")
    void 수집_정제가_쓰기_잠금을_쥐면_관리자_쓰기_API는_INGEST_ALREADY_RUNNING_충돌로_거부한다(
            Function<Ids, MockHttpServletRequestBuilder> endpoint, String handler, Rejection rejection)
            throws Exception {
        String before = complexAndAnnouncementRows();

        try (var held = lock.tryAcquire().orElseThrow()) {
            mvc.perform(admin(endpoint.apply(ids)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INGEST_ALREADY_RUNNING"));
        }

        assertThat(complexAndAnnouncementRows()).as("현재 버전으로 보낸 단지·주택형·공고 변경은 반영되지 않는다")
                .isEqualTo(before);
    }

    @ParameterizedTest
    @MethodSource("writeEndpoints")
    void 서비스_예외로_끝난_관리자_쓰기_API도_쓰기_잠금을_놓는다(
            Function<Ids, MockHttpServletRequestBuilder> endpoint, String handler, Rejection rejection)
            throws Exception {
        long generation = ownershipGeneration();

        // 있는 엔티티에 낡은 버전·맞지 않는 토큰을 보내 조회를 지난 뒤 서비스가 거절하게 한다.
        mvc.perform(admin(endpoint.apply(ids.stale())))
                .andExpect(status().is(rejection.status()))
                .andExpect(jsonPath("$.code").value(rejection.code()));
        assertThat(ownershipGeneration()).as("요청이 잠금을 실제로 잡았다").isEqualTo(generation + 1);
        // 컨트롤러가 소유권 행을 고친 테스트 트랜잭션을 끝내야 다른 연결이 잠금을 다시 잡을 수 있다.
        TestTransaction.end();

        assertThat(lock.tryAcquire()).hasValueSatisfying(WriteOwnershipLock.Lease::close);
    }

    @Test
    void 요청_검증에_실패한_관리자_쓰기_API는_잠금을_잡기_전에_400으로_거부한다() throws Exception {
        String path = "/api/admin/housing-complexes/" + ids.complex() + "?version=-1";
        long generation = ownershipGeneration();

        mvc.perform(admin(request(HttpMethod.DELETE, path)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertThat(ownershipGeneration()).as("검증에 실패한 요청은 잠금을 잡지 않는다").isEqualTo(generation);

        try (var held = lock.tryAcquire().orElseThrow()) {
            mvc.perform(admin(request(HttpMethod.DELETE, path)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
    }

    @Test
    void 모든_관리자_쓰기_핸들러는_잠금_엔드포인트이거나_잠금이_필요_없는_예외로_하나만_분류된다() {
        Set<String> locked = writeEndpoints().map(arguments -> (String) arguments.get()[1])
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> writeHandlers = new TreeSet<>();
        Set<String> annotated = new TreeSet<>();
        handlerMapping.getHandlerMethods().forEach((mapping, handler) -> {
            if (handler.hasMethodAnnotation(WriteLocked.class)) {
                annotated.add(handlerName(handler));
            }
            var methods = mapping.getMethodsCondition().getMethods();
            boolean admin = mapping.getPathPatternsCondition() != null
                    && mapping.getPathPatternsCondition().getPatternValues().stream()
                            .anyMatch(path -> path.startsWith("/api/admin/"));
            if (admin && methods.stream().anyMatch(WRITE_METHODS::contains)) {
                writeHandlers.add(handlerName(handler));
            }
        });

        assertThat(locked.stream().filter(NO_LOCK_REQUIRED::containsKey))
                .as("잠금 목록과 예외 목록은 겹치면 안 된다").isEmpty();
        assertThat(writeHandlers).as("새 관리자 쓰기 API는 잠금 목록이나 예외 목록에 분류해야 한다")
                .containsExactlyInAnyOrderElementsOf(
                        Stream.concat(locked.stream(), NO_LOCK_REQUIRED.keySet().stream()).toList());
        assertThat(annotated).as("@WriteLocked를 붙인 핸들러는 잠금 목록과 같아야 한다").isEqualTo(locked);
    }

    private static String handlerName(HandlerMethod handler) {
        return ClassUtils.getUserClass(handler.getBeanType()).getSimpleName() + "#" + handler.getMethod().getName();
    }

    private static MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder builder) {
        return builder.with(user("admin").roles("ADMIN")).with(csrf());
    }

    /**
     * 현재 버전 요청이면 잠금 없이 저장됐을 단지·주택형·공고 행과 관리자 변경 이력 건수. 접수 일정 교체도 공고 행의 접수 기간과 변경
     * 이력 건수로 잡힌다. 품질 비교·공급표·JSON 보정·정정 공고 연결이 쓰는 테이블은 보지 않는다. 그 요청들은 가짜 토큰이나 맞지 않는
     * PAN이라 잠금이 없어도 서비스가 거절하므로, 거기서는 409 응답이 유일한 근거다.
     */
    private String complexAndAnnouncementRows() {
        return jdbc.queryForObject("""
                select (select coalesce(jsonb_agg(to_jsonb(c)), '[]') from housing_complexes c where id = ?)::text
                    || (select coalesce(jsonb_agg(to_jsonb(t)), '[]') from housing_types t
                        where housing_complex_id = ?)::text
                    || (select coalesce(jsonb_agg(to_jsonb(a)), '[]') from announcements a where id = ?)::text
                    || (select count(*) from admin_data_changes)::text
                """, String.class, ids.complex(), ids.complex(), ids.announcement());
    }

    /** 잠금을 잡을 때마다 1씩 오르는 소유권 세대. 잠금 연결이 따로 커밋하므로 테스트 트랜잭션에서도 보인다. */
    private long ownershipGeneration() {
        return jdbc.queryForObject(
                "select coalesce((select generation from ingest_execution_ownership where id = 1), 0)", Long.class);
    }

    /** 요청할 엔티티 ID와 요청에 실을 낙관적 잠금 버전. previousAnnouncement는 정정 공고 연결의 원공고다. */
    private record Ids(long complex, long type, long announcement, long previousAnnouncement, long version) {

        Ids stale() {
            return new Ids(complex, type, announcement, previousAnnouncement, STALE_VERSION);
        }
    }

    /** 실제 엔티티를 조회한 뒤 서비스가 거절할 때의 응답. */
    private record Rejection(int status, String code) { }

    private static Arguments endpoint(String name, String handler, HttpMethod method,
            Function<Ids, String> path, Function<Ids, String> body, Rejection rejection) {
        Function<Ids, MockHttpServletRequestBuilder> builder = ids -> {
            var request = request(method, path.apply(ids));
            if (body == null) {
                return request;
            }
            return request.contentType(MediaType.APPLICATION_JSON).content(body.apply(ids));
        };
        return Arguments.of(Named.of(name, builder), handler, rejection);
    }

    static Stream<Arguments> writeEndpoints() {
        String complexes = "/api/admin/housing-complexes/";
        String announcements = "/api/admin/announcements/";
        return Stream.of(
                // AdminHousingComplexManagementController
                endpoint("단지 수정", "AdminHousingComplexManagementController#update", HttpMethod.PUT,
                        ids -> complexes + ids.complex(),
                        ids -> complexUpdate(ids.version()),
                        CONFLICT),
                endpoint("단지 휴지통", "AdminHousingComplexManagementController#trash", HttpMethod.DELETE,
                        ids -> complexes + ids.complex() + "?version=" + ids.version(),
                        null,
                        CONFLICT),
                endpoint("주택형 추가", "AdminHousingComplexManagementController#createHousingType", HttpMethod.POST,
                        ids -> complexes + ids.complex() + "/housing-types",
                        ids -> housingType(ids.version()),
                        CONFLICT),
                endpoint("주택형 수정", "AdminHousingComplexManagementController#updateHousingType", HttpMethod.PUT,
                        ids -> complexes + ids.complex() + "/housing-types/" + ids.type(),
                        ids -> housingType(ids.version()),
                        CONFLICT),
                endpoint("주택형 휴지통", "AdminHousingComplexManagementController#trashHousingType", HttpMethod.DELETE,
                        ids -> complexes + ids.complex() + "/housing-types/" + ids.type() + "?version=" + ids.version(),
                        null,
                        CONFLICT),
                endpoint("주택형 복원", "AdminHousingComplexManagementController#restoreHousingType", HttpMethod.POST,
                        ids -> complexes + ids.complex() + "/housing-types/" + ids.type()
                                + "/restore?version=" + ids.version(),
                        null,
                        CONFLICT),
                endpoint("단지 복원", "AdminHousingComplexManagementController#restore", HttpMethod.POST,
                        ids -> complexes + ids.complex() + "/restore?version=" + ids.version(),
                        null,
                        CONFLICT),
                // AdminAnnouncementManagementController
                endpoint("공고 수정", "AdminAnnouncementManagementController#update", HttpMethod.PUT,
                        ids -> announcements + ids.announcement(),
                        ids -> announcementUpdate(ids.version()),
                        CONFLICT),
                endpoint("공고 휴지통", "AdminAnnouncementManagementController#trash", HttpMethod.DELETE,
                        ids -> announcements + ids.announcement() + "?version=" + ids.version(),
                        null,
                        CONFLICT),
                endpoint("공고 복원", "AdminAnnouncementManagementController#restore", HttpMethod.POST,
                        ids -> announcements + ids.announcement() + "/restore?version=" + ids.version(),
                        null,
                        CONFLICT),
                endpoint("공고 원천 변경 확인", "AdminAnnouncementManagementController#acknowledgeSourceReview",
                        HttpMethod.POST,
                        ids -> announcements + ids.announcement()
                                + "/source-review/acknowledge?version=" + ids.version(),
                        null,
                        CONFLICT),
                // QualityComparisonController
                endpoint("품질 비교 수정", "QualityComparisonController#update", HttpMethod.PUT,
                        ids -> comparison(ids),
                        ids -> """
                                {"target":"basic","snapshotToken":"%s","values":{},"evidenceNote":"확인"}"""
                                .formatted(TOKEN),
                        STALE),
                endpoint("품질 비교 원천 연결", "QualityComparisonController#link", HttpMethod.POST,
                        ids -> comparison(ids) + "/sources",
                        ids -> comparisonLink(),
                        STALE),
                endpoint("품질 비교 원천 연결 해제", "QualityComparisonController#unlink", HttpMethod.DELETE,
                        ids -> comparison(ids) + "/sources",
                        ids -> comparisonLink(),
                        STALE),
                endpoint("품질 비교 확인", "QualityComparisonController#check", HttpMethod.POST,
                        ids -> comparison(ids) + "/checks",
                        ids -> comparisonCheck(),
                        STALE),
                endpoint("품질 비교 단지 기존 확인", "LegacyComplexComparisonCheckController#checkComplex",
                        HttpMethod.POST,
                        ids -> comparison(ids) + "/checks/legacy",
                        ids -> comparisonCheck(),
                        STALE),
                // AdminComplexComparisonController
                endpoint("단지 비교 수정", "AdminComplexComparisonController#update", HttpMethod.PUT,
                        ids -> complexes + ids.complex() + "/verification/comparison",
                        ids -> """
                                {"snapshotToken":"%s","current":%s,"evidenceNote":"확인"}"""
                                .formatted(TOKEN, complexUpdate(ids.version())),
                        CONFLICT),
                endpoint("단지 비교 원천 연결", "AdminComplexComparisonController#link", HttpMethod.POST,
                        ids -> complexes + ids.complex() + "/verification/comparison/sources",
                        ids -> complexLink(),
                        CONFLICT),
                endpoint("단지 비교 원천 연결 해제", "AdminComplexComparisonController#unlink", HttpMethod.DELETE,
                        ids -> complexes + ids.complex() + "/verification/comparison/sources",
                        ids -> complexLink(),
                        CONFLICT),
                // ComplexVerificationController
                endpoint("단지 검토 기록", "ComplexVerificationController#review", HttpMethod.POST,
                        ids -> complexes + ids.complex() + "/verification/reviews",
                        ids -> """
                                {"version":%d,"reviewId":0,"snapshotToken":"%s","fields":["NAME"],"outcome":"VERIFIED",
                                 "evidenceNote":"확인"}""".formatted(ids.version(), TOKEN),
                        CONFLICT),
                // SupplyReviewController
                endpoint("공급 검토 기록", "SupplyReviewController#review", HttpMethod.POST,
                        ids -> announcements + ids.announcement() + "/supply-corrections/reviews",
                        ids -> """
                                {"snapshotToken":"x","target":"row:1","fields":["householdCount"],"outcome":"VERIFIED",
                                 "note":"확인","sourceUrl":"https://example.com/notice.pdf","sources":[]}""",
                        CONFLICT),
                // SupplyCorrectionController
                endpoint("공고 단지 연결 변경", "SupplyCorrectionController#linkAnnouncementComplex", HttpMethod.POST,
                        ids -> announcements + ids.announcement() + "/supply-corrections/announcement-complexes/1/link",
                        ids -> """
                                {"snapshotToken":"x","housingComplexId":1}""",
                        STALE),
                endpoint("공급표 적용", "SupplyCorrectionController#apply", HttpMethod.POST,
                        ids -> announcements + ids.announcement() + "/supply-corrections",
                        ids -> """
                                {"correction":%s,"confirmationToken":"x"}""".formatted(supplyCorrection()),
                        STALE),
                // AnnouncementJsonCorrectionController
                endpoint("JSON 보정 적용", "AnnouncementJsonCorrectionController#apply", HttpMethod.POST,
                        ids -> announcements + ids.announcement() + "/json-corrections",
                        ids -> """
                                {"request":{"snapshotToken":"x","document":%s,"fields":[],"schedules":[],
                                 "attachments":[],"correction":%s},"confirmationToken":"x"}"""
                                .formatted(importDocument(), supplyCorrection()),
                        CONFLICT),
                // VerifiedAnnouncementController
                endpoint("확인 접수 일정 교체", "VerifiedAnnouncementController#replaceSchedules", HttpMethod.PUT,
                        ids -> announcements + ids.announcement() + "/application-schedules?version=" + ids.version(),
                        ids -> """
                                {"schedules":[{"state":"CONFIRMED","startDate":"2026-09-14","endDate":"2026-09-16",
                                 "sourceUrl":"https://apply.lh.or.kr/lhapply/lhFile.do?fileid=68429633"}]}""",
                        CONFLICT),
                endpoint("LH 정정 공고 연결", "VerifiedAnnouncementController#linkRevision", HttpMethod.PUT,
                        ids -> announcements + ids.announcement() + "/revision",
                        ids -> """
                                {"previousAnnouncementId":%d,"previousPanId":"2015122300020681",
                                 "correctedPanId":"2015122300020856",
                                 "evidenceUrl":"https://apply.lh.or.kr/lhapply/lhFile.do?fileid=68429633",
                                 "reason":"공식 정정 공고문에서 원공고와 변경 내용 확인"}""".formatted(ids.previousAnnouncement()),
                        // 두 공고를 조회한 뒤 PAN이 맞지 않아 거절한다.
                        new Rejection(400, "INVALID_REQUEST")));
    }

    private static String comparison(Ids ids) {
        return "/api/admin/quality/COMPLEX/" + ids.complex() + "/comparison";
    }

    private static String complexUpdate(long version) {
        return """
                {"version":%d,"name":"수정 단지","rentalType":"NATIONAL_RENTAL","agencyCode":"LH",
                 "address":{"roadAddress":"서울특별시 중구 세종대로 110","legalDongCode":"1114010100","provinceCode":"11",
                  "cityCountyDistrictCode":"11140","latitude":37.5665,"longitude":126.978}}""".formatted(version);
    }

    private static String housingType(long version) {
        return """
                {"version":%d,"name":"36","exclusiveArea":36.5}""".formatted(version);
    }

    private static String announcementUpdate(long version) {
        return """
                {"version":%d,"name":"수정 공고","rentalType":"NATIONAL_RENTAL","recruitmentType":"NEW","agencyCode":"LH",
                 "postedDate":"2026-10-13","applicationStartDate":"2026-10-14","applicationEndDate":"2026-10-20",
                 "winnerAnnouncementDate":"2026-11-13","originalUrl":"https://example.com/notice"}"""
                .formatted(version);
    }

    private static String comparisonLink() {
        return """
                {"target":"basic","snapshotToken":"%s","category":"MYHOME_COMPLEX","sourceKey":"1:HAPPY_HOUSING",
                 "evidenceNote":"확인"}""".formatted(TOKEN);
    }

    private static String comparisonCheck() {
        return """
                {"target":"basic","snapshotToken":"%s","evidenceNote":"확인"}""".formatted(TOKEN);
    }

    private static String complexLink() {
        return """
                {"snapshotToken":"%s","category":"MYHOME_COMPLEX","sourceKey":"1:HAPPY_HOUSING","evidenceNote":"확인"}"""
                .formatted(TOKEN);
    }

    private static String supplyCorrection() {
        return """
                {"operationId":"%s","snapshotToken":"x","reason":"공식 공고문 확인",
                 "sourceUrl":"https://example.com/notice.pdf",
                 "sheet":{"housingTypes":[],"targets":[],"cells":[],"quotas":[],"leaseTerms":[]}}"""
                .formatted(UUID.randomUUID());
    }

    private static String importDocument() {
        try (var stream = new ClassPathResource("announcement/import-v1-valid.json").getInputStream()) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
