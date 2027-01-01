package com.toadzip.backend.correction.extraction.service;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static com.toadzip.backend.correction.publication.service.PdfPublicationFixture.TODAY;
import static com.toadzip.backend.correction.publication.service.PdfPublicationFixture.file;
import static com.toadzip.backend.correction.publication.service.PdfPublicationFixture.pdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.domain.AttachmentType;
import com.toadzip.backend.announcement.attachment.exception.AttachmentUnavailableException;
import com.toadzip.backend.announcement.attachment.exception.AttachmentUnavailableException.Reason;
import com.toadzip.backend.announcement.attachment.repository.external.AnnouncementAttachmentClient;
import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.announcement.complex.domain.ComplexLinkMethod;
import com.toadzip.backend.announcement.complex.repository.AgencyComplexRepository;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.announcement.fixture.AnnouncementStateChanges;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.repository.AnnouncementSearchRepository;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementSchedule;
import com.toadzip.backend.announcement.schedule.domain.ScheduleType;
import com.toadzip.backend.announcement.schedule.repository.AnnouncementScheduleRepository;
import com.toadzip.backend.announcement.supply.domain.SupplyCategory;
import com.toadzip.backend.announcement.supply.domain.SupplyRowSeed;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput.PublicationMode;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionJob;
import com.toadzip.backend.correction.extraction.exception.PdfExtractionInProgressException;
import com.toadzip.backend.correction.extraction.repository.PdfExtractionJobRepository;
import com.toadzip.backend.correction.publication.controller.PdfPublicationReviewController;
import com.toadzip.backend.correction.publication.controller.PdfPublicationReviewController.ReviewPage;
import com.toadzip.backend.correction.publication.repository.PdfPublicationDecisions;
import com.toadzip.backend.correction.publication.repository.PdfPublicationDecisions.ReviewItem;
import com.toadzip.backend.correction.publication.service.PdfPublicationFixture;
import com.toadzip.backend.correction.publication.service.PdfPublicationFixture.Candidate;
import com.toadzip.backend.correction.publication.service.PdfPublicationScheduler;
import com.toadzip.backend.correction.publication.service.PdfPublicationService;
import com.toadzip.backend.eligibility.dto.EligibilityRequests.DraftFromExtraction;
import com.toadzip.backend.eligibility.dto.EligibilityResponses.ExtractionDraft;
import com.toadzip.backend.eligibility.exception.EligibilityDraftUnavailableException;
import com.toadzip.backend.eligibility.service.EligibilityExtractionDraftService;
import com.toadzip.backend.global.config.AutomationEnabledIntegrationTest;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.HousingTypeFixtures;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.housing.repository.HousingTypeRepository;
import com.toadzip.backend.location.domain.JusoAddress;
import com.toadzip.backend.location.repository.external.JusoAddressClient;
import com.toadzip.backend.notification.NotificationFixtures;
import com.toadzip.backend.writeownership.repository.WriteOwnershipLock;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import jakarta.persistence.EntityManager;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.Sql.ExecutionPhase;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@AutomationEnabledIntegrationTest
// 검수함 조회가 신청자격 공개본 테이블을 읽는다. 엔티티가 아니라 테스트 스키마에 없어 운영 마이그레이션으로 만든다.
@Sql(scripts = {"/db/migration/V20261119_03__pdf_publication_decisions.sql",
        "/db/migration/V20261110_04__basic_comparison_current_content.sql"},
        executionPhase = ExecutionPhase.BEFORE_TEST_CLASS)
@Sql(statements = {"DROP TABLE pdf_publication_decisions", "DROP INDEX ix_ai_jobs_publication_pending",
        "DROP TABLE basic_comparison_profiles", "DROP TABLE basic_comparison_rule_sets"},
        executionPhase = ExecutionPhase.AFTER_TEST_CLASS)
class PdfAutoExtractionSchedulerIntegrationTest {
    private static final Path WORKER_RESULT_EXAMPLE =
            Path.of("../ai-worker/contract/announcement-pdf-extraction/result.example.json");

    @Autowired private PdfPublicationScheduler publication;
    @Autowired private PdfPublicationService service;
    @Autowired private ObjectMapper json;
    @Autowired private PdfPublicationFixture fixture;
    @Autowired private PdfAutoExtractionScheduler scheduler;
    @Autowired private AnnouncementPdfExtractionService extractions;
    @Autowired private AnnouncementRepository announcements;
    @Autowired private AnnouncementSearchRepository search;
    @Autowired private AgencyComplexRepository agencyComplexes;
    @Autowired private JdbcClient jdbc;
    @Autowired private EntityManager entities;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private PdfPublicationReviewController reviews;
    @Autowired private AnnouncementScheduleRepository schedules;
    @Autowired private WriteOwnershipService ownership;
    @Autowired private HousingComplexRepository housingComplexes;
    @Autowired private AnnouncementAttachmentClient client;
    @Autowired private JusoAddressClient juso;
    /**
     * 신청자격 작성·공개는 운영 스키마의 JDBC 전용 테이블과 함수가 필요해 PdfEligibilityPublicationIntegrationTest가 실제로 확인한다.
     * 여기서는 공고 적용을 보므로 신청자격은 공개된 것으로 돌려준다. 이 빈은 메서드 보안 프록시라 공용 스파이로 스텁할 수 없어 이
     * 테스트만 대역으로 바꾸고 컨텍스트를 따로 띄운다.
     */
    @MockitoBean private EligibilityExtractionDraftService eligibilityDrafts;
    /** 스파이는 판정 중의 실제 DB 호출 지점에서 일시 오류나 동시 변경을 일으키는 데 쓴다. */
    @Autowired private PdfPublicationDecisions decisions;
    @Autowired private PdfExtractionJobRepository jobs;
    @Autowired private HousingTypeRepository housingTypes;
    @Autowired private WriteOwnershipLock executionLock;

    /** 첨부 서버가 돌려주는 PDF. 만들 때마다 문서 ID가 달라지므로 같은 PDF를 올리는 경우는 이 바이트를 쓴다. */
    private byte[] attachmentPdf;

    @BeforeEach
    void setUp() throws IOException {
        jdbc.sql("TRUNCATE ai_jobs, announcements CASCADE").update();
        attachmentPdf = pdf(1);
        doAnswer(invocation -> file(attachmentPdf)).when(client).read(anyString());
        doReturn(new ExtractionDraft(null, true, List.of())).when(eligibilityDrafts)
                .create(anyLong(), any(DraftFromExtraction.class), anySet());
        // 주소 검색은 되는데 그 주소가 없다는 답이다. 새 단지 등록은 NewComplexPublicationIntegrationTest가 확인한다.
        doReturn(List.of()).when(juso).search(anyString(), anyInt());
    }

