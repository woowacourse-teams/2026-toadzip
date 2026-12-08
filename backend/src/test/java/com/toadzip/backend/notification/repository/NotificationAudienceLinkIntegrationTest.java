package com.toadzip.backend.notification.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.domain.AgencyComplex;
import com.toadzip.backend.announcement.domain.AgencySupplyLine;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementComplex;
import com.toadzip.backend.announcement.domain.ComplexLinkMethod;
import com.toadzip.backend.announcement.domain.SupplyCategory;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.notification.NotificationFixtures;
import com.toadzip.backend.notification.domain.NotificationAudienceSnapshot.ComplexTarget;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** 새 공고 알림의 단지 대상은 공고↔단지 연결(확정 전은 준비 단지, 확정 후는 정본 공고 단지)로 정한다. */
@SpringBootTest
@ActiveProfiles("test")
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
    void 확정_전_공고는_정본_공고_단지를_연결로_보지_않고_원천에서_빠진_준비_단지와_다른_준비_줄의_준비_단지도_뺀다() {
        var fixtures = new NotificationFixtures(entities, jdbc);
        Announcement announcement = fixtures.announcement();
        HousingComplex canonicalOnly = fixtures.complex("11140", "1114010100");
        HousingComplex absent = fixtures.complex("11140", "1114010200");
        HousingComplex withoutLine = fixtures.complex("11140", "1114010300");
        HousingComplex withLine = fixtures.complex("11140", "1114010400");
        var canonical = AnnouncementComplex.declare(announcement, "정본 단지", null, null);
        canonical.linkByAdmin(canonicalOnly, "admin", Instant.parse("2026-10-01T00:00:00Z"));
        entities.persist(canonical);
        var gone = agency(announcement, "빠진 단지", absent);
        gone.markAbsentFromSource();
        agency(announcement, "줄 없는 단지", withoutLine);
        var lined = agency(announcement, "줄 있는 단지", withLine);
        entities.persist(AgencySupplyLine.create(announcement, AgencyCode.LH, new AgencySupplyLine.Values("LH:1", 0,
                lined, "줄 있는 단지", "36A", null, null, null, 3, null, null, null, SupplyCategory.NEW_SUPPLY)));
        entities.flush();

        // 공고에 준비 줄이 있으면 그 줄이 가리키는 준비 단지만 연결이다.
        assertThat(audiences.snapshot(announcement.getId(), "제목").complexes()).extracting(ComplexTarget::id)
                .containsExactly(withLine.getId());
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
