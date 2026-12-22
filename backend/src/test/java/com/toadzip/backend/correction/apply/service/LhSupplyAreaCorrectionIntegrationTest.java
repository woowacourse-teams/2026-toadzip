package com.toadzip.backend.correction.apply.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.announcement.fixture.SupplySheetInputs;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.service.AdminAnnouncementManagementService;
import com.toadzip.backend.announcement.supply.domain.SupplyQuota;
import com.toadzip.backend.announcement.supply.dto.SupplySheetInput;
import com.toadzip.backend.announcement.supply.dto.SupplySheetView;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection;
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
import com.toadzip.backend.ingest.collection.fixture.LhSourceViews;
import com.toadzip.backend.ingest.collection.fixture.dto.LhAnnouncementCatalogPage.Entry;
import com.toadzip.backend.ingest.collection.fixture.repository.LhCatalogStorageFixtures;
import com.toadzip.backend.ingest.collection.fixture.repository.LhStorageFixtures;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSnapshot;
import com.toadzip.backend.ingest.lh.collection.detail.domain.LhAnnouncementDetailSourceSnapshot;
import com.toadzip.backend.ingest.lh.collection.detail.domain.LhAnnouncementDetailSourceView;
import com.toadzip.backend.ingest.lh.collection.dto.LhAnnouncementRequest;
import com.toadzip.backend.ingest.lh.refinement.service.LhAnnouncementRefinementService;
import com.toadzip.backend.ingest.lh.refinement.service.LhScheduleAttachmentWriter;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionExtension;
import com.toadzip.backend.notification.delivery.repository.NotificationOutboxRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.test.context.support.WithMockUser;
import tools.jackson.databind.ObjectMapper;

/**
 * LH 공고 정제로 만든 공고의 공급표 보정. LH 공급 원천 행은 공급표에 쓰지 않고, 관리자가 공고문으로 쓴 공급표의 주택형·칸·모집수를
 * 보정이 고친다. 정본을 확정한 공고는 재정제가 공급표와 기본 정보를 덮지 않는다.
 */
@IntegrationTest
@ExtendWith(IngestExecutionExtension.class)
@WithMockUser(username = "operator", roles = "ADMIN")
class LhSupplyAreaCorrectionIntegrationTest {

    private static final DateTimeFormatter CATALOG_DATE = DateTimeFormatter.ofPattern("yyyy.MM.dd");
    private static final DateTimeFormatter COMPACT_DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final String COMPLEX_NAME = "대구테크노폴리스4";
    private static final String ADDRESS = "대구광역시 달성군 현풍읍 테크노대로 100";
    private static final String PAN_ID = "P747";

    @Autowired private LhAnnouncementRefinementService refinement;
    @Autowired private SupplyCorrectionService supplyCorrections;
    @Autowired private AnnouncementJsonCorrectionService jsonCorrections;
    @Autowired private AdminAnnouncementManagementService management;
    @Autowired private LhCatalogStorageFixtures catalog;
    @Autowired private LhStorageFixtures lhStorage;
    @Autowired private HousingComplexRepository complexes;
    @Autowired private HousingTypeRepository types;
    @Autowired private AnnouncementRepository announcements;
    @Autowired private JdbcClient jdbc;
    @Autowired private ObjectMapper json;
    @Autowired private NotificationOutboxRepository outbox;
    @Autowired private LhScheduleAttachmentWriter scheduleWriter;

