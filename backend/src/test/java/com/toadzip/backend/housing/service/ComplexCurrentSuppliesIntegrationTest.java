package com.toadzip.backend.housing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.announcement.complex.domain.AnnouncementComplex;
import com.toadzip.backend.announcement.complex.domain.ComplexLinkMethod;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.domain.ReceptionPlace;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementApplicationSchedule;
import com.toadzip.backend.announcement.schedule.domain.ApplicationScheduleState;
import com.toadzip.backend.announcement.supply.domain.LeaseTerms;
import com.toadzip.backend.announcement.supply.domain.SupplyCategory;
import com.toadzip.backend.announcement.supply.domain.SupplyRow;
import com.toadzip.backend.announcement.supply.domain.SupplyRowSeed;
import com.toadzip.backend.announcement.supply.domain.SupplyRowTarget;
import com.toadzip.backend.announcement.supply.domain.SupplySheetSeed;
import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.BasicRentalCondition;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.HousingTypeFixtures;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.fixture.LegacyMyHomeRentalConditions;
import com.toadzip.backend.housing.query.domain.ComplexSort;
import com.toadzip.backend.housing.query.domain.MapBounds;
import com.toadzip.backend.housing.repository.ComplexDetailQueryRepository;
import com.toadzip.backend.housing.repository.ComplexSummaryQueryRepository;
import com.toadzip.backend.housing.repository.ComplexSummaryRow;
import com.toadzip.backend.housing.repository.CurrentAnnouncementTargetRow;
import com.toadzip.backend.housing.repository.CurrentSupplyConditionRow;
import com.toadzip.backend.housing.repository.HousingComplexFilterCondition;
import com.toadzip.backend.housing.repository.HousingComplexSearchCondition;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

/**
 * 단지 상세의 현재 공고 공급조건·공급대상. 현재 공고는 단지 상세 현재 공고 목록이고, 공고 공급은 공급 읽기 입구로 읽는다: 확정한 공고는
 * 공고 공급표(정본)이고, 확정 전 공고는 보일 공급이 없다. 목록·지도의 금액 범위와 금액 필터는 SQL로 같은 현재 공급조건을 읽으므로
 * 상세와 같은 답을 내는지도 여기서 확인한다.
 */
