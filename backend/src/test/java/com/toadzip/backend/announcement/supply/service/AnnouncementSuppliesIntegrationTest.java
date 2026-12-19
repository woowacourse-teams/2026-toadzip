package com.toadzip.backend.announcement.supply.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.ReceptionPlace;
import com.toadzip.backend.announcement.fixture.AnnouncementFixture;
import com.toadzip.backend.announcement.supply.domain.LeaseTerms;
import com.toadzip.backend.announcement.supply.domain.SourceSupplySheet;
import com.toadzip.backend.announcement.supply.domain.SupplyCategory;
import com.toadzip.backend.announcement.supply.domain.SupplyQuota.Kind;
import com.toadzip.backend.announcement.supply.domain.SupplyRow;
import com.toadzip.backend.announcement.supply.domain.SupplyRowSeed;
import com.toadzip.backend.announcement.supply.domain.SupplySheet;
import com.toadzip.backend.announcement.supply.domain.SupplySheetDraft;
import com.toadzip.backend.announcement.supply.repository.SupplySheetStore;
import com.toadzip.backend.housing.domain.RentalType;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/**
 * 공급 읽기 입구: 정본을 확정한 공고는 공고 공급표(정본)를 보이고, 확정하기 전 공고는 보일 공급이 없다(기관 API의 공급 값은 쓰지 않는다).
 * 확정은 정본 행이 있는지가 아니라 확정 시각으로 정한다. 정본 행을 다 지운 확정 공고도 확정 전으로 돌아가지 않는다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AnnouncementSuppliesIntegrationTest {

    @Autowired private EntityManager entities;
    @Autowired private AnnouncementSupplies supplies;
    @Autowired private SupplySheetStore store;

    @Test
    void 확정_전_공고는_준비_단지가_있어도_확정_전으로_빈_공급표를_보인다() {
        Announcement unconfirmed = announcement();
        entities.persist(AgencyComplex.observe(unconfirmed, "행복단지", null, null));

        AnnouncementSupplies.AnnouncementSupply supply = read(unconfirmed);

        assertThat(supply.confirmed()).isFalse();
        assertThat(supply.sheet().rows()).isEmpty();
        assertThat(supply.sheet().total(Kind.WINNER)).isNull();
    }

    @Test
    void 확정한_공고는_정본_값을_보인다() {
        Announcement confirmed = announcement();
        SupplyRow row = SupplyRowSeed.create(entities, confirmed, null, null, 0, "행복단지", "26A", null, null,
                SupplyCategory.NEW_SUPPLY);
        entities.persist(row);
        entities.flush();
        store.replace(confirmed, SourceSupplySheet.draft(List.of(SupplyRowSeed.sourceRow(row, 9, List.of(
                new SourceSupplySheet.Target("청년", null, 9, null,
                        new LeaseTerms.Amounts(new BigDecimal("2000"), null, null), 0))))));

        AnnouncementSupplies.AnnouncementSupply supply = read(confirmed);

        assertThat(supply.confirmed()).isTrue();
        assertThat(supply.sheet().rows()).extracting(SupplySheet.Row::id).containsExactly(row.getId());
        assertThat(supply.sheet().total(Kind.WINNER)).isEqualTo(9);
    }

    @Test
    void 정본_행을_모두_지운_확정_공고는_확정_전으로_돌아가지_않고_빈_공급표다() {
        Announcement emptied = announcement();
        SupplyRow row = SupplyRowSeed.create(entities, emptied, null, null, 0, "행복단지", "26A", null, null,
                SupplyCategory.NEW_SUPPLY);
        entities.persist(row);
        entities.flush();
        store.replace(emptied, SourceSupplySheet.draft(List.of(SupplyRowSeed.sourceRow(row, 9, List.of()))));
        store.replace(emptied, SupplySheetDraft.of(List.of(), List.of(), List.of(), List.of(), List.of()));

        AnnouncementSupplies.AnnouncementSupply supply = read(emptied);

        assertThat(supply.confirmed()).isTrue();
        assertThat(supply.sheet().rows()).isEmpty();
        assertThat(supply.sheet().total(Kind.WINNER)).isNull();
    }

    @Test
    void 여러_공고를_한_번에_읽어도_공고마다_확정한_공고만_정본을_보이고_확정_전_공고는_비어_있다() {
        Announcement unconfirmed = announcement();
        entities.persist(AgencyComplex.observe(unconfirmed, "준비단지", null, null));
        Announcement confirmed = announcement();
        SupplyRow row = SupplyRowSeed.create(entities, confirmed, null, null, 0, "정본단지", "26A", null, null,
                SupplyCategory.NEW_SUPPLY);
        entities.persist(row);
        entities.flush();
        store.replace(confirmed, SourceSupplySheet.draft(List.of(SupplyRowSeed.sourceRow(row, 2, List.of()))));
        entities.flush();
        entities.clear();

        Map<Long, AnnouncementSupplies.AnnouncementSupply> read = supplies.read(List.of(
                entities.find(Announcement.class, unconfirmed.getId()),
                entities.find(Announcement.class, confirmed.getId())));

        assertThat(read.get(unconfirmed.getId()).confirmed()).isFalse();
        assertThat(read.get(unconfirmed.getId()).sheet().rows()).isEmpty();
        assertThat(read.get(confirmed.getId()).confirmed()).isTrue();
        assertThat(read.get(confirmed.getId()).sheet().rows()).extracting(SupplySheet.Row::sourceComplexName)
                .containsExactly("정본단지");
    }

    private AnnouncementSupplies.AnnouncementSupply read(Announcement announcement) {
        entities.flush();
        entities.clear();
        return supplies.read(entities.find(Announcement.class, announcement.getId()));
    }

    private Announcement announcement() {
        String suffix = UUID.randomUUID().toString();
        LocalDate today = LocalDate.of(2026, 11, 14);
        Announcement announcement = AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("ADMIN_ENTRY-source-" + suffix)
                .name("공고 " + suffix)
                .supplyType(RentalType.HAPPY_HOUSING)
                .postedDate(today)
                .applicationPeriod(today, today.plusDays(3))
                .winnerAnnouncementDate(today.plusMonths(1))
                .originalUrl("https://example.com/announcements/" + suffix)
                .receptionPlaces(List.of(ReceptionPlace.create("LH 청약센터", "인터넷", null, "1600-1004", null)))
                .build();
        entities.persist(announcement);
        return announcement;
    }
}
