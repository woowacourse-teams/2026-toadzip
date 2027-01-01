package com.toadzip.backend.admin.controller;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import com.jayway.jsonpath.JsonPath;
import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.domain.AttachmentType;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.fixture.AnnouncementStateChanges;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementApplicationSchedule;
import com.toadzip.backend.announcement.schedule.domain.ApplicationScheduleState;
import com.toadzip.backend.announcement.supply.domain.SupplyCategory;
import com.toadzip.backend.announcement.supply.domain.SupplyRow;
import com.toadzip.backend.announcement.supply.domain.SupplyRowSeed;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionJob;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionSource;
import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineExecution;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineType;
import com.toadzip.backend.user.domain.User;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
@Transactional
class AdminOperationsControllerIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private EntityManager entities;
    @Autowired private JdbcClient jdbc;
    @Autowired private Clock clock;

    @BeforeEach
    void setUp() {
        // 공용 컨텍스트에서는 다른 테스트가 커밋한 회원이 남아 가입 집계에 섞이므로, 테스트 트랜잭션 안에서 비우고 끝나면 롤백한다.
        jdbc.sql("TRUNCATE users CASCADE").update();
    }

    @Test
    void 관리자는_빈_단지_집계를_실제_0건으로_조회한다() throws Exception {
        mockMvc.perform(get("/api/admin/operations/complexes").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.recruiting").value(0))
                .andExpect(jsonPath("$.data.agencies.LH").value(0))
                .andExpect(jsonPath("$.data.asOf").exists());
    }

    @Test
    void 관리자가_아니면_운영_집계를_조회할_수_없다() throws Exception {
        mockMvc.perform(get("/api/admin/operations/complexes").with(user("viewer").roles("VIEWER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void 가입_집계는_지원하지_않는_기간을_거부한다() throws Exception {
        mockMvc.perform(get("/api/admin/operations/users").param("days", "8")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("기간은 7일 또는 30일이어야 합니다."));
        mockMvc.perform(get("/api/admin/operations/users").param("days", "일주일")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
    @Test
    void 여러_공고가_같은_단지에_연결돼도_모집중_단지는_한번만_센다() throws Exception {
        var complex = complex("LH");
        complex("SH");
        var deleted = complex("GH");
        var first = announcement("첫 공고");
        var second = announcement("두번째 공고");
        supply(first, complex);
        supply(first, complex);
        supply(second, complex);
        entities.flush();
        jdbc.sql("UPDATE housing_complexes SET admin_deleted = true WHERE id = :id")
                .param("id", deleted.getId()).update();

        mockMvc.perform(get("/api/admin/operations/complexes").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.recruiting").value(1))
                // 단지는 원천 갱신이 없어 원천 검토 필요 단지가 생기지 않는다.
                .andExpect(jsonPath("$.data.reviewRequired").value(0))
                .andExpect(jsonPath("$.data.agencies.LH").value(1))
                .andExpect(jsonPath("$.data.agencies.SH").value(1))
                .andExpect(jsonPath("$.data.agencies.GH").value(0));
    }

    @Test
    void 확인_필요_사유가_겹쳐도_전체는_공고를_중복_제거한다() throws Exception {
        var unconfirmed = AnnouncementFixture.unconfirmed("ADMIN_ENTRY-preview-unconfirmed", "미확정", AgencyCode.SH,
                LocalDate.now(clock), "https://example.com/notice");
        entities.persist(unconfirmed);
        // 공고문으로 확정했는데 공급행이 없는 공고만 공급 없음이다. 확정 전 공고는 공급이 없는 것이 정상이다.
        announcement("확정했는데 공급정보 없는 공고").confirmSupply(FIXED_NOW);
        entities.flush();

        mockMvc.perform(get("/api/admin/operations/announcements").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attention").value(2))
                .andExpect(jsonPath("$.data.reasons.SCHEDULE_MISSING").value(1))
                .andExpect(jsonPath("$.data.reasons.SUPPLY_MISSING").value(1))
                .andExpect(jsonPath("$.data.reasons.UNCONFIRMED").value(1))
                .andExpect(jsonPath("$.data.statuses.UNKNOWN").value(1))
                .andExpect(jsonPath("$.data.statuses.APPLYING").value(1));
    }

    @Test
    void 공급_없음은_확정_전_공고는_세지_않고_확정한_공고에_제외하지_않은_정본_행이_없을_때만_센다() throws Exception {
        announcement("확정 전");
        announcement("확정 후 공급행 없음").confirmSupply(FIXED_NOW);
        var emptied = announcement("확정 후 모두 제외");
        supply(emptied, complex("LH"));
        supply(announcement("확정 후 공급 있음"), complex("LH"));
        entities.flush();
        jdbc.sql("UPDATE supply_rows SET admin_excluded = true WHERE announcement_id = :id")
                .param("id", emptied.getId()).update();

        mockMvc.perform(get("/api/admin/operations/announcements").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reasons.SUPPLY_MISSING").value(2));
        mockMvc.perform(get("/api/admin/announcements").param("attention", "SUPPLY_MISSING")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[*].name", Matchers.containsInAnyOrder(
                        "확정 후 공급행 없음", "확정 후 모두 제외")));
    }

    @Test
    void 운영홈_필터는_중복없이_관리목록에_적용된다() throws Exception {
        var complex = complex("LH");
        var notice = announcement("모집 공고");
        supply(notice, complex);
        supply(notice, complex);
        entities.persist(AnnouncementFixture.unconfirmed("ADMIN_ENTRY-filter-unconfirmed", "미확정", AgencyCode.SH,
                LocalDate.now(clock), "https://example.com/notice"));
        entities.flush();
        mockMvc.perform(get("/api/admin/housing-complexes").param("recruiting", "true")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1));
        mockMvc.perform(get("/api/admin/announcements").param("applicationStatus", "APPLYING")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].announcement.applicationStatus").value("APPLYING"));
        mockMvc.perform(get("/api/admin/announcements").param("attention", "ANY")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].announcement.attentionReasons",
                        Matchers.containsInAnyOrder("SCHEDULE_MISSING", "UNCONFIRMED")));
    }

    @Test
    void 모든_공고상태와_확인사유_필터가_집계와_일치한다() throws Exception {
        var complex = complex("LH");
        for (int index = 0; index < 5; index++) {
            var notice = announcement("상태 " + index);
            supply(notice, complex);
            entities.flush();
            if (index == 1) {
                jdbc.sql("UPDATE announcements SET application_start_date = :day, application_end_date = :day "
                        + "WHERE id = :id").param("day", LocalDate.now(clock).plusDays(2))
                        .param("id", notice.getId()).update();
            }
            if (index == 2) {
                jdbc.sql("UPDATE announcements SET application_start_date = :day, application_end_date = :day "
                        + "WHERE id = :id").param("day", LocalDate.now(clock).minusDays(2))
                        .param("id", notice.getId()).update();
            }
            if (index == 3) {
                jdbc.sql("UPDATE announcements SET status = 'CANCELLATION' WHERE id = :id")
                        .param("id", notice.getId()).update();
            }
            if (index == 4) {
                entities.persist(AnnouncementApplicationSchedule.verified(
                        notice, null, null,
                        ApplicationScheduleState.CONDITIONAL,
                        "잔여 세대", LocalDate.now(clock), LocalDate.now(clock).plusDays(1), null, null,
                        "https://example.com/notice", null));
                AnnouncementStateChanges.confirmCurrentApplicationPeriod(notice);
                entities.flush();
            }
        }
        entities.persist(AnnouncementFixture.unconfirmed("ADMIN_ENTRY-filter-overlap", "미확정", AgencyCode.SH,
                LocalDate.now(clock), "https://example.com/notice"));
        entities.flush();
        entities.clear();
        String overview = mockMvc.perform(get("/api/admin/operations/announcements")
                .with(user("admin").roles("ADMIN"))).andReturn().getResponse().getContentAsString();
        for (String state : List.of("BEFORE_APPLICATION", "APPLYING", "CLOSED", "CONDITIONAL",
                "CANCELLED", "UNKNOWN")) {
            int expected = JsonPath.read(overview, "$.data.statuses." + state);
            mockMvc.perform(get("/api/admin/announcements").param("applicationStatus", state)
                    .with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.totalElements").value(expected));
        }
        for (String reason : List.of("ANY", "SCHEDULE_MISSING", "SUPPLY_MISSING", "UNCONFIRMED")) {
            String path = "$.data.reasons." + reason;
            if (reason.equals("ANY")) { path = "$.data.attention"; }
            int expected = JsonPath.read(overview, path);
            mockMvc.perform(get("/api/admin/announcements").param("attention", reason)
                    .with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.totalElements").value(expected));
        }
        mockMvc.perform(get("/api/admin/announcements").param("applicationStatus", "INVALID")
                .with(user("admin").roles("ADMIN"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("applicationStatus"))
                .andExpect(jsonPath("$.errors[0].reason").value("허용하지 않는 신청 상태입니다."));
        mockMvc.perform(get("/api/admin/announcements").param("attention", "INVALID")
                .with(user("admin").roles("ADMIN"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("attention"))
                .andExpect(jsonPath("$.errors[0].reason").value("허용하지 않는 확인 필요 조건입니다."));
    }

    @Test
    void 단지필터는_대체공고와_삭제를_제외하고_페이지_전에_적용한다() throws Exception {
        var replaced = complex("LH");
        var old = announcement("이전 공고");
        supply(old, replaced);
        var successor = announcement("후속 공고");
        entities.flush();
        jdbc.sql("UPDATE announcements SET previous_announcement_id = :old, application_start_date = :day, "
                + "application_end_date = :day WHERE id = :id").param("old", old.getId())
                .param("day", LocalDate.now(clock).minusDays(2)).param("id", successor.getId()).update();
        for (int index = 0; index < 3; index++) {
            var complex = complex("SH");
            var notice = announcement("진행 공고 " + index);
            supply(notice, complex);
            entities.flush();
        }
        var deleted = complex("SH");
        entities.flush();
        jdbc.sql("UPDATE housing_complexes SET admin_deleted = true WHERE id = :id")
                .param("id", deleted.getId()).update();
        mockMvc.perform(get("/api/admin/operations/complexes").with(user("admin").roles("ADMIN")))
                .andExpect(jsonPath("$.data.recruiting").value(3))
                .andExpect(jsonPath("$.data.missingCoordinates").value(0));
        mockMvc.perform(get("/api/admin/housing-complexes").param("recruiting", "true")
                .param("provider", "SH").param("size", "2").param("page", "1")
                .with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.items.length()").value(1));
    }

    @Test
    void 좌표필수_스키마에서는_좌표미확인_목록이_0건이다() throws Exception {
        complex("LH");
        entities.flush();
        mockMvc.perform(get("/api/admin/housing-complexes").param("missingCoordinates", "true")
                .with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void 단지는_원천_검토가_없어_원천_검토_목록이_0건이고_목록은_검토_필요로_표시하지_않는다() throws Exception {
        complex("LH");
        entities.flush();
        mockMvc.perform(get("/api/admin/housing-complexes").param("review", "true")
                .with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
        mockMvc.perform(get("/api/admin/housing-complexes")
                .with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].reviewRequired").value(false));
    }

    @Test
    void 한국_시각_가입_기간_경계를_지키고_기간_밖_가입은_추이에_섞지_않는다() throws Exception {
        LocalDate today = clock.instant().atZone(ZoneId.of("Asia/Seoul")).toLocalDate();
        LocalDate start = today.minusDays(6);
        entities.persist(User.create("google:current", start.atStartOfDay()));
        entities.persist(User.create("google:previous", start.atStartOfDay().minusSeconds(1)));
        entities.persist(User.create("google:old", start.minusDays(7).atStartOfDay().minusSeconds(1)));
        entities.persist(User.create("google:future", today.plusDays(1).atStartOfDay()));
        entities.flush();

        mockMvc.perform(get("/api/admin/operations/users").param("days", "7")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(4))
                .andExpect(jsonPath("$.data.newUsers").value(1))
                .andExpect(jsonPath("$.data.previousNewUsers").value(1))
                .andExpect(jsonPath("$.data.trend.length()").value(7))
                .andExpect(jsonPath("$.data.trend[0].day").value(start.toString()))
                .andExpect(jsonPath("$.data.trend[0].count").value(1))
                .andExpect(jsonPath("$.data.trend[6].count").value(0));
    }

    @Test
    void 최근_실패가_마지막_성공_시각을_덮어쓰지_않고_미실행_기관은_빈값으로_표시한다() throws Exception {
        execution("COMPLETED", "2026-11-06T01:00:00Z");
        execution("FAILED", "2026-11-07T01:00:00Z");

        mockMvc.perform(get("/api/admin/operations/collections").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sources[?(@.agency=='LH')].lastSuccessAt")
                        .value(Matchers.contains("2026-11-06T01:00:00Z")))
                .andExpect(jsonPath("$.data.sources[?(@.agency=='LH')].latestStatus")
                        .value(Matchers.contains("FAILED")))
                .andExpect(jsonPath("$.data.sources[?(@.agency=='SH')].lastSuccessAt")
                        .value(Matchers.contains(Matchers.nullValue())))
                .andExpect(jsonPath("$.data.sources[?(@.agency=='SH')].latestStatus")
                        .value(Matchers.contains(Matchers.nullValue())));
    }

    @Test
    void 늦게_저장된_과거_실행이_최근_실행을_덮어쓰지_않는다() throws Exception {
        execution("COMPLETED", "2026-11-06T01:00:00Z");
        execution("FAILED", "2026-11-05T01:00:00Z");

        mockMvc.perform(get("/api/admin/operations/collections").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sources[?(@.agency=='LH')].latestStatus")
                        .value(Matchers.contains("COMPLETED")))
                .andExpect(jsonPath("$.data.sources[?(@.agency=='LH')].lastSuccessAt")
                        .value(Matchers.contains("2026-11-06T01:00:00Z")));
    }

    @Test
    void 처리할_일은_마감_전_공고의_처리_단계를_세고_목록_필터와_같은_공고를_고른다() throws Exception {
        LocalDate today = LocalDate.now(clock);
        attach(announcement("PDF 없음"), "공고문.hwpx");
        attach(announcement("추출 전"), "공고문.PDF");
        // 받는 주소 뒤 물음표까지는 PDF로 보고, 압축 파일이나 이름에 pdf가 든 다른 형식은 PDF로 보지 않는다.
        attach(announcement("추출 전 내려받기 주소"), "공고문.pdf?dl=1");
        attach(attach(announcement("PDF 없음 압축"), "공고문.pdf.zip"), "pdf없음.hwp");
        var extracting = attach(announcement("추출 중"), "공고문.pdf");
        job(extracting, "SUCCEEDED");
        job(extracting, "PENDING");
        var failed = attach(announcement("추출 실패"), "공고문.pdf");
        job(failed, "SUCCEEDED");
        job(failed, "FAILED");
        // 마감일 당일은 아직 마감 전이다.
        var review = attach(announcement("검토 대기 마감일 당일"), "공고문.pdf");
        job(review, "FAILED");
        job(review, "SUCCEEDED");
        schedule(review, today.minusDays(3), today);
        var confirmed = announcement("확정");
        job(confirmed, "FAILED");
        // 매입임대는 공고문 PDF가 있어도 추출하지 않고 주택목록으로 확정한다.
        var purchased = attach(announcement("매입임대"), "공고문.pdf");
        // 마감일이 어제면 마감이라 집계에서 빠지지만 목록 단계 필터에는 남는다.
        var closed = attach(announcement("마감된 검토 대기"), "공고문.pdf");
        job(closed, "SUCCEEDED");
        schedule(closed, today.minusDays(3), today.minusDays(1));
        var deleted = announcement("휴지통 PDF 없음");
        var cancelled = announcement("공고취소 PDF 없음");
        confirmed.confirmSupply(FIXED_NOW);
        deleted.moveToTrash(FIXED_NOW);
        entities.flush();
        jdbc.sql("UPDATE announcements SET status = 'CANCELLATION' WHERE id = :id")
                .param("id", cancelled.getId()).update();
        jdbc.sql("UPDATE announcements SET supply_type = 'PURCHASED_RENTAL' WHERE id = :id")
                .param("id", purchased.getId()).update();
        entities.clear();

        String tasks = mockMvc.perform(get("/api/admin/operations/tasks").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stages.length()").value(7))
                .andReturn().getResponse().getContentAsString();
        var expected = Map.of("PDF_MISSING", List.of("PDF 없음", "PDF 없음 압축"),
                "NOT_EXTRACTED", List.of("추출 전", "추출 전 내려받기 주소"),
                "EXTRACTING", List.of("추출 중"), "EXTRACTION_FAILED", List.of("추출 실패"),
                "REVIEW_PENDING", List.of("검토 대기 마감일 당일"),
                "HOME_LIST_PENDING", List.of("매입임대"), "CONFIRMED", List.of("확정"));
        for (var stage : expected.entrySet()) {
            int count = JsonPath.read(tasks, "$.data.stages." + stage.getKey());
            assertThat(count).as(stage.getKey()).isEqualTo(stage.getValue().size());
            mockMvc.perform(get("/api/admin/announcements").param("applicationStatus", "OPEN")
                            .param("stage", stage.getKey()).with(user("admin").roles("ADMIN")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.totalElements").value(count))
                    .andExpect(jsonPath("$.data.items[*].name", containsInAnyOrder(stage.getValue().toArray())))
                    .andExpect(jsonPath("$.data.items[*].announcement.processingStage",
                            everyItem(is(stage.getKey()))));
        }
        // 공고취소는 마감 전이 아니라 집계와 마감 전 목록에서 빠지지만 단계 필터에는 남는다.
        mockMvc.perform(get("/api/admin/announcements").param("stage", "PDF_MISSING")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[*].name", containsInAnyOrder(
                        "PDF 없음", "PDF 없음 압축", "공고취소 PDF 없음")));
        mockMvc.perform(get("/api/admin/announcements").param("stage", "REVIEW_PENDING")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[*].name", containsInAnyOrder(
                        "검토 대기 마감일 당일", "마감된 검토 대기")));
        mockMvc.perform(get("/api/admin/announcements").param("stage", "DONE")
                .with(user("admin").roles("ADMIN"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("stage"))
                .andExpect(jsonPath("$.errors[0].reason").value("허용하지 않는 처리 단계입니다."));
    }

    @Test
    void 처리할_일은_AI_작업_큐와_공고_쪽_미해결_실패_수를_함께_보인다() throws Exception {
        var waiting = announcement("대기");
        job(waiting, "PENDING");
        job(announcement("최근 실패"), "FAILED");
        entities.flush();
        jdbc.sql("""
                INSERT INTO announcement_refinement_failures (provider, source_key, source_announcement_key,
                    reason, detail, status, occurred_at, last_occurred_at, occurrence_count, recurrence_count)
                VALUES ('SH', 'SH:1', 'SH:1', 'SOURCE_REFINEMENT_FAILED', '정제 실패', :status, now(), now(), 1, 0)
                """).param("status", "PENDING").update();
        jdbc.sql("""
                INSERT INTO announcement_refinement_failures (provider, source_key, source_announcement_key,
                    reason, detail, status, occurred_at, last_occurred_at, occurrence_count, recurrence_count)
                VALUES ('SH', 'SH:2', 'SH:2', 'SOURCE_REFINEMENT_FAILED', '정제 실패', :status, now(), now(), 1, 0)
                """).param("status", "RESOLVED").update();

        mockMvc.perform(get("/api/admin/operations/tasks").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.queue.waiting").value(1))
                .andExpect(jsonPath("$.data.queue.running").value(0))
                .andExpect(jsonPath("$.data.queue.oldestWaitSeconds").isNumber())
                .andExpect(jsonPath("$.data.queue.recentFailed").value(1))
                .andExpect(jsonPath("$.data.unresolvedFailures").value(1));
    }

    private HousingComplex complex(String provider) {
        var address = Address.create("테스트 도로 1", null, "1111010100", "11", "11110",
                new BigDecimal("37.5"), new BigDecimal("127.0"));
        var complex = HousingComplex.create("테스트 단지", UUID.randomUUID().toString(), RentalType.HAPPY_HOUSING, address,
                10, AgencyCode.fromStoredValue(provider), null, null, null, null, null, null, null, null);
        entities.persist(complex);
        return complex;
    }

    private Announcement announcement(String name) {
        LocalDate today = LocalDate.now(clock);
        var announcement = AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("ADMIN_ENTRY-ANNOUNCEMENT-" + UUID.randomUUID()).name(name)
                .supplyType(RentalType.HAPPY_HOUSING).postedDate(today)
                .applicationPeriod(today.minusDays(1), today.plusDays(1)).winnerAnnouncementDate(today.plusDays(2))
                .originalUrl("https://example.com/notice").build();
        entities.persist(announcement);
        return announcement;
    }

    private void supply(Announcement announcement, HousingComplex complex) {
        entities.persist(SupplyRowSeed.create(entities, announcement, complex, null, 0, "단지", "주택형", null, null, SupplyCategory.NEW_SUPPLY));
    }

    private Announcement attach(Announcement announcement, String fileName) {
        entities.persist(AnnouncementAttachment.create(announcement, fileName,
                AttachmentType.ANNOUNCEMENT, "https://example.com/file", 0));
        return announcement;
    }

    /** 작업을 넣은 순서가 id 순서다. 끝난 작업은 지금 끝난 것으로 둔다. */
    private void job(Announcement announcement, String status) {
        entities.flush();
        var job = PdfExtractionJob.requestedByAdmin(announcement.getId(),
                "admin", PdfExtractionSource.of("공고문.pdf", new byte[] {1}),
                "{}", clock.instant());
        entities.persist(job);
        entities.flush();
        jdbc.sql("""
                UPDATE ai_jobs SET status = :status,
                    completed_at = CASE WHEN :status IN ('SUCCEEDED', 'FAILED') THEN now() END,
                    pdf = CASE WHEN :status IN ('SUCCEEDED', 'FAILED') THEN NULL ELSE pdf END,
                    result = CASE WHEN :status = 'SUCCEEDED' THEN CAST('{}' AS jsonb) END,
                    error_code = CASE WHEN :status = 'FAILED' THEN 'MODEL_UNAVAILABLE' END WHERE id = :id
                """).param("status", status).param("id", job.getId()).update();
    }

    private void schedule(Announcement announcement, LocalDate start, LocalDate end) {
        entities.flush();
        jdbc.sql("UPDATE announcements SET application_start_date = :start, application_end_date = :end WHERE id = :id")
                .param("start", start).param("end", end).param("id", announcement.getId()).update();
    }

    private void execution(String status, String at) {
        var execution = DataPipelineExecution.start(UUID.randomUUID(), DataPipelineType.ANNOUNCEMENT_SYNC,
                Instant.parse(at));
        entities.persist(execution);
        entities.flush();
        jdbc.sql("UPDATE data_pipeline_executions SET status = :status, finished_at = :at WHERE id = :id")
                .param("status", status).param("at", Instant.parse(at).atOffset(ZoneOffset.UTC))
                .param("id", execution.getId()).update();
    }

}
