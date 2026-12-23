package com.toadzip.backend.housing.domain;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.datachange.exception.AdminDataTrashedException;
import com.toadzip.backend.housing.domain.ComplexHousingTypes.NameClash;
import com.toadzip.backend.housing.domain.ComplexHousingTypes.Rename;
import com.toadzip.backend.housing.domain.ComplexHousingTypes.RenameClash;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

        assertEquals(Map.of("a", RenameClash.STORED),
                of(renamed, other).blockedRenames(Map.of("a", Rename.of(renamed, "36B형"))));
        assertEquals(Map.of(), of(renamed, trashed(type("36C", "36.91")))
                .blockedRenames(Map.of("a", Rename.of(renamed, "36C"))));
        assertEquals(Map.of(), of(renamed, type("36A", "36.91")).blockedRenames(Map.of("a", Rename.of(renamed, "36A"))));
        assertEquals(Map.of(), of(renamed, other).blockedRenames(Map.of("a", Rename.of(renamed, null))));
    }

    @Test
    void 한_저장에서_두_주택형을_같은_새_이름으로_바꾸면_둘_다_바꾸지_않는다() {
        var first = type("59A", "59.91");
        var second = type("59B", "59.91");
        var renames = new LinkedHashMap<String, Rename>();
        renames.put("first", Rename.of(first, "59C"));
        renames.put("second", Rename.of(second, "59C형"));

        assertEquals(Map.of("first", RenameClash.SAME_SAVE, "second", RenameClash.SAME_SAVE),
                of(first, second).blockedRenames(renames));
    }

    @Test
    void 한_저장에서_새로_만드는_주택형의_이름으로는_바꾸지_않는다() {
        var renamed = type("59A", "59.91");
        var renames = new LinkedHashMap<String, Rename>();
        renames.put("new", Rename.ofNew("59C", new BigDecimal("59.91"), null));
        renames.put("renamed", Rename.of(renamed, "59C"));

        assertEquals(Map.of("renamed", RenameClash.SAME_SAVE), of(renamed).blockedRenames(renames));
    }

    @Test
    void 한_저장에서_서로_이름을_맞바꾸면_지금_이름과_겹쳐_바꾸지_않는다() {
        var first = type("59A", "59.91");
        var second = type("59B", "59.91");
        var renames = new LinkedHashMap<String, Rename>();
        renames.put("first", Rename.of(first, "59B"));
        renames.put("second", Rename.of(second, "59A"));

        assertEquals(Map.of("first", RenameClash.STORED, "second", RenameClash.STORED),
                of(first, second).blockedRenames(renames));
    }

    @Test
    void 이름이_겹치지_않는_새_이름은_다른_주택형도_이름을_바꿔도_바꾼다() {
        var first = type("59A", "59.91");
        var second = type("59B", "59.91");
        var renames = new LinkedHashMap<String, Rename>();
        renames.put("first", Rename.of(first, "59C"));
        renames.put("second", Rename.of(second, "59D"));

        assertEquals(Map.of(), of(first, second).blockedRenames(renames));
    }

    @Test
    void 같은_이름_주택형이_있으면_만들지_않고_휴지통_여부를_알린다() {
        var active = of(type("59A", "59.91"));
        var trashed = of(trashed(type("59A", "59.91")));

        var activeClash = assertThrows(AdminDataConflictException.class, () -> active.createFromAnnouncement(complex,
                "source-new", "59A형", new BigDecimal("59.91"), null, null));
        var trashedClash = assertThrows(AdminDataConflictException.class, () -> trashed.createByAdmin(complex,
                "source-new", "59A", new BigDecimal("59.91"), null, 10));

        assertEquals("이 단지에 같은 이름의 주택형이 있습니다.", activeClash.getMessage());
        assertEquals("휴지통에 같은 이름의 주택형이 있습니다. 복구한 뒤 수정해 주세요.", trashedClash.getMessage());
    }

    @Test
    void 한_객체로_여럿을_만들면_앞서_만든_주택형과도_비교한다() {
        var types = of(type("59A", "59.91"));

        var created = types.createFromAnnouncement(complex, "source-new", "59B", new BigDecimal("59.91"), null, null);

        assertEquals("59B", created.getName());
        assertThrows(AdminDataConflictException.class, () -> types.createByAdmin(complex, "source-other", "59B",
                new BigDecimal("59.91"), null, 10));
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

        var thrown = assertThrows(AdminDataConflictException.class,
                () -> types.revise(revised, "59B", new BigDecimal("59.91"), 10));
        assertAll(
                () -> assertEquals("이 단지에 같은 이름의 주택형이 있습니다.", thrown.getMessage()),
                () -> assertEquals("59A", revised.getName()),
                () -> assertEquals(0, new BigDecimal("59.91").compareTo(revised.getExclusiveArea())),
                () -> assertNull(revised.getTotalHouseholdCount()),
                () -> assertFalse(revised.isAdminModified())
        );
    }

    @Test
    void 휴지통_주택형과_휴지통_단지는_이름보다_휴지통으로_먼저_거절한다() {
        var trashed = trashed(type("46A", "46.90"));
        var types = of(trashed, type("59A", "59.91"));
        complex.moveToTrash(Instant.parse("2026-12-20T00:00:00Z"));

        assertThrows(AdminDataTrashedException.class, () -> types.revise(trashed, "59A", new BigDecimal("59.91"), 10));
        assertThrows(AdminDataTrashedException.class, () -> types.createByAdmin(complex, "source-new", "59A",
                new BigDecimal("59.91"), null, 10));
        assertEquals("46A", trashed.getName());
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

        var thrown = assertThrows(AdminDataConflictException.class, () -> types.restore(trashed));
        assertEquals("이 단지에 같은 이름의 주택형이 있어 복구할 수 없습니다. 그 주택형을 수정해 주세요.", thrown.getMessage());
        assertTrue(trashed.isAdminDeleted());
    }

    @Test
    void 휴지통_밖에_같은_이름이_없으면_복구한다() {
        var trashed = trashed(type("84A", "84.96"));

        of(trashed, trashed(type("84A", "84.96"))).restore(trashed);

        assertFalse(trashed.isAdminDeleted());
    }

    @Test
    void 단지_전체와_맞던_세대수_합을_공고_값이_깨는지_안다() {
        var a = counted(type("84A", "84.95"), 448);
        var b = counted(type("84B", "84.90"), 52);
        var unknown = type("59A", "59.91");
        var types = of(a, b, unknown, trashed(counted(type("84", "84.95"), 500)));

        assertAll(
                () -> assertTrue(types.householdTotal(Map.of(a.getId(), 577), Set.of(), 0).keepsCounts()),
                () -> assertFalse(types.householdTotal(Map.of(a.getId(), 440, b.getId(), 60), Set.of(), 0).keepsCounts(),
                        "나눈 수만 달라짐"),
                () -> assertFalse(types.householdTotal(Map.of(a.getId(), 400), Set.of(), 48).keepsCounts(),
                        "새 주택형으로 나뉨"),
                () -> assertFalse(types.householdTotal(Map.of(a.getId(), 400, unknown.getId(), 48), Set.of(), 0).keepsCounts(),
                        "비어 있던 값을 채움"),
                () -> assertFalse(types.householdTotal(Map.of(a.getId(), 440), Set.of(b.getId()), 60).keepsCounts(),
                        "새 주택형이 대신한 주택형은 휴지통으로 감"));
    }

    @Test
    void 세대수_합이_단지_전체보다_적으면_지킬_합이_없다() {
        var a = counted(type("84A", "84.95"), 448);

        assertFalse(of(a).householdTotal(Map.of(a.getId(), 577), Set.of(), 0).keepsCounts());
        assertFalse(of().householdTotal(Map.of(), Set.of(), 10).keepsCounts());
    }

    @Test
    void 이_공고로_채운_세대수_때문에_합이_넘친_단지는_맞던_단지로_보고_다시_적용해도_세대수를_지킨다() {
        var a = counted(type("84A", "84.95"), 448);
        var b = counted(type("84B", "84.90"), 52);
        var filled = counted(type("59", "59.90"), 48);
        var types = of(a, b, filled);

        assertAll(
                () -> assertTrue(types.householdTotal(Map.of(a.getId(), 577, filled.getId(), 48), Set.of(), 0).keepsCounts()),
                () -> assertFalse(types.householdTotal(Map.of(a.getId(), 400, filled.getId(), 48), Set.of(), 0).keepsCounts(),
                        "공고 값으로 합이 맞게 됨"),
                () -> assertFalse(types.householdTotal(Map.of(a.getId(), 577), Set.of(), 0).keepsCounts(),
                        "이 공고로 채워 넘친 것이 아님"));
    }

    @Test
    void 합이_원래_어긋나_있던_단지는_공고_세대수로_바꾼다() {
        var a = counted(type("84A", "84.95"), 577);
        var b = counted(type("84B", "84.90"), 52);

        assertFalse(of(a, b).householdTotal(Map.of(a.getId(), 13, b.getId(), 52), Set.of(), 0).keepsCounts());
    }

    private static HousingType counted(HousingType type, int householdCount) {
        ReflectionTestUtils.setField(type, "totalHouseholdCount", householdCount);
        return type;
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
