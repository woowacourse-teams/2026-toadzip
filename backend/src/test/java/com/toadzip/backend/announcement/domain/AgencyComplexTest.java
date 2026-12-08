package com.toadzip.backend.announcement.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.toadzip.backend.housing.domain.HousingComplex;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class AgencyComplexTest {

    private static final Instant AT = Instant.parse("2026-12-01T00:00:00Z");

    @Test
    void 정제는_아직_연결이_없는_준비_단지만_잇고_이미_붙은_연결은_다시_계산하지_않는다() {
        AgencyComplex complex = AgencyComplex.observe(new Announcement(), "행복단지", "주소", null);
        HousingComplex first = mock(HousingComplex.class);
        HousingComplex second = mock(HousingComplex.class);

        assertThat(complex.linkBySource(first, ComplexLinkMethod.AUTO, "정제", AT)).isTrue();
        assertThat(complex.linkBySource(second, ComplexLinkMethod.AUTO, "정제", AT)).isFalse();

        assertThat(complex.getHousingComplex()).isSameAs(first);
        assertThat(complex.getLinkMethod()).isEqualTo(ComplexLinkMethod.AUTO);
    }

    @Test
    void 관리자_연결로_이관된_값은_정제가_덮지_않고_관리자_연결_방법으로_잇는_길도_없다() {
        AgencyComplex complex = AgencyComplex.observe(new Announcement(), "행복단지", "주소", null);
        // 데이터로 이관된 ADMIN 값(연결을 푼 상태)을 만든다. 준비 단지에는 관리자 연결 메서드가 없다.
        ReflectionTestUtils.setField(complex, "linkMethod", ComplexLinkMethod.ADMIN);

        assertThat(complex.linkBySource(mock(HousingComplex.class), ComplexLinkMethod.AUTO, "정제", AT)).isFalse();
        assertThat(complex.getHousingComplex()).isNull();
        assertThatThrownBy(() -> complex.linkBySource(mock(HousingComplex.class), ComplexLinkMethod.ADMIN, "정제", AT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 원천에서_빠진_준비_단지는_원천에_없음으로_두고_다시_나오면_주소와_세대수를_갱신해_원천에_있음으로_돌린다() {
        AgencyComplex complex = AgencyComplex.observe(new Announcement(), "행복단지", "옛 주소", 10);

        assertThat(complex.observeAgain("옛 주소", 10)).isFalse();
        assertThat(complex.markAbsentFromSource()).isTrue();
        assertThat(complex.markAbsentFromSource()).isFalse();
        assertThat(complex.isPresentInSource()).isFalse();

        assertThat(complex.observeAgain("새 주소", 12)).isTrue();
        assertThat(complex.isPresentInSource()).isTrue();
        assertThat(complex.getRoadAddress()).isEqualTo("새 주소");
        assertThat(complex.getTotalHouseholdCount()).isEqualTo(12);
    }

    @Test
    void 주소가_있는_준비_단지만_기관이_알려_준_단지명이다() {
        assertThat(AgencyComplex.observe(new Announcement(), "행복단지", "주소", null).namedBySource()).isTrue();
        assertThat(AgencyComplex.observe(new Announcement(), "행복단지", null, null).namedBySource()).isFalse();
        assertThat(AgencyComplex.observe(new Announcement(), "행복단지", " ", null).namedBySource()).isFalse();
    }

    @Test
    void 정본_공고_단지는_준비_단지의_연결_방법과_작업자와_시각을_그대로_물려받고_휴지통_단지는_잇지_않는다() {
        AgencyComplex agency = AgencyComplex.observe(new Announcement(), "행복단지", "주소", 10);
        HousingComplex linked = mock(HousingComplex.class);
        agency.linkBySource(linked, ComplexLinkMethod.MIGRATED, "이관", AT);

        AnnouncementComplex canonical = AnnouncementComplex.declare(new Announcement(), "행복단지", "주소", 10);
        canonical.inheritLink(agency);

        assertThat(canonical.getHousingComplex()).isSameAs(linked);
        assertThat(canonical.getLinkMethod()).isEqualTo(ComplexLinkMethod.MIGRATED);
        assertThat(canonical.getLinkedBy()).isEqualTo("이관");
        assertThat(canonical.getLinkedAt()).isEqualTo(AT);

        HousingComplex trashed = mock(HousingComplex.class);
        when(trashed.isAdminDeleted()).thenReturn(true);
        AgencyComplex trashedAgency = AgencyComplex.observe(new Announcement(), "다른 단지", "주소", null);
        trashedAgency.linkBySource(trashed, ComplexLinkMethod.AUTO, "정제", AT);
        AnnouncementComplex notLinked = AnnouncementComplex.declare(new Announcement(), "다른 단지", "주소", null);
        notLinked.inheritLink(trashedAgency);

        assertThat(notLinked.getHousingComplex()).isNull();
        assertThat(notLinked.getLinkMethod()).isNull();
    }
}
