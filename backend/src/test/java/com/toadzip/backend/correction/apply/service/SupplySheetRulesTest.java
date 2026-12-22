package com.toadzip.backend.correction.apply.service;

import static com.toadzip.backend.announcement.domain.AnnouncementFixture.announcement;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.toadzip.backend.announcement.complex.domain.AnnouncementComplex;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.supply.domain.SupplyCategory;
import com.toadzip.backend.announcement.supply.domain.SupplyQuota;
import com.toadzip.backend.announcement.supply.dto.SupplySheetInput;
import com.toadzip.backend.announcement.supply.dto.SupplySheetView;
import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.datachange.exception.AdminDataTrashedException;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.HousingTypeFixtures;
import com.toadzip.backend.housing.domain.RentalType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** 공급표 보정 규칙. 저장값은 플래너가 읽어 넘기는 모양 그대로 메모리에 두고, 요청이 어떤 저장할 공급표가 되거나 거절되는지 본다. */
class SupplySheetRulesTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final SupplySheetView EMPTY =
            new SupplySheetView(List.of(), List.of(), List.of(), List.of(), List.of());

    private final Announcement announcement = announcement().name("행복주택 입주자 모집").build();
    private final List<AnnouncementComplex> announcementComplexes = new ArrayList<>();
    private final Map<Long, HousingComplex> complexes = new HashMap<>();
    private final List<HousingType> housingTypes = new ArrayList<>();
    private final Map<Long, Boolean> targetFlags = new HashMap<>();
    private long nextId = 100;

    @Test
    void id_없이_보낸_주택형_공급대상_칸_수량_임대조건은_자연_키로_저장된_개체에_맞춰_ID를_유지한다() {
        var place = announcementComplex("가단지", null);
        var before = new SupplySheetView(List.of(storedType(10, place.getId(), null, null, "26A", "26.34", false)),
                List.of(storedTarget(20, "청년", 0)),
                List.of(new SupplySheetView.Cell("cell:30", 30L, "row:10", "target:20", 0)),
                List.of(new SupplySheetView.Quota("quota:40", 40L, SupplyQuota.Kind.WINNER, 5, List.of("cell:30"),
                        false)),
                List.of(new SupplySheetView.Lease("lease:50", 50L, new BigDecimal("1000"), null, null,
                        List.of("cell:30"), false)));
        var input = new SupplySheetInput(
                List.of(inputType("new:t", null, place.getId(), "가단지", null, null, "26A", "26.34", 0)),
                List.of(new SupplySheetInput.Target("new:g", null, "청년", null, null, 0)),
                List.of(new SupplySheetInput.Cell("new:c", null, "new:t", "new:g", 0)),
                List.of(new SupplySheetInput.Quota(SupplyQuota.Kind.WINNER, 5, List.of("new:c"))),
                List.of(new SupplySheetInput.Lease(new BigDecimal("1000"), null, null, List.of("new:c"))), List.of());

        var plan = rules(SupplySheetProtection.WORKBENCH).sheet(before, input);

        assertThat(plan.after().housingTypes())
                .extracting(SupplySheetView.HousingType::key, SupplySheetView.HousingType::id)
                .containsExactly(tuple("row:10", 10L));
        assertThat(plan.housingTypeKeys()).containsEntry("new:t", "row:10");
        assertThat(plan.after().targets()).extracting(SupplySheetView.Target::key).containsExactly("target:20");
        assertThat(plan.after().cells()).extracting(SupplySheetView.Cell::key).containsExactly("cell:30");
        assertThat(plan.after().quotas()).extracting(SupplySheetView.Quota::key).containsExactly("quota:40");
        assertThat(plan.after().leaseTerms()).extracting(SupplySheetView.Lease::key).containsExactly("lease:50");
    }

    @Test
    void 편집표는_값을_바꾼_저장된_주택형과_새_주택형만_관리자_수정으로_표시한다() {
        var place = announcementComplex("가단지", null);
        var before = sheet(storedType(10, place.getId(), null, null, "26A", "26.34", false),
                storedType(11, place.getId(), null, null, "36A", "36.10", false));
        var input = types(inputType("row:10", 10L, place.getId(), "가단지", null, null, "26A", "26.34", 0),
                inputType("row:11", 11L, place.getId(), "가단지", null, null, "36A", "36.5", 1),
                inputType("new:a", null, place.getId(), "가단지", null, null, "46A", "46.1", 2));

        var after = rules(SupplySheetProtection.WORKBENCH).sheet(before, input).after();

        assertThat(after.housingTypes()).extracting(SupplySheetView.HousingType::adminModified)
                .containsExactly(false, true, true);
    }

    @Test
    void PDF_보정은_관리자가_고친_값과_같을_때만_표시를_남기고_덮거나_새로_만들면_지운다() {
        var place = announcementComplex("가단지", null);
        var before = sheet(storedType(10, place.getId(), null, null, "26A", "26.34", true),
                storedType(11, place.getId(), null, null, "36A", "36.10", true));
        var input = types(inputType("row:10", 10L, place.getId(), "가단지", null, null, "26A", "26.340", 0),
                inputType("row:11", 11L, place.getId(), "가단지", null, null, "36A", "36.5", 1),
                inputType("new:a", null, place.getId(), "가단지", null, null, "46A", "46.1", 2));

        var after = rules(SupplySheetProtection.PDF).sheet(before, input).after();

        assertThat(after.housingTypes()).extracting(SupplySheetView.HousingType::adminModified)
                .containsExactly(true, false, false);
    }

    @Test
    void 공급대상은_저장된_관리자_수정_표시를_같은_값일_때_PDF_보정에서도_남긴다() {
        var place = announcementComplex("가단지", null);
        targetFlags.put(20L, true);
        var before = new SupplySheetView(List.of(storedType(10, place.getId(), null, null, "26A", "26.34", false)),
                List.of(storedTarget(20, "청년", 0)),
                List.of(new SupplySheetView.Cell("cell:30", 30L, "row:10", "target:20", 0)), List.of(), List.of());
        var input = new SupplySheetInput(
                List.of(inputType("row:10", 10L, place.getId(), "가단지", null, null, "26A", "26.34", 0)),
                List.of(new SupplySheetInput.Target("target:20", 20L, "청년", "", null, 0)),
                List.of(new SupplySheetInput.Cell("cell:30", 30L, "row:10", "target:20", 0)),
                List.of(), List.of(), List.of());

        var plan = rules(SupplySheetProtection.PDF).sheet(before, input);

        assertThat(plan.targetAdminModified()).containsEntry("target:20", true);
    }

    @Test
    void 같은_작업_키를_두_번_보내면_거절한다() {
        var input = types(inputType("new:a", null, null, "가단지", null, null, "26A", null, 0),
                inputType("new:a", null, null, "가단지", null, null, "36A", null, 1));

        assertThatThrownBy(() -> rules(SupplySheetProtection.WORKBENCH).sheet(EMPTY, input))
                .isExactlyInstanceOf(AdminDataInvalidException.class).hasMessage("주택형 작업 키가 중복되었습니다: new:a");
    }

    @Test
    void 같은_단지의_같은_신청형을_두_줄로_보내면_거절한다() {
        var input = types(inputType("new:a", null, null, "가단지", null, null, "26A", null, 0),
                inputType("new:b", null, null, " 가단지 ", null, null, "26A ", null, 1));

        assertThatThrownBy(() -> rules(SupplySheetProtection.WORKBENCH).sheet(EMPTY, input))
                .isExactlyInstanceOf(AdminDataInvalidException.class)
                .hasMessage("가단지 · 26A: 한 단지에서 주택형(신청형)은 하나입니다. 한 줄로 합치세요.");
    }

    @Test
    void 이름이_같은_두_줄은_한쪽이라도_주택타입을_정하지_않았거나_같은_주택타입이면_거절한다() {
        for (Long second : new Long[] {null, 7L}) {
            var input = types(inputType("new:a", null, null, "가단지", 1L, 7L, "55", "55.81", 0),
                    inputType("new:b", null, null, "가단지", 1L, second, "55", "55.96", 1));

            assertThatThrownBy(() -> rules(SupplySheetProtection.WORKBENCH).sheet(EMPTY, input))
                    .isExactlyInstanceOf(AdminDataInvalidException.class)
                    .hasMessage("가단지 · 55: 한 단지에서 주택형(신청형)은 하나입니다. 한 줄로 합치세요.");
        }
    }

    @Test
    void 휴지통_단지에_새로_연결하면_휴지통_오류로_거절한다() {
        var trashed = complex("휴지통 단지");
        trashed.moveToTrash(NOW);
        var input = types(inputType("new:a", null, null, "가단지", trashed.getId(), null, "26A", null, 0));

        assertThatThrownBy(() -> rules(SupplySheetProtection.WORKBENCH).sheet(EMPTY, input))
                .isExactlyInstanceOf(AdminDataTrashedException.class);
    }

    @Test
    void 휴지통_단지에_이미_연결된_주택형은_그대로_보내면_연결을_유지한다() {
        var trashed = complex("휴지통 단지");
        trashed.moveToTrash(NOW);
        var place = announcementComplex("가단지", null);
        var before = sheet(storedType(10, place.getId(), trashed.getId(), null, "26A", null, false));
        var input = types(inputType("row:10", 10L, place.getId(), "가단지", trashed.getId(), null, "26A", null, 0));

        var after = rules(SupplySheetProtection.WORKBENCH).sheet(before, input).after();

        assertThat(after.housingTypes().getFirst().housingComplexId()).isEqualTo(trashed.getId());
    }

    @Test
    void 고른_주택형이_없거나_휴지통에_있으면_충돌로_거절한다() {
        var complex = complex("가단지");
        var trashed = type(complex, "26A", "26.34");
        trashed.moveToTrash();
        var input = types(inputType("new:a", null, null, "가단지", complex.getId(), trashed.getId(), "26A", null, 0));

        assertThatThrownBy(() -> rules(SupplySheetProtection.WORKBENCH).sheet(EMPTY, input))
                .isExactlyInstanceOf(AdminDataConflictException.class).hasMessage("연결할 주택형을 찾을 수 없습니다.");
    }

    @Test
    void 고른_주택형이_다른_단지_것이면_입력_오류로_거절한다() {
        var complex = complex("가단지");
        var other = type(complex("나단지"), "26A", "26.34");
        var input = types(inputType("new:a", null, null, "가단지", complex.getId(), other.getId(), "26A", null, 0));

        assertThatThrownBy(() -> rules(SupplySheetProtection.WORKBENCH).sheet(EMPTY, input))
                .isExactlyInstanceOf(AdminDataInvalidException.class).hasMessage("선택한 단지에 속한 주택형을 선택하세요.");
    }

    @Test
    void 단지만_고른_새_주택형은_같은_면적의_단지_주택형을_고른다() {
        var complex = complex("가단지");
        var stored = type(complex, "26B", "26.34");
        var input = types(inputType("new:a", null, null, "가단지", complex.getId(), null, "26A", "26.34", 0));

        var after = rules(SupplySheetProtection.WORKBENCH).sheet(EMPTY, input).after();

        assertThat(after.housingTypes().getFirst().housingTypeId()).isEqualTo(stored.getId());
        assertThat(after.housingTypes().getFirst().newHousingType()).isNull();
    }

    @Test
    void 단지에_맞는_주택형이_없으면_신청자_구분을_뗀_이름으로_새_주택형을_만든다() {
        var complex = complex("가단지");
        type(complex, "59A", "59.91");
        var trashed = type(complex, "36B", "36.10");
        trashed.moveToTrash();
        var input = types(inputType("new:a", null, null, "가단지", complex.getId(), null, "36A(고령자)", "36.10", 0));

        var created = rules(SupplySheetProtection.WORKBENCH).sheet(EMPTY, input).after().housingTypes().getFirst();

        assertThat(created.housingTypeId()).isNull();
        assertThat(created.newHousingType().name()).isEqualTo("36A");
        assertThat(created.newHousingType().exclusiveArea()).isEqualByComparingTo("36.1");
    }

    @Test
    void 새_주택형은_단지에_같은_이름_주택형이_있으면_거절한다() {
        var complex = complex("가단지");
        type(complex, "26A", "26.34");
        var input = types(withNewType(inputType("new:a", null, null, "가단지", complex.getId(), null, "26A", null, 0),
                "26A", "26.34"));
        var rules = rules(SupplySheetProtection.WORKBENCH);
        var after = rules.sheet(EMPTY, input).after();

        assertThatThrownBy(() -> rules.checkNewTypes(after.housingTypes(), typesIncludingTrash()))
                .isExactlyInstanceOf(AdminDataInvalidException.class)
                .hasMessage("26A: '26A' 주택형이 이 단지에 있습니다. 새로 만들지 말고 그 주택형을 선택하세요.");
    }

    @Test
    void 새_주택형은_같은_이름_주택형이_휴지통에_있으면_거절한다() {
        var complex = complex("가단지");
        type(complex, "26A", "26.34").moveToTrash();
        var input = types(withNewType(inputType("new:a", null, null, "가단지", complex.getId(), null, "26A", null, 0),
                "26A", "26.34"));
        var rules = rules(SupplySheetProtection.WORKBENCH);
        var after = rules.sheet(EMPTY, input).after();

        assertThatThrownBy(() -> rules.checkNewTypes(after.housingTypes(), typesIncludingTrash()))
                .isExactlyInstanceOf(AdminDataInvalidException.class)
                .hasMessage("26A: '26A' 주택형이 휴지통에 있습니다. 단지 상세에서 복구한 뒤 연결하세요.");
    }

    @Test
    void 한_공고_단지의_주택형이_서로_다른_단지를_고르면_거절한다() {
        var place = announcementComplex("가단지", null);
        var first = complex("첫 단지");
        var second = complex("둘째 단지");
        var firstType = type(first, "26A", "26.34");
        var secondType = type(second, "36A", "36.10");
        var input = types(
                inputType("new:a", null, place.getId(), "가단지", first.getId(), firstType.getId(), "26A", null, 0),
                inputType("new:b", null, place.getId(), "가단지", second.getId(), secondType.getId(), "36A", null, 1));
        var rules = rules(SupplySheetProtection.WORKBENCH);
        var after = rules.sheet(EMPTY, input).after();

        assertThatThrownBy(() -> rules.checkOneComplexPerAnnouncementComplex(after.housingTypes(), List.of()))
                .isExactlyInstanceOf(AdminDataInvalidException.class)
                .hasMessage("가단지 · 36A: 공고문의 한 단지에 속한 주택형은 같은 단지로 연결하세요.");
    }

    @Test
    void 이미_단지에_이어진_공고_단지의_주택형이_다른_단지를_고르면_거절한다() {
        var linked = complex("이어진 단지");
        var place = announcementComplex("가단지", linked);
        var other = complex("다른 단지");
        var otherType = type(other, "26A", "26.34");
        var input = types(
                inputType("new:a", null, place.getId(), "가단지", other.getId(), otherType.getId(), "26A", null, 0));
        var rules = rules(SupplySheetProtection.WORKBENCH);
        var after = rules.sheet(EMPTY, input).after();

        assertThatThrownBy(() -> rules.checkOneComplexPerAnnouncementComplex(after.housingTypes(), List.of()))
                .isExactlyInstanceOf(AdminDataInvalidException.class)
                .hasMessage("가단지 · 26A: 공고문의 한 단지에 속한 주택형은 같은 단지로 연결하세요.");
    }

    @Test
    void 바꾸는_저장이_접수_일정_단지의_연결을_없애면_충돌로_거절한다() {
        var after = sheet(viewType("new:a", null, 7L, 8L));

        assertThatThrownBy(() -> rules(SupplySheetProtection.WORKBENCH).warnings(planned(after), true, Set.of(7L, 9L)))
                .isExactlyInstanceOf(AdminDataConflictException.class)
                .hasMessage("연결을 바꾸거나 지울 단지에 접수 일정이 있습니다. 일정 적용 단지를 먼저 수정하세요.");
    }

    @Test
    void 공급표가_그대로인_저장은_접수_일정_단지의_연결이_없어도_막지_않는다() {
        var after = sheet(viewType("new:a", null, 7L, 8L));

        assertThatCode(() -> rules(SupplySheetProtection.WORKBENCH).warnings(planned(after), false, Set.of(9L)))
                .doesNotThrowAnyException();
    }

    @Test
    void 연결이_미확정이거나_공급대상이_없는_주택형을_경고한다() {
        var after = new SupplySheetView(List.of(viewType("row:1", 1L, null, null), viewType("row:2", 2L, 7L, 8L)),
                List.of(storedTarget(20, "청년", 0)),
                List.of(new SupplySheetView.Cell("cell:30", 30L, "row:2", "target:20", 0)), List.of(), List.of());

        var warnings = rules(SupplySheetProtection.WORKBENCH).warnings(planned(after), true, Set.of(7L));

        assertThat(warnings).containsExactly("가단지 · 26A: 단지 또는 주택형 연결이 미확정입니다.", "26A: 표시할 공급대상이 없습니다.");
    }

    @Test
    void 주택형이_없는_공급표는_단지_검색에_나타나지_않는다고_경고한다() {
        var warnings = rules(SupplySheetProtection.WORKBENCH).warnings(planned(EMPTY), true, Set.of());

        assertThat(warnings).containsExactly("표시할 주택형이 없어 단지 검색에 공고가 나타나지 않습니다.");
    }

    @Test
    void 연결_후보_값은_고른_단지의_버전과_고른_주택형의_값이다() {
        var complex = complex("가단지");
        var stored = type(complex, "26A", "26.34");
        var input = types(inputType("new:a", null, null, "가단지", complex.getId(), null, "26A", "26.34", 0));
        var rules = rules(SupplySheetProtection.WORKBENCH);
        var after = rules.sheet(EMPTY, input).after();

        var candidates = rules.candidates(after);

        assertThat(candidates.getFirst()).isEqualTo(List.of(List.of(complex.getId(), 0L, "가단지")));
        assertThat((List<?>) candidates.getLast()).singleElement().asInstanceOf(InstanceOfAssertFactories.MAP)
                .containsEntry("id", stored.getId()).containsEntry("name", "26A")
                .containsEntry("exclusiveArea", stored.getExclusiveArea());
    }

    @Test
    void 단지_여러_곳을_고른_이름의_주택형은_면적이_같은_주택형이_있어도_잇거나_만들지_않는다() {
        var first = complex("마곡1단지");
        var second = complex("마곡2단지");
        type(first, "49A", "49.90");
        var input = several(List.of(first.getId(), second.getId()),
                inputType("new:a", null, null, "마곡지구", null, null, "49", "49.90", 0));

        var sheet = rules(SupplySheetProtection.PDF).sheet(EMPTY, input);

        var stored = sheet.after().housingTypes().getFirst();
        assertThat(stored.housingComplexId()).isNull();
        assertThat(stored.housingTypeId()).isNull();
        assertThat(stored.newHousingType()).isNull();
        assertThat(sheet.severalComplexIds()).containsEntry("new:a", Set.of(first.getId(), second.getId()));
        assertThat(rules(SupplySheetProtection.PDF).warnings(sheet, true, Set.of(first.getId())))
                .containsExactly("49: 표시할 공급대상이 없습니다.");
    }

    @Test
    void 단지_여러_곳을_고른_이름의_주택형이_단지_하나를_고르면_거절한다() {
        var first = complex("마곡1단지");
        var second = complex("마곡2단지");
        var input = several(List.of(first.getId(), second.getId()),
                inputType("new:a", null, null, "마곡지구", null, null, "49", null, 0),
                inputType("new:b", null, null, "마곡지구", first.getId(), null, "59", null, 1));

        assertThatThrownBy(() -> rules(SupplySheetProtection.PDF).sheet(EMPTY, input))
                .isExactlyInstanceOf(AdminDataInvalidException.class)
                .hasMessage("마곡지구: 단지 여러 곳을 함께 부르는 이름입니다. 일부 주택형만 단지 하나에 연결할 수 없습니다.");
    }

    @Test
    void 이미_여러_곳에_이은_공고_단지는_주택형이_모두_한_단지를_골라야_한_곳으로_바뀐다() {
        var first = complex("마곡1단지");
        var place = announcementComplex("마곡지구", null);
        place.linkByAdmin(List.of(first, complex("마곡2단지")), "admin", NOW);
        var before = sheet(storedType(10, place.getId(), null, null, "49", null, false),
                storedType(11, place.getId(), null, null, "59", null, false));
        var untouched = types(inputType("row:10", 10L, place.getId(), "마곡지구", null, null, "49", null, 0),
                inputType("row:11", 11L, place.getId(), "마곡지구", null, null, "59", null, 1));
        var partly = types(inputType("row:10", 10L, place.getId(), "마곡지구", first.getId(), null, "49", null, 0),
                inputType("row:11", 11L, place.getId(), "마곡지구", null, null, "59", null, 1));
        var moved = types(inputType("row:10", 10L, place.getId(), "마곡지구", first.getId(), null, "49", null, 0),
                inputType("row:11", 11L, place.getId(), "마곡지구", first.getId(), null, "59", null, 1));

        assertThat(rules(SupplySheetProtection.WORKBENCH).sheet(before, untouched).severalComplexIds())
                .containsOnlyKeys("row:10", "row:11");
        assertThatThrownBy(() -> rules(SupplySheetProtection.WORKBENCH).sheet(before, partly))
                .isExactlyInstanceOf(AdminDataInvalidException.class).hasMessageContaining("단지 여러 곳을 함께 부르는 이름입니다");
        assertThat(rules(SupplySheetProtection.WORKBENCH).sheet(before, moved).severalComplexIds()).isEmpty();
    }

    @Test
    void 공급표에_없는_이름으로_단지_여러_곳을_고르면_거절한다() {
        var input = several(List.of(complex("마곡1단지").getId(), complex("마곡2단지").getId()),
                inputType("new:a", null, null, "가단지", null, null, "49", null, 0));

        assertThatThrownBy(() -> rules(SupplySheetProtection.PDF).sheet(EMPTY, input))
                .isExactlyInstanceOf(AdminDataInvalidException.class).hasMessage("마곡지구: 공급표에 이 단지의 주택형이 없습니다.");
    }

    private static SupplySheetInput several(List<Long> complexIds, SupplySheetInput.HousingType... types) {
        return new SupplySheetInput(List.of(types), List.of(), List.of(), List.of(), List.of(),
                List.of(new SupplySheetInput.Complex("마곡지구", null, null, complexIds)));
    }

    /** 단지 여러 곳을 가리키는 주택형이 없는 공급표. */
    private static SupplySheetRules.Sheet planned(SupplySheetView after) {
        return new SupplySheetRules.Sheet(after, Map.of(), Map.of(), Map.of());
    }

    /** 플래너가 넘기는 모양: 단지는 휴지통 포함, 주택형은 휴지통 제외. */
    private SupplySheetRules rules(SupplySheetProtection protection) {
        var active = housingTypes.stream().filter(type -> !type.isAdminDeleted()).toList();
        return new SupplySheetRules(announcement, new SupplySheetRules.Stored(announcementComplexes, complexes,
                active.stream().collect(Collectors.toMap(HousingType::getId, Function.identity())), Map.of(),
                active.stream().collect(Collectors.groupingBy(type -> type.getHousingComplex().getId())), targetFlags),
                protection);
    }

    private Map<Long, List<HousingType>> typesIncludingTrash() {
        return housingTypes.stream().collect(Collectors.groupingBy(type -> type.getHousingComplex().getId()));
    }

    private HousingComplex complex(String name) {
        var address = Address.create("서울특별시 중구 세종대로 110", "1114010100100010000", "1114010100", "11", "11140",
                new BigDecimal("37.5665"), new BigDecimal("126.9780"));
        var complex = HousingComplex.create(name, "source-" + nextId, RentalType.HAPPY_HOUSING, address, 100,
                AgencyCode.LH, LocalDate.of(2020, 6, 30), "개별난방", "아파트", "계단식", true, 100, null, 0);
        ReflectionTestUtils.setField(complex, "id", nextId++);
        complexes.put(complex.getId(), complex);
        return complex;
    }

    private HousingType type(HousingComplex complex, String name, String area) {
        var type = HousingTypeFixtures.createFromAnnouncement(complex, "source-" + nextId, name, new BigDecimal(area), null,
                null);
        ReflectionTestUtils.setField(type, "id", nextId++);
        housingTypes.add(type);
        return type;
    }

    private AnnouncementComplex announcementComplex(String name, HousingComplex linked) {
        var complex = AnnouncementComplex.declare(announcement, name, null, null);
        ReflectionTestUtils.setField(complex, "id", nextId++);
        if (linked != null) { complex.linkByAdmin(List.of(linked), "admin", NOW); }
        announcementComplexes.add(complex);
        return complex;
    }

    private static SupplySheetView sheet(SupplySheetView.HousingType... types) {
        return new SupplySheetView(List.of(types), List.of(), List.of(), List.of(), List.of());
    }

    private static SupplySheetInput types(SupplySheetInput.HousingType... types) {
        return new SupplySheetInput(List.of(types), List.of(), List.of(), List.of(), List.of(), List.of());
    }

    private static SupplySheetView.HousingType storedType(long id, Long announcementComplexId, Long housingComplexId,
            Long housingTypeId, String name, String area, boolean adminModified) {
        return new SupplySheetView.HousingType("row:" + id, id, announcementComplexId, "가단지", housingComplexId, null,
                housingTypeId, null, name, area == null ? null : new BigDecimal(area), null, null, null,
                SupplyCategory.NEW_SUPPLY, 0, adminModified);
    }

    private static SupplySheetView.HousingType viewType(String key, Long id, Long housingComplexId,
            Long housingTypeId) {
        return new SupplySheetView.HousingType(key, id, null, "가단지", housingComplexId, null, housingTypeId, null, "26A",
                null, null, null, null, SupplyCategory.NEW_SUPPLY, 0, false);
    }

    private static SupplySheetView.Target storedTarget(long id, String label, int displayOrder) {
        return new SupplySheetView.Target("target:" + id, id, label, "", List.of(), displayOrder);
    }

    private static SupplySheetInput.HousingType inputType(String key, Long id, Long announcementComplexId,
            String complexName, Long housingComplexId, Long housingTypeId, String name, String area, int displayOrder) {
        return new SupplySheetInput.HousingType(key, id, announcementComplexId, complexName, housingComplexId,
                housingTypeId, null, name, area == null ? null : new BigDecimal(area), null, null, null,
                SupplyCategory.NEW_SUPPLY, displayOrder);
    }

    private static SupplySheetInput.HousingType withNewType(SupplySheetInput.HousingType type, String name,
            String area) {
        var created = new SupplySheetInput.NewHousingType(name, new BigDecimal(area), null);
        return new SupplySheetInput.HousingType(type.key(), type.id(), type.announcementComplexId(), type.complexName(),
                type.housingComplexId(), type.housingTypeId(), created,
                type.name(), type.exclusiveArea(), type.supplyArea(), type.expectedMoveInMonth(), type.supplyPnu(),
                type.category(), type.displayOrder());
    }
}
