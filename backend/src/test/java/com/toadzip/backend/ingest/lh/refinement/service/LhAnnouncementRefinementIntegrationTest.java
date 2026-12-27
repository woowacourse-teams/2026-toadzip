package com.toadzip.backend.ingest.lh.refinement.service;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.announcement.complex.domain.AnnouncementHousingComplex;
import com.toadzip.backend.announcement.complex.domain.ComplexLinkMethod;
import com.toadzip.backend.announcement.complex.repository.AgencyComplexRepository;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.announcement.dto.response.AnnouncementDetailResponse;
import com.toadzip.backend.announcement.dto.response.SupplyRowResponse;
import com.toadzip.backend.announcement.exception.AnnouncementNotFoundException;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.service.AnnouncementQueryService;
import com.toadzip.backend.announcement.supply.domain.SupplyCategory;
import com.toadzip.backend.announcement.supply.domain.SupplyQuota;
import com.toadzip.backend.announcement.supply.domain.SupplyRow;
import com.toadzip.backend.announcement.supply.domain.SupplyRowSeed;
import com.toadzip.backend.announcement.supply.domain.SupplySheet;
import com.toadzip.backend.announcement.supply.domain.SupplySheetSeed;
import com.toadzip.backend.announcement.supply.dto.SupplySheetView;
import com.toadzip.backend.announcement.supply.repository.SupplyRowRepository;
import com.toadzip.backend.announcement.supply.repository.SupplySheetViewQueryRepository;
import com.toadzip.backend.announcement.supply.service.AnnouncementSupplies;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection;
import com.toadzip.backend.correction.apply.service.SupplyCorrectionService;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.HousingTypeFixtures;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.housing.repository.HousingTypeRepository;
import com.toadzip.backend.ingest.collection.fixture.LhAnnouncementDetailFixtures;
import com.toadzip.backend.ingest.collection.fixture.LhSourceViews;
import com.toadzip.backend.ingest.collection.fixture.dto.LhAnnouncementCatalogPage.Entry;
import com.toadzip.backend.ingest.collection.fixture.repository.LhCatalogStorageFixtures;
import com.toadzip.backend.ingest.collection.fixture.repository.LhStorageFixtures;
import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSnapshot;
import com.toadzip.backend.ingest.lh.collection.detail.domain.LhAnnouncementDetailSourceSnapshot;
import com.toadzip.backend.ingest.lh.collection.detail.domain.LhAnnouncementDetailSourceView;
import com.toadzip.backend.ingest.lh.collection.dto.LhAnnouncementRequest;
import com.toadzip.backend.ingest.lh.collection.repository.LhAnnouncementQueryApiRepository;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionExtension;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionExtension.AcquiresOwnExecution;
import com.toadzip.backend.ingest.refinement.dto.AnnouncementRefinementReport;
import com.toadzip.backend.notification.delivery.repository.NotificationOutboxRepository;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import jakarta.persistence.EntityManager;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@IntegrationTest
@ExtendWith(IngestExecutionExtension.class)
/**
 * LH 정제는 공고와 기관 준비 단지를 만들고 공고 공급표(정본)와 접수처는 쓰지 않는다(공급정보와 접수처는 공고문 PDF에서만 읽는다).
 * 정본을 확정하기 전 공고는 공개·작업실 조회에 공급이 없고, 정본을 확정한 공고는 LH 원천이 바뀌어도 정본 그대로다.
 */
class LhAnnouncementRefinementIntegrationTest {

    private static final DateTimeFormatter CATALOG_DATE = DateTimeFormatter.ofPattern("yyyy.MM.dd");
    private static final DateTimeFormatter COMPACT_DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final String ADDRESS = "경기도 화성시 동탄대로 100";

    @Autowired private LhAnnouncementRefinementService refinement;
    @Autowired private SupplyCorrectionService supplyCorrections;
    @Autowired private LhCatalogStorageFixtures catalog;
    @Autowired private LhStorageFixtures lhStorage;
    @Autowired private HousingComplexRepository complexes;
    @Autowired private HousingTypeRepository types;
    @Autowired private AnnouncementRepository announcements;
    @Autowired private AgencyComplexRepository agencyComplexes;
    @Autowired private SupplyRowRepository supplyRows;
    @Autowired private SupplySheetViewQueryRepository sheetViews;
    @Autowired private AnnouncementQueryService publicAnnouncements;
    @Autowired private TransactionTemplate transactions;
    @Autowired private JdbcClient jdbc;
    @Autowired private AnnouncementSupplies supplies;
    @Autowired private EntityManager entities;
    @Autowired private NotificationOutboxRepository outbox;
    @Autowired private LhScheduleAttachmentWriter scheduleWriter;
    @Autowired private LhAnnouncementComplexLinker complexLinker;

    @Autowired private MockMvc mockMvc;
    @Autowired private WriteOwnershipService ownership;
    @Autowired private LhAnnouncementQueryApiRepository external;

    private static final String REVIEWS = "/api/admin/ingest/failure-reviews";
    private static final String RETRY = REVIEWS + "/refinement/{id}/retry";

    private final List<Entry> catalogEntries = new ArrayList<>();
    private HousingComplex complex;
    private HousingType area59;

    @BeforeEach
    void setUp() {
        jdbc.sql("""
                TRUNCATE housing_complexes, announcements, lh_announcement_catalog_entries,
                    lh_announcement_query_sources, admin_data_changes, notification_outbox_events,
                    announcement_refinement_failures CASCADE
                """).update();
        complex = complex("동탄 행복주택", "complex-1", ADDRESS, "HAPPY_HOUSING");
        area59 = types.save(HousingTypeFixtures.createFromAnnouncement(complex, "complex-1:59", "59A", new BigDecimal("59.9800"), null, null));
        types.save(HousingTypeFixtures.createFromAnnouncement(complex, "complex-1:84", "84A", new BigDecimal("84.9600"), null, null));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void 공고목록에만_있는_공고를_만들고_주소가_같은_단지에_자동_연결하며_공급표는_쓰지_않아_공개_상세에_공급이_없다() {
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(1));
        details("P1", "동탄 행복주택 단지", ADDRESS);
        long complexCount = complexes.count();
        long typeCount = types.count();

        AnnouncementRefinementReport report = refinement.refineAll();

        assertThat(report.created()).isOne();
        assertThat(report.failed()).isZero();
        assertThat(complexes.count()).isEqualTo(complexCount);
        // 정제는 주택형을 만들지 않는다. LH 면적은 함께 모집하는 면적 중 하나라 PDF 보정이 확인할 때 만든다.
        assertThat(types.count()).isEqualTo(typeCount);
        long id = computeInTransaction(() -> {
            Announcement announcement = followingLhPan("P1").getFirst();
            assertThat(announcement.getSourceAnnouncementIdentifier()).isEqualTo("LH:P1");
            assertThat(announcement.origin()).isEqualTo("LH_SOURCE");
            assertThat(announcement.isSupplyConfirmed()).isFalse();
            assertThat(announcement.getSupplyType()).isEqualTo(RentalType.HAPPY_HOUSING);
            assertThat(announcement.getProvider()).isEqualTo(AgencyCode.LH);
            AgencyComplex agencyComplex = agencyComplexes
                    .findAllByAnnouncementOrderByIdAsc(announcement).getFirst();
            assertThat(agencyComplex.getLinkMethod()).isEqualTo(ComplexLinkMethod.AUTO);
            assertThat(agencyComplex.linkedComplex().getId()).isEqualTo(complex.getId());
            // 정제는 공고 공급표(정본)를 쓰지 않는다. LH 원천의 형명·세대수·금액은 어디에도 옮기지 않는다.
            assertThat(supplyRows.findAllByAnnouncement(announcement)).isEmpty();
            // 정제는 기관 준비 단지만 만들고 정본 공고 단지는 만들지 않는다.
            assertThat(jdbc.sql("SELECT count(*) FROM announcement_complexes WHERE announcement_id = :id")
                    .param("id", announcement.getId()).query(Long.class).single()).isZero();
            return announcement.getId();
        });
        assertThat(sheetRows(id)).isEmpty();
        // LH 새 공고도 미확정으로 들어오므로 정제는 새 공고 알림을 쌓지 않는다. 알림은 공개할 때 쌓는다.
        verify(outbox, never()).appendNewAnnouncement(any(Announcement.class));
        // 작업실은 빈 정본에서 시작한다.
        boolean comparisonTables = ensureComparisonTables();
        try {
            var workspace = supplyCorrections.workspace(id);
            assertThat(workspace.supplyConfirmed()).isFalse();
            assertThat(workspace.sheet().housingTypes()).isEmpty();
        } finally {
            if (comparisonTables) { jdbc.sql("DROP TABLE admin_comparison_checks, admin_comparison_sources").update(); }
        }

        AnnouncementRefinementReport again = refinement.refineAll();

        assertThat(again.created()).isZero();
        assertThat(again.updated()).isZero();
        assertThat(again.agencyComplexes().created()).isZero();
        assertThat(again.agencyComplexes().updated()).isZero();
        // 공개 상세는 공고문 확인 전(supplyConfirmed false)이라 공급행을 보이지 않는다.
        AnnouncementDetailResponse detail = publicDetail(id);
        assertThat(detail.supplyConfirmed()).isFalse();
        assertThat(detail.supplyRows()).isEmpty();
    }