@IntegrationTest
@Transactional
class ComplexCurrentSuppliesIntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 8, 27);

    /** 공급 중인 공고의 접수가 끝난 다음 날. */
    private static final LocalDate AFTER_SUPPLY = TODAY.plusDays(3);

    private static final MapBounds SEOUL_BOUNDS = MapBounds.of(new BigDecimal("37.400000"),
            new BigDecimal("126.800000"), new BigDecimal("37.600000"), new BigDecimal("127.100000"));

    /** 목록 조회(영역 없음)와 지도 조회(영역 있음)는 금액 범위를 다른 SQL로 모은다. */
    private static final List<MapBounds> QUERY_PATHS = Arrays.asList(null, SEOUL_BOUNDS);

    @Autowired private EntityManager entityManager;
    @Autowired private ComplexDetailQueryRepository repository;
    @Autowired private ComplexSummaryQueryRepository summaries;
    @Autowired private ComplexCurrentSupplies currentSupplies;

    @Test
    void 현재공고_대상은_공고별_distinct와_표시순서를_보장한다() {
        HousingComplex complex = persistComplex("공고 대상 단지");
        HousingType housingType = persistHousingType(complex, "36A", "36.12");
        Announcement newer = persistAnnouncement(null, "ORIGINAL", "newer", TODAY, TODAY, TODAY.plusDays(2));
        SupplyRow laterRow = persistSupplyRow(newer, complex, housingType, "later-row", 2);
        persistSupplyTarget(laterRow, "청년", "3", "300", null, 1);
        SupplyRow firstRow = persistSupplyRow(newer, complex, housingType, "first-row", 1);
        SupplyRowTarget first = persistSupplyTarget(firstRow, "신혼부부", "1", "100", null, 2);
        SupplyRowTarget second = persistSupplyTarget(firstRow, "청년", "2", "200", null, 3);
        Announcement older = persistAnnouncement(null, "ORIGINAL", "older", TODAY.minusDays(1), TODAY,
                TODAY.plusDays(1));
        SupplyRow olderRow = persistSupplyRow(older, complex, housingType, "older-row", 1);
        SupplyRowTarget olderTarget = persistSupplyTarget(olderRow, "고령자", "4", "400", null, 1);
        entityManager.flush();

        assertEquals(List.of(
                new CurrentAnnouncementTargetRow(newer.getId(), firstRow.getId(), first.getId(), "신혼부부"),
                new CurrentAnnouncementTargetRow(newer.getId(), firstRow.getId(), second.getId(), "청년"),
                new CurrentAnnouncementTargetRow(older.getId(), olderRow.getId(), olderTarget.getId(), "고령자")
        ), read(complex).targets());
    }

    @Test
    void 현재공급조건은_미매칭_종료_취소를_제외하고_순서를_보장한다() {
        HousingComplex complex = persistComplex("공급 조건 단지");
        HousingType firstType = persistHousingType(complex, "36A", "36.12");
        HousingType secondType = persistHousingType(complex, "44B", "44.87");
        Announcement active = persistAnnouncement(null, "ORIGINAL", "active", TODAY, TODAY, TODAY.plusDays(2));
        SupplyRow laterRow = persistSupplyRow(active, complex, secondType, "later-row", 2);
        SupplyRowTarget laterTarget = persistSupplyTarget(laterRow, "신혼부부", "30", "300", "3000", 1);
        SupplyRow firstRow = persistSupplyRow(active, complex, firstType, "first-row", 1);
        SupplyRowTarget secondTarget = persistSupplyTarget(firstRow, "청년", "20", "200", null, 2);
        SupplyRowTarget firstTarget = persistSupplyTarget(firstRow, "대학생", "10", "100", "1000", 1);
        SupplyRow missingType = persistSupplyRow(active, complex, null, "missing-type", 3);
        persistSupplyTarget(missingType, "주택형 미매칭", "40", "400", null, 1);
        SupplyRow missingComplex = persistUnmatchedSupplyRow(active, "missing-complex");
        persistSupplyTarget(missingComplex, "단지 미매칭", "50", "500", null, 1);

        Announcement ended = persistAnnouncement(null, "ORIGINAL", "ended", TODAY.minusDays(1), TODAY.minusDays(3),
                TODAY.minusDays(1));
        SupplyRow endedRow = persistSupplyRow(ended, complex, firstType, "ended-row", 1);
        persistSupplyTarget(endedRow, "종료", "60", "600", null, 1);
        Announcement original = persistAnnouncement(null, "ORIGINAL", "original", TODAY.minusDays(2), TODAY,
                TODAY.plusDays(3));
        SupplyRow originalRow = persistSupplyRow(original, complex, firstType, "original-row", 1);
        persistSupplyTarget(originalRow, "원공고", "70", "700", null, 1);
        Announcement cancellation = persistAnnouncement(original, "취소공고", "cancellation", TODAY.plusDays(1), TODAY,
                TODAY.plusDays(3));
        SupplyRow cancellationRow = persistSupplyRow(cancellation, complex, firstType, "cancellation-row", 1);
        persistSupplyTarget(cancellationRow, "취소공고", "80", "800", null, 1);
        entityManager.flush();

        assertEquals(List.of(
                condition(active, firstRow, firstType, firstTarget, "10", "100", "1000"),
                condition(active, firstRow, firstType, secondTarget, "20", "200", null),
                condition(active, laterRow, secondType, laterTarget, "30", "300", "3000")
        ), read(complex).conditions());
    }

    @Test
    void 현재공급조건은_여러_주택형_행이_함께_쓰는_임대조건을_행마다_한_번씩_보인다() {
        HousingComplex complex = persistComplex("세부 타입 단지");
        HousingType typeA = persistHousingType(complex, "26A", "26.46");
        HousingType typeB = persistHousingType(complex, "26B", "26.70");
        HousingType typeC = persistHousingType(complex, "26C", "26.90");
        HousingType other = persistHousingType(complex, "44", "44.87");
        Announcement active = persistAnnouncement(null, "ORIGINAL", "subtypes", TODAY, TODAY, TODAY.plusDays(2));
        SupplySheetSeed seed = new SupplySheetSeed(entityManager);
        SupplyRow rowA = persistSupplyRow(active, complex, typeA, "joint-row-a", 1);
        SupplyRow rowB = persistSupplyRow(active, complex, typeB, "joint-row-b", 1);
        SupplyRow rowC = persistSupplyRow(active, complex, typeC, "joint-row-c", 1);
        SupplyRowTarget cellA = seed.cell(rowA, "청년", "신청 조건", 1);
        SupplyRowTarget cellB = seed.cell(rowB, "청년", "신청 조건", 1);
        SupplyRowTarget cellC = seed.cell(rowC, "청년", "신청 조건", 1);
        seed.lease(new LeaseTerms.Amounts(new BigDecimal("10"), new BigDecimal("100"), null), cellA, cellB, cellC);
        SupplyRow otherRow = persistSupplyRow(active, complex, other, "other-row", 2);
        SupplyRowTarget otherTarget = persistSupplyTarget(otherRow, "신혼부부", "20", "200", null, 1);
        entityManager.flush();

        assertEquals(List.of(
                condition(active, rowA, typeA, cellA, "10", "100", null),
                condition(active, rowB, typeB, cellB, "10", "100", null),
                condition(active, rowC, typeC, cellC, "10", "100", null),
                condition(active, otherRow, other, otherTarget, "20", "200", null)
        ), read(complex).conditions());
    }

    @Test
    void 확정_전_공고는_준비_단지로_이어져_현재_공고에_들지만_공급조건과_대상은_보이지_않는다() {
        HousingComplex complex = persistComplex("준비 단지");
        persistHousingType(complex, "36A", "36.12");
        Announcement unconfirmed = persistAnnouncement(null, "ORIGINAL", "unconfirmed", TODAY, TODAY,
                TODAY.plusDays(2));
        AgencyComplex agencyComplex = AgencyComplex.observe(unconfirmed, "준비 단지", null, null);
        entityManager.persist(agencyComplex);
        agencyComplex.linkBySource(complex, ComplexLinkMethod.AUTO,
                "test", Instant.parse("2026-01-01T00:00:00Z"));
        entityManager.flush();

        ComplexCurrentSupplies.Result result = read(complex);

        assertThat(result.conditions()).isEmpty();
        assertThat(result.targets()).isEmpty();
        assertThat(result.unconfirmedAnnouncementIds()).containsExactly(unconfirmed.getId());
    }

    @Test
    void 현재_공급조건이_있는_단지의_목록과_지도_금액_범위는_이번_모집_금액만_쓴다() {
        PricedComplex priced = persistPricedComplex();

        assertThat(read(priced.complex()).conditions())
                .extracting(CurrentSupplyConditionRow::housingTypeId, CurrentSupplyConditionRow::deposit,
                        CurrentSupplyConditionRow::monthlyRent)
                .containsExactly(
                        tuple(priced.supplied().getId(), new BigDecimal("3000.00"), new BigDecimal("30.00")),
                        tuple(priced.supplied().getId(), new BigDecimal("2000.00"), new BigDecimal("20.00")),
                        tuple(priced.supplied().getId(), null, new BigDecimal("40.00")));
        for (MapBounds bounds : QUERY_PATHS) {
            assertThat(priceRange(listed(priced.complex(), bounds, TODAY)))
                    .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                    .containsExactly(new BigDecimal("2000"), new BigDecimal("3000"), new BigDecimal("20"),
                            new BigDecimal("40"));
        }
    }

    @Test
    void 모집_중인_단지의_면적_범위와_면적_필터는_이번에_모집하는_주택형만_쓰고_접수가_끝나면_모든_주택형으로_돌아간다() {
        HousingComplex complex = persistPricedComplex().complex();

        for (MapBounds bounds : QUERY_PATHS) {
            assertThat(areaRange(listed(complex, bounds, TODAY)))
                    .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                    .containsExactly(new BigDecimal("36.12"), new BigDecimal("36.12"));
            assertThat(matches(complex, bounds, TODAY, null, null, "36.12")).isTrue();
            assertThat(matches(complex, bounds, TODAY, null, null, "44.87")).isFalse();
            assertThat(areaRange(listed(complex, bounds, AFTER_SUPPLY)))
                    .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                    .containsExactly(new BigDecimal("36.12"), new BigDecimal("44.87"));
            assertThat(matches(complex, bounds, AFTER_SUPPLY, null, null, "44.87")).isTrue();
        }
    }

    @Test
    void 공급하던_공고의_접수가_끝나면_목록과_지도의_금액_범위는_기본_임대조건으로_돌아간다() {
        PricedComplex priced = persistPricedComplex();

        assertThat(currentSupplies.read(priced.complex().getId(),
                repository.findCurrentAnnouncements(priced.complex().getId(), AFTER_SUPPLY)).conditions()).isEmpty();
        for (MapBounds bounds : QUERY_PATHS) {
            assertThat(priceRange(listed(priced.complex(), bounds, AFTER_SUPPLY)))
                    .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                    .containsExactly(new BigDecimal("1000"), new BigDecimal("5000"), new BigDecimal("10"),
                            new BigDecimal("50"));
        }
    }

    @Test
    void 금액_필터는_현재_공급조건이_있는_단지를_그_조건_하나의_금액으로만_고른다() {
        PricedComplex priced = persistPricedComplex();
        HousingComplex complex = priced.complex();
        entityManager.flush();

        for (MapBounds bounds : QUERY_PATHS) {
            assertThat(List.of(
                    // 현재 공급조건 하나의 보증금·월 임대료 쌍
                    matches(complex, bounds, TODAY, "3000", "30", null),
                    // 보증금이 없는 공급조건은 월 임대료로만 고른다
                    matches(complex, bounds, TODAY, null, "40", null),
                    // 공고 접수가 끝나면 기본 임대조건으로 고른다
                    matches(complex, bounds, AFTER_SUPPLY, "1000", "10", null),
                    matches(complex, bounds, AFTER_SUPPLY, "5000", "50", null)
            )).as("고르는 조건").containsOnly(true);
            assertThat(List.of(
                    // 이번에 모집하지 않는 주택형의 기본 임대조건
                    matches(complex, bounds, TODAY, "5000", "50", null),
                    // 현재 공급조건이 있는 주택형의 기본 임대조건
                    matches(complex, bounds, TODAY, "1000", null, null),
                    matches(complex, bounds, TODAY, null, "10", null),
                    // 서로 다른 공급조건의 보증금과 월 임대료
                    matches(complex, bounds, TODAY, "3000", "20", null),
                    // 보증금이 없는 공급조건에 기본 보증금을 채우지 않는다
                    matches(complex, bounds, TODAY, "1000", "40", null),
                    // 다른 주택형의 면적
                    matches(complex, bounds, TODAY, "3000", null, "44.87"),
                    // 접수가 끝난 공고, 관리자가 제외한 공급행
                    matches(complex, bounds, TODAY, "9000", null, null),
                    matches(complex, bounds, TODAY, "8000", null, null),
                    // 공고 접수가 끝나면 그 공고의 금액으로 고르지 않는다
                    matches(complex, bounds, AFTER_SUPPLY, "3000", "30", null)
            )).as("고르지 않는 조건").containsOnly(false);
        }
    }

    @Test
    void 금액을_고르면_금액_범위도_고른_조건에_맞는_공급조건만으로_낸다() {
        HousingComplex complex = persistPricedComplex().complex();

        for (MapBounds bounds : QUERY_PATHS) {
            assertThat(summaries.findAll(search(bounds, TODAY, "3000", null, null)))
                    .filteredOn(row -> row.complexId() == complex.getId()).singleElement()
                    .extracting(this::priceRange, LIST).usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                    .containsExactly(new BigDecimal("3000"), new BigDecimal("3000"), new BigDecimal("30"),
                            new BigDecimal("30"));
        }
    }

    @Test
    void 보증금과_월세가_모두_0원이면_모르는_금액이라_금액_범위와_필터에서_뺀다() {
        HousingComplex complex = persistComplex("금액 일부 미상 단지");
        setBasicPrice(persistHousingType(complex, "36A", "36.12"), 0L, 0L);
        setBasicPrice(persistHousingType(complex, "44B", "44.87"), 5000L, 50L);
        HousingComplex rentOnly = persistComplex("보증금 없는 단지");
        setBasicPrice(persistHousingType(rentOnly, "36A", "36.12"), 0L, 30L);
        entityManager.flush();

        for (MapBounds bounds : QUERY_PATHS) {
            assertThat(priceRange(listed(complex, bounds, TODAY)))
                    .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                    .containsExactly(new BigDecimal("5000"), new BigDecimal("5000"), new BigDecimal("50"),
                            new BigDecimal("50"));
            assertThat(matches(complex, bounds, TODAY, "0", null, null)).isFalse();
            assertThat(matches(complex, bounds, TODAY, null, "0", null)).isFalse();
            assertThat(matches(rentOnly, bounds, TODAY, "0", "30", null)).isTrue();
        }
    }

    @Test
    void 이번_모집_금액이_모두_0원이면_이전_금액으로_채우지_않고_모르는_금액으로_둔다() {
        HousingComplex complex = persistComplex("모집 금액 미상 단지");
        HousingType supplied = persistHousingType(complex, "36A", "36.12");
        setBasicPrice(supplied, 1000L, 10L);
        setBasicPrice(persistHousingType(complex, "44B", "44.87"), 5000L, 50L);
        Announcement announcement = persistAnnouncement(null, "ORIGINAL", "zero", TODAY, TODAY, TODAY.plusDays(2));
        persistSupplyTarget(persistSupplyRow(announcement, complex, supplied, "zero-row", 1), "청년", "0", "0", null,
                1);
        entityManager.flush();

        for (MapBounds bounds : QUERY_PATHS) {
            assertThat(priceRange(listed(complex, bounds, TODAY))).containsOnlyNulls();
            assertThat(matches(complex, bounds, TODAY, "0", "0", null)).isFalse();
            assertThat(matches(complex, bounds, TODAY, "1000", null, null)).isFalse();
        }
    }

    @Test
    void 월세를_적지_않는_장기전세_모집은_월세_0원으로_읽어_월세_필터에서_빠지지_않는다() {
        HousingComplex jeonse = persistComplex("장기전세 단지", RentalType.LONG_TERM_JEONSE);
        HousingComplex happy = persistComplex("월세를 모르는 단지");
        Announcement announcement = persistAnnouncement(null, "ORIGINAL", "jeonse", TODAY, TODAY, TODAY.plusDays(2));
        SupplySheetSeed seed = new SupplySheetSeed(entityManager);
        for (HousingComplex complex : List.of(jeonse, happy)) {
            SupplyRow row = persistSupplyRow(announcement, complex, persistHousingType(complex, "36A", "36.12"),
                    "jeonse-row", 1);
            seed.lease(new LeaseTerms.Amounts(new BigDecimal("7000"), null, null),
                    seed.cell(row, "전체", "신청 조건", 1));
        }
        entityManager.flush();

        for (MapBounds bounds : QUERY_PATHS) {
            assertThat(priceRange(listed(jeonse, bounds, TODAY)))
                    .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                    .containsExactly(new BigDecimal("7000"), new BigDecimal("7000"), BigDecimal.ZERO,
                            BigDecimal.ZERO);
            assertThat(matches(jeonse, bounds, TODAY, "7000", "0", null)).isTrue();
            assertThat(listed(happy, bounds, TODAY).monthlyRentMin()).isNull();
            assertThat(matches(happy, bounds, TODAY, "7000", "0", null)).isFalse();
        }
    }

    @Test
    void 한_공고가_두_단지에_공급해도_금액_범위는_단지마다_그_단지의_접수_상태를_따른다() {
        HousingComplex closed = persistComplex("접수 끝난 단지");
        HousingComplex open = persistComplex("접수 중 단지");
        HousingType closedType = persistHousingType(closed, "36A", "36.12");
        HousingType openType = persistHousingType(open, "36A", "36.12");
        setBasicPrice(closedType, 1000L, 10L);
        setBasicPrice(openType, 2000L, 20L);
        Announcement announcement = persistAnnouncement(null, "ORIGINAL", "per-complex", TODAY.minusDays(5),
                TODAY.minusDays(3), TODAY.plusDays(1));
        announcement.confirmApplicationPeriod(TODAY.minusDays(3), TODAY.plusDays(1),
                Instant.parse("2026-08-20T00:00:00Z"));
        persistSchedule(announcement, closed, TODAY.minusDays(3), TODAY.minusDays(1));
        persistSchedule(announcement, open, TODAY, TODAY.plusDays(1));
        persistSupplyTarget(persistSupplyRow(announcement, closed, closedType, "closed-row", 1), "청년", "3000",
                "30", null, 1);
        persistSupplyTarget(persistSupplyRow(announcement, open, openType, "open-row", 2), "청년", "4000", "40",
                null, 1);

        assertThat(read(closed).conditions()).isEmpty();
        assertThat(read(open).conditions()).extracting(CurrentSupplyConditionRow::deposit)
                .containsExactly(new BigDecimal("4000.00"));
        for (MapBounds bounds : QUERY_PATHS) {
            assertThat(priceRange(listed(closed, bounds, TODAY))).as("접수 끝난 단지")
                    .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                    .containsExactly(new BigDecimal("1000"), new BigDecimal("1000"), new BigDecimal("10"),
                            new BigDecimal("10"));
            assertThat(priceRange(listed(open, bounds, TODAY))).as("접수 중 단지")
                    .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                    .containsExactly(new BigDecimal("4000"), new BigDecimal("4000"), new BigDecimal("40"),
                            new BigDecimal("40"));
        }
    }

    @Test
    void 보증금순과_월세순_정렬은_현재_공급조건이_있는_단지를_그_금액으로_줄세운다() {
        HousingComplex supplied = persistComplex("기본값은 싸지만 공급 금액이 비싼 단지");
        HousingComplex basicOnly = persistComplex("기본 임대조건만 있는 단지");
        HousingType suppliedType = persistHousingType(supplied, "36A", "36.12");
        setBasicPrice(suppliedType, 1000L, 10L);
        setBasicPrice(persistHousingType(basicOnly, "36A", "36.12"), 2000L, 20L);
        Announcement announcement = persistAnnouncement(null, "ORIGINAL", "sorted", TODAY, TODAY, TODAY.plusDays(2));
        persistSupplyTarget(persistSupplyRow(announcement, supplied, suppliedType, "sorted-row", 1), "청년", "6000",
                "60", null, 1);
        entityManager.flush();

        for (ComplexSort sort : List.of(ComplexSort.DEPOSIT_ASC, ComplexSort.MONTHLY_RENT_ASC)) {
            assertThat(summaries.findPage(search(null, TODAY, null, null, null), sort, null, 10))
                    .as(sort.name()).extracting(ComplexSummaryRow::complexId)
                    .containsExactly(basicOnly.getId(), supplied.getId());
            assertThat(summaries.findPage(search(null, AFTER_SUPPLY, null, null, null), sort, null, 10))
                    .as(sort.name() + " 접수 종료 뒤").extracting(ComplexSummaryRow::complexId)
                    .containsExactly(supplied.getId(), basicOnly.getId());
        }
    }

    @Test
    void 다른_단지의_공급행에_이어진_주택형은_그_공고_금액을_쓰지_않는다() {
        HousingComplex announced = persistComplex("공고가 낸 단지");
        HousingComplex other = persistComplex("주택형만 이어진 단지");
        HousingType otherType = persistHousingType(other, "36A", "36.12");
        setBasicPrice(otherType, 2000L, 20L);
        Announcement announcement = persistAnnouncement(null, "ORIGINAL", "other-complex", TODAY, TODAY,
                TODAY.plusDays(2));
        persistSupplyTarget(persistSupplyRow(announcement, announced, otherType, "other-complex-row", 1), "청년",
                "7000", "70", null, 1);

        assertThat(read(other).conditions()).isEmpty();
        for (MapBounds bounds : QUERY_PATHS) {
            assertThat(priceRange(listed(other, bounds, TODAY)))
                    .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                    .containsExactly(new BigDecimal("2000"), new BigDecimal("2000"), new BigDecimal("20"),
                            new BigDecimal("20"));
            assertThat(matches(other, bounds, TODAY, "7000", null, null)).isFalse();
            assertThat(matches(other, bounds, TODAY, "2000", "20", null)).isTrue();
        }
    }

    @Test
    void 단지_여러_곳을_함께_모집하는_공급행은_구성_단지마다_현재_공고로_들지만_어느_단지의_금액과_대상도_아니다() {
        HousingComplex first = persistComplex("유동 건물");
        HousingComplex second = persistComplex("신안동 건물");
        setBasicPrice(persistHousingType(first, "49A", "49.90"), 2000L, 20L);
        Announcement announcement = persistAnnouncement(null, "ORIGINAL", "group", TODAY, TODAY, TODAY.plusDays(2));
        var group = AnnouncementComplex.declare(announcement, "북구1", null, null);
        group.linkByAdmin(List.of(first, second), "admin", Instant.parse("2026-08-01T00:00:00Z"));
        entityManager.persist(group);
        SupplyRow row = SupplyRowSeed.create(group, null, 1, "49", null, null, SupplyCategory.NEW_SUPPLY);
        entityManager.persist(row);
        persistSupplyTarget(row, "신혼부부", "7000", "70", null, 1);

        for (HousingComplex complex : List.of(first, second)) {
            var result = read(complex);
            assertThat(repository.findCurrentAnnouncements(complex.getId(), TODAY)).hasSize(1);
            assertThat(result.unconfirmedAnnouncementIds()).isEmpty();
            assertThat(result.conditions()).isEmpty();
            assertThat(result.targets()).isEmpty();
        }
        assertThat(priceRange(listed(first, null, TODAY))).usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactly(new BigDecimal("2000"), new BigDecimal("2000"), new BigDecimal("20"), new BigDecimal("20"));
        assertThat(matches(first, null, TODAY, "7000", null, null)).isFalse();
    }

    /**
     * 36A는 기본 임대조건(1000/10)이 있고 접수 중인 공고가 청년 3000/30, 대학생 2000/20, 고령자 월 임대료만 40을 낸다. 44B는 기본
     * 임대조건(5000/50)뿐이고, 접수가 끝난 공고의 9000/90과 접수 중인 공고에서 관리자가 제외한 공급행의 8000/80이 이어져 있다.
     */
    private PricedComplex persistPricedComplex() {
        HousingComplex complex = persistComplex("금액 기준 단지");
        HousingType supplied = persistHousingType(complex, "36A", "36.12");
        HousingType basicOnly = persistHousingType(complex, "44B", "44.87");
        setBasicPrice(supplied, 1000L, 10L);
        setBasicPrice(basicOnly, 5000L, 50L);
        Announcement active = persistAnnouncement(null, "ORIGINAL", "priced-active", TODAY, TODAY, TODAY.plusDays(2));
        SupplyRow row = persistSupplyRow(active, complex, supplied, "priced-row", 1);
        persistSupplyTarget(row, "청년", "3000", "30", null, 1);
        persistSupplyTarget(row, "대학생", "2000", "20", null, 2);
        SupplySheetSeed seed = new SupplySheetSeed(entityManager);
        seed.lease(new LeaseTerms.Amounts(null, new BigDecimal("40"), null), seed.cell(row, "고령자", "신청 조건", 3));
        SupplyRow excluded = persistSupplyRow(active, complex, basicOnly, "priced-excluded-row", 2);
        persistSupplyTarget(excluded, "제외", "8000", "80", null, 1);
        ReflectionTestUtils.setField(excluded, "adminExcluded", true);
        Announcement ended = persistAnnouncement(null, "ORIGINAL", "priced-ended", TODAY.minusDays(5),
                TODAY.minusDays(3), TODAY.minusDays(1));
        SupplyRow endedRow = persistSupplyRow(ended, complex, basicOnly, "priced-ended-row", 1);
        persistSupplyTarget(endedRow, "종료", "9000", "90", null, 1);
        entityManager.flush();
        return new PricedComplex(complex, supplied, basicOnly);
    }

    private record PricedComplex(HousingComplex complex, HousingType supplied, HousingType basicOnly) {
    }

    private void setBasicPrice(HousingType type, long deposit, long monthlyRent) {
        LegacyMyHomeRentalConditions.apply(type, new BasicRentalCondition(deposit, monthlyRent,
                Instant.parse("2026-08-01T00:00:00Z")));
    }

    private ComplexSummaryRow listed(HousingComplex complex, MapBounds bounds, LocalDate today) {
        return summaries.findAll(search(bounds, today, null, null, null)).stream()
                .filter(row -> row.complexId() == complex.getId()).findFirst().orElseThrow();
    }

    private List<BigDecimal> priceRange(ComplexSummaryRow row) {
        return Arrays.asList(row.depositMin(), row.depositMax(), row.monthlyRentMin(), row.monthlyRentMax());
    }

    private void persistSchedule(Announcement announcement, HousingComplex complex, LocalDate startDate,
            LocalDate endDate) {
        entityManager.persist(AnnouncementApplicationSchedule.verified(announcement, complex, "1순위",
                ApplicationScheduleState.CONFIRMED, null, startDate, endDate, null, null,
                "https://example.com/notice.pdf", 1));
    }

    private static List<BigDecimal> areaRange(ComplexSummaryRow row) {
        return List.of(row.exclusiveAreaMin(), row.exclusiveAreaMax());
    }

    /** 보증금·월 임대료·전용면적이 각각 그 값과 같은 주택형이 있는 단지로 골라지는지. null은 조건 없음이다. */
    private boolean matches(HousingComplex complex, MapBounds bounds, LocalDate today, String deposit,
            String monthlyRent, String exclusiveArea) {
        return summaries.findAll(search(bounds, today, deposit, monthlyRent, exclusiveArea)).stream()
                .anyMatch(row -> row.complexId() == complex.getId());
    }

    private HousingComplexSearchCondition search(MapBounds bounds, LocalDate today, String deposit,
            String monthlyRent, String exclusiveArea) {
        BigDecimal exactDeposit = deposit == null ? null : new BigDecimal(deposit);
        BigDecimal exactRent = monthlyRent == null ? null : new BigDecimal(monthlyRent);
        BigDecimal exactArea = exclusiveArea == null ? null : new BigDecimal(exclusiveArea);
        return new HousingComplexSearchCondition(bounds, new HousingComplexFilterCondition(null, null, Set.of(),
                Set.of(), Set.of(), Set.of(), Set.of(), exactDeposit, exactDeposit, exactRent, exactRent, exactArea,
                exactArea, null, null, null, null, today));
    }

    /** 저장한 값을 DB에서 다시 읽는다(금액 scale 등 운영 조회와 같은 값). */
    private ComplexCurrentSupplies.Result read(HousingComplex complex) {
        entityManager.flush();
        entityManager.clear();
        return currentSupplies.read(complex.getId(), repository.findCurrentAnnouncements(complex.getId(), TODAY));
    }

    private CurrentSupplyConditionRow condition(Announcement announcement, SupplyRow supplyRow,
            HousingType housingType, SupplyRowTarget target, String deposit, String monthlyRent,
            String convertibleDeposit) {
        return new CurrentSupplyConditionRow(announcement.getId(), supplyRow.getId(), housingType.getId(),
                target.getId(), target.getTarget().getLabel(), new BigDecimal(deposit + ".00"),
                new BigDecimal(monthlyRent + ".00"),
                convertibleDeposit == null ? null : new BigDecimal(convertibleDeposit + ".00"),
                announcement.getPostedDate(), true);
    }

    private HousingComplex persistComplex(String name) {
        return persistComplex(name, RentalType.HAPPY_HOUSING);
    }

    private HousingComplex persistComplex(String name, RentalType rentalType) {
        HousingComplex complex = HousingComplex.create(name, "source-" + name, rentalType,
                Address.create("서울특별시 중구 세종대로 110", "1114010100100010000", "1114010100", "11", "11140",
                        new BigDecimal("37.500000"), new BigDecimal("126.900000")),
                100, AgencyCode.LH, LocalDate.of(2020, 1, 1), "개별난방", "아파트", "계단식", true, 80, null, 7);
        entityManager.persist(complex);
        return complex;
    }

    private HousingType persistHousingType(HousingComplex complex, String name, String exclusiveArea) {
        HousingType housingType = HousingTypeFixtures.create(complex, name, new BigDecimal(exclusiveArea), null, 50, "floor-" + name,
                false, null);
        entityManager.persist(housingType);
        return housingType;
    }

    private Announcement persistAnnouncement(Announcement previous, String status, String suffix,
            LocalDate postedDate, LocalDate applicationStartDate, LocalDate applicationEndDate) {
        Announcement announcement = AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("ADMIN_ENTRY-source-" + suffix)
                .revisionOf(previous, previous == null ? null : previous.getSourceAnnouncementIdentifier(),
                        AnnouncementPublicationType.fromStoredValue(status))
                .name("공고 " + suffix).supplyType(RentalType.HAPPY_HOUSING).postedDate(postedDate)
                .applicationPeriod(applicationStartDate, applicationEndDate)
                .winnerAnnouncementDate(applicationEndDate.plusMonths(1))
                .originalUrl("https://example.com/announcements/" + suffix)
                .receptionPlaces(List.of(ReceptionPlace.create("LH 청약센터", "인터넷", null, "1600-1004", null)))
                .build();
        entityManager.persist(announcement);
        return announcement;
    }

    private SupplyRow persistSupplyRow(Announcement announcement, HousingComplex complex, HousingType housingType,
            String sourceIdentifier, int displayOrder) {
        SupplyRow supplyRow = SupplyRowSeed.create(entityManager, announcement, complex,
                housingType, displayOrder, complex.getName(),
                housingType == null ? "36A" : housingType.getName(), "1114010100100010000", YearMonth.of(2027, 3),
                SupplyCategory.NEW_SUPPLY);
        entityManager.persist(supplyRow);
        return supplyRow;
    }

    private SupplyRow persistUnmatchedSupplyRow(Announcement announcement, String sourceIdentifier) {
        SupplyRow supplyRow = SupplyRowSeed.create(entityManager, announcement, null, null, 1, "매칭되지 않은 단지", "36A", "1114010100100010000", YearMonth.of(2027, 3),
                SupplyCategory.NEW_SUPPLY);
        entityManager.persist(supplyRow);
        return supplyRow;
    }

    private SupplyRowTarget persistSupplyTarget(SupplyRow supplyRow, String target, String deposit,
            String monthlyRent, String convertibleDeposit, int displayOrder) {
        return new SupplySheetSeed(entityManager).target(supplyRow, target, "신청 조건", 5, 5, new BigDecimal(deposit),
                new BigDecimal(monthlyRent), convertibleDeposit == null ? null : new BigDecimal(convertibleDeposit),
                displayOrder);
    }
}
