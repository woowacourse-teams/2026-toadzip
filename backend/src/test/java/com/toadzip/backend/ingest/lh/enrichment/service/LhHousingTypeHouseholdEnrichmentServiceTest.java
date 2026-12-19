package com.toadzip.backend.ingest.lh.enrichment.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.HousingTypeFixtures;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.housing.repository.HousingTypeRepository;
import com.toadzip.backend.ingest.collection.fixture.LhSourceViews;
import com.toadzip.backend.ingest.collection.fixture.repository.LhLeaseCatalogSourceFixtures;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.domain.LhCatalogSourceSnapshot;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.domain.LhLeaseCatalogSourceView;
import com.toadzip.backend.ingest.lh.enrichment.domain.LhHouseholdEnrichmentFailureReason;
import com.toadzip.backend.ingest.lh.enrichment.repository.LhHouseholdEnrichmentFailureRepository;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionExtension;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@ExtendWith(IngestExecutionExtension.class)
@SpringBootTest
@ActiveProfiles("test")
class LhHousingTypeHouseholdEnrichmentServiceTest {

    @Autowired
    private LhHousingTypeHouseholdEnrichmentService service;

    @Autowired
    private LhLeaseCatalogSourceFixtures sourceRepository;

    @Autowired
    private HousingComplexRepository complexRepository;

    @Autowired
    private HousingTypeRepository housingTypeRepository;

    @Autowired
    private LhHouseholdEnrichmentFailureRepository failureRepository;

    @BeforeEach
    void setUp() {
        cleanUp();
    }

    @AfterEach
    void tearDown() {
        cleanUp();
    }

    @Test
    void 마이홈_단지의_주택형별_세대수만_LH_카탈로그로_보강한다() {
        HousingComplex complex = saveComplex("동삼2", "NATIONAL_RENTAL", 120);
        HousingType small = saveType(complex, "46A", "46.8000");
        HousingType large = saveType(complex, "59B", "59.8000");
        saveCatalog(0, "국민임대", "46.8", 120, 70);
        saveCatalog(1, "국민임대", "59.8", 120, 50);

        var report = service.enrichAll();

        assertThat(report.sourceComplexCount()).isOne();
        assertThat(report.matchedComplexCount()).isOne();
        assertThat(report.updatedHousingTypeCount()).isEqualTo(2);
        assertThat(housingTypeRepository.findById(small.getId()).orElseThrow().getTotalHouseholdCount())
                .isEqualTo(70);
        assertThat(housingTypeRepository.findById(large.getId()).orElseThrow().getTotalHouseholdCount())
                .isEqualTo(50);
        assertThat(complexRepository.findById(complex.getId()).orElseThrow()).satisfies(stored -> {
            assertThat(stored.getName()).isEqualTo("동삼2");
            assertThat(stored.getSupplyType()).isEqualTo(RentalType.NATIONAL_RENTAL);
            assertThat(stored.getTotalHouseholdCount()).isEqualTo(120);
            assertThat(stored.getSourceComplexIdentifier()).isEqualTo("100:NATIONAL_RENTAL");
        });
    }

    @Test
    void 일반_공공임대도_CSV_없이_마이홈의_세부_공급유형을_유지하며_보강한다() {
        HousingComplex complex = saveComplex("공공임대단지", "PUBLIC_RENTAL", 100);
        HousingType type = saveType(complex, "46A", "46.8000");
        saveCatalog(0, "공공임대", "46.8", 100, 100, "공공임대단지");

        var report = service.enrichAll();

        assertThat(report.updatedHousingTypeCount()).isOne();
        assertThat(housingTypeRepository.findById(type.getId()).orElseThrow().getTotalHouseholdCount())
                .isEqualTo(100);
        assertThat(complexRepository.findById(complex.getId()).orElseThrow().getSupplyType())
                .isEqualTo(RentalType.PUBLIC_RENTAL);
    }

    @Test
    void LH와_마이홈의_단지명이_부분적으로_같아도_주택형_세대수를_보강한다() {
        HousingComplex complex = saveComplex("강릉송정주공아파트", "NATIONAL_RENTAL", 623);
        HousingType type = saveType(complex, "46A", "46.8000");
        saveCatalog(0, "국민임대", "46.8", 623, 100, "강릉송정");

        var report = service.enrichAll();

        assertThat(report.matchedComplexCount()).isOne();
        assertThat(housingTypeRepository.findById(type.getId()).orElseThrow().getTotalHouseholdCount())
                .isEqualTo(100);
    }

