package com.toadzip.backend.ingest.gh.refinement.service;

import com.toadzip.backend.ingest.collection.board.service.BoardAnnouncementCollection;
import com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementSource;
import com.toadzip.backend.ingest.refinement.service.BoardAnnouncementRefinementService;
import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementBoard.RENTAL_HOUSE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.toadzip.backend.announcement.fixture.AnnouncementStateChanges;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.service.AdminAnnouncementManagementService;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.ingest.collection.fixture.GhAnnouncementFixtures;
import com.toadzip.backend.ingest.collection.fixture.GhAnnouncementFixtures.Row;
import com.toadzip.backend.ingest.gh.collection.repository.GhAnnouncementExternalRepository;
import com.toadzip.backend.ingest.gh.collection.repository.GhAnnouncementSourceRepository;
import com.toadzip.backend.ingest.failure.repository.ExternalDataCollectionFailureRepository;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionExtension;
import com.toadzip.backend.ingest.refinement.service.BoardRefinementSource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineStep;
import com.toadzip.backend.ingest.pipeline.job.DataPipelineJob;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(IngestExecutionExtension.class)
@SpringBootTest(properties = {"ingest.gh.request-interval=0s", "ingest.gh.lookback-days=0"})
@ActiveProfiles("test")
class GhAnnouncementRefinementIntegrationTest {

    private static final Row ROW = new Row("801", "국민임대", "다산 국민임대주택 예비입주자 모집공고", "2026-07-10");
    private static final Row OTHER = new Row("802", "행복주택", "안양관양 행복주택 입주자 모집공고", "2026-07-11");

    @Autowired private BoardAnnouncementRefinementService refinement;
    @Autowired private BoardRefinementSource<GhAnnouncementSource> refiner;
    @Autowired private List<DataPipelineJob> jobs;
    @Autowired @Qualifier("ghAnnouncementCollection") private BoardAnnouncementCollection collection;
    @Autowired private GhAnnouncementSourceRepository sources;
    @Autowired private ExternalDataCollectionFailureRepository failures;
    @Autowired private AnnouncementRepository announcements;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private AdminAnnouncementManagementService management;
    @Autowired private HousingComplexRepository complexes;
    @MockitoBean private GhAnnouncementExternalRepository externalRepository;

