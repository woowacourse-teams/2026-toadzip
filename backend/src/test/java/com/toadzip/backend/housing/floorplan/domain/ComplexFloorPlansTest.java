package com.toadzip.backend.housing.floorplan.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.floorplan.domain.ComplexFloorPlans.Unit;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ComplexFloorPlansTest {

    private static final FloorPlanSource LATER = source("2", "2026-05-01");
    private static final FloorPlanSource EARLIER = source("1", "2024-05-01");

    @Test
    void 늦은_공고의_평면도를_쓰고_이른_공고는_빠진_형만_채운다() {
        var plans = choose(List.of(
                plan("36A", EARLIER), plan("46A", EARLIER), plan("46B", EARLIER), plan("36형", LATER)));

        assertThat(plans.plans()).containsExactly(plan("36형", LATER), plan("46A", EARLIER), plan("46B", EARLIER));
    }

    @Test
    void 늦은_공고에_없는_다른_형은_면적이_같아도_이른_공고에서_채운다() {
        var plans = choose(List.of(
                plan("26A", LATER), plan("26A(고령자)", EARLIER), plan("26B", EARLIER)));

        assertThat(plans.plans()).containsExactly(plan("26A", LATER), plan("26B", EARLIER));
        assertThat(plans.unitsOf(plan("26A", LATER), List.of(unit(1, "26B", "26.80")))).isEmpty();
        assertThat(plans.unitsOf(plan("26B", EARLIER), List.of(unit(1, "26B", "26.80")))).containsExactly(1L);
    }

    @Test
    void 면적이_없는_이름은_같은_이름이_없을_때만_이른_공고에서_채운다() {
        var plans = choose(List.of(
                plan("청년", LATER), plan("청년", EARLIER), plan("22평", EARLIER)));

        assertThat(plans.plans()).containsExactly(plan("청년", LATER), plan("22평", EARLIER));
    }

    @Test
    void 공고_하나에_같은_이름이_두_번_있으면_먼저_적은_것만_둔다() {
        var first = new FloorPlan("36A", "https://example.com/1.jpg", null, LATER);
        var second = new FloorPlan(" 36A ", "https://example.com/2.jpg", null, LATER);

        assertThat(choose(List.of(first, second)).plans()).containsExactly(first);
    }

    @Test
    void 신청_대상마다_되풀이된_같은_그림은_한_장으로_묶는다() {
        var plans = choose(List.of(drawing("36AH형 고령자전용(청년)", "1.jpg"), drawing("36A형(청년)", "1.jpg"),
                drawing("16청년", "2.jpg"), drawing("16(수급자,고령자)", "2.jpg"), drawing("26A-고령자", "3.jpg")));

        assertThat(plans.plans()).extracting(FloorPlan::typeName)
                .containsExactly("16", "26A-고령자", "36AH/36A");
    }

    @Test
    void 그림이_같아도_적힌_면적이_다르거나_형을_모르면_묶지_않는다() {
        var plans = choose(List.of(planOfArea("26.34", "26.34"), planOfArea("30.48", "30.48"),
                drawing("청년", "2.jpg"), drawing("고령자", "2.jpg")));

        assertThat(plans.plans()).hasSize(4);
    }

    @Test
    void 그림_한_장이_여러_형을_그렸으면_형을_모두_이름에_남긴다() {
        var plans = choose(List.of(drawing("36AH형", "a.jpg"), drawing("36A형", "a.jpg")));

        assertThat(plans.plans()).extracting(plans::nameOf).containsExactly("36AH/36A");
    }

    @Test
    void 이름의_면적이_다르면_그림이_같아도_따로_두어_저마다의_주택형에_잇는다() {
        var plans = choose(List.of(drawing("26.34", "a.jpg"), drawing("30.48", "a.jpg")));
        var units = List.of(unit(1, "26", "26.34"), unit(2, "30", "30.48"));

        assertThat(plans.plans()).extracting(plan -> plans.unitsOf(plan, units))
                .containsExactly(List.of(1L), List.of(2L));
    }

    @Test
    void 이름에서_신청_대상을_빼되_구분되지_않거나_주거약자용이면_그대로_둔다() {
        var plans = ComplexFloorPlans.of(List.of(drawing("21A(대학생, 청년)", "1.jpg"), drawing("29(고령자)", "2.jpg"),
                drawing("29(청년)", "3.jpg"), drawing("55AH(주거약자용)", "4.jpg"),
                drawing("36A-S~36F-S형(청년)", "5.jpg"), drawing("청년", "6.jpg"), drawing("22평", "7.jpg")));

        assertThat(plans.plans()).extracting(plans::nameOf).containsExactly("21A", "29(고령자)", "29(청년)",
                "55AH(주거약자용)", "36A-S~36F-S형", "청년", "22평");
    }

    @Test
    void 게시일을_모르는_공고는_가장_이른_공고로_본다() {
        var unknown = FloorPlanSource.announcement(AgencyCode.LH, "3", "공고", null, "https://example.com/3");

        assertThat(choose(List.of(plan("36A", unknown), plan("36A", EARLIER))).plans())
                .containsExactly(plan("36A", EARLIER));
    }

    @Test
    void 형_코드가_같은_주택형에_잇는다() {
        var plans = ComplexFloorPlans.of(List.of(plan("46A,B형", LATER), plan("59A", LATER)));
        var units = List.of(unit(1, "46A", "46.90"), unit(2, "46B", "46.95"), unit(3, "059.9100A", "59.91"));

        assertThat(plans.unitsOf(plan("46A,B형", LATER), units)).containsExactly(1L, 2L);
        assertThat(plans.unitsOf(plan("59A", LATER), units)).containsExactly(3L);
    }

    @Test
    void 형_글자가_없으면_면적이_같은_주택형과_평면도가_하나씩일_때만_잇는다() {
        var plans = ComplexFloorPlans.of(List.of(plan("36형", LATER), plan("46A", LATER), plan("46B", LATER)));
        var units = List.of(unit(1, "36.5400", "36.54"), unit(2, "46.9000", "46.90"));

        assertThat(plans.unitsOf(plan("36형", LATER), units)).containsExactly(1L);
        assertThat(plans.unitsOf(plan("46A", LATER), units)).isEmpty();
    }

    @Test
    void 같은_면적의_형을_여럿_적은_평면도도_그_면적의_주택형이_하나면_잇는다() {
        var both = plan("16A·B 대학생·청년", LATER);
        var units = List.of(unit(1, "16.9400", "16.94"), unit(2, "26.9000", "26.90"));

        assertThat(ComplexFloorPlans.of(List.of(both)).unitsOf(both, units)).containsExactly(1L);
        assertThat(ComplexFloorPlans.of(List.of(both, plan("16C", LATER))).unitsOf(both, units)).isEmpty();
        assertThat(ComplexFloorPlans.of(List.of(plan("16A,26B", LATER))).unitsOf(plan("16A,26B", LATER), units)).isEmpty();
    }

    @Test
    void 면적이_같은_주택형이_둘이면_잇지_않는다() {
        var plans = ComplexFloorPlans.of(List.of(plan("36형", LATER)));
        var units = List.of(unit(1, "36A", "36.54"), unit(2, "36B", "36.92"));

        assertThat(plans.unitsOf(plan("36형", LATER), units)).isEmpty();
    }

    @Test
    void 형_글자가_서로_다르면_면적이_하나뿐이어도_잇지_않는다() {
        var plans = ComplexFloorPlans.of(List.of(plan("36A", LATER)));

        assertThat(plans.unitsOf(plan("36A", LATER), List.of(unit(1, "36B", "36.54")))).isEmpty();
    }

    @Test
    void 이름으로_모르면_평면도에_적힌_전용면적이_같은_주택형에_잇는다() {
        var small = planOfArea("59A", "59.8100");
        var large = planOfArea("59B", "59.92");
        var plans = ComplexFloorPlans.of(List.of(small, large));
        var units = List.of(unit(1, "59", "59.81"), unit(2, "59", "59.9200"));

        assertThat(plans.unitsOf(small, units)).containsExactly(1L);
        assertThat(plans.unitsOf(large, units)).containsExactly(2L);
    }

    @Test
    void 면적으로만_나눈_주택형에는_그_면적의_평면도를_모두_잇는다() {
        var first = planOfArea("59A", "59.81");
        var second = planOfArea("59B", "59.81");
        var plans = ComplexFloorPlans.of(List.of(first, second));

        assertThat(plans.unitsOf(first, List.of(unit(1, "59", "59.81")))).containsExactly(1L);
        assertThat(plans.unitsOf(second, List.of(unit(1, "59", "59.81")))).containsExactly(1L);
    }

    @Test
    void 평면도_이름에_공급면적을_적었어도_전용면적이_같은_주택형에_잇는다() {
        var plan = planOfArea("36.4000", "26.37");

        assertThat(ComplexFloorPlans.of(List.of(plan)).unitsOf(plan, List.of(unit(1, "26.37", "26.37")))).containsExactly(1L);
    }

    @Test
    void 적힌_전용면적이_같아도_주택형이_둘이거나_형_글자가_다르면_잇지_않는다() {
        var first = planOfArea("59A", "59.81");

        assertThat(ComplexFloorPlans.of(List.of(first))
                .unitsOf(first, List.of(unit(1, "59", "59.81"), unit(2, "59", "59.81")))).isEmpty();
        assertThat(ComplexFloorPlans.of(List.of(first)).unitsOf(first, List.of(unit(1, "59B", "59.81")))).isEmpty();
    }

    @Test
    void 적힌_전용면적이_다르면_이름의_면적_숫자가_같아도_잇지_않는다() {
        var plan = planOfArea("74A", "74.99");

        assertThat(ComplexFloorPlans.of(List.of(plan)).unitsOf(plan, List.of(unit(1, "74", "74.50")))).isEmpty();
    }

    @Test
    void 면적이_작은_평면도부터_두고_면적을_모르는_것은_뒤에_둔다() {
        var plans = choose(List.of(plan("청년", LATER), plan("46A", LATER), planOfArea("가형", "36.9"), plan("26A", EARLIER)));

        assertThat(plans.plans()).extracting(FloorPlan::typeName).containsExactly("26A", "가형", "46A", "청년");
    }

    @Test
    void 관리자가_평면도를_정한_주택형은_그대로_따르고_나머지는_자동으로_잇는다() {
        var plans = ComplexFloorPlans.of(List.of(drawing("36A", "a.jpg"), drawing("36B", "b.jpg"), drawing("청년", "c.jpg")));
        var units = List.of(pickedUnit(1, "36A", "b.jpg", "c.jpg"), unit(2, "36B", "36.92"), unit(3, "16", "16.10"));

        assertThat(plans.plans()).extracting(plan -> plans.unitsOf(plan, units))
                .containsExactly(List.of(), List.of(1L, 2L), List.of(1L));
    }

    @Test
    void 맞는_평면도가_없다고_정한_주택형에는_자동으로도_잇지_않는다() {
        var plan = drawing("36A", "a.jpg");

        assertThat(ComplexFloorPlans.of(List.of(plan)).unitsOf(plan, List.of(pickedUnit(1, "36A")))).isEmpty();
    }

    @Test
    void 관리자가_고른_그림이_모두_없어진_주택형은_다시_자동으로_잇는다() {
        var plan = drawing("36A", "a.jpg");
        var plans = ComplexFloorPlans.of(List.of(plan));

        assertThat(plans.unitsOf(plan, List.of(pickedUnit(1, "36A", "gone.jpg")))).containsExactly(1L);
        assertThat(plans.isDecided(pickedUnit(1, "36A", "gone.jpg"))).isFalse();
        assertThat(plans.isDecided(pickedUnit(1, "36A", "a.jpg", "gone.jpg"))).isTrue();
    }

    @Test
    void 관리자가_고른_그림은_늦은_공고에_같은_형이_있어도_남는다() {
        var picked = plan("36A", EARLIER);
        var collected = List.of(plan("36A", LATER), plan("46A", LATER), picked, plan("46A", EARLIER));

        assertThat(ComplexFloorPlans.choose(collected, Set.of(picked.imageUrl())).plans())
                .containsExactly(picked, plan("46A", LATER));
    }

    @Test
    void 관리자가_고른_그림이_여러_형을_묶은_한_장이어도_늦은_공고에_밀리지_않는다() {
        var picked = "https://example.com/old.jpg";
        var collected = List.of(drawing("36AH형", "new.jpg"), drawing("36A형", "new.jpg"),
                new FloorPlan("36AH형", picked, null, EARLIER), new FloorPlan("36A형", picked, null, EARLIER));

        assertThat(ComplexFloorPlans.choose(collected, Set.of(picked)).plans())
                .extracting(FloorPlan::imageUrl).containsExactly(picked);
    }

    @Test
    void 관리자가_고른_그림이_여러_공고에_있으면_가장_늦은_공고의_것_하나만_둔다() {
        var latest = drawing("36A", "same.jpg");
        var old = new FloorPlan("36형(청년)", latest.imageUrl(), null, EARLIER);

        assertThat(ComplexFloorPlans.choose(List.of(old, latest), Set.of(latest.imageUrl())).plans())
                .containsExactly(latest);
    }

    @Test
    void 고른_그림을_형이_다른_이른_공고도_쓰면_그_형의_평면도도_남아_저마다_잇는다() {
        var latest = drawing("24A", "same.jpg");
        var other = new FloorPlan("24B", latest.imageUrl(), null, EARLIER);
        var units = List.of(pickedUnit(1, "24A", "same.jpg"), unit(2, "24B", "24.90"));

        var plans = ComplexFloorPlans.choose(List.of(latest, other), Set.of(latest.imageUrl()));

        assertThat(plans.plans()).containsExactly(latest, other);
        assertThat(plans.plans()).extracting(plan -> plans.unitsOf(plan, units))
                .containsExactly(List.of(1L), List.of(2L));
    }

    @Test
    void 고른_그림이_다른_형의_이름으로_다시_나와도_그_형에_고른_그림이나_최신_그림을_밀어내지_않는다() {
        var picked = "https://example.com/x.jpg";
        var pickedOfOther = new FloorPlan("24B", "https://example.com/y.jpg", null, source("0", "2020-01-01"));
        var again = new FloorPlan("24B", picked, null, EARLIER);

        var bothPicked = List.of(drawing("24A", "x.jpg"), again, pickedOfOther);
        assertThat(ComplexFloorPlans.choose(bothPicked, Set.of(picked, pickedOfOther.imageUrl())).plans())
                .containsExactly(drawing("24A", "x.jpg"), pickedOfOther);

        var latestOfOther = List.of(drawing("24A", "x.jpg"), drawing("24B", "z.jpg"), again);
        assertThat(ComplexFloorPlans.choose(latestOfOther, Set.of(picked)).plans())
                .containsExactly(drawing("24A", "x.jpg"), drawing("24B", "z.jpg"));
    }

    @Test
    void 고른_그림을_면적이_다른_평면도도_쓰면_그_주택형의_평면도에만_잇는다() {
        var plans = choose(List.of(drawing("26.34", "a.jpg"), drawing("30.48", "a.jpg"), drawing("청년", "b.jpg")));
        var picked = new Unit(1, "26", new BigDecimal("26.34"),
                Set.of("https://example.com/a.jpg", "https://example.com/b.jpg"));

        assertThat(plans.plans()).extracting(plan -> plans.unitsOf(plan, List.of(picked, unit(2, "30", "30.48"))))
                .containsExactly(List.of(1L), List.of(2L), List.of(1L));
    }

    @Test
    void 잇지_못한_평면도와_평면도_없는_주택형이_함께_있을_때만_확인이_필요하다() {
        var plans = ComplexFloorPlans.of(List.of(drawing("36A", "a.jpg"), drawing("청년", "b.jpg")));

        assertThat(plans.needsReview(List.of(unit(1, "36A", "36.54"), unit(2, "16", "16.10")))).isTrue();
        assertThat(plans.needsReview(List.of(unit(1, "36A", "36.54")))).isFalse();
        assertThat(plans.needsReview(List.of(unit(1, "36A", "36.54"), pickedUnit(2, "16")))).isFalse();
        assertThat(plans.needsReview(List.of(unit(1, "36A", "36.54"), pickedUnit(2, "16", "b.jpg")))).isFalse();
        assertThat(ComplexFloorPlans.of(List.of(drawing("36A", "a.jpg")))
                .needsReview(List.of(unit(1, "36A", "36.54"), unit(2, "16", "16.10")))).isFalse();
    }

    private static ComplexFloorPlans choose(List<FloorPlan> collected) {
        return ComplexFloorPlans.choose(collected, Set.of());
    }

    private static Unit pickedUnit(long id, String name, String... images) {
        return new Unit(id, name, new BigDecimal("36.54"), Stream.of(images)
                .map(image -> "https://example.com/" + image).collect(Collectors.toSet()));
    }

    private static FloorPlan drawing(String name, String image) {
        return new FloorPlan(name, "https://example.com/" + image, null, LATER);
    }

    private static FloorPlan planOfArea(String name, String area) {
        return new FloorPlan(name, new BigDecimal(area), "/floor-plans/lh/a.webp", null, LATER);
    }

    private static FloorPlanSource source(String key, String postedDate) {
        return FloorPlanSource.announcement(AgencyCode.LH, key, "공고 " + key, LocalDate.parse(postedDate),
                "https://example.com/" + key);
    }

    private static FloorPlan plan(String name, FloorPlanSource source) {
        return new FloorPlan(name, "https://example.com/" + source.key() + "/" + name, null, source);
    }

    private static Unit unit(long id, String name, String area) {
        return new Unit(id, name, new BigDecimal(area));
    }
}