    private final List<Entry> catalogEntries = new ArrayList<>();
    private boolean comparisonTables;
    private HousingComplex complex;
    private HousingType type5198;
    private HousingType type5991;
    private HousingType type5993;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.sql("""
                TRUNCATE housing_complexes, announcements, lh_announcement_catalog_entries,
                    lh_announcement_query_sources, admin_data_changes, notification_outbox_events CASCADE
                """).update();
        // 공급 보정 작업실은 비교 검토 테이블을 읽는다. 이 테스트 스키마에는 없어 이 테스트 동안만 만든다.
        comparisonTables = jdbc.sql("SELECT to_regclass('admin_comparison_sources') IS NULL").query(Boolean.class).single();
        if (comparisonTables) {
            jdbc.sql(new String(new ClassPathResource("db/migration/V20261016_01__quality_comparison_workflow.sql")
                    .getInputStream().readAllBytes(), StandardCharsets.UTF_8)).update();
        }
        complex = complexes.save(HousingComplex.create(COMPLEX_NAME, "complex-747", RentalType.HAPPY_HOUSING,
                Address.create(ADDRESS, "2771025021100010000", "2771025021", "27", "27710",
                        new BigDecimal("35.69"), new BigDecimal("128.45")),
                1000, AgencyCode.LH, null, "INDIVIDUAL", "APARTMENT", "CORRIDOR", true, 80, null, null));
        type5198 = types.save(HousingTypeFixtures.createFromAnnouncement(complex, "complex-747:51", "051.9800A", new BigDecimal("51.9800"), null, null));
        type5991 = types.save(HousingTypeFixtures.createFromAnnouncement(complex, "complex-747:5991", "059.9100A", new BigDecimal("59.9100"), null, null));
        type5993 = types.save(HousingTypeFixtures.createFromAnnouncement(complex, "complex-747:5993", "059.9300B", new BigDecimal("59.9300"), null, null));
    }

    @AfterEach
    void dropComparisonTables() {
        if (comparisonTables) { jdbc.sql("DROP TABLE admin_comparison_checks, admin_comparison_sources").update(); }
    }

    @Test
    void PDF_보정은_공급대상_칸의_모집수만_고치고_주택형과_공급대상과_칸은_같은_개체로_둔다() throws Exception {
        types.save(HousingTypeFixtures.createFromAnnouncement(complex, "complex-747:36", "36A", new BigDecimal("36.8500"), null, null));
        long id = announcementWithSheet(cell("36A형", "36.85", "고령자", 62), cell("36A형", "36.85", "신혼부부·한부모가족", 388),
                cell("36A형", "36.85", "청년", 116));
        var workspace = jsonCorrections.workspace(id);
        var sheet = workspace.supply().sheet();
        assertThat(winners(sheet)).containsExactlyInAnyOrderEntriesOf(Map.of("고령자", 62, "신혼부부·한부모가족", 388, "청년", 116));
        // 공고문이 고령자 모집수를 60으로 적었다.
        var input = SupplySheetInputs.withQuota(SupplySheetInputs.of(sheet), SupplyQuota.Kind.WINNER, 60, cellKey(sheet, "고령자"));
        var request = jsonRequest(workspace, input);

        var preview = jsonCorrections.preview(id, request);
        jsonCorrections.apply(id, new AnnouncementJsonCorrection.Apply(request, preview.confirmationToken()), "operator");

        var after = supplyCorrections.workspace(id).sheet();
        assertThat(winners(after)).containsExactlyInAnyOrderEntriesOf(Map.of("고령자", 60, "신혼부부·한부모가족", 388, "청년", 116));
        // 주택형·공급대상·칸은 같은 개체로 남는다.
        assertThat(after.housingTypes()).extracting(SupplySheetView.HousingType::key)
                .containsExactlyElementsOf(sheet.housingTypes().stream().map(SupplySheetView.HousingType::key).toList());
        assertThat(after.targets()).extracting(SupplySheetView.Target::key)
                .containsExactlyInAnyOrderElementsOf(sheet.targets().stream().map(SupplySheetView.Target::key).toList());
        assertThat(after.cells()).extracting(SupplySheetView.Cell::key)
                .containsExactlyInAnyOrderElementsOf(sheet.cells().stream().map(SupplySheetView.Cell::key).toList());
    }

    @Test
    void 같은_주택타입을_가리키는_신청형이_다른_주택형은_신청형마다_두고_같은_신청형의_새_주택형은_거절한다() {
        long id = announcementWithSheet(cell("059.9100A", "59.91", "전체", 25),
                cell("059.9100C(주거약자)", "59.91", "전체", 4));
        var workspace = supplyCorrections.workspace(id);
        var sheet = workspace.sheet();
        assertThat(sheet.housingTypes()).extracting(SupplySheetView.HousingType::name, SupplySheetView.HousingType::housingTypeId)
                .containsExactlyInAnyOrder(tuple("059.9100A", type5991.getId()), tuple("059.9100C(주거약자)", type5991.getId()));
        assertThat(workspace.applicationTypeNames()).containsExactlyInAnyOrder("059.9100A", "059.9100C(주거약자)");
        var weak = housingType(sheet, "059.9100C(주거약자)");

        var duplicated = SupplySheetInputs.plus(SupplySheetInputs.of(sheet), SupplySheetInputs.newHousingType("new:dup",
                weak.announcementComplexId(), weak.complexName(), complex.getId(), weak.name(), null, 5));
        assertThatThrownBy(() -> supplyCorrections.preview(id, request(workspace, duplicated)))
                .isInstanceOf(AdminDataInvalidException.class).hasMessageContaining("한 단지에서 주택형(신청형)은 하나입니다");

        String weakCell = sheet.cells().stream().filter(cell -> cell.housingType().equals(weak.key())).findFirst().orElseThrow().key();
        applySupply(id, request(workspace, SupplySheetInputs.withQuota(SupplySheetInputs.of(sheet), SupplyQuota.Kind.WINNER, 5,
                weakCell)));
        var after = supplyCorrections.workspace(id).sheet();
        assertThat(after.quotas()).filteredOn(quota -> quota.members().equals(List.of(weakCell)))
                .extracting(SupplySheetView.Quota::kind, SupplySheetView.Quota::count, SupplySheetView.Quota::adminModified)
                .contains(tuple(SupplyQuota.Kind.WINNER, 5, true));
    }

    @Test
    void 이름이_같은_두_주택형은_서로_다른_단지_주택타입에_이으면_따로_저장하고_다시_저장해도_ID와_모집수가_섞이지_않는다() {
        var small = types.save(HousingTypeFixtures.createFromAnnouncement(complex, "complex-747:small", "55",
                new BigDecimal("55.81"), null, null));
        var large = types.save(HousingTypeFixtures.createFromAnnouncement(complex, "complex-747:large", "55",
                new BigDecimal("55.96"), null, null));
        long id = announcementWithSheet(cell("059.9100A", "59.91", "일반", 25));
        var workspace = supplyCorrections.workspace(id);
        var base = workspace.sheet().housingTypes().getFirst();
        var target = SupplySheetInputs.of(workspace.sheet()).targets().getFirst();
        var added = SupplySheetInputs.plus(SupplySheetInputs.of(workspace.sheet()),
                linkedType("new:small", base, small, 1), linkedType("new:large", base, large, 2));
        applySupply(id, request(workspace, SupplySheetInputs.plusCell(
                SupplySheetInputs.plusCell(added, "new:c1", "new:small", target, 12), "new:c2", "new:large", target, 174)));

        var saved = supplyCorrections.workspace(id);
        assertThat(saved.sheet().housingTypes()).filteredOn(type -> type.name().equals("55"))
                .extracting(SupplySheetView.HousingType::housingTypeId).containsExactly(small.getId(), large.getId());
        assertThat(types.findAllById(List.of(small.getId(), large.getId()))).hasSize(2);
        assertThat(countByType(saved.sheet())).containsEntry(small.getId(), 12).containsEntry(large.getId(), 174);

        // ID 없이 순서를 바꿔 보내도 이은 주택타입으로 같은 주택형을 찾는다. 공고 단지를 비우면 쓰기 단계가 찾는다.
        int count = 12;
        for (boolean withComplex : new boolean[] {true, false}) {
            var before = supplyCorrections.workspace(id);
            var input = SupplySheetInputs.of(before.sheet());
            var reversed = new SupplySheetInput(reordered(input.housingTypes(), withComplex), input.targets(), input.cells(),
                    input.quotas(), input.leaseTerms(), input.complexes());
            count++;
            applySupply(id, request(before, SupplySheetInputs.withQuota(reversed, SupplyQuota.Kind.WINNER, count,
                    cellOf(before.sheet(), small.getId()))));

            var after = supplyCorrections.workspace(id).sheet();
            assertThat(after.housingTypes()).extracting(SupplySheetView.HousingType::id, SupplySheetView.HousingType::housingTypeId)
                    .containsExactlyInAnyOrderElementsOf(saved.sheet().housingTypes().stream()
                            .map(type -> tuple(type.id(), type.housingTypeId())).toList());
            assertThat(countByType(after)).containsEntry(small.getId(), count).containsEntry(large.getId(), 174);
        }
    }

    /** 두 '55'의 ID를 빼고 뒤집은 순서로 보낸다. withComplex가 거짓이면 공고 단지도 뺀다. */
    private static List<SupplySheetInput.HousingType> reordered(List<SupplySheetInput.HousingType> types, boolean withComplex) {
        var result = new ArrayList<SupplySheetInput.HousingType>();
        for (var type : types.reversed()) {
            boolean twin = type.name().equals("55");
            result.add(new SupplySheetInput.HousingType(type.key(), twin ? null : type.id(),
                    twin && !withComplex ? null : type.announcementComplexId(), type.complexName(), type.housingComplexId(),
                    type.housingTypeId(), type.newHousingType(), type.name(), type.exclusiveArea(), type.supplyArea(),
                    type.expectedMoveInMonth(), type.supplyPnu(), type.category(), result.size()));
        }
        return result;
    }

    private static SupplySheetInput.HousingType linkedType(String key, SupplySheetView.HousingType base, HousingType type,
            int displayOrder) {
        return SupplySheetInputs.linked(SupplySheetInputs.newHousingType(key, base.announcementComplexId(), base.complexName(),
                base.housingComplexId(), type.getName(), type.getExclusiveArea(), displayOrder), base.housingComplexId(),
                type.getId(), null, type.getExclusiveArea());
    }

    private static String cellOf(SupplySheetView sheet, Long housingTypeId) {
        String key = sheet.housingTypes().stream().filter(type -> housingTypeId.equals(type.housingTypeId())).findFirst()
                .orElseThrow().key();
        return sheet.cells().stream().filter(cell -> cell.housingType().equals(key)).findFirst().orElseThrow().key();
    }

    private static Map<Long, Integer> countByType(SupplySheetView sheet) {
        return sheet.housingTypes().stream().collect(Collectors.toMap(SupplySheetView.HousingType::housingTypeId,
                type -> sheet.quotas().stream().filter(quota -> quota.members()
                        .equals(List.of(cellOf(sheet, type.housingTypeId())))).findFirst().orElseThrow().count()));
    }

    @Test
    void 주택형을_정하지_않고_전용면적만_준_새_주택형은_서버가_같은_면적_주택형을_고르거나_새로_만든다() {
        long id = announcementWithSheet(cell("059.9100A", "59.91", "전체", 25));
        var workspace = supplyCorrections.workspace(id);
        var base = workspace.sheet().housingTypes().getFirst();
        // 둘째 자리까지 같으면 같은 주택형이다(59.931 → 59.93).
        var sameArea = SupplySheetInputs.newHousingType("new:59b", base.announcementComplexId(), base.complexName(),
                complex.getId(), "59B", new BigDecimal("59.931"), 1);
        // 공고 표기를 이어 적은 주택형이라도 단지 주택형 이름은 첫 표기에서 신청자 구분을 뗀 이름이다.
        var newArea = SupplySheetInputs.newHousingType("new:84", base.announcementComplexId(), base.complexName(),
                complex.getId(), "84A(고령자)·84B", new BigDecimal("84.96"), 2);
        // 84A와 84A-1은 전용면적이 같아도 이름이 달라 다른 주택타입이다.
        var otherName = SupplySheetInputs.newHousingType("new:84-1", base.announcementComplexId(), base.complexName(),
                complex.getId(), "84A-1", new BigDecimal("84.964"), 3);
        var request = request(workspace, SupplySheetInputs.plus(SupplySheetInputs.of(workspace.sheet()), sameArea, newArea,
                otherName));

        var preview = supplyCorrections.preview(id, request);

        assertThat(housingType(preview.after(), "59B").housingTypeId()).isEqualTo(type5993.getId());
        assertThat(housingType(preview.after(), "84A(고령자)·84B")).satisfies(type -> {
            assertThat(type.housingTypeId()).isNull();
            assertThat(type.newHousingType().name()).isEqualTo("84A");
        });
        supplyCorrections.apply(id, new SupplyCorrection.Apply(request, preview.confirmationToken()), "operator");
        assertThat(jdbc.sql("SELECT name FROM housing_types WHERE housing_complex_id = :id AND exclusive_area BETWEEN 84.955 AND 84.965")
                .param("id", complex.getId()).query(String.class).list()).containsExactlyInAnyOrder("84A", "84A-1");
        var saved = supplyCorrections.workspace(id).sheet();
        assertThat(saved.housingTypes()).extracting(SupplySheetView.HousingType::housingTypeId).doesNotContainNull()
                .doesNotHaveDuplicates().hasSize(4);
    }

    @Test
    void 주택타입이_없던_주택형에_PDF_면적을_주면_새_주택타입을_만들어_연결하고_연결을_끊은_요청은_다시_채우지_않는다() {
        long id = announcementWithSheet(cell("084.9600A", null, "전체", 7));
        var workspace = supplyCorrections.workspace(id);
        var type = workspace.sheet().housingTypes().getFirst();
        assertThat(type.housingTypeId()).isNull();
        var withArea = SupplySheetInputs.withHousingType(SupplySheetInputs.of(workspace.sheet()), type.key(),
                input -> SupplySheetInputs.renamed(SupplySheetInputs.linked(input, complex.getId(), null, null,
                        new BigDecimal("84.96")), "84A"));

        applySupply(id, request(workspace, withArea));

        var linked = supplyCorrections.workspace(id);
        Long created = linked.sheet().housingTypes().getFirst().housingTypeId();
        assertThat(created).isNotNull();
        assertThat(types.findById(created).orElseThrow().getName()).isEqualTo("84A");
        var cleared = SupplySheetInputs.withHousingType(SupplySheetInputs.of(linked.sheet()), type.key(),
                input -> SupplySheetInputs.linked(input, input.housingComplexId(), null, null, input.exclusiveArea()));
        applySupply(id, request(linked, cleared));
        assertThat(supplyCorrections.workspace(id).sheet().housingTypes().getFirst().housingTypeId()).isNull();
    }

    @Test
    void 같은_작업_번호_재전송은_다시_저장하지_않고_PDF_보정한_공고는_LH_재정제가_공급표를_바꾸지_않는다() {
        long id = announcementWithSheet(cell("059.9100A", "59.91", "전체", 25));
        var workspace = supplyCorrections.workspace(id);
        var sheet = workspace.sheet();
        var type = sheet.housingTypes().getFirst();
        var input = SupplySheetInputs.withHousingType(SupplySheetInputs.of(sheet), type.key(),
                stored -> SupplySheetInputs.renamed(stored, "59A"));
        var request = request(workspace, SupplySheetInputs.withQuota(input, SupplyQuota.Kind.WINNER, 24,
                sheet.cells().getFirst().key()));
        var preview = supplyCorrections.preview(id, request);
        var apply = new SupplyCorrection.Apply(request, preview.confirmationToken());
        var first = supplyCorrections.apply(id, apply, "operator");
        var saved = supplyCorrections.workspace(id).sheet();

        var again = supplyCorrections.apply(id, apply, "operator");

        assertThat(again.alreadyApplied()).isTrue();
        assertThat(again.changeId()).isEqualTo(first.changeId());
        assertThat(supplyCorrections.workspace(id).sheet()).isEqualTo(saved);
        assertThat(saved.housingTypes()).extracting(SupplySheetView.HousingType::name).containsExactly("59A");
        refinement.refineAll();
        assertThat(supplyCorrections.workspace(id).sheet()).isEqualTo(saved);
        assertThat(supplyConfirmed(id)).isTrue();
    }

    @Test
    void PDF로_확정한_LH_공고는_기본_정보를_고치지_않았어도_재정제가_공고명과_일정을_덮지_않고_원천_확인을_표시한다()
            throws Exception {
        long id = confirmedAnnouncement();
        var confirmed = announcements.findById(id).orElseThrow();
        var saved = supplyCorrections.workspace(id).sheet();
        var schedules = schedules(id);

        publish(PAN_ID, "[정정] 대구시 달서구·달성군 10년 공공임대리츠 예비입주자 모집");
        details(PAN_ID, 30, null);
        refinement.refineAll();

        var after = announcements.findById(id).orElseThrow();
        assertThat(after.getName()).isEqualTo(confirmed.getName());
        assertThat(after.getWinnerAnnouncementDate()).isEqualTo(confirmed.getWinnerAnnouncementDate());
        assertThat(schedules(id)).isEqualTo(schedules);
        assertThat(after.isSourceReviewRequired()).isTrue();
        assertThat(supplyCorrections.workspace(id).sheet()).isEqualTo(saved);
    }

    @Test
    void PDF로_확정한_LH_공고는_LH가_새_일정을_더해도_일정_행을_만들지_않고_원천_확인을_표시한다() throws Exception {
        long id = confirmedAnnouncement();
        var schedules = schedules(id);

        details(PAN_ID, 20, LocalDate.now().plusDays(10).format(COMPACT_DATE));
        refinement.refineAll();

        assertThat(schedules(id)).isEqualTo(schedules);
        assertThat(announcements.findById(id).orElseThrow().isSourceReviewRequired()).isTrue();
    }

    @Test
    void PDF로_확정한_LH_공고를_같은_원천으로_다시_정제하면_일정_행을_그대로_두고_원천_확인을_켜지_않는다() throws Exception {
        long id = confirmedAnnouncement();
        var schedules = schedules(id);

        refinement.refineAll();

        assertThat(schedules(id)).isEqualTo(schedules);
        assertThat(announcements.findById(id).orElseThrow().isSourceReviewRequired()).isFalse();
    }

    @Test
    void 관리자가_원천_변경_확인을_마치면_같은_LH_원천으로는_다시_표시하지_않고_LH가_공고명이나_일정을_다시_바꾸면_표시한다()
            throws Exception {
        long id = confirmedAnnouncement();
        String name = announcements.findById(id).orElseThrow().getName();
        details(PAN_ID, 20, LocalDate.now().plusDays(10).format(COMPACT_DATE));
        refinement.refineAll();
        assertThat(announcements.findById(id).orElseThrow().isSourceReviewRequired()).isTrue();

        acknowledge(id);
        refinement.refineAll();

        assertThat(announcements.findById(id).orElseThrow().isSourceReviewRequired()).isFalse();

        // 일정은 그대로 두고 공고명만 바뀌어도 다시 알린다.
        publish(PAN_ID, "[정정] 대구시 달서구·달성군 10년 공공임대리츠 예비입주자 모집");
        refinement.refineAll();

        var renamed = announcements.findById(id).orElseThrow();
        assertThat(renamed.getName()).isEqualTo(name);
        assertThat(renamed.isSourceReviewRequired()).isTrue();

        acknowledge(id);
        details(PAN_ID, 20, LocalDate.now().plusDays(11).format(COMPACT_DATE));
        refinement.refineAll();

        assertThat(announcements.findById(id).orElseThrow().isSourceReviewRequired()).isTrue();
    }

    @Test
    void PDF로_확정한_LH_공고는_LH_상세에_접수처가_생기거나_바뀌어도_접수처를_저장하지_않고_원천_확인을_켜지_않는다()
            throws Exception {
        long id = confirmedAnnouncement();
        List<String> places = receptionPlaces(id);

        details(PAN_ID, 20, null, "1600-1004");
        refinement.refineAll();

        assertThat(announcements.findById(id).orElseThrow().isSourceReviewRequired()).isFalse();

        details(PAN_ID, 20, null, "1600-1005");
        refinement.refineAll();

        assertThat(announcements.findById(id).orElseThrow().isSourceReviewRequired()).isFalse();
        assertThat(receptionPlaces(id)).isEqualTo(places);
    }

    private List<String> receptionPlaces(long announcementId) {
        return jdbc.sql("""
                SELECT name || ' ' || COALESCE(contact, '') FROM announcement_reception_places
                WHERE announcement_id = ? ORDER BY 1
                """).param(announcementId).query(String.class).list();
    }

    private void acknowledge(long id) {
        management.acknowledgeSourceReview(id, announcements.findById(id).orElseThrow().getVersion(), "operator");
    }

    /** 기본 정보는 고치지 않고 공고문 보정만 적용해 정본을 확정한 LH 공고다. */
    private long confirmedAnnouncement() throws Exception {
        long id = announcementWithSheet(cell("059.9100A", "59.91", "전체", 25));
        var workspace = jsonCorrections.workspace(id);
        var request = jsonRequest(workspace, SupplySheetInputs.of(workspace.supply().sheet()));
        jsonCorrections.apply(id, new AnnouncementJsonCorrection.Apply(request,
                jsonCorrections.preview(id, request).confirmationToken()), "operator");
        var confirmed = announcements.findById(id).orElseThrow();
        assertThat(confirmed.isSupplyConfirmed()).isTrue();
        assertThat(confirmed.isAdminModified()).isFalse();
        assertThat(confirmed.isSourceReviewRequired()).isFalse();
        return id;
    }

    private List<String> schedules(long announcementId) {
        return jdbc.sql("""
                SELECT schedule_type || ' ' || name || ' ' || start_at || ' ' || end_at FROM announcement_schedules
                WHERE announcement_id = ? ORDER BY id
                """).param(announcementId).query(String.class).list();
    }

    private SupplyCorrection.Request request(SupplyCorrection.Workspace workspace, SupplySheetInput sheet) {
        return new SupplyCorrection.Request(UUID.randomUUID(), workspace.snapshotToken(), "공고문 공급 표 대조",
                "https://apply.lh.or.kr/notice", "3", sheet);
    }

    private AnnouncementJsonCorrection.Request jsonRequest(AnnouncementJsonCorrection.Workspace workspace, SupplySheetInput sheet)
            throws Exception {
        var document = json.readValue(new ClassPathResource("announcement/import-v1-valid.json").getInputStream(),
                AdminAnnouncementImportRequest.class);
        return new AnnouncementJsonCorrection.Request(workspace.snapshotToken(), document, List.of(), List.of(), List.of(),
                request(workspace.supply(), sheet), List.of(), false);
    }

    private void applySupply(long id, SupplyCorrection.Request request) {
        var preview = supplyCorrections.preview(id, request);
        supplyCorrections.apply(id, new SupplyCorrection.Apply(request, preview.confirmationToken()), "operator");
    }

    private static SupplySheetView.HousingType housingType(SupplySheetView sheet, String name) {
        return sheet.housingTypes().stream().filter(type -> type.name().equals(name)).findFirst().orElseThrow();
    }

    /** 공급대상 표기가 label인 칸 key. 주택형이 하나인 공급표에서 쓴다. */
    private static String cellKey(SupplySheetView sheet, String label) {
        String target = sheet.targets().stream().filter(candidate -> candidate.label().equals(label)).findFirst().orElseThrow().key();
        return sheet.cells().stream().filter(cell -> cell.target().equals(target)).findFirst().orElseThrow().key();
    }

    /** 칸 하나만 가진 당첨 수를 공급대상 표기별로. */
    private static Map<String, Integer> winners(SupplySheetView sheet) {
        Map<String, String> labels = sheet.targets().stream()
                .collect(Collectors.toMap(SupplySheetView.Target::key, SupplySheetView.Target::label));
        Map<String, String> cellLabels = sheet.cells().stream()
                .collect(Collectors.toMap(SupplySheetView.Cell::key, cell -> labels.get(cell.target())));
        return sheet.quotas().stream().filter(quota -> quota.kind() == SupplyQuota.Kind.WINNER && quota.members().size() == 1)
                .collect(Collectors.toMap(quota -> cellLabels.get(quota.members().getFirst()), SupplySheetView.Quota::count));
    }

    /** 공급표 칸 하나: 주택형(신청형) 이름과 전용면적(모르면 null), 공급대상 표기, 그 칸의 모집수. */
    private record SheetCell(String typeName, String area, String target, int count) {
    }

    private static SheetCell cell(String typeName, String area, String target, int count) {
        return new SheetCell(typeName, area, target, count);
    }

    /**
     * LH 정제로 만든 공고에 관리자가 작업실에서 공고문의 공급표(정본)를 처음 쓴다. 정제는 공급표를 쓰지 않으므로 보정할 공급표는 이렇게
     * 생긴다. 같은 주택형 이름의 칸은 한 주택형에 든다.
     */
    private long announcementWithSheet(SheetCell... cells) {
        publish(PAN_ID);
        details(PAN_ID);
        refinement.refineAll();
        long id = followingLhPan(PAN_ID).getFirst().getId();
        var workspace = supplyCorrections.workspace(id);
        assertThat(workspace.sheet().housingTypes()).isEmpty();
        SupplySheetInput sheet = SupplySheetInputs.of(workspace.sheet());
        List<String> typeNames = new ArrayList<>();
        for (int index = 0; index < cells.length; index++) {
            SheetCell cell = cells[index];
            String typeKey = "new:type:" + cell.typeName();
            if (!typeNames.contains(cell.typeName())) {
                typeNames.add(cell.typeName());
                sheet = SupplySheetInputs.plus(sheet, SupplySheetInputs.newHousingType(typeKey, null, COMPLEX_NAME,
                        complex.getId(), cell.typeName(), area(cell), typeNames.size() - 1));
            }
            sheet = SupplySheetInputs.plusCell(sheet, "new:cell:" + index, typeKey, new SupplySheetInput.Target(
                    "new:target:" + cell.target(), null, cell.target(), null, null, index), cell.count());
        }
        applySupply(id, request(workspace, sheet));
        return id;
    }

    private static BigDecimal area(SheetCell cell) {
        if (cell.area() == null) {
            return null;
        }
        return new BigDecimal(cell.area());
    }

    private boolean supplyConfirmed(long id) {
        return jdbc.sql("SELECT supply_confirmed_at IS NOT NULL FROM announcements WHERE id = :id").param("id", id)
                .query(Boolean.class).single();
    }

    private void publish(String panId) {
        publish(panId, "대구시 달서구·달성군 10년 공공임대리츠 예비입주자 모집");
    }

    private void publish(String panId, String title) {
        LocalDate noticeDate = LocalDate.now().minusDays(1);
        catalogEntries.removeIf(entry -> entry.snapshot().panId().equals(panId));
        catalogEntries.add(new Entry(new LhAnnouncementCatalogSnapshot(panId, "03", "06", "10", "063",
                title, "공고중", noticeDate.format(CATALOG_DATE),
                noticeDate.format(CATALOG_DATE), LocalDate.now().plusDays(10).format(CATALOG_DATE),
                "https://apply.lh.or.kr/" + panId, ""), "{}"));
        catalog.store(List.copyOf(catalogEntries));
    }

    private void details(String panId) {
        details(panId, 20, null);
    }

    /** documentTarget은 서류제출 대상자 발표일(yyyyMMdd)이고, 없으면 null이다. */
    private void details(String panId, int winnerAfterDays, String documentTarget) {
        details(panId, winnerAfterDays, documentTarget, null);
    }

    /** receptionPhone이 있으면 그 연락처의 접수처 행을 더한다. */
    private void details(String panId, int winnerAfterDays, String documentTarget, String receptionPhone) {
        String start = LocalDate.now().plusDays(1).format(COMPACT_DATE);
        String end = LocalDate.now().plusDays(3).format(COMPACT_DATE);
        String winner = LocalDate.now().plusDays(winnerAfterDays).format(COMPACT_DATE);
        List<LhAnnouncementDetailSourceView> views = new ArrayList<>(List.of(
                LhSourceViews.detail(0, panId, new LhAnnouncementDetailSourceSnapshot("COMPLEX", COMPLEX_NAME, ADDRESS,
                        null, "1000", null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                        null, null, null, null, null, null, null, null, null, null, null)),
                LhSourceViews.detail(1, panId, new LhAnnouncementDetailSourceSnapshot("SCHEDULE", COMPLEX_NAME, null,
                        null, null, null, null, null, null, null, start, end, winner, documentTarget, null, null, null,
                        null, null, null, null, null, null, null, null, null, null, null, null, null))));
        if (receptionPhone != null) {
            views.add(LhSourceViews.detail(2, panId, new LhAnnouncementDetailSourceSnapshot("RECEPTION", COMPLEX_NAME,
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                    "대구광역시 달서구 테스트로 1", "LH 대구경북지역본부", null, null, receptionPhone, null, null, null, null,
                    null, null, null)));
        }
        lhStorage.replaceDetails(panId, request(panId).requestDescription(), views);
    }

    private LhAnnouncementRequest request(String panId) {
        return new LhAnnouncementRequest(panId, "03", "06", "10", "063");
    }

    /** 그 LH 공고 ID를 원천 키로 따르는 공고. */
    private List<Announcement> followingLhPan(String panId) {
        return announcements.findAllFollowing(SourceKey.of(AgencyCode.LH, panId).value());
    }
}