    @BeforeEach
    void housingTypeDetails() {
        when(externalRepository.fetchHousingTypeDetail(any(), any())).thenAnswer(invocation ->
                GhAnnouncementFixtures.housingTypeDetail(invocation.<Map<String, String>>getArgument(1).get("houseTyCd")));
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM supply_rows WHERE announcement_id IN "
                + "(SELECT id FROM announcements WHERE source_announcement_identifier LIKE 'GH:%')");
        jdbc.update("DELETE FROM announcement_complexes WHERE announcement_id IN "
                + "(SELECT id FROM announcements WHERE source_announcement_identifier LIKE 'GH:%')");
        jdbc.update("DELETE FROM announcement_attachments WHERE announcement_id IN "
                + "(SELECT id FROM announcements WHERE source_announcement_identifier LIKE 'GH:%')");
        jdbc.update("DELETE FROM announcements WHERE source_announcement_identifier LIKE 'GH:%'");
        jdbc.update("DELETE FROM housing_complexes WHERE name IN "
                + "('다산 센트럴파크 6단지', '다른 시의 같은 지번', '같은 지번 영구임대', 'LH 단지', '다산 센트럴파크 6단지 2')");
        sources.deleteAll();
        failures.deleteAll();
    }

    @Test
    void GH_원천으로_미확정_공고와_PDF_공고문을_만들고_같은_원천이면_다시_바꾸지_않으며_알리지_않는다() {
        collect(ROW);
        long outboxBefore = count("notification_outbox_events");

        var report = GhRefinementTestSupport.refineAll(refinement, refiner, sources);

        assertThat(report.created()).isOne();
        var announcement = announcements.findBySourceAnnouncementIdentifier("GH:801").orElseThrow();
        assertThat(announcement.getReleaseStatus().name()).isEqualTo("UNCONFIRMED");
        assertThat(announcement.getName()).isEqualTo(ROW.title());
        assertThat(announcement.getPostedDate()).hasToString("2026-07-10");
        assertThat(announcement.getOriginalUrl()).isEqualTo(RENTAL_HOUSE.detailUrl("801", "01"));
        assertThat(announcement.getProvider().name()).isEqualTo("GH");
        assertThat(jdbc.queryForList("SELECT file_name FROM announcement_attachments WHERE announcement_id = ?",
                String.class, announcement.getId())).containsExactly("모집공고문.pdf");
        assertThat(count("notification_outbox_events")).isEqualTo(outboxBefore);
        // 정제는 기관 준비 단지만 만들고 정본 공고 단지는 만들지 않는다.
        assertThat(count("agency_complexes WHERE announcement_id = " + announcement.getId())).isPositive();
        assertThat(count("announcement_complexes WHERE announcement_id = " + announcement.getId())).isZero();

        long version = announcement.getVersion();
        var again = GhRefinementTestSupport.refineAll(refinement, refiner, sources);
        assertThat(again.created()).isZero();
        assertThat(again.updated()).isZero();
        assertThat(announcements.findBySourceAnnouncementIdentifier("GH:801").orElseThrow().getVersion())
                .isEqualTo(version);
        assertThat(count("announcement_attachments WHERE announcement_id = " + announcement.getId())).isOne();
    }

    @Test
    void 게시판_공급유형을_공고_공급유형으로_채우고_비어_있던_기존_공고도_다시_정제하면_채운다() {
        collect(new Row("803", "장기전세", "(의정부)탑석센트럴자이(49형) 장기전세주택 입주자 모집", "2026-07-12"));
        GhRefinementTestSupport.refineAll(refinement, refiner, sources);
        assertThat(announcements.findBySourceAnnouncementIdentifier("GH:803").orElseThrow().getSupplyType())
                .isEqualTo(RentalType.LONG_TERM_JEONSE);

        // 공급유형을 채우기 전에 만든 공고(supply_type 비어 있음)
        jdbc.update("UPDATE announcements SET supply_type = NULL WHERE source_announcement_identifier = 'GH:803'");
        assertThat(GhRefinementTestSupport.refineAll(refinement, refiner, sources).updated()).isOne();
        assertThat(announcements.findBySourceAnnouncementIdentifier("GH:803").orElseThrow().getSupplyType())
                .isEqualTo(RentalType.LONG_TERM_JEONSE);
    }

    @Test
    void 관리자가_고친_공급유형은_게시판_값으로_덮지_않고_원천_확인이_필요하다고_표시한다() {
        collect(ROW);
        GhRefinementTestSupport.refineAll(refinement, refiner, sources);
        states().applyBySource("GH:801",
                AnnouncementStateChanges.revisedByAdmin(fixture -> fixture.supplyType(RentalType.HAPPY_HOUSING)));

        var report = GhRefinementTestSupport.refineAll(refinement, refiner, sources);

        assertThat(report.reviewRequired()).isOne();
        var announcement = announcements.findBySourceAnnouncementIdentifier("GH:801").orElseThrow();
        assertThat(announcement.getSupplyType()).isEqualTo(RentalType.HAPPY_HOUSING);
        assertThat(announcement.isSourceReviewRequired()).isTrue();
    }

    @Test
    void 공개된_공고의_공급유형은_게시판_값으로_덮지_않고_원천_확인이_필요하다고_표시한다() {
        collect(ROW);
        GhRefinementTestSupport.refineAll(refinement, refiner, sources);
        jdbc.update("""
                UPDATE announcements SET lifecycle_state = 'CONFIRMED', supply_type = 'HAPPY_HOUSING',
                    recruitment_type = 'NEW', application_start_date = DATE '2026-07-20',
                    application_end_date = DATE '2026-07-22', winner_announcement_date = DATE '2026-09-01'
                WHERE source_announcement_identifier = 'GH:801'
                """);

        var report = GhRefinementTestSupport.refineAll(refinement, refiner, sources);

        assertThat(report.reviewRequired()).isOne();
        var announcement = announcements.findBySourceAnnouncementIdentifier("GH:801").orElseThrow();
        assertThat(announcement.getSupplyType()).isEqualTo(RentalType.HAPPY_HOUSING);
        assertThat(announcement.isSourceReviewRequired()).isTrue();
    }

    @Test
    void 게시판_공급유형을_알_수_없으면_있던_공급유형을_지우지_않고_확인_표시도_하지_않는다() {
        collect(new Row("801", "매입임대", ROW.title(), ROW.postedDate()));
        GhRefinementTestSupport.refineAll(refinement, refiner, sources);
        assertThat(announcements.findBySourceAnnouncementIdentifier("GH:801").orElseThrow().getSupplyType()).isNull();
        jdbc.update("UPDATE announcements SET supply_type = 'NATIONAL_RENTAL' WHERE source_announcement_identifier = 'GH:801'");

        var report = GhRefinementTestSupport.refineAll(refinement, refiner, sources);

        assertThat(report.updated()).isZero();
        assertThat(report.reviewRequired()).isZero();
        var announcement = announcements.findBySourceAnnouncementIdentifier("GH:801").orElseThrow();
        assertThat(announcement.getSupplyType()).isEqualTo(RentalType.NATIONAL_RENTAL);
        assertThat(announcement.isSourceReviewRequired()).isFalse();
    }

    @Test
    void 관리자가_손대지_않은_미확정_공고는_정정된_제목을_따른다() {
        collect(ROW);
        GhRefinementTestSupport.refineAll(refinement, refiner, sources);

        collect(new Row("801", ROW.supplyType(), "[정정] " + ROW.title(), ROW.postedDate()));
        assertThat(GhRefinementTestSupport.refineAll(refinement, refiner, sources).updated()).isOne();

        assertThat(announcements.findBySourceAnnouncementIdentifier("GH:801").orElseThrow().getName())
                .isEqualTo("[정정] " + ROW.title());
    }

    @Test
    void 공개된_공고는_정정된_제목으로_덮지_않고_원천_확인이_필요하다고_표시한다() {
        collect(ROW);
        GhRefinementTestSupport.refineAll(refinement, refiner, sources);
        // 필드를 고치지 않고 공개만 한 공고(관리자 수정 표시 없음)도 정제가 덮지 않아야 한다.
        jdbc.update("""
                UPDATE announcements SET lifecycle_state = 'CONFIRMED', supply_type = 'NATIONAL_RENTAL',
                    recruitment_type = 'NEW', application_start_date = DATE '2026-07-20',
                    application_end_date = DATE '2026-07-22', winner_announcement_date = DATE '2026-09-01'
                WHERE source_announcement_identifier = 'GH:801'
                """);

        collect(new Row("801", ROW.supplyType(), "[정정] " + ROW.title(), ROW.postedDate()));
        var report = GhRefinementTestSupport.refineAll(refinement, refiner, sources);
        assertThat(report.updated()).isZero();
        assertThat(report.reviewRequired()).isOne();

        var announcement = announcements.findBySourceAnnouncementIdentifier("GH:801").orElseThrow();
        assertThat(announcement.getName()).isEqualTo(ROW.title());
        assertThat(announcement.isSourceReviewRequired()).isTrue();
    }

    @Test
    void 정본을_확정한_미공개_공고는_관리자가_고치지_않았어도_정정된_제목과_공급유형으로_덮지_않고_원천_확인을_표시한다() {
        collect(ROW);
        GhRefinementTestSupport.refineAll(refinement, refiner, sources);
        jdbc.update("UPDATE announcements SET supply_type = 'HAPPY_HOUSING' WHERE source_announcement_identifier = ?",
                "GH:801");
        confirmSupply("GH:801");
        var confirmed = announcements.findBySourceAnnouncementIdentifier("GH:801").orElseThrow();
        assertThat(confirmed.isSupplyConfirmed()).isTrue();
        assertThat(confirmed.isAdminModified()).isFalse();
        assertThat(confirmed.isSourceReviewRequired()).isFalse();

        collect(new Row("801", ROW.supplyType(), "[정정] " + ROW.title(), ROW.postedDate()));
        GhRefinementTestSupport.refineAll(refinement, refiner, sources);

        var announcement = announcements.findBySourceAnnouncementIdentifier("GH:801").orElseThrow();
        assertThat(announcement.getName()).isEqualTo(ROW.title());
        assertThat(announcement.getSupplyType()).isEqualTo(RentalType.HAPPY_HOUSING);
        assertThat(announcement.isSourceReviewRequired()).isTrue();
    }

    @Test
    void 관리자가_원천_변경_확인을_마치면_같은_GH_원천으로는_다시_표시하지_않고_공급유형이_바뀌면_다시_표시한다() {
        collect(ROW);
        GhRefinementTestSupport.refineAll(refinement, refiner, sources);
        confirmSupply("GH:801");
        collect(new Row("801", ROW.supplyType(), "[정정] " + ROW.title(), ROW.postedDate()));
        GhRefinementTestSupport.refineAll(refinement, refiner, sources);
        var flagged = announcements.findBySourceAnnouncementIdentifier("GH:801").orElseThrow();
        assertThat(flagged.isSourceReviewRequired()).isTrue();

        management.acknowledgeSourceReview(flagged.getId(), flagged.getVersion(), "operator");
        GhRefinementTestSupport.refineAll(refinement, refiner, sources);

        assertThat(announcements.findBySourceAnnouncementIdentifier("GH:801").orElseThrow().isSourceReviewRequired())
                .isFalse();

        jdbc.update("UPDATE gh_announcement_source SET supply_type = '장기전세' WHERE pbanc_no = '801'");
        GhRefinementTestSupport.refineAll(refinement, refiner, sources);

        var changed = announcements.findBySourceAnnouncementIdentifier("GH:801").orElseThrow();
        assertThat(changed.getSupplyType()).isEqualTo(RentalType.NATIONAL_RENTAL);
        assertThat(changed.isSourceReviewRequired()).isTrue();
    }

    @Test
    void 같은_이름의_지구가_두_번_나와도_한_준비_단지로_보고_이름이_빈_지구는_건너뛰며_원천에서_빠진_지구는_표시한다() {
        collect(ROW);
        GhRefinementTestSupport.refineAll(refinement, refiner, sources);
        jdbc.update("""
                UPDATE gh_announcement_source SET districts = ? WHERE pbanc_no = '801'
                """, """
                [{"name":"다산 센트럴파크6단지","address":"경기도 남양주시 다산동 6107",
                  "housingTypes":[{"houseTypeCode":"33A","name":"33A","supplyCount":"120"}]},
                 {"name":"다산 센트럴파크6단지","address":"경기도 남양주시 다산동 6107",
                  "housingTypes":[{"houseTypeCode":"46A","name":"46A","supplyCount":"30"}]},
                 {"name":"  ","address":"경기도 남양주시 다산동 6108","housingTypes":[]}]
                """);

        assertThat(GhRefinementTestSupport.refineAll(refinement, refiner, sources).failed()).isZero();

        assertThat(jdbc.queryForList("""
                SELECT c.source_complex_name || ':' || c.present_in_source FROM agency_complexes c
                JOIN announcements a ON a.id = c.announcement_id
                WHERE a.source_announcement_identifier = 'GH:801' ORDER BY c.id
                """, String.class)).containsExactly("다산 센트럴파크6단지:true", "안양관양 경기행복주택:false");
    }

    @Test
    void 첨부를_못_읽은_원천은_이미_붙인_공고문을_지우지_않는다() {
        collect(ROW);
        GhRefinementTestSupport.refineAll(refinement, refiner, sources);
        jdbc.update("UPDATE gh_announcement_source SET attachments = NULL WHERE pbanc_no = '801'");

        GhRefinementTestSupport.refineAll(refinement, refiner, sources);

        long id = announcements.findBySourceAnnouncementIdentifier("GH:801").orElseThrow().getId();
        assertThat(count("announcement_attachments WHERE announcement_id = " + id)).isOne();
    }

    @Test
    void 한_원천을_정제하지_못해도_다른_원천은_공고로_만든다() {
        collect(ROW, OTHER);
        jdbc.update("UPDATE gh_announcement_source SET attachments = 'not json' WHERE pbanc_no = '801'");

        var report = GhRefinementTestSupport.refineAll(refinement, refiner, sources);

        assertThat(report.failed()).isOne();
        assertThat(report.created()).isOne();
        assertThat(announcements.findBySourceAnnouncementIdentifier("GH:801")).isEmpty();
        assertThat(announcements.findBySourceAnnouncementIdentifier("GH:802")).isPresent();
    }

    @Test
    void 지구의_지번_시군구_공급유형이_맞는_GH_단지가_하나뿐이면_공고_단지에_미리_고른다() {
        long dasan = complex("다산 센트럴파크 6단지", "경기도 남양주시 다산순환로 20", "4136010100161070000", "GH",
                "NATIONAL_RENTAL");
        complex("다른 시의 같은 지번", "경기도 구리시 갈매순환로 1", "4131010100161070000", "GH", "NATIONAL_RENTAL");
        complex("같은 지번 영구임대", "경기도 남양주시 다산순환로 20", "4136010100161070000", "GH", "PERMANENT_RENTAL");
        complex("LH 단지", "경기도 안양시 동안구 관양로 1", "4117310400114980021", "LH", "NATIONAL_RENTAL");
        collect(ROW);

        GhRefinementTestSupport.refineAll(refinement, refiner, sources);

        var linked = linkedComplexes("GH:801");
        assertThat(linked).containsEntry("다산 센트럴파크6단지", dasan);
        assertThat(linked).containsEntry("안양관양 경기행복주택", null);
        assertThat(jdbc.queryForObject("""
                SELECT link_method FROM agency_complexes c JOIN announcements a ON a.id = c.announcement_id
                WHERE a.source_announcement_identifier = 'GH:801' AND c.source_complex_name = '다산 센트럴파크6단지'
                """, String.class)).isEqualTo("AUTO");
        assertThat(jdbc.queryForObject("""
                SELECT total_household_count FROM agency_complexes c JOIN announcements a ON a.id = c.announcement_id
                WHERE a.source_announcement_identifier = 'GH:801' AND c.source_complex_name = '다산 센트럴파크6단지'
                """, Integer.class)).isNull();
    }

    @Test
    void 파이프라인_GH_실행은_실행마다_단지_색인을_새로_만들어_앞_실행_뒤에_등록한_단지도_고른다() {
        DataPipelineJob job = jobs.stream()
                .filter(candidate -> candidate.step() == DataPipelineStep.COLLECT_REFINE_GH_ANNOUNCEMENTS)
                .findFirst().orElseThrow();
        collect(ROW);
        job.run();
        assertThat(linkedComplexes("GH:801")).containsEntry("다산 센트럴파크6단지", null);

        long dasan = complex("다산 센트럴파크 6단지", "경기도 남양주시 다산순환로 20", "4136010100161070000", "GH",
                "NATIONAL_RENTAL");
        collect(ROW, new Row("803", "국민임대", "다산 국민임대주택 추가 예비입주자 모집공고", "2026-07-12"));
        job.run();

        // 미리 고르기는 새로 만든 준비 단지에만 하므로 두 번째 실행에서 새로 들어온 공고로 확인한다.
        assertThat(linkedComplexes("GH:803")).containsEntry("다산 센트럴파크6단지", dasan);
    }

    @Test
    void 같은_조건의_GH_단지가_둘이면_고르지_않는다() {
        complex("다산 센트럴파크 6단지", "경기도 남양주시 다산순환로 20", "4136010100161070000", "GH", "NATIONAL_RENTAL");
        complex("다산 센트럴파크 6단지 2", "경기도 남양주시 다산순환로 22", "4136010200161070000", "GH", "NATIONAL_RENTAL");
        collect(ROW);

        GhRefinementTestSupport.refineAll(refinement, refiner, sources);

        assertThat(linkedComplexes("GH:801")).containsEntry("다산 센트럴파크6단지", null);
    }

    @Test
    void 지구를_못_읽은_원천은_공고_단지를_빠진_것으로_보지_않고_다시_정제해도_바꾸지_않는다() {
        collect(ROW);
        GhRefinementTestSupport.refineAll(refinement, refiner, sources);
        jdbc.update("UPDATE gh_announcement_source SET districts = NULL WHERE pbanc_no = '801'");

        GhRefinementTestSupport.refineAll(refinement, refiner, sources);

        assertThat(jdbc.queryForList("""
                SELECT present_in_source FROM agency_complexes c JOIN announcements a ON a.id = c.announcement_id
                WHERE a.source_announcement_identifier = 'GH:801'
                """, Boolean.class)).containsOnly(true).hasSize(2);
    }

    @Test
    void 이름_없는_원천_주택형이_있어도_정제를_마치고_준비_단지를_둔다() {
        collect(ROW);
        GhRefinementTestSupport.refineAll(refinement, refiner, sources);
        jdbc.update("""
                UPDATE gh_announcement_source SET districts = ? WHERE pbanc_no = '801'
                """, """
                [{"name":"다산 센트럴파크6단지","address":"경기도 남양주시 다산동 6107",
                  "housingTypes":[{"houseTypeCode":"33A","name":"33A","supplyCount":"120"},
                                  {"houseTypeCode":"","name":"  ","supplyCount":"5"}]}]
                """);

        assertThat(GhRefinementTestSupport.refineAll(refinement, refiner, sources).failed()).isZero();

        assertThat(jdbc.queryForList("""
                SELECT c.source_complex_name FROM agency_complexes c JOIN announcements a ON a.id = c.announcement_id
                WHERE a.source_announcement_identifier = 'GH:801' AND c.present_in_source
                """, String.class)).containsExactly("다산 센트럴파크6단지");
    }

    @Test
    void 정제는_원천_주택형으로_공고_공급표를_쓰지_않고_확정한_공고의_원천_세대수가_바뀌어도_정본을_쓰지_않는다() {
        collect(ROW);

        GhRefinementTestSupport.refineAll(refinement, refiner, sources);

        // 공급행은 공고문 PDF에서만 읽는다. 정제는 지구를 준비 단지로만 남긴다.
        assertThat(canonicalRowCount("GH:801")).isZero();
        assertThat(linkedComplexes("GH:801")).containsKey("다산 센트럴파크6단지");

        confirmSupply("GH:801");
        changeSupplyCount();
        assertThat(GhRefinementTestSupport.refineAll(refinement, refiner, sources).failed()).isZero();

        assertThat(canonicalRowCount("GH:801")).isZero();
    }

    private void changeSupplyCount() {
        int changed = jdbc.update("""
                UPDATE gh_announcement_source SET districts = replace(districts, '"supplyCount":"120"',
                    '"supplyCount":"90"') WHERE pbanc_no = '801'
                """);
        assertThat(changed).isOne();
    }

    private long canonicalRowCount(String identifier) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM supply_rows r JOIN announcements a ON a.id = r.announcement_id
                WHERE a.source_announcement_identifier = ?
                """, Long.class, identifier);
    }

    private void confirmSupply(String identifier) {
        states().applyBySource(identifier, a -> a.confirmSupply(FIXED_NOW));
    }

    private long complex(String name, String roadAddress, String pnu, String provider, String supplyType) {
        var complex = HousingComplex.create(name, UUID.randomUUID().toString(), RentalType.fromStoredValue(supplyType),
                Address.create(roadAddress, pnu, pnu.substring(0, 10), pnu.substring(0, 2), pnu.substring(0, 5),
                        new BigDecimal("37.600000"), new BigDecimal("127.150000")),
                100, AgencyCode.fromStoredValue(provider), LocalDate.of(2020, 6, 30), "INDIVIDUAL", "APARTMENT", "STAIR", true, 80, null, 0);
        return complexes.saveAndFlush(complex).getId();
    }

    private Map<String, Long> linkedComplexes(String identifier) {
        Map<String, Long> linked = new LinkedHashMap<>();
        jdbc.query("""
                SELECT c.source_complex_name, c.housing_complex_id FROM agency_complexes c
                JOIN announcements a ON a.id = c.announcement_id WHERE a.source_announcement_identifier = ?
                ORDER BY c.id
                """, row -> {
            linked.put(row.getString(1), (Long) row.getObject(2));
        }, identifier);
        return linked;
    }

    private void collect(Row... rows) {
        when(externalRepository.fetchList(RENTAL_HOUSE, 1))
                .thenReturn(GhAnnouncementFixtures.list(RENTAL_HOUSE, 1, rows.length, rows));
        for (Row row : rows) {
            when(externalRepository.fetchDetail(RENTAL_HOUSE, row.pbancNo(), "01"))
                    .thenReturn(GhAnnouncementFixtures.detail(RENTAL_HOUSE, row));
        }
        collection.collect();
    }

    private long count(String tableAndCondition) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tableAndCondition, Long.class);
    }

    private AnnouncementStateChanges states() {
        return new AnnouncementStateChanges(announcements, new TransactionTemplate(transactionManager));
    }
}