    @Test
    void 같은_단지_후보가_여러_개면_어느_주택형도_보강하지_않는다() {
        HousingComplex first = saveComplex("동삼2", "NATIONAL_RENTAL", 120);
        HousingComplex second = saveComplex("동삼2", "NATIONAL_RENTAL", 120);
        HousingType firstType = saveType(first, "46A", "46.8000");
        HousingType secondType = saveType(second, "46A", "46.8000");
        saveCatalog(0, "국민임대", "46.8", 120, 120);

        var report = service.enrichAll();

        assertThat(report.failedSourceComplexCount()).isOne();
        assertThat(housingTypeRepository.findAllById(List.of(firstType.getId(), secondType.getId())))
                .allSatisfy(type -> assertThat(type.getTotalHouseholdCount()).isNull());
        assertThat(failureRepository.findAll()).singleElement().satisfies(failure -> {
            assertThat(failure.getReason())
                    .isEqualTo(LhHouseholdEnrichmentFailureReason.AMBIGUOUS_COMPLEX);
            assertThat(failure.getOccurrenceCount()).isOne();
        });
    }

    @Test
    void 해결한_세대수_보강_실패는_실패_목록에서_빠지고_이력에만_남는다() {
        saveComplex("동삼2", "NATIONAL_RENTAL", 120);
        saveComplex("동삼2", "NATIONAL_RENTAL", 120);
        saveCatalog(0, "국민임대", "46.8", 120, 120);
        service.enrichAll();
        assertThat(service.findFailures(0, 10)).hasSize(1);

        var failure = failureRepository.findAll().getFirst();
        failure.resolve(Instant.parse("2026-11-01T00:00:00Z"), null);
        failureRepository.save(failure);

        assertThat(service.findFailures(0, 10)).isEmpty();
        assertThat(service.findFailureHistory(0, 10)).hasSize(1);
    }

    @Test
    void 여러_LH_원천_그룹이_같은_단지에_매칭되면_어느_값도_보강하지_않는다() {
        HousingComplex complex = saveComplex("동삼2주공아파트", "NATIONAL_RENTAL", 120);
        HousingType type = saveType(complex, "46A", "46.8000");
        saveCatalog(0, "국민임대", "46.8", 120, 70, "동삼2");
        saveCatalog(1, "국민임대", "46.8", 120, 80, "동삼2단지");

        var report = service.enrichAll();

        assertThat(report.sourceComplexCount()).isEqualTo(2);
        assertThat(report.matchedComplexCount()).isZero();
        assertThat(report.updatedHousingTypeCount()).isZero();
        assertThat(report.failedSourceComplexCount()).isEqualTo(2);
        assertThat(housingTypeRepository.findById(type.getId()).orElseThrow().getTotalHouseholdCount())
                .isNull();
        assertThat(failureRepository.findAll())
                .hasSize(2)
                .allSatisfy(failure -> assertThat(failure.getReason())
                        .isEqualTo(LhHouseholdEnrichmentFailureReason.DUPLICATE_TARGET_COMPLEX));
    }

    @Test
    void 일치하지_않는_LH_주택형은_건너뛰고_일치하는_주택형만_보강한다() {
        HousingComplex complex = saveComplex("동삼2", "NATIONAL_RENTAL", 120);
        HousingType matched = saveType(complex, "46A", "46.8000");
        saveCatalog(0, "국민임대", "46.8", 120, 70);
        saveCatalog(1, "국민임대", "59.8", 120, 50);

        var report = service.enrichAll();

        assertThat(report.updatedHousingTypeCount()).isOne();
        assertThat(report.unmatchedHousingTypeCount()).isOne();
        assertThat(housingTypeRepository.findById(matched.getId()).orElseThrow().getTotalHouseholdCount())
                .isEqualTo(70);
    }

