package com.toadzip.backend.housing.domain;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import com.toadzip.backend.housing.domain.HousingType.AnnouncementValues;
import com.toadzip.backend.housing.fixture.LegacyMyHomeRentalConditions;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class HousingTypeTest {
    private static final Instant POSTED = Instant.parse("2026-10-12T15:00:00Z");

    @Test
    void 관리자_수정_주택형은_세대수_보강이_덮어쓰지_않는다() {
        HousingType type = HousingType.createFromAnnouncement(
                createHousingComplex(), "source-type", "46A", new BigDecimal("46.8"), null, null);
        type.reviseByAdmin("59B", new BigDecimal("59.1234"), 0);

        assertFalse(type.enrichHouseholdCount(100));
        assertAll(
                () -> assertEquals("59B", type.getName()),
                () -> assertEquals(new BigDecimal("59.1234"), type.getExclusiveArea()),
                () -> assertEquals(0, type.getTotalHouseholdCount()),
                () -> assertTrue(type.isAdminModified())
        );
    }

    @Test
    void 휴지통에서_복구한_주택형은_세대수_보강이_덮어쓰지_않는다() {
        HousingType type = HousingType.createFromAnnouncement(
                createHousingComplex(), "source-type", "46A", new BigDecimal("46.8"), null, 30);
        type.moveToTrash();
        type.restore();

        assertFalse(type.enrichHouseholdCount(100));
        assertEquals(30, type.getTotalHouseholdCount());
    }

    @Test
    void 관리자_수정_주택형의_미확인_세대수는_null을_유지한다() {
        HousingType type = HousingType.createFromAnnouncement(
                createHousingComplex(), "source-type", "46A", new BigDecimal("46.8"), null, null);
        type.enrichHouseholdCount(100);
        type.reviseByAdmin("46A", new BigDecimal("46.8"), null);

        assertFalse(type.enrichHouseholdCount(100));
        assertNull(type.getTotalHouseholdCount());
    }

    @Test
    void 관리자_주택형_수정은_이름과_면적과_세대수의_불변식을_지킨다() {
        HousingType type = HousingType.createFromAnnouncement(
                createHousingComplex(), "source-type", "46A", new BigDecimal("46.8"), null, null);
        assertThrows(IllegalArgumentException.class, () -> type.reviseByAdmin(" ", BigDecimal.ONE, 1));
        assertThrows(IllegalArgumentException.class, () -> type.reviseByAdmin("59B", null, 1));
        assertThrows(IllegalArgumentException.class, () -> type.reviseByAdmin("59B", new BigDecimal("-1"), 1));
        assertThrows(IllegalArgumentException.class, () -> type.reviseByAdmin("59B", BigDecimal.ONE, -1));
        assertEquals("46A", type.getName());
        assertFalse(type.isAdminModified());
    }

    @Test
    void 관리자_주택형_수정은_실제로_바꾼_필드만_공고로부터_보호한다() {
        HousingType type = HousingType.createFromAnnouncement(
                createHousingComplex(), "source-type", "46A", new BigDecimal("46.8"), null, null);
        type.reviseByAdmin("46A", new BigDecimal("46.8"), 12);

        assertFalse(type.isNameAdminModified());
        assertTrue(type.isHouseholdCountAdminModified());
        assertTrue(type.observeAnnouncement(new AnnouncementValues("46A1", new BigDecimal("65.1"), 30), POSTED));
        assertAll(
                () -> assertEquals("46A1", type.getName()),
                () -> assertEquals(new BigDecimal("65.1000"), type.getSupplyArea()),
                () -> assertEquals(12, type.getTotalHouseholdCount())
        );
    }

    @Test
    void 공고의_기본_임대조건은_공고일과_공고문_출처로_갱신하고_더_이른_공고나_빈_값은_지금_값을_둔다() {
        HousingType type = HousingType.createFromAnnouncement(
                createHousingComplex(), "source-type", "24", new BigDecimal("24.72"), null, null);
        Instant myhome = Instant.parse("2026-10-20T00:00:00Z");
        LegacyMyHomeRentalConditions.apply(type, new BasicRentalCondition(7_900_000L, 150_000L, myhome));

        assertTrue(type.observeAnnouncement(new AnnouncementValues(null, null, null, 8_100_000L, 156_230L), POSTED));
        assertAll(
                () -> assertEquals(new BasicRentalCondition(8_100_000L, 156_230L, POSTED), type.getBasicRentalCondition()),
                () -> assertEquals("ANNOUNCEMENT", type.getRentalConditionSource())
        );
        // 금액을 보내지 않은 공고와 더 이른 공고는 지금 값을 바꾸지 않는다.
        assertFalse(type.observeAnnouncement(new AnnouncementValues("24", null, null), POSTED.plusSeconds(86_400)));
        assertFalse(type.observeAnnouncement(new AnnouncementValues(null, null, null, 1L, 1L), POSTED.minusSeconds(86_400)));
        assertEquals(8_100_000L, type.getBasicRentalCondition().deposit());
        assertThrows(IllegalArgumentException.class,
                () -> type.observeAnnouncement(new AnnouncementValues(null, null, null, -1L, 0L), POSTED.plusSeconds(172_800)));
    }

    @Test
    void 더_늦은_공고가_같은_기본_금액을_다시_내면_공고문_조건의_날짜를_그_공고일로_갱신한다() {
        HousingType type = HousingType.createFromAnnouncement(
                createHousingComplex(), "source-type", "24", new BigDecimal("24.72"), null, null);
        type.observeAnnouncement(new AnnouncementValues(null, null, null, 8_100_000L, 156_230L), POSTED);
        Instant later = POSTED.plusSeconds(86_400);

        // 금액이 없는 공고는 금액을 확인한 것이 아니므로 날짜를 바꾸지 않는다.
        assertFalse(type.observeAnnouncement(new AnnouncementValues(null, null, null), later));
        assertEquals(POSTED, type.getBasicRentalCondition().collectedAt());

        Instant latest = later.plusSeconds(86_400);
        assertTrue(type.observeAnnouncement(new AnnouncementValues(null, null, null, 8_100_000L, 156_230L), latest));
        assertAll(
                () -> assertEquals(new BasicRentalCondition(8_100_000L, 156_230L, latest), type.getBasicRentalCondition()),
                () -> assertEquals("ANNOUNCEMENT", type.getRentalConditionSource())
        );
        // 이미 반영한 공고보다 이른 공고는 같은 금액이어도 날짜를 되돌리지 않는다.
        assertFalse(type.observeAnnouncement(new AnnouncementValues(null, null, null, 8_100_000L, 156_230L), POSTED));
        assertEquals(latest, type.getBasicRentalCondition().collectedAt());
    }

    @Test
    void 마이홈_기본_임대조건은_같은_금액의_공고로_출처와_날짜를_바꾸지_않는다() {
        HousingType type = HousingType.createFromAnnouncement(
                createHousingComplex(), "source-type", "24", new BigDecimal("24.72"), null, null);
        Instant myhome = Instant.parse("2026-10-20T00:00:00Z");
        LegacyMyHomeRentalConditions.apply(type, new BasicRentalCondition(7_900_000L, 150_000L, myhome));

        assertFalse(type.observeAnnouncement(new AnnouncementValues(null, null, null, 7_900_000L, 150_000L), POSTED));
        assertAll(
                () -> assertEquals(myhome, type.getBasicRentalCondition().collectedAt()),
                () -> assertEquals("MYHOME", type.getRentalConditionSource())
        );
    }

    @Test
    void 관리자가_이름을_바꾸면_공고가_이름을_덮지_않고_세대수는_갱신한다() {
        HousingType type = HousingType.createFromAnnouncement(
                createHousingComplex(), "source-type", "46A", new BigDecimal("46.8"), null, null);
        type.reviseByAdmin("46 A형", new BigDecimal("46.8"), null);

        assertTrue(type.observeAnnouncement(new AnnouncementValues("46A", null, 30), POSTED));
        assertEquals("46 A형", type.getName());
        assertEquals(30, type.getTotalHouseholdCount());
        assertNull(type.getSupplyArea());
    }

    @Test
    void 관리자가_만든_주택형은_입력한_이름과_세대수를_보호한다() {
        HousingType counted = HousingType.createByAdmin(createHousingComplex(), "ADMIN_ENTRY-HOUSING-TYPE-1", "59",
                new BigDecimal("59.9"), null, 20);
        HousingType uncounted = HousingType.createByAdmin(createHousingComplex(), "ADMIN_ENTRY-HOUSING-TYPE-2", "59",
                new BigDecimal("59.9"), null, null);

        assertTrue(counted.isNameAdminModified() && counted.isHouseholdCountAdminModified() && counted.isAdminModified());
        assertTrue(uncounted.isNameAdminModified());
        assertFalse(uncounted.isHouseholdCountAdminModified());
        assertTrue(uncounted.observeAnnouncement(new AnnouncementValues("59A", null, 40), POSTED));
        assertEquals("59", uncounted.getName());
        assertEquals(40, uncounted.getTotalHouseholdCount());
    }

    @Test
    void 공고문으로_만든_주택형은_보호하지_않아_다음_공고가_이름과_세대수를_갱신한다() {
        HousingType type = HousingType.createFromAnnouncement(createHousingComplex(), "ADMIN_ENTRY-HOUSING-TYPE-3",
                "059.6300A", new BigDecimal("59.63"), new BigDecimal("78.9091"), 198);

        assertFalse(type.isNameAdminModified() || type.isHouseholdCountAdminModified() || type.isAdminModified());
        assertEquals(198, type.getTotalHouseholdCount());
        assertTrue(type.observeAnnouncement(new AnnouncementValues("059.6300B", null, 200), POSTED));
        assertEquals("059.6300B", type.getName());
        assertEquals(200, type.getTotalHouseholdCount());
        assertThrows(IllegalArgumentException.class, () -> HousingType.createFromAnnouncement(createHousingComplex(),
                "ADMIN_ENTRY-HOUSING-TYPE-4", "59", new BigDecimal("59.63"), null, -1));
    }

    @Test
    void 더_이른_공고는_값을_되돌리지_않고_같은_날_공고는_다시_반영한다() {
        HousingType type = HousingType.createFromAnnouncement(
                createHousingComplex(), "source-type", "46A", new BigDecimal("46.8"), null, null);
        assertTrue(type.observeAnnouncement(new AnnouncementValues("46A", null, 30), POSTED));

        assertFalse(type.observeAnnouncement(new AnnouncementValues("46B", null, 10), POSTED.minusSeconds(86400)));
        assertEquals("46A", type.getName());
        assertEquals(30, type.getTotalHouseholdCount());
        assertEquals(POSTED, type.getAnnouncementObservedAt());

        assertTrue(type.observeAnnouncement(new AnnouncementValues("46A", null, 32), POSTED));
        assertEquals(32, type.getTotalHouseholdCount());
        assertTrue(type.observeAnnouncement(new AnnouncementValues(null, null, 33), POSTED.plusSeconds(86400)));
        assertEquals(POSTED.plusSeconds(86400), type.getAnnouncementObservedAt());
        assertEquals("46A", type.getName());
    }

    @Test
    void 같은_공고_값은_바뀐_것이_없고_음수_공고_값은_받지_않는다() {
        HousingType type = HousingType.createFromAnnouncement(
                createHousingComplex(), "source-type", "46A", new BigDecimal("46.8"), new BigDecimal("65.1"), null);
        type.observeAnnouncement(new AnnouncementValues("46A", new BigDecimal("65.10"), 30), POSTED);

        assertFalse(type.observeAnnouncement(new AnnouncementValues("46A", new BigDecimal("65.1"), 30), POSTED));
        assertThrows(IllegalArgumentException.class,
                () -> type.observeAnnouncement(new AnnouncementValues("46A", null, -1), POSTED));
        assertThrows(IllegalArgumentException.class,
                () -> type.observeAnnouncement(new AnnouncementValues("46A", new BigDecimal("-1"), 1), POSTED));
    }

    @Test
    void 주택형_세대수만_보강하고_같은_값은_변경하지_않는다() {
        HousingType housingType = HousingType.createFromAnnouncement(
                createHousingComplex(),
                "source-housing-type-id",
                "46A",
                new BigDecimal("46.8000"),
                null, null
        );

        assertTrue(housingType.enrichHouseholdCount(125));
        assertEquals(125, housingType.getTotalHouseholdCount());
        assertFalse(housingType.enrichHouseholdCount(125));
    }

    @Test
    void 주택형_세대수는_음수로_보강할_수_없다() {
        HousingType housingType = HousingType.createFromAnnouncement(
                createHousingComplex(),
                "source-housing-type-id",
                "46A",
                new BigDecimal("46.8000"),
                null, null
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> housingType.enrichHouseholdCount(-1)
        );
    }

    @Test
    void 마이홈에_없는_주택형_정보는_미확정으로_생성한다() {
        HousingType housingType = HousingType.createFromAnnouncement(
                createHousingComplex(),
                "source-housing-type-id",
                "46A",
                new BigDecimal("46.8000"),
                new BigDecimal("67.0000"), null
        );

        assertAll(
                () -> assertEquals("source-housing-type-id", housingType.getSourceHousingTypeIdentifier()),
                () -> assertNull(housingType.getTotalHouseholdCount()),
                () -> assertNull(housingType.getFloorPlanUrl()),
                () -> assertNull(housingType.getDuplex())
        );
    }

    @Test
    void 단지에_속한_주택형을_생성한다() {
        HousingComplex housingComplex = createHousingComplex();
        BigDecimal exclusiveArea = new BigDecimal("36.00");
        BigDecimal supplyArea = new BigDecimal("48.00");
        BigDecimal maintenanceFee = new BigDecimal("120000");
        Method createMethod = assertDoesNotThrow(
                () -> HousingType.class.getDeclaredMethod(
                        "create",
                        HousingComplex.class,
                        String.class,
                        BigDecimal.class,
                        BigDecimal.class,
                        int.class,
                        String.class,
                        boolean.class,
                        BigDecimal.class
                )
        );

        HousingType housingType = assertDoesNotThrow(
                () -> (HousingType) createMethod.invoke(
                        null,
                        housingComplex,
                        "36A",
                        exclusiveArea,
                        supplyArea,
                        120,
                        "https://example.com/floor-plan.png",
                        false,
                        maintenanceFee
                )
        );

        assertEquals(housingComplex, housingType.getHousingComplex());
        assertEquals("36A", housingType.getName());
        // 면적은 DB 열과 같은 소수 넷째 자리로 맞춘다.
        assertEquals(new BigDecimal("36.0000"), housingType.getExclusiveArea());
        assertEquals(new BigDecimal("48.0000"), housingType.getSupplyArea());
        assertEquals(120, housingType.getTotalHouseholdCount());
        assertEquals("https://example.com/floor-plan.png", housingType.getFloorPlanUrl());
        assertFalse(housingType.isDuplex());
        assertEquals(maintenanceFee, housingType.getMaintenanceFee());
    }

    @Test
    void 소속_단지와_주택형명과_평면도는_필수다() {
        HousingComplex housingComplex = createHousingComplex();
        BigDecimal area = new BigDecimal("36.00");

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> createHousingType(null, "36A", area, area, 120, "floor-plan", area)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> createHousingType(housingComplex, " ", area, area, 120, "floor-plan", area)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> createHousingType(housingComplex, "36A", area, area, 120, " ", area)
                )
        );
    }

    @Test
    void 전용면적은_필수다() {
        HousingComplex housingComplex = createHousingComplex();
        BigDecimal area = new BigDecimal("36.00");

        assertThrows(
                IllegalArgumentException.class,
                () -> createHousingType(housingComplex, "36A", null, area, 120, "floor-plan", area)
        );
    }

    @Test
    void 면적과_세대수와_관리비는_음수일_수_없다() {
        HousingComplex housingComplex = createHousingComplex();
        BigDecimal area = new BigDecimal("36.00");
        BigDecimal negative = BigDecimal.ONE.negate();

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> createHousingType(housingComplex, "36A", negative, area, 120,
                                "floor-plan", area)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> createHousingType(housingComplex, "36A", area, negative, 120,
                                "floor-plan", area)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> createHousingType(housingComplex, "36A", area, area, -1,
                                "floor-plan", area)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> createHousingType(housingComplex, "36A", area, area, 120,
                                "floor-plan", negative)
                )
        );
    }

    @Test
    void 소수_자릿수만_다른_전용면적은_면적_변경이_아니다() {
        HousingType type = HousingType.createFromAnnouncement(
                createHousingComplex(), "source-type", "16A", new BigDecimal("16.37"), null, null);

        assertAll(
                () -> assertFalse(type.changesExclusiveArea(new BigDecimal("16.3700"))),
                () -> assertFalse(type.changesExclusiveArea(new BigDecimal("16.37"))),
                () -> assertTrue(type.changesExclusiveArea(new BigDecimal("16.38")))
        );
    }

    @Test
    void 전용면적이_비어_있던_주택형은_어떤_면적으로_고쳐도_면적_변경이다() {
        HousingType type = HousingType.createFromAnnouncement(
                createHousingComplex(), "source-type", "16A", new BigDecimal("16.37"), null, null);
        ReflectionTestUtils.setField(type, "exclusiveArea", null);

        assertTrue(type.changesExclusiveArea(new BigDecimal("16.37")));
    }

    private HousingType createHousingType(
            HousingComplex housingComplex,
            String name,
            BigDecimal exclusiveArea,
            BigDecimal supplyArea,
            int totalHouseholdCount,
            String floorPlanUrl,
            BigDecimal maintenanceFee
    ) {
        return HousingType.create(
                housingComplex,
                name,
                exclusiveArea,
                supplyArea,
                totalHouseholdCount,
                floorPlanUrl,
                false,
                maintenanceFee
        );
    }

    private HousingComplex createHousingComplex() {
        return HousingComplex.create(
                "두꺼비 행복주택",
                "source-complex-id",
                RentalType.HAPPY_HOUSING,
                Address.create(
                        "서울특별시 중구 세종대로 110",
                        "1114010100100010000",
                        "1114010100",
                        "11",
                        "11140",
                        new BigDecimal("37.5665"),
                        new BigDecimal("126.9780")
                ),
                500,
                AgencyCode.LH,
                LocalDate.of(2020, 6, 30),
                "개별난방",
                "아파트",
                "계단식",
                true,
                420,
                "https://example.com/complex.png",
                25
        );
    }
}
