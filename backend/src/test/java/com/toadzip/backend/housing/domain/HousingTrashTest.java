package com.toadzip.backend.housing.domain;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.datachange.exception.AdminDataTrashedException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** 휴지통 단지·주택형은 복구하기 전에는 관리자 수정, 주택형 추가, 공고 값 반영, 검토 기록으로 바뀌지 않는다. */
class HousingTrashTest {

    private static final BigDecimal AREA = new BigDecimal("59.91");

    @Test
    void 휴지통_단지는_관리자_수정과_주택형_변경_기록을_휴지통_오류로_거절한다() {
        HousingComplex trashed = complex();
        trashed.moveToTrash(FIXED_NOW);

        assertThatThrownBy(() -> trashed.reviseByAdmin(complex(), FIXED_NOW.plusSeconds(60)))
                .isInstanceOf(AdminDataTrashedException.class);
        assertThatThrownBy(() -> trashed.noteHousingTypeRevisionByAdmin(FIXED_NOW.plusSeconds(60)))
                .isInstanceOf(AdminDataTrashedException.class);
        assertThatThrownBy(() -> new HousingComplexReview(trashed, ComplexReviewOutcome.VERIFIED, "{}", null,
                "공식 자료 확인", "admin", FIXED_NOW)).isInstanceOf(AdminDataTrashedException.class);
        assertThat(trashed.isAdminModified()).isFalse();
        assertThat(trashed.getAdminUpdatedAt()).isEqualTo(FIXED_NOW);
    }

    @Test
    void 휴지통_단지에는_관리자가_주택형을_만들지_못한다() {
        HousingComplex trashed = complex();
        trashed.moveToTrash(FIXED_NOW);

        assertThatThrownBy(() -> HousingType.createByAdmin(trashed, "admin-1", "59A", AREA, null, 10))
                .isInstanceOf(AdminDataTrashedException.class);
        assertThatThrownBy(() -> HousingType.createFromAnnouncement(trashed, "admin-2", "59A", AREA, null, 10))
                .isInstanceOf(AdminDataTrashedException.class);
    }

    @Test
    void 휴지통_단지의_주택형은_고치거나_공고_값을_받지_않는다() {
        HousingComplex complex = complex();
        HousingType type = type(complex, "59A");
        complex.moveToTrash(FIXED_NOW);
        var incoming = new HousingType.AnnouncementValues("59B", new BigDecimal("80.00"), 20);

        assertThatThrownBy(() -> ComplexHousingTypes.ofIncludingTrash(List.of(type)).revise(type, "59B", AREA, 20))
                .isInstanceOf(AdminDataTrashedException.class);
        assertThatThrownBy(() -> type.afterAnnouncement(incoming, FIXED_NOW))
                .isInstanceOf(AdminDataTrashedException.class);
        assertThatThrownBy(() -> type.observeAnnouncement(incoming, FIXED_NOW))
                .isInstanceOf(AdminDataTrashedException.class);
        assertThat(type.getName()).isEqualTo("59A");
        assertThat(type.getTotalHouseholdCount()).isNull();
    }

    @Test
    void 휴지통_단지는_공고_단지명을_받지_않는다() {
        HousingComplex trashed = complex();
        trashed.moveToTrash(FIXED_NOW);

        assertThatThrownBy(() -> trashed.renameFromAnnouncement("공고 단지명")).isInstanceOf(AdminDataTrashedException.class);
        assertThat(trashed.getName()).isEqualTo("두꺼비 행복주택");
    }

    @Test
    void 휴지통_주택형은_관리자가_고치지_못한다() {
        HousingComplex complex = complex();
        HousingType trashed = type(complex, "59A");
        trashed.moveToTrash();

        assertThatThrownBy(() -> ComplexHousingTypes.ofIncludingTrash(List.of(trashed)).revise(trashed, "59B", AREA, 20))
                .isInstanceOf(AdminDataTrashedException.class);
        assertThat(trashed.getName()).isEqualTo("59A");
    }

    private static HousingComplex complex() {
        return HousingComplex.create("두꺼비 행복주택", "source-complex-id", RentalType.HAPPY_HOUSING,
                Address.create("서울특별시 중구 세종대로 110", "1114010100100010000", "1114010100", "11", "11140",
                        new BigDecimal("37.5665"), new BigDecimal("126.9780")),
                500, AgencyCode.LH, LocalDate.of(2020, 6, 30), null, null, null, null, null, null, null);
    }

    private static HousingType type(HousingComplex complex, String name) {
        var type = HousingType.createFromAnnouncement(complex, "source-" + name, name, AREA, null, null);
        ReflectionTestUtils.setField(type, "id", 1L);
        return type;
    }
}