    @Test
    void 수기_등록한_주택형만_일치하면_LH_값으로_덮어쓰지_않는다() {
        HousingComplex complex = saveComplex("동삼2", "NATIONAL_RENTAL", 120);
        HousingType manualType = saveManualType(complex, "46A", "46.8000", 20);
        saveCatalog(0, "국민임대", "46.8", 120, 70);

        var report = service.enrichAll();

        assertThat(report.updatedHousingTypeCount()).isZero();
        assertThat(report.unmatchedHousingTypeCount()).isOne();
        assertThat(housingTypeRepository.findById(manualType.getId()).orElseThrow().getTotalHouseholdCount())
                .isEqualTo(20);
    }

    @Test
    void 같은_면적의_수기_주택형이_있어도_마이홈_주택형은_보강한다() {
        HousingComplex complex = saveComplex("동삼2", "NATIONAL_RENTAL", 120);
        HousingType myHomeType = saveType(complex, "46A", "46.8000");
        HousingType manualType = saveManualType(complex, "46A 수기", "46.8000", 20);
        saveCatalog(0, "국민임대", "46.8", 120, 70);

        var report = service.enrichAll();

        assertThat(report.updatedHousingTypeCount()).isOne();
        assertThat(report.unmatchedHousingTypeCount()).isZero();
        assertThat(housingTypeRepository.findById(myHomeType.getId()).orElseThrow().getTotalHouseholdCount())
                .isEqualTo(70);
        assertThat(housingTypeRepository.findById(manualType.getId()).orElseThrow().getTotalHouseholdCount())
                .isEqualTo(20);
    }

    @Test
    void 같은_LH_값으로_다시_보강하면_변경하지_않는다() {
        HousingComplex complex = saveComplex("동삼2", "NATIONAL_RENTAL", 120);
        saveType(complex, "46A", "46.8000");
        saveCatalog(0, "국민임대", "46.8", 120, 120);
        service.enrichAll();

        var report = service.enrichAll();

        assertThat(report.updatedHousingTypeCount()).isZero();
        assertThat(report.unchangedHousingTypeCount()).isOne();
    }

    private HousingComplex saveComplex(String name, String supplyType, int totalHouseholdCount) {
        String identifier = (100 + complexRepository.count()) + ":" + supplyType;
        Address address = Address.create(
                "서울특별시 종로구 테스트로 1",
                "1111010100100010000",
                "1111010100",
                "11",
                "11110",
                new BigDecimal("37.566206"),
                new BigDecimal("126.977706")
        );
        return complexRepository.save(HousingComplex.create(
                name, identifier, RentalType.fromStoredValue(supplyType), address, totalHouseholdCount, AgencyCode.LH, null,
                "DISTRICT", "APARTMENT", "CORRIDOR", true, 80, null, null
        ));
    }

    private HousingType saveType(HousingComplex complex, String name, String area) {
        return housingTypeRepository.save(HousingTypeFixtures.createFromAnnouncement(
                complex,
                complex.getSourceComplexIdentifier() + ":" + name,
                name,
                new BigDecimal(area),
                null, null
        ));
    }

    private HousingType saveManualType(
            HousingComplex complex,
            String name,
            String area,
            int totalHouseholdCount
    ) {
        return housingTypeRepository.save(HousingTypeFixtures.create(
                complex,
                name,
                new BigDecimal(area),
                null,
                totalHouseholdCount,
                "https://example.com/floor-plan.png",
                false,
                null
        ));
    }

    private void saveCatalog(
            int order,
            String supplyType,
            String area,
            int complexCount,
            int typeCount
    ) {
        saveCatalog(order, supplyType, area, complexCount, typeCount, "동삼2");
    }

    private void saveCatalog(
            int order,
            String supplyType,
            String area,
            int complexCount,
            int typeCount,
            String complexName
    ) {
        LhLeaseCatalogSourceView source = LhSourceViews.catalog(order, Instant.parse("2026-09-01T00:00:00Z"),
                new LhCatalogSourceSnapshot(
                "서울", supplyType, complexName, String.valueOf(complexCount), area, String.valueOf(typeCount), null,
                null));
        sourceRepository.save(source);
    }

    private void cleanUp() {
        failureRepository.deleteAll();
        sourceRepository.deleteAll();
        housingTypeRepository.deleteAll();
        complexRepository.deleteAll();
    }
}
