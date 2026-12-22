package com.toadzip.backend.notification.delivery.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.announcement.complex.domain.AnnouncementComplex;
import com.toadzip.backend.announcement.complex.domain.ComplexLinkMethod;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.supply.domain.SupplyCategory;
import com.toadzip.backend.announcement.supply.domain.SupplyRowSeed;
import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.notification.NotificationFixtures;
import com.toadzip.backend.notification.delivery.domain.NotificationAudienceSnapshot.ComplexTarget;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** 새 공고 알림의 단지 대상은 공고↔단지 연결(확정 전은 준비 단지, 확정 후는 정본 공고 단지)로 정한다. */
@IntegrationTest
@Transactional
class NotificationAudienceLinkIntegrationTest {
    @Autowired private NotificationAudienceRepository audiences;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager entities;

    @Test
    void 확정_전_공고는_원천에_있는_준비_단지의_단지를_알림_대상으로_삼는다() {
        var fixtures = new NotificationFixtures(entities, jdbc);
        Announcement announcement = fixtures.announcement();
        HousingComplex complex = fixtures.complex("11140", "1114010100");
        AgencyComplex link = AgencyComplex.observe(announcement, "기관 단지", "서울특별시 중구 세종대로 110", null);
        link.linkBySource(complex, ComplexLinkMethod.AUTO, "refiner", Instant.parse("2026-10-01T00:00:00Z"));
        entities.persist(link);
        entities.flush();

        assertThat(audiences.snapshot(announcement.getId(), "제목").complexes()).extracting(ComplexTarget::id)
                .containsExactly(complex.getId());
    }

    @Test
    void 확정_전_공고는_원천에_있는_준비_단지를_모두_잇고_정본_공고_단지와_원천에서_빠진_준비_단지는_뺀다() {
        var fixtures = new NotificationFixtures(entities, jdbc);
        Announcement announcement = fixtures.announcement();
        HousingComplex canonicalOnly = fixtures.complex("11140", "1114010100");
        HousingComplex absent = fixtures.complex("11140", "1114010200");
        HousingComplex first = fixtures.complex("11140", "1114010300");
        HousingComplex second = fixtures.complex("11140", "1114010400");
        var canonical = AnnouncementComplex.declare(announcement, "정본 단지", null, null);
        canonical.linkByAdmin(List.of(canonicalOnly), "admin", Instant.parse("2026-10-01T00:00:00Z"));
        entities.persist(canonical);
        var gone = agency(announcement, "빠진 단지", absent);
        gone.markAbsentFromSource();
        agency(announcement, "원천 단지 1", first);
        agency(announcement, "원천 단지 2", second);
        // 단지에 잇지 못한 준비 단지는 연결이 아니다.
        entities.persist(AgencyComplex.observe(announcement, "미연결 단지", null, null));
        entities.flush();

        assertThat(audiences.snapshot(announcement.getId(), "제목").complexes()).extracting(ComplexTarget::id)
                .containsExactlyInAnyOrder(first.getId(), second.getId());
    }

    @Test
    void 확정한_공고는_준비_단지를_연결로_보지_않고_제외하지_않은_공급행이_있는_정본_공고_단지만_연결로_본다() {
        var fixtures = new NotificationFixtures(entities, jdbc);
        Announcement announcement = fixtures.announcement();
        HousingComplex agencyOnly = fixtures.complex("11140", "1114010100");
        HousingComplex confirmed = fixtures.complex("11140", "1114010200");
        agency(announcement, "기관 단지", agencyOnly);
        fixtures.link(announcement, confirmed);
        entities.flush();

        assertThat(audiences.snapshot(announcement.getId(), "제목").complexes()).extracting(ComplexTarget::id)
                .containsExactly(confirmed.getId());
    }

    @Test
    void 단지_여러_곳을_가리키는_공고_단지는_모두_알림_대상이고_다른_공고_단지와_겹친_단지는_한_번만_든다() {
        var fixtures = new NotificationFixtures(entities, jdbc);
        Announcement announcement = fixtures.announcement();
        HousingComplex shared = fixtures.complex("11140", "1114010100");
        HousingComplex districtOnly = fixtures.complex("11140", "1114010200");
        fixtures.link(announcement, shared);
        var district = AnnouncementComplex.declare(announcement, "마곡지구", null, null);
        district.linkByAdmin(List.of(shared, districtOnly), "admin", Instant.parse("2026-10-01T00:00:00Z"));
        entities.persist(district);
        entities.persist(SupplyRowSeed.create(district, null, 5, "49", null, null, SupplyCategory.NEW_SUPPLY));
        entities.flush();

        assertThat(audiences.snapshot(announcement.getId(), "제목").complexes()).extracting(ComplexTarget::id)
                .containsExactlyInAnyOrder(shared.getId(), districtOnly.getId());
    }

    private AgencyComplex agency(Announcement announcement, String name, HousingComplex complex) {
        var agency = AgencyComplex.observe(announcement, name, "서울특별시 중구 세종대로 110", null);
        agency.linkBySource(complex, ComplexLinkMethod.AUTO, "refiner", Instant.parse("2026-10-01T00:00:00Z"));
        entities.persist(agency);
        return agency;
    }

    @Test
    void 관리자가_한_단지의_공급행을_모두_제외하면_그_단지는_알림_대상에서_빠진다() {
        var fixtures = new NotificationFixtures(entities, jdbc);
        Announcement announcement = fixtures.announcement();
        HousingComplex kept = fixtures.complex("11140", "1114010100");
        HousingComplex excluded = fixtures.complex("11140", "1114010200");
        fixtures.link(announcement, kept);
        fixtures.link(announcement, excluded);
        jdbc.update("UPDATE supply_rows r SET admin_excluded = true FROM announcement_complexes ac"
                + " WHERE ac.id = r.announcement_complex_id AND ac.housing_complex_id = ?", excluded.getId());

        assertThat(audiences.snapshot(announcement.getId(), "제목").complexes()).extracting(ComplexTarget::id)
                .containsExactly(kept.getId());
    }
}
