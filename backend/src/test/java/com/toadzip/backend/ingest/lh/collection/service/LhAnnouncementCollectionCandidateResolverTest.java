package com.toadzip.backend.ingest.lh.collection.service;

import com.toadzip.backend.ingest.lh.collection.configuration.LhAnnouncementWindowProperties;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSnapshot;
import com.toadzip.backend.ingest.collection.fixture.LhSourceViews;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSourceView;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.repository.LhAnnouncementCatalogSourceReader;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementCollectionCandidateResolver.Candidate;
import com.toadzip.backend.ingest.lh.collection.dto.LhAnnouncementRequest;
import java.time.Clock;
import java.time.Instant;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class LhAnnouncementCollectionCandidateResolverTest {

    private final LhAnnouncementCatalogSourceReader catalogRepository =
            mock(LhAnnouncementCatalogSourceReader.class);
    private static final Instant NOW = Instant.parse("2026-09-26T00:00:00Z");

    private final LhAnnouncementCollectionCandidateResolver resolver = new LhAnnouncementCollectionCandidateResolver(
            catalogRepository, new LhAnnouncementCollectionPolicy(Clock.fixed(NOW, ZoneOffset.UTC),
                    new LhAnnouncementWindowProperties(Period.ofDays(30), Period.ofDays(3), Period.ofYears(2))));

    @Test
    void 공고목록의_임대주택_공고를_목록의_조회코드로_수집_후보로_만든다() {
        var announcement = catalogAnnouncement("06", "07", "062", "2026.09.20");
        when(catalogRepository.findAllPresentRentalHousingAnnouncements()).thenReturn(List.of(announcement));

        List<Candidate> candidates = resolver.resolveCatalogTargets();

        assertThat(candidates).singleElement().satisfies(candidate -> {
            assertThat(candidate.sourceAnnouncementKey()).isEqualTo("lh-catalog:" + announcement.getSourceKey());
            assertThat(candidate.request()).isEqualTo(new LhAnnouncementRequest("200", "03", "06", "07", "062"));
            assertThat(candidate.catalogCollectedAt()).isEqualTo(NOW);
        });
    }

    @Test
    void 종료_후_수집_기간이_지난_공고목록_공고는_후보에서_뺀다() {
        when(catalogRepository.findAllPresentRentalHousingAnnouncements())
                .thenReturn(List.of(catalogAnnouncement("06", "07", "062", "2026.08.01")));

        assertThat(resolver.resolveCatalogTargets()).isEmpty();
    }

    @Test
    void 임대주택_공고와_신혼희망타운_임대_공고만_공고목록_수집_대상이다() {
        assertThat(catalogAnnouncement("06", "07", "062", "").isRentalHousingAnnouncement()).isTrue();
        assertThat(catalogAnnouncement("06", "10", "063", "").isRentalHousingAnnouncement()).isTrue();
        assertThat(catalogAnnouncement("39", "42", "063", "").isRentalHousingAnnouncement()).isTrue();
        assertThat(catalogAnnouncement("39", "51", "390", "").isRentalHousingAnnouncement()).isTrue();
        // 어린이집 운영자 모집, 신혼희망타운 공공분양, 분양주택은 받지 않는다.
        assertThat(catalogAnnouncement("06", "40", "064", "").isRentalHousingAnnouncement()).isFalse();
        assertThat(catalogAnnouncement("39", "39", "390", "").isRentalHousingAnnouncement()).isFalse();
        assertThat(catalogAnnouncement("05", "05", "050", "").isRentalHousingAnnouncement()).isFalse();
    }

    @Test
    void 매입임대는_집_목록을_첨부하는_공급유형만_공고목록_수집_대상이다() {
        for (String supply : List.of("131", "132", "134", "136", "141", "142", "144", "1315")) {
            assertThat(catalogAnnouncement("13", "26", supply, "").isRentalHousingAnnouncement()).as(supply).isTrue();
        }
        // 지역으로 모집하는 일반형과 집을 공고문에만 적는 청년신혼부부 리츠, 매입임대가 아닌 주거복지 공고는 받지 않는다.
        assertThat(catalogAnnouncement("13", "26", "135", "").isRentalHousingAnnouncement()).isFalse();
        assertThat(catalogAnnouncement("13", "26", "130", "").isRentalHousingAnnouncement()).isFalse();
        assertThat(catalogAnnouncement("13", "17", "131", "").isRentalHousingAnnouncement()).isFalse();
    }

    private LhAnnouncementCatalogSourceView catalogAnnouncement(String upper, String type, String supply, String closingDate) {
        return LhSourceViews.announcementCatalog(NOW, new LhAnnouncementCatalogSnapshot(
                "200", "03", upper, type, supply, "공고", "공고중", "2026.09.01", "2026.09.01", closingDate, "", ""));
    }
}
