package com.toadzip.backend.housing.domain;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.toadzip.backend.housing.domain.ComplexHousingTypes.NameClash;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class ComplexHousingTypesTest {

    private final HousingComplex complex = HousingComplex.create("두꺼비 행복주택", "source-complex-id",
            RentalType.HAPPY_HOUSING, Address.create("서울특별시 중구 세종대로 110", "1114010100100010000", "1114010100",
                    "11", "11140", new BigDecimal("37.5665"), new BigDecimal("126.9780")),
            500, AgencyCode.LH, LocalDate.of(2020, 6, 30), null, null, null, null, null, null, null);
    private long nextId = 1;

    @Test
    void 새_주택형은_휴지통_밖_같은_이름을_휴지통보다_먼저_알린다() {
        var trashed = trashed(type("59A", "59.91"));
        var active = type("59A형", "59.91");

        assertEquals(Optional.of(NameClash.ACTIVE), of(trashed, active).clashOfNew("59a", new BigDecimal("59.91")));
        assertEquals(Optional.of(NameClash.TRASHED), of(trashed).clashOfNew("59A", new BigDecimal("59.91")));
        assertEquals(Optional.empty(), of(active).clashOfNew("59B", new BigDecimal("59.91")));
    }

    @Test
    void 면적_숫자_형명은_전용면적이_같을_때만_같은_주택형이다() {
        var types = of(type("059.9100A", "59.91"));

        assertEquals(Optional.of(NameClash.ACTIVE), types.clashOfNew("59A", new BigDecimal("59.91")));
        assertEquals(Optional.empty(), types.clashOfNew("59A", new BigDecimal("59.93")));
    }

    @Test
    void 이름과_면적을_그대로_두는_수정은_이미_겹친_단지에서도_막지_않는다() {
        var legacy = type("46A", "46.90");
        var types = of(legacy, type("46A", "46.90"));

        assertEquals(Optional.empty(), types.clashOfRevision(legacy, "46A", new BigDecimal("46.9")));
        assertEquals(Optional.of(NameClash.ACTIVE), types.clashOfRevision(legacy, "46A", new BigDecimal("46.95")));
    }

    @Test
    void 면적만_바꿔도_다른_주택형과_같은_집이_되면_막는다() {
        var numeric = type("059.9300A", "59.93");
        var types = of(numeric, type("59A", "59.91"));

        assertEquals(Optional.of(NameClash.ACTIVE), types.clashOfRevision(numeric, "059.9300A", new BigDecimal("59.91")));
    }

    @Test
    void 수정은_자기_자신과는_겹치지_않고_다른_인스턴스라도_같은_행이면_자기_자신이다() {
        var revised = type("59A", "59.91");
        var sameRow = type("59A", "59.91");
        ReflectionTestUtils.setField(sameRow, "id", revised.getId());

        assertEquals(Optional.empty(), of(sameRow).clashOfRevision(revised, "59A", new BigDecimal("59.92")));
        assertEquals(Optional.of(NameClash.TRASHED),
                of(revised, trashed(type("59B", "59.91"))).clashOfRevision(revised, "59B", new BigDecimal("59.91")));
    }

    @Test
    void 공고_이름은_휴지통_밖_다른_주택형이_쓰는_이름일_때만_가져가지_못한다() {
        var renamed = type("36A", "36.91");
        var other = type("36B", "36.91");

        assertTrue(of(renamed, other).takesActiveName(renamed, "36B형"));
        assertFalse(of(renamed, trashed(type("36C", "36.91"))).takesActiveName(renamed, "36C"));
        assertFalse(of(renamed, type("36A", "36.91")).takesActiveName(renamed, "36A"));
        assertFalse(of(renamed, other).takesActiveName(renamed, null));
    }

    @Test
    void 휴지통_주택형은_휴지통_밖에_같은_이름이_있으면_복구하지_못한다() {
        var trashed = trashed(type("84A", "84.96"));

        assertTrue(of(trashed, type("84A", "84.96")).blocksRestore(trashed));
        assertFalse(of(trashed, trashed(type("84A", "84.96"))).blocksRestore(trashed));
    }

    @Test
    void 이름이_겹치는_관리자_수정은_거절하고_주택형을_바꾸지_않는다() {
        var revised = type("59A", "59.91");
        var types = of(revised, type("59B", "59.91"));

        assertThrows(IllegalStateException.class, () -> types.revise(revised, "59B", new BigDecimal("59.91"), 10));
        assertAll(
                () -> assertEquals("59A", revised.getName()),
                () -> assertEquals(0, new BigDecimal("59.91").compareTo(revised.getExclusiveArea())),
                () -> assertNull(revised.getTotalHouseholdCount()),
                () -> assertFalse(revised.isAdminModified())
        );
    }

    @Test
    void 이름이_겹치지_않는_관리자_수정은_주택형을_바꾼다() {
        var revised = type("59A", "59.91");
        var types = of(revised, trashed(type("84A", "84.96")));

        types.revise(revised, "59C", new BigDecimal("59.93"), 10);

        assertAll(
                () -> assertEquals("59C", revised.getName()),
                () -> assertEquals(0, new BigDecimal("59.93").compareTo(revised.getExclusiveArea())),
                () -> assertEquals(10, revised.getTotalHouseholdCount()),
                () -> assertTrue(revised.isAdminModified())
        );
    }

    @Test
    void 휴지통_밖에_같은_이름이_있으면_복구를_거절하고_휴지통에_둔다() {
        var trashed = trashed(type("84A", "84.96"));
        var types = of(trashed, type("84A", "84.96"));

        assertThrows(IllegalStateException.class, () -> types.restore(trashed));
        assertTrue(trashed.isAdminDeleted());
    }

    @Test
    void 휴지통_밖에_같은_이름이_없으면_복구한다() {
        var trashed = trashed(type("84A", "84.96"));

        of(trashed, trashed(type("84A", "84.96"))).restore(trashed);

        assertFalse(trashed.isAdminDeleted());
    }

    private ComplexHousingTypes of(HousingType... types) {
        return ComplexHousingTypes.ofIncludingTrash(List.of(types));
    }

    private HousingType type(String name, String area) {
        var type = HousingType.createFromAnnouncement(complex, "source-" + nextId, name, new BigDecimal(area), null, null);
        ReflectionTestUtils.setField(type, "id", nextId++);
        return type;
    }

    private static HousingType trashed(HousingType type) {
        type.moveToTrash();
        return type;
    }
}