    @Test
    void 마감_전에_추출한_적_없는_공고만_공고문_PDF로_서버_작업을_넣는다() {
        Announcement open = announcement(TODAY.plusDays(5));
        fixture.attach(open, "신청서 양식.pdf", AttachmentType.ETC, 0);
        fixture.attach(open, "입주자모집 안내.pdf", AttachmentType.ANNOUNCEMENT, 1);
        fixture.attach(announcement(TODAY.minusDays(10)), "공고문.pdf", AttachmentType.ANNOUNCEMENT, 0);
        Announcement confirmed = announcement(TODAY.plusDays(5));
        fixture.attach(confirmed, "공고문.pdf", AttachmentType.ANNOUNCEMENT, 0);
        stateChanges().apply(confirmed.getId(), a -> a.confirmSupply(FIXED_NOW));
        fixture.attach(announcement(TODAY.plusDays(5)), "공고문.hwp", AttachmentType.ANNOUNCEMENT, 0);
        // 매입임대는 주택목록으로 확정하므로 유료 추출을 넣지 않는다.
        Announcement purchased = announcement(TODAY.plusDays(5));
        fixture.attach(purchased, "공고문.pdf", AttachmentType.ANNOUNCEMENT, 0);
        jdbc.sql("UPDATE announcements SET supply_type = 'PURCHASED_RENTAL' WHERE id = :id")
                .param("id", purchased.getId()).update();

        scheduler.enqueueDue();

        assertThat(jobs()).singleElement().satisfies(job -> {
            assertThat(job.get("announcement_id")).isEqualTo(open.getId());
            assertThat(job.get("file_name")).isEqualTo("입주자모집 안내.pdf");
            assertThat(job.get("request_source")).isEqualTo("BATCH");
            assertThat(job.get("requested_by")).isNull();
            assertThat(job.get("status")).isEqualTo("PENDING");
        });
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            1순위 접수결과 및 2순위 접수단지.pdf | 입주자 모집공고.pdf          | ANNOUNCEMENT | 입주자 모집공고.pdf
            공고문요약.pdf                      | 최초 입주자 모집공고(안).pdf | ANNOUNCEMENT | 최초 입주자 모집공고(안).pdf
            (요약)모집공고.pdf                  | 입주자 안내.pdf              | ANNOUNCEMENT | 입주자 안내.pdf
            (요약)모집공고.pdf                  | 모집공고문.pdf               | REFERENCE    | (요약)모집공고.pdf
            """)
    void 공고문_종류가_여럿이면_이름이_모집공고인_본_공고문으로_서버_작업을_넣고_요약본은_뒤로_둔다(String first, String second,
            AttachmentType secondType, String chosen) {
        // SH는 접수결과표까지 모든 첨부가 공고문 종류로 들어온다.
        Announcement open = announcement(TODAY.plusDays(5));
        fixture.attach(open, first, AttachmentType.ANNOUNCEMENT, 0);
        fixture.attach(open, second, secondType, 1);

        scheduler.enqueueDue();

        assertThat(jobs()).singleElement().satisfies(job -> assertThat(job.get("file_name")).isEqualTo(chosen));
    }

    @Test
    void 진행_중인_서버_작업이_상한이면_더_넣지_않고_추출한_공고는_다시_넣지_않는다() {
        for (int index = 0; index < 3; index++) {
            fixture.attach(announcement(TODAY.plusDays(5)), "공고문.pdf", AttachmentType.ANNOUNCEMENT, 0);
        }

        scheduler.enqueueDue();
        scheduler.enqueueDue();

        assertThat(jobs()).hasSize(2);
        jdbc.sql("UPDATE ai_jobs SET status = 'FAILED', pdf = NULL, error_code = 'X', completed_at = now()").update();

        scheduler.enqueueDue();

        assertThat(jobs()).hasSize(3);
    }

    @Test
    void 첨부가_PDF가_아니면_작업을_넣지_않고_다음_확인에서_다시_받지_않는다() {
        doAnswer(invocation -> file("<html>error</html>".getBytes(StandardCharsets.US_ASCII)))
                .when(client).read(anyString());
        fixture.attach(announcement(TODAY.plusDays(5)), "공고문.pdf", AttachmentType.ANNOUNCEMENT, 0);

        scheduler.enqueueDue();
        scheduler.enqueueDue();

        assertThat(jobs()).isEmpty();
        verify(client, times(1)).read(anyString());
    }

    @Test
    void 건너뛸_공고가_후보_수를_다_차지해도_그보다_오래된_공고를_후보로_고른다() {
        Announcement older = announcement(TODAY.plusDays(5));
        fixture.attach(older, "공고문.pdf", AttachmentType.ANNOUNCEMENT, 0);
        Announcement skipped = announcement(TODAY.plusDays(5));
        fixture.attach(skipped, "공고문.pdf", AttachmentType.ANNOUNCEMENT, 0);

        assertThat(search.findOpenNotExtracted(TODAY, Set.of(skipped.getId()), 1)).containsExactly(older.getId());
        assertThat(search.findOpenNotExtracted(TODAY, Set.of(), 1)).containsExactly(skipped.getId());
    }

    @Test
    void 관리자가_같은_첨부를_요청하면_기다리는_서버_작업이_관리자_작업이_되어_먼저_처리된다() {
        Announcement open = announcement(TODAY.plusDays(5));
        AnnouncementAttachment notice = fixture.attach(open, "공고문.pdf", AttachmentType.ANNOUNCEMENT, 0);
        scheduler.enqueueDue();

        assertThatThrownBy(() -> extractions.requestAttachment(open.getId(), "admin", notice.getId()))
                .isInstanceOf(PdfExtractionInProgressException.class);

        assertThat(jobs()).singleElement().satisfies(job -> {
            assertThat(job.get("request_source")).isEqualTo("ADMIN");
            assertThat(job.get("requested_by")).isEqualTo("admin");
            assertThat(job.get("status")).isEqualTo("PENDING");
        });
    }

    @Test
    void 관리자가_같은_PDF를_직접_올리면_기다리는_서버_작업이_관리자_작업이_된다() {
        Announcement open = announcement(TODAY.plusDays(5));
        fixture.attach(open, "공고문.pdf", AttachmentType.ANNOUNCEMENT, 0);
        scheduler.enqueueDue();

        assertThatThrownBy(() -> extractions.request(open.getId(), "admin", "내려받은 공고문.pdf", attachmentPdf))
                .isInstanceOf(PdfExtractionInProgressException.class);

        assertThat(jobs()).singleElement().satisfies(job -> {
            assertThat(job.get("file_name")).isEqualTo("공고문.pdf");
            assertThat(job.get("request_source")).isEqualTo("ADMIN");
            assertThat(job.get("requested_by")).isEqualTo("admin");
        });
    }

    @Test
    void 관리자가_다른_PDF를_올리면_기다리는_서버_작업을_끝내고_관리자_작업을_바로_넣는다() throws IOException {
        Announcement open = announcement(TODAY.plusDays(5));
        fixture.attach(open, "공고문.pdf", AttachmentType.ANNOUNCEMENT, 0);
        scheduler.enqueueDue();
        byte[] correction = pdf(2);

        extractions.request(open.getId(), "admin", "공고문.pdf", correction);

        assertThat(jobs()).satisfiesExactly(
                batch -> {
                    assertThat(batch.get("request_source")).isEqualTo("BATCH");
                    assertThat(batch.get("status")).isEqualTo("FAILED");
                    assertThat(batch.get("error_code")).isEqualTo("REPLACED_BY_ADMIN");
                },
                admin -> {
                    assertThat(admin.get("request_source")).isEqualTo("ADMIN");
                    assertThat(admin.get("requested_by")).isEqualTo("admin");
                    assertThat(admin.get("status")).isEqualTo("PENDING");
                });
    }

    @Test
    void 관리자가_내용이_다른_첨부를_고르면_이름이_같아도_처리_중인_서버_작업을_끝내고_관리자_작업을_넣는다() throws IOException {
        Announcement open = announcement(TODAY.plusDays(5));
        fixture.attach(open, "공고문.pdf", AttachmentType.ANNOUNCEMENT, 0);
        AnnouncementAttachment correction = fixture.attach(open, "공고문.pdf", AttachmentType.ETC, 1);
        byte[] correctionBytes = pdf(3);
        doAnswer(invocation -> file(correctionBytes)).when(client).read(correction.getFileUrl());
        scheduler.enqueueDue();
        jdbc.sql("""
                UPDATE ai_jobs SET status = 'RUNNING', attempts = 1, lease_token = gen_random_uuid(),
                    lease_until = now() + interval '10 minutes', started_at = now()
                """).update();

        extractions.requestAttachment(open.getId(), "admin", correction.getId());

        assertThat(jobs()).satisfiesExactly(
                batch -> {
                    assertThat(batch.get("status")).isEqualTo("FAILED");
                    assertThat(batch.get("error_code")).isEqualTo("REPLACED_BY_ADMIN");
                    assertThat(batch.get("lease_token")).isNull();
                },
                admin -> {
                    assertThat(admin.get("request_source")).isEqualTo("ADMIN");
                    assertThat(admin.get("status")).isEqualTo("PENDING");
                });
    }

    @Test
    void 진행_중인_관리자_작업은_다른_관리자의_다른_PDF_요청이_끝내지_않는다() throws IOException {
        Announcement open = announcement(TODAY.plusDays(5));
        byte[] first = pdf(2);
        extractions.request(open.getId(), "admin-1", "공고문.pdf", first);
        byte[] second = pdf(3);

        assertThatThrownBy(() -> extractions.request(open.getId(), "admin-2", "정정 공고문.pdf", second))
                .isInstanceOf(PdfExtractionInProgressException.class);

        assertThat(jobs()).singleElement().satisfies(job -> {
            assertThat(job.get("requested_by")).isEqualTo("admin-1");
            assertThat(job.get("status")).isEqualTo("PENDING");
        });
    }

    private List<Map<String, Object>> jobs() {
        return jdbc.sql("""
                SELECT announcement_id, file_name, request_source, requested_by, status, error_code, lease_token
                FROM ai_jobs ORDER BY id
                """)
                .query().listOfRows();
    }

    @ParameterizedTest
    @ValueSource(strings = {"apply", "shadow", "changedPdf", "conflict", "published"})
    void 자동_공개와_보류는_원문과_같은_판정에만_한번_적용된다(String scenario) throws IOException {
        Candidate candidate = fixture.candidate();
        Announcement notice = candidate.notice();
        if (scenario.equals("published")) {
            jdbc.sql("UPDATE announcements SET lifecycle_state = 'CONFIRMED' WHERE id=?").param(notice.getId()).update();
        }
        ObjectNode tree = fixture.passedExtraction(candidate);
        if (scenario.equals("conflict")) {
            tree.withObject("publicationReview").withArray("reasons").add("7쪽 일정 예외");
        }
        long job = fixture.succeededJob(candidate, tree);
        if (scenario.equals("changedPdf")) {
            attachmentPdf = pdf(2);
        }
        if (scenario.equals("shadow")) {
            jdbc.sql("UPDATE ai_jobs SET input=jsonb_set(input, '{publication,mode}', '\"SHADOW\"') WHERE id=?").param(job).update();
        }

        publication.process();
        publication.process();

        var result = jdbc.sql("SELECT outcome, reason FROM pdf_publication_decisions WHERE job_id=?").param(job).query().singleRow();
        assertThat(result.get("outcome")).as("%s", result.get("reason")).isEqualTo(switch (scenario) {
            case "apply" -> "PUBLISHED";
            case "published" -> "CONFIRMED";
            case "shadow" -> "WOULD_PUBLISH";
            default -> "REVIEW";
        });
        if (scenario.equals("changedPdf")) {
            assertThat(result.get("reason")).isEqualTo("공고문 PDF 내용이 변경되었습니다.");
        }
        assertThat(published(notice)).isEqualTo(scenario.equals("apply") || scenario.equals("published"));
        assertThat(jdbc.sql("SELECT count(*) FROM notification_outbox_events WHERE announcement_id=?")
                .param(notice.getId()).query(Integer.class).single()).isEqualTo(scenario.equals("apply") ? 1 : 0);
    }

    @Test
    void 기관_서버가_잠깐_응답하지_않으면_판정을_미루고_다음_실행에서_공개한다() {
        Candidate candidate = fixture.candidate();
        long job = fixture.succeededJob(candidate, fixture.passedExtraction(candidate));
        doThrow(new AttachmentUnavailableException(Reason.UPSTREAM_FAILURE)).when(client).read(anyString());

        publication.process();

        assertThat(decisionsOf(job)).isEmpty();
        assertThat(published(candidate.notice())).isFalse();

        doAnswer(invocation -> file(attachmentPdf)).when(client).read(anyString());
        publication.process();

        assertThat(decisionsOf(job)).singleElement()
                .satisfies(decision -> assertThat(decision.get("outcome")).isEqualTo("PUBLISHED"));
        assertThat(published(candidate.notice())).isTrue();
    }

    @Test
    void 다운로드_실패가_작업_완료_후_한_시간을_넘기면_읽을_수_있는_사유로_검수에_넘긴다() {
        Candidate candidate = fixture.candidate();
        long job = fixture.succeededJob(candidate, fixture.passedExtraction(candidate));
        jdbc.sql("UPDATE ai_jobs SET completed_at = now() - interval '2 hours' WHERE id=?").param(job).update();
        doThrow(new AttachmentUnavailableException(Reason.UPSTREAM_FAILURE)).when(client).read(anyString());

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("REVIEW");
            assertThat(decision.get("reason")).isEqualTo("공고문 PDF를 다시 받지 못했습니다. 첨부를 확인하세요.");
        });
        assertThat(published(candidate.notice())).isFalse();
    }

    @Test
    void 다시_받은_첨부가_PDF가_아니면_기다리지_않고_읽을_수_있는_사유로_검수에_넘긴다() {
        Candidate candidate = fixture.candidate();
        long job = fixture.succeededJob(candidate, fixture.passedExtraction(candidate));
        doAnswer(invocation -> file("<html>error</html>".getBytes(StandardCharsets.US_ASCII)))
                .when(client).read(anyString());

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("REVIEW");
            assertThat(decision.get("reason")).isEqualTo("공고문 PDF를 다시 받지 못했습니다. 첨부를 확인하세요.");
        });
        assertThat(published(candidate.notice())).isFalse();
    }

    @Test
    void 같은_공고에_더_새로운_추출_작업이_있으면_옛_작업으로_공개하지_않는다() throws IOException {
        Candidate candidate = fixture.candidate();
        long job = fixture.succeededJob(candidate, fixture.passedExtraction(candidate));
        extractions.request(candidate.notice().getId(), "admin", "정정 공고문.pdf", pdf(2));

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("REVIEW");
            assertThat(decision.get("reason")).isEqualTo("공고·원천이 변경되었거나 이미 검토 중입니다.");
        });
        assertThat(published(candidate.notice())).isFalse();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void 정정공고도_공고문_PDF가_원문과_맞으면_자동으로_보정해_공개한다(boolean correctionNoticeAttached) {
        // 정정공고는 정정 내용을 반영한 공고문을 다시 낸다. 정정 내역 문서가 따로 붙어도 판정은 공고문 PDF로 한다(사용자 결정: "정정도 자동으로").
        Candidate candidate = fixture.candidate();
        long id = candidate.notice().getId();
        change(id, "status = 'CORRECTION'");
        if (correctionNoticeAttached) {
            fixture.attach(candidate.notice(), "정정내역.pdf", AttachmentType.CORRECTION, 1);
        }
        long job = fixture.succeededJob(candidate, fixture.passedExtraction(candidate));

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo("PUBLISHED"));
        assertThat(published(candidate.notice())).isTrue();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            existingSupplyRows   | 기존 공급표가 있어 교체·삭제 검토가 필요합니다.
            versionRaised        | 공고·원천이 변경되었거나 이미 검토 중입니다.
            adminModified        | 공고·원천이 변경되었거나 이미 검토 중입니다.
            supplyConfirmed      | 공고·원천이 변경되었거나 이미 검토 중입니다.
            adminDeleted         |
            sourceReviewRequired | 공고·원천이 변경되었거나 이미 검토 중입니다.
            cancelled            | 공고·원천이 변경되었거나 이미 검토 중입니다.
            correctionOnlyPdf    | 정정·취소 첨부를 확인하세요.
            correctionCancelled  | 정정·취소 첨부를 확인하세요.
            correctionAttached   | 정정·취소 첨부를 확인하세요.
            cancellationAttached | 정정·취소 첨부를 확인하세요.
            noticeRenamed        | 공고문 첨부가 변경되었습니다.
            applicationClosed    | 접수가 마감되었습니다.
            """)
    void 이미_값이_있거나_작업_뒤에_바뀐_공고는_보류하고_기존_값을_그대로_둔다(String scenario, String reason) {
        Candidate candidate = fixture.candidate();
        long id = candidate.notice().getId();
        if (scenario.equals("existingSupplyRows")) {
            unconfirmedSupplyRow(candidate);
        }
        ObjectNode tree = fixture.passedExtraction(candidate);
        if (scenario.equals("applicationClosed")) {
            // 공고문이 밝힌 접수 종료일이 이미 지났다. 공고 값이 아니라 공고문 값으로 마감을 본다.
            tree.withObject("data").withObject("announcement").put("applicationStartDate", TODAY.minusDays(3).toString())
                    .put("applicationEndDate", TODAY.minusDays(1).toString());
        }
        long job = fixture.succeededJob(candidate, tree);
        switch (scenario) {
            case "versionRaised" -> change(id, "version = version + 1");
            // 아래 상태들은 공고 버전을 올리지 않고 컬럼만 바꾼다. 도메인 메서드로 바꾸면 버전이 올라 versionRaised와 같은 이유로
            // 보류되므로, 보류 조건 하나하나가 따로 지켜지는지 볼 수 없다.
            case "adminModified" -> change(id, "admin_modified = true");
            case "supplyConfirmed" -> change(id, "supply_confirmed_at = now()");
            // 휴지통 공고는 지금 공고문 PDF를 다시 받는 단계에서 먼저 보류돼 그 단계의 사유가 붙는다. 이 사유는 검사 순서가 낳은
            // 부수 결과라 고정하지 않고(사유 칸을 비움) 보류·값 유지·알림 없음만 본다.
            case "adminDeleted" -> change(id, "admin_deleted = true");
            case "sourceReviewRequired" -> change(id, "source_review_required = true");
            case "cancelled" -> change(id, "status = 'CANCELLATION'");
            case "correctionOnlyPdf" -> {
                // 정정공고에 공고문 종류 PDF가 없어 정정 내역 문서를 추출한 경우다. 정정 내역만으로는 공고를 채우지 않는다.
                change(id, "status = 'CORRECTION'");
                jdbc.sql("UPDATE announcement_attachments SET file_type = 'CORRECTION' WHERE announcement_id = ?")
                        .param(id).update();
            }
            case "correctionCancelled" -> {
                change(id, "status = 'CORRECTION'");
                fixture.attach(candidate.notice(), "취소공고문.pdf", AttachmentType.CANCELLATION, 1);
            }
            case "correctionAttached" ->
                    fixture.attach(candidate.notice(), "정정공고문.pdf", AttachmentType.CORRECTION, 1);
            case "cancellationAttached" ->
                    fixture.attach(candidate.notice(), "취소공고문.pdf", AttachmentType.CANCELLATION, 1);
            // 추출한 뒤 기관이 고른 공고문 첨부의 파일을 바꿨다. 추출한 문서가 지금 공고문인지 알 수 없다.
            case "noticeRenamed" -> jdbc.sql("UPDATE announcement_attachments SET file_name = '모집공고문_변경.pdf' "
                    + "WHERE announcement_id = ?").param(id).update();
            default -> { }
        }
        Map<String, Object> before = announcementRow(id);
        List<Map<String, Object>> supplyBefore = supplyRows(id);

        publication.process();
        publication.process();

        // 사유를 고정하지 않는 행은 휴지통뿐이다. 다른 행이 사유를 빠뜨려 검증이 조용히 약해지지 않게 막는다.
        assertThat(reason == null).isEqualTo(scenario.equals("adminDeleted"));
        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("REVIEW");
            if (reason != null) {
                assertThat(decision.get("reason")).isEqualTo(reason);
            }
        });
        assertThat(published(candidate.notice())).isFalse();
        assertThat(announcementRow(id)).isEqualTo(before);
        assertThat(supplyRows(id)).isEqualTo(supplyBefore);
        assertThat(count("notification_outbox_events", id)).isZero();
    }

    @Test
    void 수집한_유형과_날짜를_작업_입력에_담고_PDF가_같은_값이면_공급표를_확정한다() {
        Candidate collected = fixture.candidate(collectedNotice(RentalType.HAPPY_HOUSING, RecruitmentType.NEW));
        long id = collected.notice().getId();
        long job = fixture.succeededJob(collected, fixture.passedExtraction(collected));
        Candidate unconfirmed = fixture.candidate();
        long unconfirmedJob = fixture.succeededJob(unconfirmed, heldExtraction(unconfirmed));

        // 워커가 읽는 모양이다: 유형은 상수 이름, 날짜는 YYYY-MM-DD, 없는 값은 null.
        assertThat(publicationInput(job)).isEqualTo(json.readTree("""
                {"attachmentId": %d, "announcementVersion": %d, "title": "수집값이 있는 공고", "mode": "APPLY",
                 "rentalType": "HAPPY_HOUSING", "recruitmentType": "NEW", "applicationStartDate": "%s",
                 "applicationEndDate": "%s", "winnerAnnouncementDate": "%s"}
                """.formatted(collected.pdf().getId(), collected.notice().getVersion(), TODAY, TODAY.plusDays(2),
                TODAY.plusDays(5))));
        JsonNode withoutValues = publicationInput(unconfirmedJob);
        assertThat(List.of("rentalType", "recruitmentType", "applicationStartDate", "applicationEndDate",
                "winnerAnnouncementDate")).allSatisfy(field -> assertThat(withoutValues.required(field).isNull())
                .as(field).isTrue());

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo("CONFIRMED"));
        Announcement notice = announcements.findById(id).orElseThrow();
        assertThat(notice.isSupplyConfirmed()).isTrue();
        assertThat(notice.getSupplyType()).isEqualTo(RentalType.HAPPY_HOUSING);
        assertThat(notice.getRecruitmentType()).isEqualTo(RecruitmentType.NEW);
        assertThat(List.of(notice.getApplicationStartDate(), notice.getApplicationEndDate(),
                notice.getWinnerAnnouncementDate())).containsExactly(TODAY, TODAY.plusDays(2), TODAY.plusDays(5));
        assertThat(supplyRows(id)).singleElement()
                .satisfies(row -> assertThat(row.get("housing_type_name")).isEqualTo("36A"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            면적만 적은 표기는 면적이 같은 주택타입 하나에 잇는다        | 26=26.34                  | 26.34=26.34             | 26
            단위가 붙은 면적 표기는 워커가 확인하지 않아 잇지 않는다      | 26=26.34                  | 26.34㎡=26.34           |
            이름이 같은 주택타입이 있으면 그것에 잇는다                  | 26.34=26.34,26=26.34      | 26.34=26.34             | 26.34
            이름은 같지만 면적이 다른 주택타입이 있으면 잇지 않는다       | 26.34=26.3,26=26.34       | 26.34=26.34             |
            같은 면적 주택타입이 둘이면 잇지 않는다                     | 26=26.34,27=26.34         | 26.34=26.34             |
            같은 면적 주택타입이 둘이고 하나를 다른 행이 이름으로 써도 잇지 않는다 | 26=26.34,26=26.5,27=26.34 | 26.34=26.34,26=26.5 |
            같은 PDF 단지의 다른 주택형이 그 면적을 쓰면 잇지 않는다      | 26=26.34                  | 26.34=26.34,26B=26.34   |
            같은 PDF 단지의 다른 주택형이 그 주택타입 이름을 쓰면 잇지 않는다 | 26=26.34,26=30         | 26.34=26.34,26=30       |
            이름이 있는 표기는 면적이 같아도 이름이 다르면 잇지 않는다    | 26=26.34                  | 26A=26.34               |
            정수만 적힌 표기는 면적으로 보지 않는다                      | 26A=26                    | 26=26                   |
            """)
    void 면적만_적힌_주택형_표기는_이름이_같은_주택타입이_없고_면적이_같은_주택타입이_하나일_때만_잇는다(String scenario,
            String complexTypes, String pdfRows, String linked) {
        Candidate candidate = fixture.candidate();
        long complexId = jdbc.sql("SELECT id FROM housing_complexes WHERE name = ?").param(candidate.complexName())
                .query(Long.class).single();
        HousingComplex complex = housingComplexes.findById(complexId).orElseThrow();
        for (String type : complexTypes.strip().split(",")) {
            String[] parts = type.split("=");
            housingTypes.saveAndFlush(HousingTypeFixtures.createFromAnnouncement(complex, UUID.randomUUID().toString(),
                    parts[0], new BigDecimal(parts[1]), null, null));
        }
        ObjectNode tree = fixture.passedExtraction(candidate);
        var rows = tree.withObject("data").withObject("supplySheet").withArray("housingTypes");
        rows.removeAll();
        int key = 0;
        for (String row : pdfRows.strip().split(",")) {
            String[] parts = row.split("=");
            rows.addObject().put("key", "h" + key++).put("name", parts[0]).put("complexName", candidate.complexName())
                    .put("exclusiveArea", new BigDecimal(parts[1]));
        }
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        boolean connected = linked != null && !linked.isBlank();
        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).as("%s", decision.get("reason"))
                    .isEqualTo(connected ? "PUBLISHED" : "REVIEW");
            if (!connected) {
                assertThat(decision.get("reason").toString()).startsWith("주택형·전용면적 연결 확인: ")
                        .endsWith(" " + pdfRows.strip().split(",")[0].split("=")[0]);
            }
        });
        assertThat(published(candidate.notice())).isEqualTo(connected);
        if (connected) {
            // 공급표 주택형 이름은 PDF 표기 그대로이고 단지 주택타입 이름은 바뀌지 않는다.
            assertThat(supplyRows(candidate.notice().getId())).first().satisfies(row ->
                    assertThat(row.get("housing_type_name")).isEqualTo(pdfRows.strip().split(",")[0].split("=")[0]));
            assertThat(jdbc.sql("""
                    SELECT t.name FROM supply_rows r JOIN housing_types t ON t.id = r.housing_type_id
                    WHERE r.announcement_id = ? ORDER BY r.id LIMIT 1
                    """).param(candidate.notice().getId()).query(String.class).single()).isEqualTo(linked);
            assertThat(jdbc.sql("SELECT count(*) FROM housing_types WHERE housing_complex_id = ?").param(complexId)
                    .query(Integer.class).single()).isEqualTo(complexTypes.split(",").length + 1);
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            개요가 하나    | PUBLISHED | 공고문 개요 이름
            개요가 없고 준비 단지가 하나 | PUBLISHED | 준비 단지 이름
            개요도 준비 단지도 없음 | REVIEW | 정본 공고 단지 이름을 알 수 없습니다.
            """)
    void 단지명이_없는_공급표는_짝_개요_이름_없으면_짝_준비_단지_이름으로_정본_공고_단지를_만들고_둘_다_없으면_보류한다(String scenario, String outcome,
            String expected) {
        Candidate candidate = fixture.candidate();
        long id = candidate.notice().getId();
        ObjectNode tree = fixture.passedExtraction(candidate);
        tree.withObject("data").withObject("supplySheet").withArray("housingTypes")
                .forEach(type -> ((ObjectNode) type).put("complexName", ""));
        var overviews = tree.withObject("data").putArray("complexes");
        if (scenario.equals("개요가 하나")) {
            overviews.addObject().put("sourceComplexName", "공고문 개요 이름").put("address", candidate.address())
                    .put("totalHouseholdCount", 88);
        }
        if (scenario.equals("개요가 없고 준비 단지가 하나")) {
            agencyComplexes.saveAndFlush(AgencyComplex.observe(candidate.notice(), "준비 단지 이름", candidate.address(), 55));
        }
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo(outcome);
            if (outcome.equals("REVIEW")) {
                assertThat(decision.get("reason").toString()).startsWith(expected);
            }
        });
        List<String> made = jdbc.sql("SELECT source_complex_name FROM announcement_complexes WHERE announcement_id = ?")
                .param(id).query(String.class).list();
        assertThat(made).isEqualTo(outcome.equals("PUBLISHED") ? List.of(expected) : List.of());
        assertThat(published(candidate.notice())).isEqualTo(outcome.equals("PUBLISHED"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            false | false
            false | true
            true  | true
            """)
    void 준비_단지와_같은_주소의_기존_단지가_하나면_이름이_달라도_그_단지에_잇고_준비_단지가_그_단지에_이어졌고_관리자가_고치지_않았으면_준비_단지명으로_바꾼다(
            boolean adminModified, boolean agencyLinked) {
        Candidate candidate = fixture.candidate();
        String road = uniqueRoad();
        String announced = "공고 단지 " + road;
        HousingComplex existing = complexAt("옛 단지 이름", "서울특별시 중구 " + road + " 7", "HAPPY_HOUSING");
        if (adminModified) {
            jdbc.sql("UPDATE housing_complexes SET admin_modified = true WHERE id = ?").param(existing.getId()).update();
        }
        // 기관 원천(공고 상세)이 주소와 함께 알려 준 준비 단지. 시도 표기와 괄호 동 이름이 달라도 같은 곳이다.
        // 이름의 근거는 그 단지에 이어진 준비 단지뿐이므로, 이어지지 않았으면 같은 곳이어서 잇더라도 이름은 바꾸지 않는다.
        AgencyComplex agency = AgencyComplex.observe(candidate.notice(), announced,
                "서울 중구 " + road + " 7(태평로1가)", null);
        if (agencyLinked) {
            agency.linkBySource(existing, ComplexLinkMethod.AUTO, "refiner", Instant.now());
        }
        agencyComplexes.saveAndFlush(agency);
        long job = fixture.succeededJob(candidate, extractionFor(candidate, announced, null));

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo("PUBLISHED"));
        assertThat(linkedComplexIds(candidate.notice().getId())).containsExactly(existing.getId());
        boolean renamed = agencyLinked && !adminModified;
        assertThat(complexName(existing.getId())).isEqualTo(renamed ? announced : "옛 단지 이름");
        List<Map<String, Object>> renames = jdbc.sql("""
                SELECT actor, before_value, after_value FROM admin_data_changes
                WHERE resource_type = 'COMPLEX' AND resource_id = ? AND action = 'RENAME_FROM_ANNOUNCEMENT'
                """).param(existing.getId()).query().listOfRows();
        if (!renamed) {
            assertThat(renames).isEmpty();
        } else {
            assertThat(renames).singleElement().satisfies(change -> {
                assertThat(change.get("actor")).isEqualTo(PdfPublicationScheduler.ACTOR);
                assertThat(json.readTree((String) change.get("before_value")).get("name").asString())
                        .isEqualTo("옛 단지 이름");
                assertThat(json.readTree((String) change.get("after_value")).get("name").asString())
                        .isEqualTo(announced);
            });
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"SH", "GH"})
    void SH_GH_공고도_LH와_같은_기준으로_같은_주소의_단지가_하나면_잇고_공개한다(String agency) {
        Candidate candidate = fixture.candidate(AnnouncementFixture.unconfirmed(agency + ":" + UUID.randomUUID(),
                "자동 공개 공고", AgencyCode.valueOf(agency), TODAY, "https://example.com/notice"));
        String road = uniqueRoad();
        HousingComplex nearby = complexAt("같은 곳 단지", "서울특별시 중구 " + road + " 7", "HAPPY_HOUSING");
        agencyComplexes.saveAndFlush(AgencyComplex.observe(candidate.notice(), candidate.complexName(),
                "서울특별시 중구 " + road + " 7", null));
        long job = fixture.succeededJob(candidate, extractionFor(candidate, candidate.complexName(), null));

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo("PUBLISHED"));
        assertThat(published(candidate.notice())).isTrue();
        assertThat(linkedComplexIds(candidate.notice().getId())).containsExactly(nearby.getId());
        // 공개하면 신규 공고 알림이 한 번 나간다. 되돌릴 수 없는 효과라 기관이 늘어난 경로에서도 건수를 고정한다.
        assertThat(count("notification_outbox_events", candidate.notice().getId())).isOne();
    }

    @ParameterizedTest
    @ValueSource(strings = {"lhOtherNotice", "lhSummary", "lhOtherKind", "shOtherNotice"})
    void LH_공고에_요약본이_아닌_공고문_PDF가_여럿이면_고른_공고문에_없는_단지가_빠지지_않게_자동_공개를_보류한다(String scenario) {
        Candidate candidate = scenario.startsWith("sh")
                ? fixture.candidate(AnnouncementFixture.unconfirmed("SH:" + UUID.randomUUID(), "자동 공개 공고",
                        AgencyCode.SH, TODAY, "https://example.com/notice"))
                : fixture.candidate();
        switch (scenario) {
            case "lhSummary" -> fixture.attach(candidate.notice(), "(요약)모집공고.pdf", AttachmentType.ANNOUNCEMENT, 1);
            case "lhOtherKind" -> fixture.attach(candidate.notice(), "B블록 모집공고문.pdf", AttachmentType.REFERENCE, 1);
            default -> fixture.attach(candidate.notice(), "B블록 모집공고문.pdf", AttachmentType.ANNOUNCEMENT, 1);
        }
        long job = fixture.succeededJob(candidate, scenario.startsWith("sh")
                ? extractionFor(candidate, candidate.complexName(), "서울특별시 중구 " + uniqueRoad() + " 3")
                : fixture.passedExtraction(candidate));

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            switch (scenario) {
                case "lhOtherNotice" -> {
                    assertThat(decision.get("outcome")).isEqualTo("REVIEW");
                    assertThat(decision.get("reason")).isEqualTo("공고문 PDF가 여럿입니다. 고른 공고문에 없는 단지가 있는지 확인하세요.");
                }
                // SH·GH는 모든 첨부가 공고문 종류라 여기서 막지 않고, 단지를 찾지 못한 사유로 보류한다.
                case "shOtherNotice" -> {
                    assertThat(decision.get("outcome")).isEqualTo("REVIEW");
                    assertThat(decision.get("reason"))
                            .isEqualTo(candidate.complexName() + ": 등록된 단지를 찾지 못했고, 이름이 같은 단지('"
                            + candidate.complexName() + "', 행복주택)가 있어 자동으로 등록하지 않았습니다.");
                }
                default -> assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo("PUBLISHED");
            }
        });
        assertThat(published(candidate.notice())).isEqualTo(scenario.equals("lhSummary") || scenario.equals("lhOtherKind"));
    }

    @Test
    void SH_공고도_단지를_찾지_못하면_LH와_같이_찾지_못한_단지와_사유를_적고_보류한다() {
        Candidate candidate = fixture.candidate(AnnouncementFixture.unconfirmed("SH:" + UUID.randomUUID(), "자동 공개 공고",
                AgencyCode.SH, TODAY, "https://example.com/notice"));
        long job = fixture.succeededJob(candidate,
                extractionFor(candidate, candidate.complexName(), "서울특별시 중구 " + uniqueRoad() + " 3"));
        long id = candidate.notice().getId();
        Map<String, Object> before = announcementRow(id);

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("REVIEW");
            assertThat(decision.get("reason"))
                    .isEqualTo(candidate.complexName() + ": 등록된 단지를 찾지 못했고, 이름이 같은 단지('"
                            + candidate.complexName() + "', 행복주택)가 있어 자동으로 등록하지 않았습니다.");
        });
        assertThat(published(candidate.notice())).isFalse();
        assertThat(announcementRow(id)).isEqualTo(before);
        assertThat(count("notification_outbox_events", id)).isZero();
    }

    @Test
    void GH_다단지_공고는_정해지지_않은_단지만_사유에_적고_보류한다() {
        Candidate candidate = fixture.candidate(AnnouncementFixture.unconfirmed("GH:" + UUID.randomUUID(), "자동 공개 공고",
                AgencyCode.GH, TODAY, "https://example.com/notice"));
        String road = uniqueRoad();
        complexAt("같은 곳 단지", "서울특별시 중구 " + road + " 1", "HAPPY_HOUSING");
        ObjectNode tree = fixture.passedExtraction(candidate);
        var data = tree.withObject("data");
        var rows = data.withObject("supplySheet").withArray("housingTypes");
        ((ObjectNode) rows.get(0)).put("complexName", "공고문 가").put("exclusiveArea", 36);
        var cell = Map.of("housingType", "h1", "target", "t0");
        rows.addObject().put("key", "h1").put("name", "36A").put("complexName", "공고문 나").put("exclusiveArea", 36);
        data.withObject("supplySheet").withArray("cells").add(json.valueToTree(cell));
        data.withObject("supplySheet").withArray("quotas").addObject().put("count", 3).put("kind", "WINNER")
                .putArray("members").add(json.valueToTree(cell));
        var overviews = data.putArray("complexes");
        overviews.addObject().put("sourceComplexName", "공고문 가").put("address", "서울 중구 " + road + " 1");
        overviews.addObject().put("sourceComplexName", "공고문 나").put("address", "서울 중구 " + road + " 3");
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("REVIEW");
            assertThat(decision.get("reason")).isEqualTo("공고문 나: 등록된 단지를 찾지 못했고, 주소 검색에 같은 주소가 없어 자동으로 등록하지 않았습니다.");
        });
        assertThat(published(candidate.notice())).isFalse();
    }

    @Test
    void 공고_단지가_없어도_공고문_개요_주소와_같은_곳의_단지에_잇고_공급표_단지명으로는_이름을_바꾸지_않는다() {
        Candidate candidate = fixture.candidate();
        String road = uniqueRoad();
        HousingComplex existing = complexAt("증평송산 휴먼시아5단지", "충청북도 증평군 증평읍 " + road + " 30", "HAPPY_HOUSING");
        long job = fixture.succeededJob(candidate,
                extractionFor(candidate, "증평송산5", "충북 증평군 증평읍 " + road + " 30"));

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo("PUBLISHED"));
        assertThat(linkedComplexIds(candidate.notice().getId())).containsExactly(existing.getId());
        assertThat(complexName(existing.getId())).isEqualTo("증평송산 휴먼시아5단지");
    }

    @Test
    void 같은_주소의_단지가_여럿이면_그중_기관과_단지명이_같은_하나에_잇는다() {
        Candidate candidate = fixture.candidate();
        String road = uniqueRoad();
        String announced = "공고 단지 " + road;
        String address = "서울특별시 중구 " + road + " 7";
        complexAt("같은 곳 다른 단지", address, "HAPPY_HOUSING");
        HousingComplex named = complexAt(announced, address, "HAPPY_HOUSING");
        agencyComplexes.saveAndFlush(AgencyComplex.observe(candidate.notice(), announced, address, null));
        long job = fixture.succeededJob(candidate, extractionFor(candidate, announced, null));

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo("PUBLISHED"));
        assertThat(linkedComplexIds(candidate.notice().getId())).containsExactly(named.getId());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            두 단지     | 같은 주소의 단지가 여러 곳입니다. 단지를 확인하세요.
            동 단위     | 단지 주소로 찾아보지 못했습니다. 번지가 없거나 주소 검색을 쓸 수 없었습니다. 이름으로 찾으세요.
            다른 유형   | 등록된 단지를 찾지 못했고, 주소 검색에 같은 주소가 없어 자동으로 등록하지 않았습니다.
            주소 불일치 | 공고문 주소와 기관 주소가 서로 다른 단지를 가리킵니다. 단지를 확인하세요.
            """)
    void 같은_주소_후보가_하나로_정해지지_않거나_찾지_못하거나_두_주소가_다른_단지를_가리키면_잇지_않고_검수로_남긴다(
            String scenario, String reason) {
        Candidate candidate = fixture.candidate();
        String road = uniqueRoad();
        String announced = "공고 단지 " + road;
        String address = scenario.equals("동 단위") ? "인천광역시 미추홀구 학익동" : "서울특별시 중구 " + road + " 7";
        List<HousingComplex> made = new ArrayList<>(List.of(complexAt("옛 단지 이름", address,
                scenario.equals("다른 유형") ? "NATIONAL_RENTAL" : "HAPPY_HOUSING")));
        String overview = null;
        switch (scenario) {
            case "두 단지" -> made.add(complexAt("같은 곳 다른 단지", address, "HAPPY_HOUSING"));
            case "주소 불일치" -> {
                overview = "서울특별시 중구 " + road + " 9";
                made.add(complexAt("옆 건물 단지", overview, "HAPPY_HOUSING"));
            }
            default -> { }
        }
        agencyComplexes.saveAndFlush(AgencyComplex.observe(candidate.notice(), announced, address, null));
        long job = fixture.succeededJob(candidate, extractionFor(candidate, announced, overview));

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("REVIEW");
            assertThat(decision.get("reason")).isEqualTo(announced + ": " + reason);
        });
        assertThat(published(candidate.notice())).isFalse();
        assertThat(linkedComplexIds(candidate.notice().getId())).isEmpty();
        assertThat(made).allSatisfy(complex -> assertThat(complexName(complex.getId())).isEqualTo(complex.getName()));
    }

    @Test
    void 공고문_단지명이_기관_단지명과_다르고_이름이_같은_단지가_다른_곳에_있어도_이름이_아니라_주소로_잇는다() {
        Candidate candidate = fixture.candidate();
        String road = uniqueRoad();
        String announced = "공고문 표기 " + road;
        HousingComplex atAddress = complexAt("등록된 이름", "서울특별시 중구 " + road + " 7", "HAPPY_HOUSING");
        complexAt(announced, "서울특별시 중구 " + road + " 99", "HAPPY_HOUSING");
        long job = fixture.succeededJob(candidate, extractionFor(candidate, announced, "서울 중구 " + road + " 7"));

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo("PUBLISHED"));
        assertThat(linkedComplexIds(candidate.notice().getId())).containsExactly(atAddress.getId());
    }

    @Test
    void 다단지_공고의_공고문_단지명이_기관_단지명과_달라도_주소로_잇고_기관_단지가_공급표에_안_쓰여도_보류하지_않는다() {
        Candidate candidate = fixture.candidate();
        String road = uniqueRoad();
        HousingComplex first = complexAt("등록된 이름 가", "서울특별시 중구 " + road + " 1", "HAPPY_HOUSING");
        HousingComplex second = complexAt("등록된 이름 나", "서울특별시 중구 " + road + " 3", "HAPPY_HOUSING");
        // 기관이 알려 준 준비 단지는 셋인데 공급표에는 둘만 있고, 이름은 기관 단지명과 모두 다르다.
        agencyComplexes.saveAndFlush(AgencyComplex.observe(candidate.notice(), "기관 가", "서울특별시 중구 " + road + " 1", null));
        agencyComplexes.saveAndFlush(AgencyComplex.observe(candidate.notice(), "기관 나", "서울특별시 중구 " + road + " 3", null));
        agencyComplexes.saveAndFlush(AgencyComplex.observe(candidate.notice(), "기관 다", "서울특별시 중구 " + road + " 5", null));
        ObjectNode tree = fixture.passedExtraction(candidate);
        var data = tree.withObject("data");
        var rows = data.withObject("supplySheet").withArray("housingTypes");
        ((ObjectNode) rows.get(0)).put("complexName", "공고문 가").put("exclusiveArea", 36);
        var cell = Map.of("housingType", "h1", "target", "t0");
        rows.addObject().put("key", "h1").put("name", "36A").put("complexName", "공고문 나").put("exclusiveArea", 36);
        data.withObject("supplySheet").withArray("cells").add(json.valueToTree(cell));
        data.withObject("supplySheet").withArray("quotas").addObject().put("count", 3).put("kind", "WINNER")
                .putArray("members").add(json.valueToTree(cell));
        var overviews = data.putArray("complexes");
        overviews.addObject().put("sourceComplexName", "공고문 가").put("address", "서울 중구 " + road + " 1")
                .put("totalHouseholdCount", 100);
        overviews.addObject().put("sourceComplexName", "공고문 나").put("address", "서울 중구 " + road + " 3")
                .put("totalHouseholdCount", 200);
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo("PUBLISHED"));
        assertThat(jdbc.sql("""
                SELECT source_complex_name || ':' || housing_complex_id || ':' || road_address || ':' || total_household_count
                FROM announcement_complexes WHERE announcement_id = ? ORDER BY source_complex_name
                """).param(candidate.notice().getId()).query(String.class).list()).containsExactly(
                        "공고문 가:" + first.getId() + ":서울 중구 " + road + " 1:100",
                        "공고문 나:" + second.getId() + ":서울 중구 " + road + " 3:200");
    }

    @Test
    void 주소가_있는_개요_단지가_공급표에_없으면_보류한다() {
        Candidate candidate = fixture.candidate();
        ObjectNode tree = fixture.passedExtraction(candidate);
        tree.withObject("data").withArray("complexes").addObject().put("sourceComplexName", "공급표에 없는 단지")
                .put("address", "서울특별시 중구 " + uniqueRoad() + " 5").putNull("totalHouseholdCount");
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("REVIEW");
            assertThat(decision.get("reason")).isEqualTo("공고문에는 있는데 공급표에 없는 단지가 있습니다: 공급표에 없는 단지");
        });
        assertThat(published(candidate.notice())).isFalse();
    }

    @Test
    void 워커_계약_예시_모양의_추출_결과를_보정안으로_읽어_공급표까지_공개한다() throws IOException {
        Candidate candidate = fixture.candidate();
        long id = candidate.notice().getId();
        long job = fixture.succeededJob(candidate, workerResult(candidate));

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo("PUBLISHED"));
        Announcement notice = announcements.findById(id).orElseThrow();
        assertThat(notice.isPublished()).isTrue();
        assertThat(notice.getSupplyType()).isEqualTo(RentalType.HAPPY_HOUSING);
        assertThat(notice.getRecruitmentType()).isEqualTo(RecruitmentType.NEW);
        assertThat(notice.getApplicationEndDate()).isEqualTo(TODAY.plusDays(2));
        assertThat(jdbc.sql("SELECT housing_type_name FROM supply_rows WHERE announcement_id = ?").param(id)
                .query(String.class).list()).containsExactly("36A");
        assertThat(jdbc.sql("SELECT label FROM announcement_supply_targets WHERE announcement_id = ?").param(id)
                .query(String.class).list()).containsExactly("청년");
        assertThat(jdbc.sql("SELECT household_count FROM supply_quotas WHERE announcement_id = ?").param(id)
                .query(Integer.class).list()).containsExactly(78);
        assertThat(count("announcement_reception_places", id)).isOne();
        assertThat(count("announcement_schedules", id)).isOne();
    }

    @Test
    void 검수함은_운영자가_볼_것이_남은_공고만_새_작업부터_보인다() throws IOException {
        Candidate held = fixture.candidate();
        long heldJob = fixture.succeededJob(held, heldExtraction(held));
        Candidate shadow = fixture.candidate();
        long shadowJob = fixture.succeededJob(shadow, fixture.passedExtraction(shadow));
        jdbc.sql("UPDATE ai_jobs SET input=jsonb_set(input, '{publication,mode}', '\"SHADOW\"') WHERE id=?")
                .param(shadowJob).update();
        Candidate eligibilityLeft = fixture.candidate();
        long eligibilityLeftJob = fixture.succeededJob(eligibilityLeft, fixture.passedExtraction(eligibilityLeft));
        Candidate eligibilityPublished = fixture.candidate();
        long eligibilityPublishedJob = fixture.succeededJob(eligibilityPublished,
                fixture.passedExtraction(eligibilityPublished));
        Candidate pendingAfterMigration = fixture.candidate();
        long pendingAfterMigrationJob = fixture.succeededJob(pendingAfterMigration,
                fixture.passedExtraction(pendingAfterMigration));
        Candidate replaced = fixture.candidate();
        fixture.succeededJob(replaced, heldExtraction(replaced));
        Candidate confirmed = fixture.candidate();
        fixture.succeededJob(confirmed, heldExtraction(confirmed));

        publication.process();
        // 공고만 공개하고 신청자격을 따로 기다리던 예전 결정(PENDING)은 마이그레이션이 신청자격 검수로 옮긴다.
        jdbc.sql("UPDATE pdf_publication_decisions SET eligibility_status = 'PENDING' WHERE job_id IN (?, ?)")
                .params(eligibilityLeftJob, eligibilityPublishedJob).update();
        jdbc.sql(Files.readString(Path.of(
                "src/main/resources/db/migration/V20261208_03__eligibility_published_with_announcement.sql"))).update();
        // 배포 중 마이그레이션 뒤에 이전 버전이 남긴 대기 결정은 처리하는 곳이 없어 그대로 신청자격 검수로 보인다.
        jdbc.sql("UPDATE pdf_publication_decisions SET eligibility_status = 'PENDING', reason = '공개 기준 통과' WHERE job_id = ?")
                .param(pendingAfterMigrationJob).update();
        // 운영자가 신청자격을 공개했거나, 다른 PDF로 다시 추출했거나, 공급을 직접 확정한 공고는 더 볼 것이 없다.
        jdbc.sql("""
                INSERT INTO basic_comparison_rule_sets(announcement_id, status, version, content, published_at)
                VALUES (?, 'PUBLISHED', 1, '{}', now())
                """).param(eligibilityPublished.notice().getId()).update();
        extractions.request(replaced.notice().getId(), "admin", "정정 공고문.pdf", pdf(2));
        change(confirmed.notice().getId(), "supply_confirmed_at = now()");

        ReviewPage page = reviews.reviews(null).data();

        assertThat(page.items()).extracting(ReviewItem::jobId, ReviewItem::announcementId, ReviewItem::eligibilityOnly)
                .containsExactly(
                        tuple(pendingAfterMigrationJob, pendingAfterMigration.notice().getId(), true),
                        tuple(eligibilityLeftJob, eligibilityLeft.notice().getId(), true),
                        tuple(shadowJob, shadow.notice().getId(), false),
                        tuple(heldJob, held.notice().getId(), false));
        assertThat(page.items()).extracting(ReviewItem::reason).containsExactly(
                "공개 기준 통과",
                "공고 보정 완료 · 신청자격을 함께 공개하지 못했습니다. 신청자격 조건과 대상 연결을 확인하세요.",
                "공개 기준 통과 · 모의 판정", "7쪽 일정 예외");
        assertThat(page.nextBefore()).isNull();
    }

    @Test
    void 검수함은_한_쪽을_넘으면_다음_쪽_기준을_주고_그_기준으로_나머지를_이어_보인다() {
        List<Long> jobs = new ArrayList<>();
        for (int index = 0; index < 21; index++) {
            Candidate candidate = fixture.candidate();
            jobs.add(fixture.succeededJob(candidate, heldExtraction(candidate)));
        }
        for (int run = 0; run < 3; run++) {
            publication.process();
        }

        ReviewPage first = reviews.reviews(null).data();
        ReviewPage second = reviews.reviews(first.nextBefore()).data();

        assertThat(first.items()).extracting(ReviewItem::jobId)
                .containsExactlyElementsOf(jobs.reversed().subList(0, 20));
        assertThat(first.nextBefore()).isEqualTo(jobs.get(1));
        assertThat(second.items()).extracting(ReviewItem::jobId).containsExactly(jobs.getFirst());
        assertThat(second.nextBefore()).isNull();
    }

    @Test
    void 신청자격을_추출하지_못한_공고는_공고도_공개하지_않고_검수로_남긴다() {
        Candidate candidate = fixture.candidate();
        ObjectNode tree = fixture.passedExtraction(candidate);
        tree.withObject("publicationReview").put("eligibilityPublishable", false);
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        assertThat(published(candidate.notice())).isFalse();
        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("REVIEW");
            assertThat(decision.get("eligibility_status")).isNull();
            assertThat(decision.get("reason")).isEqualTo("신청자격을 추출하지 못했습니다. 신청자격을 확인하세요.");
        });
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void 신청자격까지_확인된_공고는_공고와_신청자격을_함께_공개한다() {
        Candidate candidate = fixture.candidate();
        long job = fixture.succeededJob(candidate, fixture.passedExtraction(candidate));

        service.process(job, PublicationMode.APPLY);

        assertThat(published(candidate.notice())).isTrue();
        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("PUBLISHED");
            assertThat(decision.get("eligibility_status")).isEqualTo("PUBLISHED");
            assertThat(decision.get("reason")).isEqualTo("공고와 신청자격 공개 완료");
        });
        verify(eligibilityDrafts).create(eq(candidate.notice().getId()), any(DraftFromExtraction.class), anySet());
    }

    @ParameterizedTest
    @ValueSource(strings = {"extractionMissing", "draftRejected"})
    void 이미_공개된_공고는_신청자격을_함께_공개하지_못해도_공급표를_확정하고_신청자격만_검수로_남긴다(String scenario) {
        Candidate candidate = fixture.candidate();
        long id = candidate.notice().getId();
        change(id, "lifecycle_state = 'CONFIRMED'");
        ObjectNode tree = fixture.passedExtraction(candidate);
        if (scenario.equals("extractionMissing")) {
            tree.withObject("publicationReview").put("eligibilityPublishable", false);
        } else {
            doThrow(new EligibilityDraftUnavailableException("관리자 화면용 거절 문구")).when(eligibilityDrafts)
                    .create(anyLong(), any(DraftFromExtraction.class), anySet());
        }
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("CONFIRMED");
            assertThat(decision.get("eligibility_status")).isEqualTo("REVIEW");
            assertThat(decision.get("reason")).isEqualTo(scenario.equals("extractionMissing")
                    ? "공고 보정 완료 · 신청자격을 추출하지 못했습니다. 신청자격을 확인하세요."
                    : "공고 보정 완료 · 신청자격을 함께 공개하지 못했습니다. 신청자격 조건과 대상 연결을 확인하세요.");
        });
        Announcement notice = announcements.findById(id).orElseThrow();
        assertThat(notice.isSupplyConfirmed()).isTrue();
        assertThat(published(notice)).isTrue();
        assertThat(jdbc.sql("SELECT household_count FROM supply_quotas WHERE announcement_id = ?").param(id)
                .query(Integer.class).list()).containsExactly(5);
    }

    @Test
    void 모의_판정도_신청자격을_함께_공개할_수_없으면_공개하지_않을_공고로_남긴다() {
        Candidate candidate = fixture.candidate();
        ObjectNode tree = fixture.passedExtraction(candidate);
        tree.withObject("publicationReview").put("eligibilityPublishable", false);
        long job = fixture.succeededJob(candidate, tree);
        jdbc.sql("UPDATE ai_jobs SET input=jsonb_set(input, '{publication,mode}', '\"SHADOW\"') WHERE id=?")
                .param(job).update();

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("REVIEW");
            assertThat(decision.get("reason")).isEqualTo("신청자격을 추출하지 못했습니다. 신청자격을 확인하세요.");
        });
        assertThat(published(candidate.notice())).isFalse();
    }

    @Test
    void 신청자격이_저장만_되고_공개되지_않으면_공고_적용까지_되돌려_보류한다() {
        Candidate candidate = fixture.candidate();
        long id = candidate.notice().getId();
        change(id, "source_fingerprint = 'collected-source'");
        doReturn(new ExtractionDraft(null, false, List.of())).when(eligibilityDrafts)
                .create(anyLong(), any(DraftFromExtraction.class), anySet());
        long job = fixture.succeededJob(candidate, fixture.passedExtraction(candidate));

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("REVIEW");
            assertThat(decision.get("reason")).isEqualTo("공고가 공개 중인 최신 공고가 아니라 신청자격을 공개하지 못했습니다.");
        });
        assertThat(published(candidate.notice())).isFalse();
        assertThat(announcements.findById(id).orElseThrow().isSupplyConfirmed()).isFalse();
        assertThat(count("announcement_supply_targets", id)).isZero();
        assertThat(count("notification_outbox_events", id)).isZero();
        // 판정 처음에 남긴 원천 확인 지문도 함께 되돌려져, 보류된 공고의 기관 값 변경은 다음 정제에서 원천 검토로 알린다.
        assertThat(jdbc.sql("SELECT source_review_acknowledged_fingerprint FROM announcements WHERE id = ?").param(id)
                .query(String.class).optional()).isEmpty();
    }

    @Test
    void 공고문을_다시_받는_동안에는_DB_트랜잭션을_잡지_않는다() {
        Candidate candidate = fixture.candidate();
        long job = fixture.succeededJob(candidate, fixture.passedExtraction(candidate));
        List<Boolean> transactionActive = new ArrayList<>();
        doAnswer(invocation -> {
            transactionActive.add(TransactionSynchronizationManager.isActualTransactionActive());
            return file(attachmentPdf);
        }).when(client).read(anyString());

        publication.process();

        assertThat(transactionActive).containsExactly(false);
        assertThat(decisionsOf(job)).singleElement()
                .satisfies(decision -> assertThat(decision.get("outcome")).isEqualTo("PUBLISHED"));
    }

    @Test
    void 지번으로_적힌_단지_주소를_주소_검색으로_찾는_동안에는_DB_트랜잭션을_잡지_않고_찾아_둔_필지로_단지를_잇는다() {
        Candidate candidate = fixture.candidate();
        String lot = "서울특별시 중구 태평로1가 757";
        // 주소 검색이 돌려준 필지의 도로명주소가 후보 단지의 주소다.
        var parcel = new JusoAddress(candidate.address(), lot, "1114010100", "111403100001", false, 1, 0, false, 757, 0);
        List<Boolean> transactionActive = new ArrayList<>();
        doAnswer(invocation -> {
            transactionActive.add(TransactionSynchronizationManager.isActualTransactionActive());
            return List.of(parcel);
        }).when(juso).search(lot, 5);
        long job = fixture.succeededJob(candidate, extractionFor(candidate, candidate.complexName(), lot));

        publication.process();

        assertThat(transactionActive).containsExactly(false);
        assertThat(decisionsOf(job)).singleElement()
                .satisfies(decision -> assertThat(decision.get("outcome")).as("%s", decision.get("reason"))
                        .isEqualTo("PUBLISHED"));
    }

    @Test
    void 기존_일정과_같은_일정은_더하지_않고_그_밖의_PDF_일정만_한_번씩_더한다() {
        Candidate candidate = fixture.candidate();
        long id = candidate.notice().getId();
        // 수집 일정은 이름이 고정이고 시각이 없어 PDF 일정과 글자 그대로 같지 않다.
        schedule(candidate.notice(), ScheduleType.APPLICATION, "접수", TODAY, TODAY.plusDays(2), 0);
        schedule(candidate.notice(), ScheduleType.ETC, "서류제출 대상자 발표", TODAY.plusDays(4), TODAY.plusDays(4), 1);
        List<Map<String, Object>> collected = scheduleRows(id);
        ObjectNode tree = fixture.passedExtraction(candidate);
        ObjectNode data = tree.withObject("data");
        pdfSchedule(data, "APPLICATION", "현장 신청접수 10:00~15:00", TODAY.plusDays(2), TODAY.plusDays(2));
        pdfSchedule(data, "DOCUMENT_SUBMISSION", "서류제출대상자 발표", TODAY.plusDays(4), TODAY.plusDays(4));
        pdfSchedule(data, "ETC", "인터넷 접수 안내", TODAY.plusDays(1), TODAY.plusDays(1));
        pdfSchedule(data, "CONTRACT", "계약 체결", TODAY.plusDays(1), TODAY.plusDays(1));
        pdfSchedule(data, "APPLICATION", "추가 접수", TODAY.plusDays(3), TODAY.plusDays(3));
        pdfSchedule(data, "MOVE_IN", "입주", TODAY.plusDays(30), TODAY.plusDays(40));
        pdfSchedule(data, "MOVE_IN", "입주", TODAY.plusDays(30), TODAY.plusDays(40));
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo("PUBLISHED"));
        List<Map<String, Object>> stored = scheduleRows(id);
        assertThat(stored.subList(0, 2)).isEqualTo(collected);
        assertThat(stored.subList(2, stored.size())).extracting(row -> row.get("name"))
                .containsExactly("계약 체결", "추가 접수", "입주");
    }

    @Test
    void 워커가_확인하지_못한_일정은_공고를_보류하지_않고_그_일정만_더하지_않는다() {
        Candidate candidate = fixture.candidate();
        long id = candidate.notice().getId();
        ObjectNode tree = fixture.passedExtraction(candidate);
        ObjectNode data = tree.withObject("data");
        pdfSchedule(data, "CONTRACT", "계약 체결", TODAY.plusDays(10), TODAY.plusDays(11));
        // 워커가 빼는 일정은 대개 마감일을 읽지 못한 일정이다.
        data.withArray("schedules").addObject().put("scheduleType", "DOCUMENT_SUBMISSION").put("name", "서류 접수")
                .put("startAt", TODAY.plusDays(6).atTime(10, 0).toString()).putNull("endAt");
        pdfSchedule(data, "MOVE_IN", "입주", TODAY.plusDays(30), TODAY.plusDays(40));
        tree.withObject("publicationReview").putArray("skippedSchedules").add(1);
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo("PUBLISHED"));
        assertThat(scheduleRows(id)).extracting(row -> row.get("name")).containsExactly("계약 체결", "입주");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            APPLY  | CONFIRMED
            SHADOW | WOULD_CONFIRM
            """)
    void 수집한_접수_발표_날짜가_PDF와_달라도_보류하지_않고_적용할_때_PDF_날짜로_바꾼다(String mode, String outcome) {
        // 수집한 날짜는 접수 TODAY~TODAY+2, 발표 TODAY+5다. 공고문은 세 날짜가 모두 다르다.
        Candidate collected = fixture.candidate(collectedNotice(RentalType.HAPPY_HOUSING, RecruitmentType.NEW));
        long id = collected.notice().getId();
        change(id, "source_fingerprint = 'collected-source'");
        ObjectNode tree = fixture.passedExtraction(collected);
        tree.withObject("data").withObject("announcement")
                .put("applicationStartDate", TODAY.plusDays(1).toString())
                .put("applicationEndDate", TODAY.plusDays(4).toString())
                .put("winnerAnnouncementDate", TODAY.plusDays(9).toString());
        long job = fixture.succeededJob(collected, tree);
        if (mode.equals("SHADOW")) {
            jdbc.sql("UPDATE ai_jobs SET input=jsonb_set(input, '{publication,mode}', '\"SHADOW\"') WHERE id=?")
                    .param(job).update();
        }

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo(outcome));
        Announcement notice = announcements.findById(id).orElseThrow();
        List<LocalDate> dates = List.of(notice.getApplicationStartDate(), notice.getApplicationEndDate(),
                notice.getWinnerAnnouncementDate());
        if (mode.equals("APPLY")) {
            assertThat(dates).containsExactly(TODAY.plusDays(1), TODAY.plusDays(4), TODAY.plusDays(9));
        } else {
            assertThat(dates).containsExactly(TODAY, TODAY.plusDays(2), TODAY.plusDays(5));
        }
        assertThat(notice.isSupplyConfirmed()).isEqualTo(mode.equals("APPLY"));
        assertThat(notice.getPostedDate()).isEqualTo(TODAY);
        // 공고문 날짜로 바꾼 차이는 확인한 원천으로 남겨, 같은 기관 값으로 다시 정제해도 원천 검토로 알리지 않는다.
        assertThat(jdbc.sql("SELECT source_review_acknowledged_fingerprint FROM announcements WHERE id = ?").param(id)
                .query(String.class).optional()).isEqualTo(
                        mode.equals("APPLY") ? Optional.of("collected-source") : Optional.<String>empty());
    }

    @Test
    void 정정공고는_수집한_접수_날짜와_PDF_날짜가_다르면_보류하고_수집한_날짜를_그대로_둔다() {
        // 정정공고는 공고일로 같은 공고문인지 견주지 못해, 원공고문을 다시 붙인 정정공고의 옛 날짜가 정정된 날짜를 덮을 수 있다.
        Candidate collected = fixture.candidate(collectedNotice(RentalType.HAPPY_HOUSING, RecruitmentType.NEW));
        long id = collected.notice().getId();
        change(id, "status = 'CORRECTION'");
        ObjectNode tree = fixture.passedExtraction(collected);
        tree.withObject("data").withObject("announcement").put("applicationEndDate", TODAY.plusDays(4).toString());
        long job = fixture.succeededJob(collected, tree);

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("REVIEW");
            assertThat(decision.get("reason")).isEqualTo("기존 값과 PDF가 다릅니다: applicationEndDate");
        });
        Announcement notice = announcements.findById(id).orElseThrow();
        assertThat(notice.getApplicationEndDate()).isEqualTo(TODAY.plusDays(2));
        assertThat(notice.isSupplyConfirmed()).isFalse();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "없음", textBlock = """
            ORIGINAL   | 다름 | REVIEW
            CORRECTION | 다름 | REVIEW
            ORIGINAL   | 없음 | PUBLISHED
            """)
    void PDF_모집공고일이_수집한_공고일과_다르면_보류하고_PDF에_공고일이_없으면_수집한_공고일_그대로_공개한다(
            String status, String pdfPostedDate, String outcome) {
        Candidate candidate = fixture.candidate();
        long id = candidate.notice().getId();
        change(id, "status = '" + status + "'");
        ObjectNode tree = fixture.passedExtraction(candidate);
        if (pdfPostedDate == null) {
            tree.withObject("data").withObject("announcement").putNull("postedDate");
        } else {
            tree.withObject("data").withObject("announcement").put("postedDate", TODAY.minusDays(7).toString());
        }
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo(outcome);
            if (outcome.equals("REVIEW") && status.equals("ORIGINAL")) {
                assertThat(decision.get("reason")).isEqualTo("수집한 공고일과 PDF 모집공고일이 다릅니다.");
            }
            // 정정공고는 공고일이 달라도 같은 공고문일 수 있지만, 공고일로 계산하는 신청자격을 함께 공개할 수 없어 공고도 보류한다.
            if (status.equals("CORRECTION")) {
                assertThat(decision.get("reason")).isEqualTo("정정공고의 공고일이 공고문의 모집공고일과 다릅니다. "
                        + "신청자격 기준일을 확인하세요.");
            }
        });
        Announcement notice = announcements.findById(id).orElseThrow();
        assertThat(notice.isPublished()).isEqualTo(outcome.equals("PUBLISHED"));
        assertThat(notice.isSupplyConfirmed()).isEqualTo(outcome.equals("PUBLISHED"));
        // 공고일은 어느 경우에도 공고문 값으로 바꾸지 않는다.
        assertThat(notice.getPostedDate()).isEqualTo(TODAY);
    }

    @Test
    void 수집한_유형이_기타이면_PDF로_확인한_유형으로_바꿔_확정한다() {
        Candidate collected = fixture.candidate(collectedNotice(RentalType.ETC, RecruitmentType.ETC));
        long id = collected.notice().getId();
        long job = fixture.succeededJob(collected, fixture.passedExtraction(collected));

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo("CONFIRMED"));
        Announcement notice = announcements.findById(id).orElseThrow();
        assertThat(notice.isSupplyConfirmed()).isTrue();
        assertThat(notice.getSupplyType()).isEqualTo(RentalType.HAPPY_HOUSING);
        assertThat(notice.getRecruitmentType()).isEqualTo(RecruitmentType.NEW);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            NATIONAL_RENTAL | NEW      | rentalType
            ETC             | WAITLIST | recruitmentType
            """)
    void 수집한_유형이_기타가_아닌_다른_값이면_보류하고_두_유형을_그대로_둔다(RentalType rentalType,
            RecruitmentType recruitmentType, String conflict) {
        Candidate collected = fixture.candidate(collectedNotice(rentalType, recruitmentType));
        long id = collected.notice().getId();
        long job = fixture.succeededJob(collected, fixture.passedExtraction(collected));

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("REVIEW");
            assertThat(decision.get("reason")).isEqualTo("기존 값과 PDF가 다릅니다: " + conflict);
        });
        // 한 항목이라도 기존 값과 다르면 덮어써도 되는 '기타'까지 그대로 둔다.
        Announcement notice = announcements.findById(id).orElseThrow();
        assertThat(notice.isSupplyConfirmed()).isFalse();
        assertThat(notice.getSupplyType()).isEqualTo(rentalType);
        assertThat(notice.getRecruitmentType()).isEqualTo(recruitmentType);
    }

    @Test
    void 적용_뒤_결정_기록이_일시_오류로_실패하면_모두_되돌리고_다음_실행에서_한_번만_적용한다() {
        Candidate candidate = fixture.candidate();
        long id = candidate.notice().getId();
        ObjectNode tree = fixture.passedExtraction(candidate);
        pdfSchedule(tree.withObject("data"), "APPLICATION", "청약 접수", TODAY, TODAY.plusDays(2));
        long job = fixture.succeededJob(candidate, tree);
        // 공고 보정을 적용한 뒤 같은 트랜잭션에서 공개 결정을 기록하는 첫 호출이 잠금 대기 초과로 실패한다.
        doThrow(new CannotAcquireLockException("lock timeout")).doCallRealMethod()
                .when(decisions).record(eq(job), eq("PUBLISHED"), anyString(), any(), any());

        publication.process();

        assertThat(decisionsOf(job)).isEmpty();
        assertThat(published(candidate.notice())).isFalse();
        assertThat(supplyRows(id)).isEmpty();
        assertThat(count("announcement_schedules", id)).isZero();
        assertThat(count("notification_outbox_events", id)).isZero();

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo("PUBLISHED"));
        assertThat(published(candidate.notice())).isTrue();
        assertThat(supplyRows(id)).hasSize(1);
        assertThat(count("announcement_schedules", id)).isOne();
        assertThat(count("notification_outbox_events", id)).isOne();
    }

    @Test
    void 보정안을_만드는_조회의_일시_오류는_판정을_기록하지_않고_다음_실행에서_공개한다() {
        Candidate candidate = fixture.candidate();
        long job = fixture.succeededJob(candidate, fixture.passedExtraction(candidate));
        // 추출 결과를 보정안으로 읽는 중에 단지의 주택형을 찾는 조회가 잠금 대기 초과로 실패한다.
        doThrow(new CannotAcquireLockException("lock timeout")).when(housingTypes).findAllByHousingComplexIdIn(any());

        publication.process();

        assertThat(decisionsOf(job)).isEmpty();
        assertThat(published(candidate.notice())).isFalse();

        reset(housingTypes);
        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo("PUBLISHED"));
        assertThat(published(candidate.notice())).isTrue();
    }

    @Test
    void 일시_오류가_작업_완료_후_한_시간을_넘기면_적용을_되돌리고_검수에_넘긴다() {
        Candidate candidate = fixture.candidate();
        long id = candidate.notice().getId();
        long job = fixture.succeededJob(candidate, fixture.passedExtraction(candidate));
        jdbc.sql("UPDATE ai_jobs SET completed_at = now() - interval '2 hours' WHERE id=?").param(job).update();
        doThrow(new CannotAcquireLockException("lock timeout"))
                .when(decisions).record(eq(job), eq("PUBLISHED"), anyString(), any(), any());

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("REVIEW");
            assertThat(decision.get("reason")).isEqualTo("자동 보정 실패 · 원문과 변경안을 확인하세요.");
        });
        assertThat(published(candidate.notice())).isFalse();
        assertThat(supplyRows(id)).isEmpty();
    }

    @Test
    void 수집_실행_소유권을_확인하다_난_실패는_판정을_기록하지_않고_다음_실행에서_공개한다() {
        Candidate candidate = fixture.candidate();
        long job = fixture.succeededJob(candidate, fixture.passedExtraction(candidate));
        // 잠금용 DB 연결을 얻지 못하면 소유권 잠금이 이 예외로 감싸 던지고, 저장소 예외 변환을 거쳐 판정 서비스에 닿는다.
        doThrow(new IllegalStateException("데이터 수집·정제 실행 잠금을 처리하지 못했습니다.")).doCallRealMethod()
                .when(executionLock).tryAcquire();

        publication.process();

        assertThat(decisionsOf(job)).isEmpty();
        assertThat(published(candidate.notice())).isFalse();

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo("PUBLISHED"));
    }

    @Test
    void 일시_오류_뒤_작업_조회까지_실패하면_결정을_기록하지_않고_남은_작업을_이어서_판정한다() {
        Candidate unreachable = fixture.candidate();
        long unreachableJob = fixture.succeededJob(unreachable, fixture.passedExtraction(unreachable));
        // 재시도 기간이 지난 작업이다. 작업을 읽을 수 있었다면 검수로 넘겼을 것이다.
        jdbc.sql("UPDATE ai_jobs SET completed_at = now() - interval '2 hours' WHERE id=?")
                .param(unreachableJob).update();
        Candidate next = fixture.candidate();
        long nextJob = fixture.succeededJob(next, fixture.passedExtraction(next));
        doThrow(new CannotAcquireLockException("lock timeout"))
                .when(decisions).record(eq(unreachableJob), eq("PUBLISHED"), anyString(), any(), any());
        // 판정을 시작할 때는 작업을 읽었지만, 실패한 뒤 재시도 기간을 확인하려는 조회는 DB에 닿지 못한다.
        Optional<PdfExtractionJob> stored = jobs.findById(unreachableJob);
        doReturn(stored).doThrow(new DataAccessResourceFailureException("connection lost"))
                .when(jobs).findById(unreachableJob);

        publication.process();

        assertThat(decisionsOf(unreachableJob)).isEmpty();
        assertThat(published(unreachable.notice())).isFalse();
        assertThat(decisionsOf(nextJob)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).as("%s", decision.get("reason")).isEqualTo("PUBLISHED"));
    }

    @Test
    void 보정_서비스가_입력을_거절한_내부_문구는_검수함에_보이지_않는다() {
        Candidate candidate = fixture.candidate();
        ObjectNode tree = fixture.passedExtraction(candidate);
        // 종료가 시작보다 빠른 일정은 보정 서비스가 IllegalArgumentException으로 거절한다.
        pdfSchedule(tree.withObject("data"), "APPLICATION", "청약 접수", TODAY.plusDays(2), TODAY);
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("REVIEW");
            assertThat(decision.get("reason")).isEqualTo("자동 보정 실패 · 원문과 변경안을 확인하세요.");
        });
        assertThat(published(candidate.notice())).isFalse();
    }

    @Test
    void 공고문을_다시_받는_동안에는_수집_실행_소유권을_잡지_않는다() {
        Candidate candidate = fixture.candidate();
        long job = fixture.succeededJob(candidate, fixture.passedExtraction(candidate));
        List<Boolean> ingestCouldStart = new ArrayList<>();
        doAnswer(invocation -> {
            try (var ingest = ownership.acquire()) {
                ingestCouldStart.add(true);
            }
            return file(attachmentPdf);
        }).when(client).read(anyString());

        publication.process();

        assertThat(ingestCouldStart).containsExactly(true);
        assertThat(decisionsOf(job)).singleElement()
                .satisfies(decision -> assertThat(decision.get("outcome")).isEqualTo("PUBLISHED"));
    }

    @Test
    void 수집이_도는_동안에는_워커_보류만_기록하고_판정은_다음_실행으로_미룬다() {
        Candidate held = fixture.candidate();
        long heldJob = fixture.succeededJob(held, heldExtraction(held));
        Candidate candidate = fixture.candidate();
        long job = fixture.succeededJob(candidate, fixture.passedExtraction(candidate));

        try (var ingest = ownership.acquire()) {
            publication.process();
        }

        assertThat(decisionsOf(heldJob)).singleElement()
                .satisfies(decision -> assertThat(decision.get("outcome")).isEqualTo("REVIEW"));
        assertThat(decisionsOf(job)).isEmpty();
        assertThat(published(candidate.notice())).isFalse();

        publication.process();

        assertThat(decisionsOf(job)).singleElement()
                .satisfies(decision -> assertThat(decision.get("outcome")).isEqualTo("PUBLISHED"));
    }

    @Test
    void 판정을_시작한_직후_공고가_바뀌면_바뀐_공고로_판정해_덮지_않고_검수로_남긴다() {
        Candidate candidate = fixture.candidate();
        long id = candidate.notice().getId();
        long job = fixture.succeededJob(candidate, fixture.passedExtraction(candidate));
        doAnswer(invocation -> {
            Object claimed = invocation.callRealMethod();
            CompletableFuture.runAsync(() -> change(id, "name = '판정 중 바뀐 이름', version = version + 1")).join();
            return claimed;
        }).doCallRealMethod().when(decisions).claim(job);

        publication.process();

        assertThat(decisionsOf(job)).singleElement().satisfies(decision ->
                assertThat(decision.get("outcome")).isEqualTo("REVIEW"));
        assertThat(published(candidate.notice())).isFalse();
        assertThat(jdbc.sql("SELECT name FROM announcements WHERE id = ?").param(id).query(String.class).single())
                .isEqualTo("판정 중 바뀐 이름");
    }

    /**
     * 관리자 보정은 자동 공개의 쓰기 소유권을 기다리지 않는다. 같은 단지를 쓰는 다른 공고의 보정이 판정 도중 숫자 형명 주택형을 연결하거나
     * 공고 값으로 확인하고 커밋하면, 자동 공개는 단지를 잠근 뒤 다시 읽어 그 주택형을 휴지통으로 옮기지 않아야 한다.
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "공급행 연결  | UPDATE supply_rows SET housing_type_id = :type WHERE announcement_id = :other",
            "공고 값 확인 | UPDATE housing_types SET announcement_observed_at = now() WHERE id = :type AND :other > 0"
    })
    void 판정_중에_다른_공고의_보정이_숫자_형명_주택형을_쓰면_휴지통으로_옮기지_않고_다음_실행에서_공개한다(String name, String change)
            throws Exception {
        Candidate candidate = fixture.candidate();
        long job = fixture.succeededJob(candidate, fixture.passedExtraction(candidate));
        long[] ids = numberOnlyTypeAndOtherNotice(candidate);

        processWhileCorrecting(ids[0], () ->
                jdbc.sql(change).param("type", ids[1]).param("other", ids[2]).update());

        assertThat(trashed(ids[1])).isFalse();
        assertThat(decisionsOf(job)).isEmpty();

        publication.process();

        assertThat(trashed(ids[1])).isFalse();
        assertThat(published(candidate.notice())).isTrue();
    }

    @Test
    void 판정_중_충돌이_재시도_기간을_넘기면_바뀐_이유를_남겨_검수에_넘긴다() throws Exception {
        Candidate candidate = fixture.candidate();
        long job = fixture.succeededJob(candidate, fixture.passedExtraction(candidate));
        jdbc.sql("UPDATE ai_jobs SET completed_at = now() - interval '2 hours' WHERE id=?").param(job).update();
        long[] ids = numberOnlyTypeAndOtherNotice(candidate);

        processWhileCorrecting(ids[0], () -> jdbc.sql("UPDATE supply_rows SET housing_type_id = ? WHERE announcement_id = ?")
                .params(ids[1], ids[2]).update());

        assertThat(decisionsOf(job)).singleElement().satisfies(decision -> {
            assertThat(decision.get("outcome")).isEqualTo("REVIEW");
            assertThat(decision.get("reason")).asString().contains("다시 미리보기 하세요");
        });
        assertThat(published(candidate.notice())).isFalse();
    }

    /** 후보 단지에 36A와 면적이 같은 숫자 형명 주택형 '36'과, 그 단지에 이어진 다른 공고를 둔다. [단지, '36' 주택형, 다른 공고] ID다. */
    private long[] numberOnlyTypeAndOtherNotice(Candidate candidate) {
        return new TransactionTemplate(transactions).execute(status -> {
            HousingComplex complex = entities.createQuery("SELECT c FROM HousingComplex c WHERE c.name = :name",
                    HousingComplex.class).setParameter("name", candidate.complexName()).getSingleResult();
            HousingType numberOnly = HousingTypeFixtures.createFromAnnouncement(complex, UUID.randomUUID().toString(), "36",
                    new BigDecimal("36"), null, null);
            entities.persist(numberOnly);
            var others = new NotificationFixtures(entities, null);
            Announcement other = others.announcement();
            others.link(other, complex);
            return new long[] {complex.getId(), numberOnly.getId(), other.getId()};
        });
    }

    private boolean trashed(long housingTypeId) {
        return jdbc.sql("SELECT admin_deleted FROM housing_types WHERE id = ?").param(housingTypeId).query(Boolean.class)
                .single();
    }

    /** 다른 트랜잭션이 단지를 잠그고 change를 커밋하지 않은 동안 자동 공개를 돌린다. 자동 공개가 그 단지를 기다리는 것을 확인한 뒤 커밋한다. */
    private void processWhileCorrecting(long complexId, Runnable change) throws Exception {
        var locked = new CountDownLatch(1);
        var correcting = CompletableFuture.runAsync(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.sql("SELECT id FROM housing_complexes WHERE id = ? FOR NO KEY UPDATE").param(complexId).query(Long.class).single();
            change.run();
            locked.countDown();
            awaitBlockedByThisTransaction();
        }));
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
        publication.process();
        correcting.get(10, TimeUnit.SECONDS);
    }

    private void awaitBlockedByThisTransaction() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (jdbc.sql("SELECT EXISTS(SELECT 1 FROM pg_stat_activity WHERE pg_backend_pid() = ANY(pg_blocking_pids(pid)))")
                    .query(Boolean.class).single()) {
                return;
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(20));
        }
        throw new AssertionError("자동 공개가 단지 행 잠금을 기다리지 않았다");
    }

    /** 유형과 날짜를 수집해 이미 공개한 공고(저장 전). 날짜는 통과한 추출 결과의 날짜와 같다. */
    private static Announcement collectedNotice(RentalType rentalType, RecruitmentType recruitmentType) {
        return AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("LH:" + UUID.randomUUID())
                .name("수집값이 있는 공고")
                .supplyType(rentalType)
                .recruitmentType(recruitmentType)
                .postedDate(TODAY)
                .applicationPeriod(TODAY, TODAY.plusDays(2))
                .winnerAnnouncementDate(TODAY.plusDays(5))
                .originalUrl("https://example.com/notice")
                .build();
    }

    /** 수집한 일정처럼 시각 없이 날짜만 있는 기존 일정. */
    private void schedule(Announcement notice, ScheduleType type, String name, LocalDate start, LocalDate end,
            int order) {
        schedules.saveAndFlush(AnnouncementSchedule.create(notice, type, name, start.atStartOfDay(),
                end.atStartOfDay(), order));
    }

    /** 공고문에 적힌 일정. 하루 안의 시각(10시~15시)이 붙는다. */
    private static void pdfSchedule(ObjectNode data, String type, String name, LocalDate start, LocalDate end) {
        data.withArray("schedules").addObject().put("scheduleType", type).put("name", name)
                .put("startAt", start.atTime(10, 0).toString())
                .put("endAt", end.atTime(15, 0).toString());
    }

    private List<Map<String, Object>> scheduleRows(long announcementId) {
        return jdbc.sql("SELECT * FROM announcement_schedules WHERE announcement_id = ? ORDER BY display_order, id")
                .param(announcementId).query().listOfRows();
    }

    /** 워커가 보류 사유를 남긴 추출 결과. */
    private ObjectNode heldExtraction(Candidate candidate) {
        ObjectNode tree = fixture.passedExtraction(candidate);
        tree.withObject("publicationReview").withArray("reasons").add("7쪽 일정 예외");
        return tree;
    }

    /**
     * 워커 계약 예시(result.example.json)의 추출 JSON과 공개 판정에 본문 단계가 늘 내는 날짜·접수처·일정을 더한 결과.
     * 서버 단지·주택형에 이어지도록 주택형의 단지명·형명·전용면적과 단지 개요(이름·주소)만 이 공고 것으로 바꾼다.
     */
    @Test
    void 공고문에_주소가_없으면_이름이_같은_단지가_하나뿐이어도_잇지_않고_검수로_남긴다() {
        Candidate candidate = fixture.candidate();
        String announced = "이름만 같은 단지 " + uniqueRoad();
        complexAt(announced, "서울특별시 중구 " + uniqueRoad() + " 7", "HAPPY_HOUSING");
        long job = fixture.succeededJob(candidate, extractionFor(candidate, announced, null));

        publication.process();

        assertThat(decisionsOf(job)).singleElement()
                .satisfies(decision -> assertThat(decision.get("outcome")).isEqualTo("REVIEW"));
        assertThat(published(candidate.notice())).isFalse();
        assertThat(linkedComplexIds(candidate.notice().getId())).isEmpty();
    }

    private ObjectNode workerResult(Candidate candidate) throws IOException {
        String example = json.readTree(Files.readString(WORKER_RESULT_EXAMPLE)).required("json").asString();
        ObjectNode tree = (ObjectNode) json.readTree(example);
        ObjectNode data = tree.withObject("data");
        data.withObject("announcement").put("postedDate", TODAY.toString())
                .put("applicationStartDate", TODAY.toString())
                .put("applicationEndDate", TODAY.plusDays(2).toString())
                .put("winnerAnnouncementDate", TODAY.plusDays(5).toString());
        data.putArray("receptionPlaces").addObject().put("name", "LH청약플러스").put("method", "ONLINE")
                .putNull("address").putNull("contact").put("url", "https://apply.lh.or.kr").putNull("guidance");
        data.putArray("schedules").addObject().put("scheduleType", "APPLICATION").put("name", "청약 접수")
                .put("startAt", TODAY + "T10:00:00").put("endAt", TODAY.plusDays(2) + "T17:00:00");
        data.putArray("unresolvedFields");
        ObjectNode type = (ObjectNode) data.withObject("supplySheet").withArray("housingTypes").get(0);
        type.put("complexName", candidate.complexName()).put("name", "36A").put("exclusiveArea", 36.0);
        data.putArray("complexes").addObject().put("sourceComplexName", candidate.complexName())
                .put("address", candidate.address()).put("totalHouseholdCount", 78);
        return tree;
    }

    /** 다른 테스트가 남긴 단지와 주소가 겹치지 않는 도로명. 주소 키는 (시도, 도로명, 건물번호)다. */
    private static String uniqueRoad() {
        return "검증" + UUID.randomUUID().toString().replaceAll("[^0-9]", "").substring(0, 8) + "로";
    }

    /** 이 주소에 있는 단지와 그 주택형 36A(전용 36). */
    private HousingComplex complexAt(String name, String roadAddress, String supplyType) {
        HousingComplex complex = housingComplexes.saveAndFlush(HousingComplex.create(name,
                UUID.randomUUID().toString(), RentalType.fromStoredValue(supplyType), Address.create(roadAddress, null, "1114010100", "11",
                        "11140", new BigDecimal("37.5"), new BigDecimal("126.9")),
                10, AgencyCode.LH, TODAY, "INDIVIDUAL", "APARTMENT", "STAIR", true, 10, null, 0));
        housingTypes.saveAndFlush(HousingTypeFixtures.createFromAnnouncement(complex, UUID.randomUUID().toString(), "36A",
                new BigDecimal("36"), null, null));
        return complex;
    }

    /**
     * 공급표 단지명이 complexName이고, overviewAddress가 있으면 공고문 단지 개요에 그 주소를 적은(없으면 개요가 없는) 통과 추출 결과.
     * 후보 단지의 기본 개요는 지운다.
     */
    private ObjectNode extractionFor(Candidate candidate, String complexName, String overviewAddress) {
        ObjectNode tree = fixture.passedExtraction(candidate);
        ObjectNode data = tree.withObject("data");
        ((ObjectNode) data.withObject("supplySheet").withArray("housingTypes").get(0)).put("complexName", complexName);
        var overviews = data.putArray("complexes");
        if (overviewAddress != null) {
            overviews.addObject().put("sourceComplexName", complexName)
                    .put("address", overviewAddress).putNull("totalHouseholdCount").putNull("parkingCount");
        }
        return tree;
    }

    private List<Long> linkedComplexIds(long announcementId) {
        return jdbc.sql("""
                SELECT DISTINCT c.housing_complex_id FROM supply_rows r
                JOIN announcement_complexes c ON c.id = r.announcement_complex_id
                WHERE r.announcement_id = ? AND c.housing_complex_id IS NOT NULL
                """).param(announcementId).query(Long.class).list();
    }

    private String complexName(long complexId) {
        return jdbc.sql("SELECT name FROM housing_complexes WHERE id = ?").param(complexId).query(String.class)
                .single();
    }

    /** 서버가 작업에 담은 자동 공개 스냅숏(ai_jobs.input.publication). */
    private JsonNode publicationInput(long job) {
        return json.readTree(jdbc.sql("SELECT input::text FROM ai_jobs WHERE id = ?").param(job).query(String.class)
                .single()).required("publication");
    }

    private List<Map<String, Object>> decisionsOf(long job) {
        return jdbc.sql("SELECT outcome, reason, eligibility_status FROM pdf_publication_decisions WHERE job_id=?")
                .param(job).query().listOfRows();
    }

    /** 공급을 확정한 적은 없는데 공급표 주택형이 이미 있는 공고로 만든다. */
    private void unconfirmedSupplyRow(Candidate candidate) {
        long id = candidate.notice().getId();
        new TransactionTemplate(transactions).executeWithoutResult(status -> entities.persist(SupplyRowSeed.create(
                entities, entities.find(Announcement.class, id), null, null, 0, candidate.complexName(), "26A", null,
                null, SupplyCategory.NEW_SUPPLY)));
        jdbc.sql("UPDATE announcements SET supply_confirmed_at = NULL WHERE id = ?").param(id).update();
    }

    private List<Map<String, Object>> supplyRows(long announcementId) {
        return jdbc.sql("SELECT * FROM supply_rows WHERE announcement_id = ? ORDER BY id").param(announcementId)
                .query().listOfRows();
    }

    private Map<String, Object> announcementRow(long id) {
        return jdbc.sql("SELECT * FROM announcements WHERE id = ?").param(id).query().singleRow();
    }

    private AnnouncementStateChanges stateChanges() {
        return new AnnouncementStateChanges(announcements, new TransactionTemplate(transactions));
    }

    private void change(long announcementId, String assignment) {
        jdbc.sql("UPDATE announcements SET " + assignment + " WHERE id = ?").param(announcementId).update();
    }

    private int count(String table, long announcementId) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE announcement_id = ?").param(announcementId)
                .query(Integer.class).single();
    }

    private boolean published(Announcement notice) {
        return announcements.findById(notice.getId()).orElseThrow().isPublished();
    }

    private Announcement announcement(LocalDate applicationEnd) {
        return announcements.saveAndFlush(AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("ADMIN_ENTRY-ANNOUNCEMENT-" + UUID.randomUUID())
                .name("자동 추출 공고")
                .supplyType(RentalType.HAPPY_HOUSING)
                .postedDate(applicationEnd.minusDays(10))
                .applicationPeriod(applicationEnd.minusDays(5), applicationEnd)
                .winnerAnnouncementDate(applicationEnd.plusDays(10))
                .originalUrl("https://apply.lh.or.kr/notice")
                .build());
    }
}