    @Test
    void LH_상세에_접수처가_있어도_새_공고에_접수처를_저장하지_않는다() {
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(1));
        detailsWithReception("P1", "동탄 행복주택 단지", ADDRESS);

        AnnouncementRefinementReport report = refinement.refineAll();

        assertThat(report.created()).isOne();
        assertThat(report.failed()).isZero();
        long id = followingLhPan("P1").getFirst().getId();
        assertThat(jdbc.sql("SELECT count(*) FROM announcement_reception_places WHERE announcement_id = :id")
                .param("id", id).query(Long.class).single()).isZero();
        assertThat(publicDetail(id).receptionPlaces()).isEmpty();
    }

    @Test
    void 정정_사유가_255자를_넘어도_자르지_않고_공고를_만든다() {
        String reason = "정".repeat(265);
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(1));
        List<LhAnnouncementDetailSourceView> rows = new ArrayList<>(
                detailRows("P1", "동탄 행복주택 단지", ADDRESS, today().plusDays(1).format(COMPACT_DATE)));
        rows.add(LhSourceViews.detail(2, "P1", new LhAnnouncementDetailSourceSnapshot("ETC_INFO", null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, reason, null)));
        lhStorage.replaceDetails("P1", request("P1").requestDescription(), rows);

        AnnouncementRefinementReport report = refinement.refineAll();

        assertThat(report.failed()).isZero();
        assertThat(followingLhPan("P1")).singleElement()
                .extracting(Announcement::getCorrectionCancellationReason).isEqualTo(reason);
    }

    @Test
    void 확정_전_공고는_원천에_남은_단지와만_잇는다() {
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(1));
        details("P1", "동탄 행복주택 단지", ADDRESS);
        refinement.refineAll();
        long id = followingLhPan("P1").getFirst().getId();
        assertThat(linkedComplexIds(id)).containsExactly(complex.getId());

        // LH가 상세에서 이 단지를 빼고 다른 단지만 남긴다. 빠진 준비 단지는 원천에 없는 단지가 되어 더는 잇지 않는다.
        details("P1", "다른 단지", "경기도 다른시 다른로 1");
        refinement.refineAll();

        assertThat(linkedComplexIds(id)).doesNotContain(complex.getId());
    }

    @Test
    void 공급_수집이_상세에_없는_이름으로_만들어_둔_준비_단지는_다시_정제하면_원천에_없는_단지가_된다() {
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(1));
        details("P1", "동탄 행복주택 단지", ADDRESS);
        refinement.refineAll();
        // 공급 수집을 지우기 전에는 공급 원천에만 나온 단지명도 주소 없는 준비 단지로 만들었다.
        inTransaction(() -> agencyComplexes.save(AgencyComplex.observe(
                followingLhPan("P1").getFirst(), "공급 원천에만 있던 단지", null, null)));

        assertThat(refinement.refineAll().failed()).isZero();

        inTransaction(() -> assertThat(agencyComplexes.findAllByAnnouncementOrderByIdAsc(
                        followingLhPan("P1").getFirst()))
                .extracting(AgencyComplex::getSourceComplexName, AgencyComplex::isPresentInSource)
                .containsExactly(tuple("동탄 행복주택 단지", true), tuple("공급 원천에만 있던 단지", false)));
    }

    @Test
    void 정제_보고서는_성공한_공고만_집계하고_실패한_공고의_중간_집계는_버리며_실패는_공고_ID와_함께_실패_목록에_남는다() {
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(1));
        details("P1", "동탄 행복주택 단지", ADDRESS);
        // 공고를 만들고 공고 수를 센 뒤 실패해 그 공고만 되돌린다.
        publish("P2", "실패할 공고", today().minusDays(1));
        details("P2", "실패할 단지", ADDRESS);
        doThrow(new IllegalStateException("주입한 실패")).when(scheduleWriter)
                .write(argThat(announcement -> announcement.getName().equals("실패할 공고")), any());
        publish("P3", "원천 없는 공고", today().minusDays(1));

        AnnouncementRefinementReport report = refinement.refineAll();

        assertThat(report).usingRecursiveComparison().ignoringFields("failures")
                .isEqualTo(new AnnouncementRefinementReport(3, 1, 0, 0, 0, 0, Map.of("SOURCES_MISSING", 1), 0, 0, 1,
                        List.of(), new AnnouncementRefinementReport.ComplexCounts(1, 0, 0, 0, 1, 0)));
        assertThat(report.failures()).hasSize(1);
        assertThat(followingLhPan("P2")).isEmpty();
        assertThat(refinementFailures()).containsExactly(Map.of("source_announcement_key", "LH:P2",
                "reason", "SOURCE_REFINEMENT_FAILED", "status", "PENDING"));

        reset(scheduleWriter);
        refinement.refineAll();

        assertThat(followingLhPan("P2")).hasSize(1);
        assertThat(refinementFailures()).containsExactly(Map.of("source_announcement_key", "LH:P2",
                "reason", "SOURCE_REFINEMENT_FAILED", "status", "RESOLVED"));
    }

    @Test
    void 준비_단지를_만든_뒤_실패해_되돌린_공고의_준비_단지는_보고서_집계에_넣지_않고_그_뒤에_성공한_공고는_센다() {
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(1));
        details("P1", "동탄 행복주택 단지", ADDRESS);
        // 준비 단지를 만들고 센 뒤 같은 트랜잭션에서 실패해 그 공고만 되돌린다.
        publish("P2", "실패할 공고", today().minusDays(1));
        details("P2", "실패할 단지", ADDRESS);
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("주입한 실패");
        }).when(complexLinker).observe(argThat(announcement -> announcement.getName().equals("실패할 공고")),
                any(), any(), any(), any());
        publish("P3", "동탄2 행복주택 입주자 모집", today().minusDays(1));
        details("P3", "동탄2 행복주택 단지", ADDRESS);

        AnnouncementRefinementReport report = refinement.refineAll();

        assertThat(report.created()).isEqualTo(2);
        assertThat(report.failed()).isOne();
        assertThat(followingLhPan("P2")).isEmpty();
        assertThat(jdbc.sql("SELECT source_complex_name FROM agency_complexes ORDER BY id").query(String.class).list())
                .containsExactly("동탄 행복주택 단지", "동탄2 행복주택 단지");
        assertThat(report.agencyComplexes())
                .isEqualTo(new AnnouncementRefinementReport.ComplexCounts(2, 0, 0, 0, 2, 0));
    }

    @Test
    @AcquiresOwnExecution
    @WithMockUser(roles = "ADMIN")
    void 공고가_없어도_원천_이름으로_검색하고_해석하지_못한_필드와_값을_확인한다() throws Exception {
        failedSchedule();

        mockMvc.perform(get(REVIEWS).param("domain", "announcement").param("keyword", "동탄"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].targetName").value("동탄 행복주택"))
                .andExpect(jsonPath("$.data.items[0].detail").value(containsString("접수 시작")))
                .andExpect(jsonPath("$.data.items[0].detail").value(containsString("20261301")));
    }

    @Test
    @AcquiresOwnExecution
    @WithMockUser(roles = "ADMIN")
    void 저장_원천_재정제는_실패를_갱신하고_성공한_한_건만_해결하며_중복_요청은_거절한다() throws Exception {
        long id = failedSchedule();
        mockMvc.perform(post(RETRY, id).with(csrf()).param("mode", "REFINE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.occurrenceCount").value(2));

        IngestExecutionExtension.owned(ownership, () -> {
            details("P1", "동탄", ADDRESS);
            details("P2", "수원", ADDRESS);
            return true;
        });
        mockMvc.perform(post(RETRY, id).with(csrf()).param("mode", "REFINE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("RESOLVED"))
                .andExpect(jsonPath("$.data.product.name").value("동탄 행복주택"));
        assertThat(followingLhPan("P2")).isEmpty();
        assertThat(jdbc.sql("SELECT status FROM announcement_refinement_failures WHERE source_announcement_key = 'LH:P2'")
                .query(String.class).single()).isEqualTo("PENDING");
        mockMvc.perform(post(RETRY, id).with(csrf()).param("mode", "RECOLLECT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("미해결")));
        verify(external, never()).detail(any());
    }

    @Test
    @AcquiresOwnExecution
    @WithMockUser(roles = "ADMIN")
    void 상세를_다시_받아_해당_공고만_정제한다() throws Exception {
        long id = failedSchedule();
        when(external.detail(any())).thenReturn(JsonMapper.builder().build().readTree("""
                [{"resHeader":[{"SS_CODE":"Y","RS_DTTM":"20260925120000"}],
                  "dsSbd":[{"LCC_NT_NM":"테스트 단지"}]}]
                """));

        mockMvc.perform(post(RETRY, id).with(csrf()).param("mode", "RECOLLECT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("RESOLVED"));
        verify(external).detail(request("P1").query());
        assertThat(followingLhPan("P1")).hasSize(1);
        assertThat(followingLhPan("P2")).isEmpty();
    }

    @Test
    @AcquiresOwnExecution
    @WithMockUser(roles = "ADMIN")
    void 재수집_실패는_정제_가능한_이전_상세가_있어도_공고를_만들지_않고_미해결로_둔다() throws Exception {
        long id = failedSchedule();
        IngestExecutionExtension.owned(ownership, () -> {
            details("P1", "동탄", ADDRESS);
            return true;
        });
        when(external.detail(any())).thenThrow(new ExternalDataRequestException("불완전 응답"));

        mockMvc.perform(post(RETRY, id).with(csrf()).param("mode", "RECOLLECT"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value(containsString("정제하지 않았습니다")));
        assertThat(followingLhPan("P1")).isEmpty();
        mockMvc.perform(get(REVIEWS + "/refinement/{id}", id))
                .andExpect(jsonPath("$.data.status").value("PENDING"));
        mockMvc.perform(post(RETRY, id).with(csrf()).param("mode", "REFINE"))
                .andExpect(jsonPath("$.data.status").value("RESOLVED"));
    }

    @Test
    @AcquiresOwnExecution
    @WithMockUser(roles = "ADMIN")
    void 목록의_조회_조건이_바뀌어_해당_상세가_없으면_보류하고_실패를_해결하지_않는다() throws Exception {
        long id = failedSchedule();
        jdbc.sql("UPDATE lh_announcement_catalog_entries SET supply_info_type_code = '060' WHERE pan_id = 'P1'")
                .update();

        mockMvc.perform(post(RETRY, id).with(csrf()).param("mode", "REFINE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("상세")));
        mockMvc.perform(get(REVIEWS + "/refinement/{id}", id))
                .andExpect(jsonPath("$.data.status").value("PENDING"));
        assertThat(followingLhPan("P1")).isEmpty();
    }

    @Test
    @AcquiresOwnExecution
    @WithMockUser(roles = "ADMIN")
    void 같은_공고_번호의_목록_행이_여럿이면_실패_기록의_원천_키에_해당하는_행만_다시_정제한다() throws Exception {
        long id = failedSchedule();
        IngestExecutionExtension.owned(ownership, () -> {
            LhAnnouncementRequest other = new LhAnnouncementRequest("P1", "03", "06", "07", "063");
            catalogEntries.add(new Entry(new LhAnnouncementCatalogSnapshot("P1", "03", "06", "07", "063",
                    "동탄 국민임대", "공고중", today().format(CATALOG_DATE), today().format(CATALOG_DATE),
                    today().plusDays(10).format(CATALOG_DATE), "https://apply.lh.or.kr/P1", ""), "{}"));
            catalog.store(List.copyOf(catalogEntries));
            lhStorage.replaceDetails("P1", other.requestDescription(), detailRows("P1", "동탄", ADDRESS,
                    today().plusDays(1).format(COMPACT_DATE)));
            return true;
        });

        mockMvc.perform(post(RETRY, id).with(csrf()).param("mode", "REFINE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.sourceKey").value("03:06:10:P1"))
                .andExpect(jsonPath("$.data.occurrenceCount").value(2));
        assertThat(followingLhPan("P1")).isEmpty();

        IngestExecutionExtension.owned(ownership, () -> {
            details("P1", "동탄", ADDRESS);
            return true;
        });
        mockMvc.perform(post(RETRY, id).with(csrf()).param("mode", "REFINE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("RESOLVED"))
                .andExpect(jsonPath("$.data.product.name").value("동탄 행복주택"));
    }

    private long failedSchedule() {
        IngestExecutionExtension.owned(ownership, () -> {
            publish("P1", "동탄 행복주택", today());
            publish("P2", "수원 행복주택", today());
            details("P1", "동탄", ADDRESS, "20261301");
            details("P2", "수원", ADDRESS, "20261301");
            return refinement.refineAll();
        });
        return jdbc.sql("SELECT id FROM announcement_refinement_failures WHERE source_announcement_key = 'LH:P1'")
                .query(Long.class).single();
    }

    private List<Map<String, Object>> refinementFailures() {
        return jdbc.sql("""
                SELECT source_announcement_key, reason, status FROM announcement_refinement_failures WHERE provider = 'LH'
                """).query().listOfRows();
    }

    @Test
    void 도로명과_건물번호가_같아도_다른_시의_단지에는_준비_단지를_연결하지_않는다() {
        publish("P1", "안산 행복주택 입주자 모집", today());
        details("P1", "안산 행복주택 단지", ADDRESS.replace("화성시", "안산시"));

        refinement.refineAll();

        inTransaction(() -> assertThat(agencyComplexes
                .findAllByAnnouncementOrderByIdAsc(followingLhPan("P1").getFirst())).singleElement()
                .satisfies(found -> assertThat(found.getHousingComplex()).isNull()));
    }

    @Test
    void 같은_주소와_유형의_단지가_둘이면_준비_단지를_연결하지_않는다() {
        complex("동탄 행복주택 2", "complex-2", ADDRESS, "HAPPY_HOUSING");
        // 공고일이 7일 넘게 지나 뒤늦게 만든 공고는 새 공고로 알리지 않는다.
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(8));
        details("P1", "동탄 행복주택 단지", ADDRESS);

        refinement.refineAll();

        long id = computeInTransaction(() -> {
            Announcement announcement = followingLhPan("P1").getFirst();
            assertThat(agencyComplexes.findAllByAnnouncementOrderByIdAsc(announcement)).singleElement()
                    .satisfies(found -> assertThat(found.getHousingComplex()).isNull());
            return announcement.getId();
        });
        assertThat(linkedComplexIds(id)).isEmpty();
        verify(outbox, never()).appendNewAnnouncement(any(Announcement.class));
    }

    @Test
    void 같은_LH_공고_ID의_기존_공고를_ID_그대로_이어받고_준비_단지를_만든다() {
        Long existingId = computeInTransaction(() -> {
            Announcement existing = announcements.save(AnnouncementFixture.announcement()
                    .sourceAnnouncementIdentifier("LH:P1").name("마이홈 공고").supplyType(RentalType.HAPPY_HOUSING)
                    .postedDate(today().minusDays(30)).applicationPeriod(today().minusDays(20), today().minusDays(10))
                    .winnerAnnouncementDate(today().plusDays(10)).originalUrl("https://example.com/a").build());
            return existing.getId();
        });
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(30));
        details("P1", "동탄 행복주택 단지", ADDRESS);

        AnnouncementRefinementReport report = refinement.refineAll();

        assertThat(report.created()).isZero();
        assertThat(report.reviewRequired()).isOne();
        inTransaction(() -> {
            Announcement adopted = followingLhPan("P1").getFirst();
            assertThat(adopted.getId()).isEqualTo(existingId);
            assertThat(agencyComplexes.findAllByAnnouncementOrderByIdAsc(adopted)).singleElement()
                    .satisfies(found -> assertThat(found.linkedComplex().getId()).isEqualTo(complex.getId()));
        });
        verify(outbox, never()).appendNewAnnouncement(any(Announcement.class));
    }

    @Test
    void 정본을_확정한_공고는_LH_정제를_다시_해도_공급표를_바꾸지_않는다() {
        Long existingId = computeInTransaction(() -> {
            Announcement existing = announcements.save(AnnouncementFixture.announcement()
                    .sourceAnnouncementIdentifier("LH:P1").name("마이홈 공고").supplyType(RentalType.HAPPY_HOUSING)
                    .postedDate(today().minusDays(30)).applicationPeriod(today().minusDays(20), today().minusDays(10))
                    .winnerAnnouncementDate(today().plusDays(10)).originalUrl("https://example.com/a").build());
            existing.recordAdminChange(FIXED_NOW);
            SupplyRow corrected = SupplyRowSeed.create(entities, existing, complex, area59, 0, "동탄 행복주택", "공고문 59",
                    "1111010100100010000", null, SupplyCategory.NEW_SUPPLY);
            ReflectionTestUtils.setField(corrected, "adminModified", true);
            supplyRows.save(corrected);
            new SupplySheetSeed(entities).row(corrected, 7);
            return existing.getId();
        });
        // 공고문이 정한 공급표('전체' 칸 하나에 모집수 7)를 LH 정제가 덮지 않는다. 신청형 이름은 공고문 이름 하나다.
        List<String> documentSheet = sheetRows(existingId);
        assertThat(documentSheet).containsExactly("동탄 행복주택|공고문 59|공고문 59|" + area59.getId() + "|7|전체//WINNER:7/");
        List<String> documentSheetIds = sheetIds(existingId);
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(30));
        details("P1", "동탄 행복주택 단지", ADDRESS);

        refinement.refineAll();

        assertThat(sheetRows(existingId)).isEqualTo(documentSheet);
        // 확정한 공고의 이름·일정이 LH와 달라 켜진 원천 확인을 관리자가 확인해 둔다.
        inTransaction(() -> announcements.findById(existingId).orElseThrow().acknowledgeSourceReview(FIXED_NOW));

        assertThat(refinement.refineAll().failed()).isZero();

        assertThat(sheetRows(existingId)).isEqualTo(documentSheet);
        assertThat(sheetIds(existingId)).isEqualTo(documentSheetIds);
        // 원천이 그대로이면 원천 확인을 다시 켜지 않는다.
        inTransaction(() -> assertThat(announcements.findById(existingId).orElseThrow().isSourceReviewRequired())
                .isFalse());
        // 공개 상세는 확정한 정본을 보인다.
        AnnouncementDetailResponse detail = publicDetail(existingId);
        assertThat(detail.supplyConfirmed()).isTrue();
        assertThat(detail.supplyRows()).extracting(SupplyRowResponse::totalSupplyHouseholdCount).containsExactly(7);
    }

    @Test
    void 정정공고는_원공고에_잇고_원공고의_같은_이름_공고_단지_연결을_이어받는다() {
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(5));
        details("P1", "동탄 행복주택 단지", ADDRESS);
        // 같은 공고일이고 공고 ID가 원공고보다 앞서도 원공고를 먼저 정제해 잇는다.
        publish("P0", "[정정공고] 동탄 행복주택 입주자 모집", today().minusDays(5));
        details("P0", "동탄 행복주택 단지", "주소 없음");

        AnnouncementRefinementReport report = refinement.refineAll();

        assertThat(report.revisionsLinked()).isOne();
        assertThat(report.agencyComplexes().inherited()).isOne();
        // 원공고와 정정공고 모두 미확정으로 들어와 정제는 알리지 않는다.
        verify(outbox, never()).appendNewAnnouncement(any(Announcement.class));
        inTransaction(() -> {
            Announcement revision = followingLhPan("P0").getFirst();
            assertThat(revision.getStatus()).isEqualTo(AnnouncementPublicationType.CORRECTION);
            assertThat(revision.getPreviousAnnouncement().followedSource()).isEqualTo(SourceKey.of(AgencyCode.LH, "P1"));
            assertThat(agencyComplexes.findAllByAnnouncementOrderByIdAsc(revision)).singleElement()
                    .satisfies(found -> assertThat(found.linkedComplex().getId()).isEqualTo(complex.getId()));
        });
    }

    /** 원공고에는 후속 공고가 하나만 이어진다. 휴지통에 넣은 정정공고가 이은 원공고도 다른 정정공고가 다시 잇지 않는다. */
    @Test
    void 휴지통에_넣은_정정공고가_이미_이은_원공고는_다른_정정공고의_원공고로_고르지_않는다() {
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(5));
        details("P1", "동탄 행복주택 단지", ADDRESS);
        publish("P2", "[정정공고] 동탄 행복주택 입주자 모집", today().minusDays(3));
        details("P2", "동탄 행복주택 단지", ADDRESS);
        refinement.refineAll();
        inTransaction(() -> followingLhPan("P2").getFirst().moveToTrash(FIXED_NOW));
        publish("P3", "[정정공고] 동탄 행복주택 입주자 모집", today().minusDays(1));
        details("P3", "동탄 행복주택 단지", ADDRESS);

        AnnouncementRefinementReport report = refinement.refineAll();

        assertThat(report.failed()).isZero();
        assertThat(report.revisionsUnlinked()).isOne();
        inTransaction(() -> assertThat(followingLhPan("P3").getFirst()
                .getPreviousAnnouncement()).isNull());
    }

    /** 원공고는 같은 기관의 공고에서 찾으므로, LH 원천으로 들어오지 않고 관리자가 등록한 LH 공고도 원공고가 된다. */
    @Test
    void 정정공고는_관리자가_등록한_같은_기관_원공고에도_잇는다() {
        Long originalId = computeInTransaction(() -> announcements.save(AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier(SourceKey.adminAnnouncement("1").value())
                .name("동탄 행복주택 입주자 모집").supplyType(RentalType.HAPPY_HOUSING)
                .postedDate(today().minusDays(10)).applicationPeriod(today().minusDays(5), today().plusDays(5))
                .winnerAnnouncementDate(today().plusDays(20)).originalUrl("https://example.com/admin").build())
                .getId());
        publish("P1", "[정정공고] 동탄 행복주택 입주자 모집", today().minusDays(1));
        details("P1", "동탄 행복주택 단지", ADDRESS);

        AnnouncementRefinementReport report = refinement.refineAll();

        assertThat(report.revisionsLinked()).isOne();
        inTransaction(() -> assertThat(followingLhPan("P1").getFirst()
                .getPreviousAnnouncement().getId()).isEqualTo(originalId));
    }

    @Test
    void 정정공고는_이름이_같아도_다른_기관의_공고에는_잇지_않는다() {
        computeInTransaction(() -> announcements.save(AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("SH:1").provider(AgencyCode.SH)
                .name("동탄 행복주택 입주자 모집").supplyType(RentalType.HAPPY_HOUSING)
                .postedDate(today().minusDays(10)).applicationPeriod(today().minusDays(5), today().plusDays(5))
                .winnerAnnouncementDate(today().plusDays(20)).originalUrl("https://example.com/sh").build())
                .getId());
        publish("P1", "[정정공고] 동탄 행복주택 입주자 모집", today().minusDays(1));
        details("P1", "동탄 행복주택 단지", ADDRESS);

        AnnouncementRefinementReport report = refinement.refineAll();

        assertThat(report.revisionsLinked()).isZero();
        assertThat(report.revisionsUnlinked()).isOne();
        inTransaction(() -> assertThat(followingLhPan("P1").getFirst()
                .getPreviousAnnouncement()).isNull());
    }

    @Test
    void 공급유형을_정할_수_없는_공고는_실패가_아니라_보류로_세고_공고를_만들지_않는다() {
        // 공공임대(08)는 공급정보 구분이 5년·10년(060)이나 50년(061)일 때만 공급유형을 정한다.
        catalog.store(List.of(new Entry(new LhAnnouncementCatalogSnapshot("P1", "03", "06", "08", "063",
                "유형을 모르는 공고", "공고중", today().minusDays(1).format(CATALOG_DATE),
                today().minusDays(1).format(CATALOG_DATE), today().plusDays(10).format(CATALOG_DATE),
                "https://apply.lh.or.kr/P1", ""), "{}")));
        lhStorage.replaceDetails("P1", new LhAnnouncementRequest("P1", "03", "06", "08", "063").requestDescription(),
                detailRows("P1", "동탄 행복주택 단지", ADDRESS, today().plusDays(1).format(COMPACT_DATE)));

        AnnouncementRefinementReport report = refinement.refineAll();

        assertThat(report.targetCount()).isOne();
        assertThat(report.held()).containsExactly(Map.entry("UNTRANSLATABLE", 1));
        assertThat(report.failed()).isZero();
        assertThat(followingLhPan("P1")).isEmpty();
        assertThat(refinementFailures()).isEmpty();
    }

    @Test
    void 매입임대_공고는_주택목록_첨부와_접수_일정을_가진_미확정_공고로_만들고_공개하지_않는다() throws IOException {
        catalog.store(List.of(new Entry(new LhAnnouncementCatalogSnapshot("P1", "03", "13", "26", "131",
                "[전북지역본부]2026년 3차 청년매입임대주택 예비입주자 모집공고", "공고중", "2026.09.30", "2026.09.30",
                "2026.10.14", "https://apply.lh.or.kr/P1", ""), "{}")));
        try (InputStream response = getClass().getResourceAsStream("/ingest/lh/detail-131-excerpt.json")) {
            lhStorage.replaceDetails("P1",
                    new LhAnnouncementRequest("P1", "03", "13", "26", "131").requestDescription(),
                    LhAnnouncementDetailFixtures.sources("P1", JsonMapper.builder().build().readTree(response)));
        }

        AnnouncementRefinementReport report = refinement.refineAll();

        assertThat(report.created()).isOne();
        long id = computeInTransaction(() -> {
            Announcement announcement = followingLhPan("P1").getFirst();
            assertThat(announcement.getSupplyType()).isEqualTo(RentalType.PURCHASED_RENTAL);
            assertThat(announcement.isPublished()).isFalse();
            return announcement.getId();
        });
        assertThat(scheduleRows(id)).contains("접수|2026-10-12 10:00:00|2026-10-14 16:10:00");
        assertThat(jdbc.sql("SELECT file_name FROM announcement_attachments WHERE announcement_id = :id")
                .param("id", id).query(String.class).list())
                .contains("(전북지역본부)26년3차청년매입임대공급주택목록.xlsx").hasSize(4);
        assertThatThrownBy(() -> publicAnnouncements.getAnnouncement(id))
                .isInstanceOf(AnnouncementNotFoundException.class);
    }

    @Test
    void 주택목록이_없는_매입임대는_새로_만들지_않지만_이미_만든_공고의_변경과_취소는_반영한다() throws IOException {
        purchased("P1", "청년매입임대주택 예비입주자 모집공고", true);
        purchased("P3", "[취소공고] 목록 없이 올라온 매입임대 모집공고", false);
        refinement.refineAll();
        assertThat(followingLhPan("P3")).as("원공고를 받은 적이 없다").isEmpty();

        purchased("P1", "청년매입임대주택 예비입주자 모집공고(접수 연장)", false);
        purchased("P2", "[취소공고] 청년매입임대주택 예비입주자 모집공고(접수 연장)", false);
        purchased("P4", "목록 없는 매입임대 모집공고", false);
        AnnouncementRefinementReport report = refinement.refineAll();

        assertThat(report.held()).containsExactly(Map.entry("UNTRANSLATABLE", 2));
        assertThat(followingLhPan("P4")).isEmpty();
        inTransaction(() -> {
            Announcement original = followingLhPan("P1").getFirst();
            assertThat(original.getName()).endsWith("(접수 연장)");
            Announcement cancelled = followingLhPan("P2").getFirst();
            assertThat(cancelled.getStatus()).isEqualTo(AnnouncementPublicationType.CANCELLATION);
            assertThat(cancelled.getPreviousAnnouncement()).isEqualTo(original);
            assertThat(cancelled.isPublished()).isFalse();
        });
    }

    @Test
    void 주택목록이_없는_매입임대_취소공고가_원공고보다_먼저_정제되면_마무리에서_만들고_그때까지_정제를_마친_것으로_보지_않는다() throws IOException {
        purchased("P1", "청년매입임대주택 예비입주자 모집공고", true);
        purchased("P0", "[취소공고] 청년매입임대주택 예비입주자 모집공고", false);
        var run = refinement.begin();

        run.refineBundle(List.of("P0"), List.of(sourceKeyOf("P0")));
        assertThat(followingLhPan("P0")).isEmpty();
        assertThat(refinedAt("P0")).as("다음 증분 수집이 다시 받아야 한다").isEmpty();
        run.refineBundle(List.of("P1"), List.of(sourceKeyOf("P1")));
        run.finish(Instant.MAX, List.of("P0", "P1"), true);

        assertThat(run.report().revisionsLinked()).isOne();
        assertThat(run.report().revisionsUnlinked()).isZero();
        assertThat(refinedAt("P1")).isPresent();
        inTransaction(() -> assertThat(followingLhPan("P0").getFirst().getPreviousAnnouncement().followedSource())
                .isEqualTo(SourceKey.of(AgencyCode.LH, "P1")));
    }

    private Optional<LocalDateTime> refinedAt(String panId) {
        return jdbc.sql("SELECT refined_at FROM lh_announcement_catalog_entries WHERE pan_id = :panId AND refined_at IS NOT NULL")
                .param("panId", panId).query(LocalDateTime.class).optional();
    }

    private void purchased(String panId, String name, boolean withHomeList) throws IOException {
        catalogEntries.removeIf(entry -> entry.snapshot().panId().equals(panId));
        catalogEntries.add(new Entry(new LhAnnouncementCatalogSnapshot(panId, "03", "13", "26", "131", name, "공고중",
                "2026.09.30", "2026.09.30", "2026.10.14", "https://apply.lh.or.kr/" + panId, ""), "{}"));
        catalog.store(List.copyOf(catalogEntries));
        try (InputStream response = getClass().getResourceAsStream("/ingest/lh/detail-131-excerpt.json")) {
            lhStorage.replaceDetails(panId, new LhAnnouncementRequest(panId, "03", "13", "26", "131").requestDescription(),
                    LhAnnouncementDetailFixtures.sources(panId, JsonMapper.builder().build().readTree(response)).stream()
                            .filter(row -> withHomeList || row.getName() == null || !row.getName().endsWith(".xlsx")).toList());
        }
    }

    /** 게시판(SH·GH)은 정정공고보다 90일 넘게 이른 원공고를 잇지 않지만 LH는 기간 제한 없이 같은 기관 공고에서 찾는다. */
    @Test
    void 정정공고는_90일보다_오래된_LH_원공고에도_잇는다() {
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(200));
        details("P1", "동탄 행복주택 단지", ADDRESS);
        publish("P2", "[정정공고] 동탄 행복주택 입주자 모집", today().minusDays(1));
        details("P2", "동탄 행복주택 단지", ADDRESS);

        AnnouncementRefinementReport report = refinement.refineAll();

        assertThat(report.revisionsLinked()).isOne();
        inTransaction(() -> assertThat(followingLhPan("P2").getFirst().getPreviousAnnouncement()
                .followedSource()).isEqualTo(SourceKey.of(AgencyCode.LH, "P1")));
    }

    @Test
    void 정정공고_묶음이_원공고_묶음보다_먼저_끝나도_마무리에서_원공고에_잇고_공고_단지_연결을_이어받는다() {
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(5));
        details("P1", "동탄 행복주택 단지", ADDRESS);
        publish("P0", "[정정공고] 동탄 행복주택 입주자 모집", today().minusDays(5));
        details("P0", "동탄 행복주택 단지", "주소 없음");
        var run = refinement.begin();

        // 정정공고 묶음이 먼저 끝나면 이어 갈 원공고가 없다.
        run.refineBundle(List.of("P0"), List.of(sourceKeyOf("P0")));
        inTransaction(() -> assertThat(followingLhPan("P0").getFirst()
                .getPreviousAnnouncement()).isNull());
        run.refineBundle(List.of("P1"), List.of(sourceKeyOf("P1")));
        run.finish(Instant.MAX, List.of("P0", "P1"), true);

        var report = run.report();
        assertThat(report.revisionsLinked()).isOne();
        assertThat(report.revisionsUnlinked()).isZero();
        // 다시 정제한 정정공고를 공고 수로 두 번 세지 않는다.
        assertThat(report.targetCount()).isEqualTo(2);
        assertThat(report.created()).isEqualTo(2);
        assertThat(report.agencyComplexes().inherited()).isOne();
        verify(outbox, never()).appendNewAnnouncement(any(Announcement.class));
        inTransaction(() -> assertThat(followingLhPan("P0").getFirst()
                .getPreviousAnnouncement().followedSource()).isEqualTo(SourceKey.of(AgencyCode.LH, "P1")));
    }

    @ParameterizedTest
    @CsvSource({"P0, P2", "P2, P0"})
    void 원공고_없이_같은_이름의_정정공고가_서로를_이전_공고로_잇는_순환을_만들지_않는다(String first, String second) {
        for (String panId : List.of("P0", "P2")) {
            publish(panId, "[정정공고] 동탄 행복주택 입주자 모집", today().minusDays(5));
            details(panId, "동탄 행복주택 단지", ADDRESS);
        }
        var run = refinement.begin();

        // 먼저 정제한 정정공고는 이을 공고가 없고, 다음 정정공고는 먼저 것을 이전 공고로 잇는다.
        run.refineBundle(List.of(first), List.of(sourceKeyOf(first)));
        run.refineBundle(List.of(second), List.of(sourceKeyOf(second)));
        // 마무리는 이어지지 않은 정정공고를 다시 잇는다. 자기를 이전 공고로 둔 공고를 고르면 순환이 된다.
        run.finish(Instant.MAX, List.of(first, second), true);
        refinement.refineAll();

        inTransaction(() -> {
            Announcement firstRevision = followingLhPan(first).getFirst();
            Announcement secondRevision = followingLhPan(second).getFirst();
            assertThat(secondRevision.getPreviousAnnouncement().getId()).isEqualTo(firstRevision.getId());
            assertThat(firstRevision.getPreviousAnnouncement()).isNull();
        });
    }

    private String sourceKeyOf(String panId) {
        return jdbc.sql("SELECT source_key FROM lh_announcement_catalog_entries WHERE pan_id = ?").param(panId)
                .query(String.class).single();
    }

    @Test
    void 관리자가_휴지통에_넣은_LH_공고는_되살리거나_새로_만들지_않는다() {
        computeInTransaction(() -> {
            Announcement trashed = announcements.save(AnnouncementFixture.announcement()
                    .sourceAnnouncementIdentifier("LH:P1").name("마이홈 공고").supplyType(RentalType.HAPPY_HOUSING)
                    .postedDate(today().minusDays(30)).applicationPeriod(today().minusDays(20), today().minusDays(10))
                    .winnerAnnouncementDate(today().plusDays(10)).originalUrl("https://example.com/a").build());
            trashed.moveToTrash(FIXED_NOW);
            return trashed.getId();
        });
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(1));
        details("P1", "동탄 행복주택 단지", ADDRESS);

        AnnouncementRefinementReport report = refinement.refineAll();

        assertThat(report.created()).isZero();
        assertThat(report.trashed()).isOne();
        assertThat(followingLhPan("P1")).singleElement()
                .satisfies(found -> assertThat(found.isAdminDeleted()).isTrue());
    }

    @Test
    @WithMockUser(username = "operator", roles = "ADMIN")
    void 준비_단지는_작업실에_참고로만_보이고_관리자_연결_변경은_준비_단지_ID를_거절한다() throws Exception {
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(1));
        details("P1", "동탄 행복주택 단지", ADDRESS);
        refinement.refineAll();
        HousingComplex other = complex("동탄 행복주택 2단지", "complex-2", "경기도 화성시 동탄대로 200", "HAPPY_HOUSING");
        boolean comparisonTables = ensureComparisonTables();
        try {
            long id = followingLhPan("P1").getFirst().getId();
            var before = supplyCorrections.workspace(id);
            // 정제가 만든 단지는 준비 단지이고, 정본 공고 단지는 공고문으로 확정할 때 생긴다.
            assertThat(before.announcementComplexes()).isEmpty();
            var view = before.agencyComplexes().getFirst();
            // 준비 단지 이름이 원천 단지명이다. 화면은 이 주소로 PDF 단지를 준비 단지에 대응한다.
            assertThat(view.name()).isEqualTo("동탄 행복주택 단지");
            assertThat(view.roadAddress()).isEqualTo(ADDRESS);
            assertThat(view.linkMethod()).isEqualTo("AUTO");
            assertThat(view.housingComplexId()).isEqualTo(complex.getId());
            assertThat(view.presentInSource()).isTrue();

            assertThatThrownBy(() -> supplyCorrections.linkAnnouncementComplex(id, view.id(),
                    new SupplyCorrection.ComplexLinkRequest(before.snapshotToken(), other.getId()), "operator"))
                    .isInstanceOf(AdminDataInvalidException.class).hasMessageContaining("이 공고의 공고 단지가 아닙니다");

            var after = supplyCorrections.workspace(id);
            assertThat(after.agencyComplexes().getFirst().linkMethod()).isEqualTo("AUTO");
            assertThat(after.agencyComplexes().getFirst().housingComplexId()).isEqualTo(complex.getId());
            assertThat(announcements.findById(id).orElseThrow().isSupplyConfirmed()).isFalse();
        } finally {
            if (comparisonTables) { jdbc.sql("DROP TABLE admin_comparison_checks, admin_comparison_sources").update(); }
        }
    }

    @Test
    void 접수_시작일이_별도안내인_신규공고는_공고일로_대체하지_않고_기간_없이_미확정으로_만들며_원천이_기간을_주면_따른다() {
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(1));
        details("P1", "동탄 행복주택 단지", ADDRESS, "별도 안내");

        var report = refinement.refineAll();
        assertThat(report.failed()).isZero();
        assertThat(report.created()).isOne();
        assertThat(announcements.findAll()).singleElement().satisfies(announcement -> {
            assertThat(announcement.isPublished()).isFalse();
            assertThat(announcement.getApplicationStartDate()).isNull();
            assertThat(announcement.getApplicationEndDate()).isNull();
        });
        assertThat(jdbc.sql("SELECT count(*) FROM notification_outbox_events").query(Long.class).single()).isZero();

        details("P1", "동탄 행복주택 단지", ADDRESS);
        refinement.refineAll();
        assertThat(announcements.findAll()).singleElement().satisfies(announcement ->
                assertThat(announcement.getApplicationStartDate()).isEqualTo(today().plusDays(1)));
    }

    /** 기관마다 같은 일정 규칙이다. 원천이 기간을 읽지 못하면 손대지 않은 공고는 기간을 비우고, 일정을 확인한 공고는 지키며 원천 확인도 켜지 않는다. */
    @Test
    void 원천_접수시작일이_없어지면_공고일로_바꾸지_않고_손대지_않은_공고는_기간을_비우며_일정을_확인한_공고는_지킨다() {
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(1));
        details("P1", "동탄 행복주택 단지", ADDRESS);
        publish("P2", "오산 행복주택 입주자 모집", today().minusDays(1));
        details("P2", "오산 행복주택 단지", "경기도 오산시 1");
        refinement.refineAll();
        inTransaction(() -> followingLhPan("P2").getFirst()
                .confirmApplicationPeriod(today().plusDays(1), today().plusDays(5), FIXED_NOW));

        details("P1", "동탄 행복주택 단지", ADDRESS, "별도 안내");
        details("P2", "오산 행복주택 단지", "경기도 오산시 1", "별도 안내");
        assertThat(refinement.refineAll().failed()).isZero();

        inTransaction(() -> {
            Announcement untouched = followingLhPan("P1").getFirst();
            assertThat(untouched.getApplicationStartDate()).isNull();
            Announcement reviewed = followingLhPan("P2").getFirst();
            assertThat(reviewed.getApplicationStartDate()).isEqualTo(today().plusDays(1));
            assertThat(reviewed.isSourceReviewRequired()).isFalse();
        });
    }

    /**
     * 확정(공개된 LH 공고가 마이그레이션으로 옮겨진 상태)과 확정 대기 공고는 원천 일정이 바뀌어도 공고 접수 기간과 일정 행을 함께 지키고 원천
     * 확인을 켠다. 공고 날짜만 지키고 일정 행은 원천을 따르면 상세 화면의 일정이 공고 접수 기간과 어긋난다.
     */
    @ParameterizedTest
    @ValueSource(strings = {"CONFIRMED", "CONFIRMED_PENDING"})
    void 확정_공고는_원천_일정이_바뀌어도_접수_기간과_일정_행을_지키고_원천_확인을_켠다(String lifecycle) {
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(1));
        details("P1", "동탄 행복주택 단지", ADDRESS);
        refinement.refineAll();
        jdbc.sql("""
                UPDATE announcements SET lifecycle_state = :lifecycle,
                    supply_type = coalesce(supply_type, 'HAPPY_HOUSING'), recruitment_type = coalesce(recruitment_type, 'NEW')
                WHERE followed_source_key = 'LH:P1'
                """).param("lifecycle", lifecycle).update();
        long id = jdbc.sql("SELECT id FROM announcements WHERE followed_source_key = 'LH:P1'").query(Long.class)
                .single();
        List<String> rowsBefore = scheduleRows(id);
        assertThat(rowsBefore).isNotEmpty();

        details("P1", "동탄 행복주택 단지", ADDRESS, today().plusDays(2).format(COMPACT_DATE));
        assertThat(refinement.refineAll().failed()).isZero();

        inTransaction(() -> {
            Announcement announcement = announcements.findById(id).orElseThrow();
            assertThat(announcement.getApplicationStartDate()).isEqualTo(today().plusDays(1));
            assertThat(announcement.isSourceReviewRequired()).isTrue();
        });
        assertThat(scheduleRows(id)).isEqualTo(rowsBefore);
    }

    /** 관리자 보정은 수집·정제와 함께 돌 수 있다. 정제는 확정하는 중인 공고를 기다렸다가 확정된 상태로 다시 판단해야 한다. */
    @Test
    void 정제는_같은_공고를_확정하는_저장이_끝나기를_기다렸다가_확정한_값을_덮지_않는다() throws Exception {
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(1));
        details("P1", "동탄 행복주택 단지", ADDRESS);
        refinement.refineAll();
        long id = followingLhPan("P1").getFirst().getId();
        details("P1", "동탄 행복주택 단지", ADDRESS, today().plusDays(2).format(COMPACT_DATE));
        var locked = new CountDownLatch(1);
        var confirming = CompletableFuture.runAsync(() -> inTransaction(() -> {
            jdbc.sql("""
                    UPDATE announcements SET lifecycle_state = 'CONFIRMED', name = '관리자가 확정한 이름',
                        recruitment_type = coalesce(recruitment_type, 'NEW'), version = version + 1 WHERE id = :id
                    """).param("id", id).update();
            locked.countDown();
            awaitBlockedByThisTransaction();
        }));
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

        AnnouncementRefinementReport report = refinement.refineAll();

        confirming.get(10, TimeUnit.SECONDS);
        assertThat(report.failed()).isZero();
        inTransaction(() -> {
            Announcement announcement = announcements.findById(id).orElseThrow();
            assertThat(announcement.getName()).isEqualTo("관리자가 확정한 이름");
            assertThat(announcement.getApplicationStartDate()).isEqualTo(today().plusDays(1));
            assertThat(announcement.isSourceReviewRequired()).isTrue();
        });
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
        throw new AssertionError("정제가 공고 행 잠금을 기다리지 않았다");
    }

    /**
     * 접수 기간·발표일은 그대로이고 원천 일정 행만 바뀌어도(다른 단지의 일정 행이 더해짐) 확정·확정 대기 공고는 일정 행을 지키고 원천 확인을
     * 켠다. 공고 값은 원천과 같으므로 일정 행을 맞춘 결과(지키는 행이 원천과 다름)가 원천 관찰에 넘어가야만 켜진다.
     */
    @ParameterizedTest
    @ValueSource(strings = {"CONFIRMED", "CONFIRMED_PENDING"})
    void 확정_공고는_접수_기간이_같아도_원천_일정_행만_바뀌면_일정_행을_지키고_원천_확인을_켠다(String lifecycle) {
        publish("P1", "동탄 행복주택 입주자 모집", today().minusDays(1));
        details("P1", "동탄 행복주택 단지", ADDRESS);
        refinement.refineAll();
        jdbc.sql("""
                UPDATE announcements SET lifecycle_state = :lifecycle,
                    supply_type = coalesce(supply_type, 'HAPPY_HOUSING'), recruitment_type = coalesce(recruitment_type, 'NEW')
                WHERE followed_source_key = 'LH:P1'
                """).param("lifecycle", lifecycle).update();
        long id = jdbc.sql("SELECT id FROM announcements WHERE followed_source_key = 'LH:P1'").query(Long.class)
                .single();
        List<String> rowsBefore = scheduleRows(id);
        assertThat(rowsBefore).isNotEmpty();
        inTransaction(() -> assertThat(announcements.findById(id).orElseThrow().isSourceReviewRequired()).isFalse());

        String start = today().plusDays(1).format(COMPACT_DATE);
        List<LhAnnouncementDetailSourceView> rows = new ArrayList<>(detailRows("P1", "동탄 행복주택 단지", ADDRESS, start));
        rows.add(LhSourceViews.detail(2, "P1", new LhAnnouncementDetailSourceSnapshot("SCHEDULE", "동탄 행복주택 2단지",
                null, null, null, null, null, null, null, null, start, today().plusDays(3).format(COMPACT_DATE),
                today().plusDays(20).format(COMPACT_DATE), null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null)));
        lhStorage.replaceDetails("P1", request("P1").requestDescription(), rows);
        assertThat(refinement.refineAll().failed()).isZero();

        inTransaction(() -> {
            Announcement announcement = announcements.findById(id).orElseThrow();
            assertThat(announcement.getApplicationStartDate()).isEqualTo(today().plusDays(1));
            assertThat(announcement.isSourceReviewRequired()).isTrue();
        });
        assertThat(scheduleRows(id)).isEqualTo(rowsBefore);
    }

    private List<String> scheduleRows(long announcementId) {
        return jdbc.sql("""
                SELECT name || '|' || coalesce(start_at::text, '-') || '|' || coalesce(end_at::text, '-')
                FROM announcement_schedules WHERE announcement_id = :id ORDER BY display_order, id
                """).param("id", announcementId).query(String.class).list();
    }

    private void publish(String panId, String name, LocalDate noticeDate) {
        catalogEntries.removeIf(entry -> entry.snapshot().panId().equals(panId));
        catalogEntries.add(new Entry(new LhAnnouncementCatalogSnapshot(panId, "03", "06", "10", "063", name, "공고중",
                noticeDate.format(CATALOG_DATE), noticeDate.format(CATALOG_DATE),
                today().plusDays(10).format(CATALOG_DATE), "https://apply.lh.or.kr/" + panId, ""), "{}"));
        catalog.store(List.copyOf(catalogEntries));
    }

    private void details(String panId, String complexName, String address) {
        details(panId, complexName, address, today().plusDays(1).format(COMPACT_DATE));
    }

    private void details(String panId, String complexName, String address, String start) {
        lhStorage.replaceDetails(panId, request(panId).requestDescription(),
                detailRows(panId, complexName, address, start));
    }

    private void detailsWithReception(String panId, String complexName, String address) {
        List<LhAnnouncementDetailSourceView> rows = new ArrayList<>(
                detailRows(panId, complexName, address, today().plusDays(1).format(COMPACT_DATE)));
        rows.add(LhSourceViews.detail(2, panId, new LhAnnouncementDetailSourceSnapshot("RECEPTION", complexName,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                "경기도 화성시 접수로 1", "LH 경기남부지역본부", null, null, "1600-1004", null, null, null, null,
                null, null, null)));
        lhStorage.replaceDetails(panId, request(panId).requestDescription(), rows);
    }

    private List<LhAnnouncementDetailSourceView> detailRows(String panId, String complexName, String address,
            String start) {
        String end = today().plusDays(3).format(COMPACT_DATE);
        if ("별도 안내".equals(start)) {
            end = "별도 안내";
        }
        String winner = today().plusDays(20).format(COMPACT_DATE);
        return List.of(
                LhSourceViews.detail(0, panId, new LhAnnouncementDetailSourceSnapshot("COMPLEX", complexName, address,
                        null, "100", null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                        null, null, null, null, null, null, null, null, null, null, null)),
                LhSourceViews.detail(1, panId, new LhAnnouncementDetailSourceSnapshot("SCHEDULE", complexName, null,
                        null, null, null, null, null, null, null, start, end, winner, null, null, null, null, null,
                        null, null, null, null, null, null, null, null, null, null, null, null)));
    }

    private LhAnnouncementRequest request(String panId) {
        return new LhAnnouncementRequest(panId, "03", "06", "10", "063");
    }

    private HousingComplex complex(String name, String identifier, String roadAddress, String supplyType) {
        return complexes.save(HousingComplex.create(name, identifier, RentalType.fromStoredValue(supplyType),
                Address.create(roadAddress, "4159010100100010000", "4159010100", "41", "41590",
                        new BigDecimal("37.2"), new BigDecimal("127.1")),
                100, AgencyCode.LH, null, "INDIVIDUAL", "APARTMENT", "CORRIDOR", true, 80, null, null));
    }

    /** 공급 보정 작업실은 비교 검토 테이블을 읽는다. 이 테스트 스키마에는 없어 테스트 동안만 만든다. 만들었으면 true다. */
    private boolean ensureComparisonTables() {
        boolean missing = jdbc.sql("SELECT to_regclass('admin_comparison_sources') IS NULL").query(Boolean.class).single();
        if (missing) {
            try {
                jdbc.sql(new String(new ClassPathResource("db/migration/V20261016_01__quality_comparison_workflow.sql")
                        .getInputStream().readAllBytes(), StandardCharsets.UTF_8)).update();
            }
            catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
        return missing;
    }

    /**
     * 공급 읽기 입구로 읽은 공고 공급표(정본)의 보이는 공급행을 "원천 단지명|원천 형명|표시 형명|주택타입 ID|행 모집수|칸들"로 읽는다.
     * 칸은 공급표 순서대로 "대상/신청 조건/수량 묶음/보증금:월임대료"다. 확정 전 공고는 비어 있다.
     */
    private List<String> sheetRows(long announcementId) {
        return computeInTransaction(() -> {
            SupplySheet sheet = supplies.read(announcements.findById(announcementId).orElseThrow()).sheet();
            return sheet.rows().stream().map(row -> String.join("|", row.sourceComplexName(),
                    row.sourceHousingTypeName(), row.displayTypeName(),
                    String.valueOf(row.housingType() == null ? null : row.housingType().getId()),
                    String.valueOf(sheet.rowCount(row.id(), SupplyQuota.Kind.WINNER)),
                    sheet.cells(row.id()).stream().map(cell -> String.join("/", cell.label(),
                            cell.applicationCondition(),
                            quotas(sheet, cell),
                            sheet.lease(cell).map(lease -> lease.amounts().rentalDeposit().toBigInteger() + ":"
                                    + lease.amounts().monthlyRent().toBigInteger()).orElse("")))
                            .collect(Collectors.joining(",")))).toList();
        });
    }

    private static String quotas(SupplySheet sheet, SupplySheet.Cell cell) {
        Integer own = sheet.ownCount(cell, SupplyQuota.Kind.WINNER);
        return own == null ? "" : "WINNER:" + own;
    }

    private List<Long> linkedComplexIds(long announcementId) {
        return jdbc.sql("SELECT links.housing_complex_id FROM (" + AnnouncementHousingComplex.LINKS
                + ") links WHERE links.announcement_id = :id").param("id", announcementId).query(Long.class).list();
    }

    private AnnouncementDetailResponse publicDetail(long announcementId) {
        inTransaction(() -> announcements.findById(announcementId).orElseThrow()
                .publish(complexes.findAllById(linkedComplexIds(announcementId))));
        return publicAnnouncements.getAnnouncement(announcementId);
    }

    /** 공고의 공급대상·칸 ID. 다시 써도 같은 대상·칸이면 ID가 그대로여야 한다. */
    private List<String> sheetIds(long announcementId) {
        SupplySheetView sheet = sheetViews.read(announcementId);
        List<String> ids = new ArrayList<>();
        sheet.targets().forEach(target -> ids.add(target.key()));
        sheet.cells().forEach(cell -> ids.add(cell.key() + "@" + cell.housingType() + "/" + cell.target()));
        return ids;
    }

    private static LocalDate today() {
        return LocalDate.now();
    }

    private <T> T computeInTransaction(Supplier<T> action) {
        return transactions.execute(status -> action.get());
    }

    private void inTransaction(Runnable action) {
        transactions.executeWithoutResult(status -> action.run());
    }

    /** 그 LH 공고 ID를 원천 키로 따르는 공고. */
    private List<Announcement> followingLhPan(String panId) {
        return announcements.findAllFollowing(SourceKey.of(AgencyCode.LH, panId).value());
    }
}
