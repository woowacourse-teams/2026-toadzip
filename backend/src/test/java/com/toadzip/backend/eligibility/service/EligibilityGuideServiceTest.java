package com.toadzip.backend.eligibility.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.toadzip.backend.eligibility.EligibilityFixtures;
import com.toadzip.backend.eligibility.domain.EligibilityAvailability;
import com.toadzip.backend.eligibility.dto.EligibilityGuideResponse;
import com.toadzip.backend.eligibility.exception.EligibilityNotFoundException;
import com.toadzip.backend.eligibility.repository.EligibilityAnnouncementRepository;
import com.toadzip.backend.eligibility.repository.EligibilityAnnouncementRepository.Current;
import com.toadzip.backend.eligibility.repository.EligibilityJsonCodec;
import com.toadzip.backend.eligibility.repository.EligibilityReferenceRepository;
import com.toadzip.backend.region.repository.RegionSearchRepository;
import com.toadzip.backend.region.repository.RegionSearchResult;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** 로그인 없이 열려 있는 조회라, 공개하지 않은 공고의 내용은 읽어 보지도 않는지 확인한다. */
class EligibilityGuideServiceTest {
    private static final long REQUESTED = 7;
    private static final long ROOT = 3;
    private static final long LATEST = 9;

    private final EligibilityAnnouncementRepository announcements = mock(EligibilityAnnouncementRepository.class);
    private final EligibilityReferenceRepository references = mock(EligibilityReferenceRepository.class);
    private final EligibilityJsonCodec codec = mock(EligibilityJsonCodec.class);
    private final RegionSearchRepository regions = mock(RegionSearchRepository.class);
    private final EligibilityGuideService service =
            new EligibilityGuideService(announcements, references, codec, regions);

    @ParameterizedTest
    @CsvSource({"UNCONFIRMED, false", "CONFIRMED_PENDING, false", "PUBLISHED, true"})
    void 공개_전이거나_휴지통에_있는_공고는_공개본이_있어도_내용을_읽지_않고_찾을_수_없다고_한다(
            String releaseStatus, boolean deleted) {
        latest(releaseStatus, "일반공고", deleted, 11L);

        assertThatThrownBy(() -> service.guide(REQUESTED)).isInstanceOf(EligibilityNotFoundException.class);
        verifyNoInteractions(codec);
    }

    @Test
    void 관리자가_신청자격을_공개하지_않은_공고는_내용_없이_정리하지_않았다고만_알린다() {
        latest("PUBLISHED", "일반공고", false, null);

        assertThat(service.guide(REQUESTED)).isEqualTo(
                EligibilityGuideResponse.unavailable(LATEST, EligibilityAvailability.NOT_STRUCTURED));
        verifyNoInteractions(codec);
    }

    @ParameterizedTest
    @ValueSource(strings = {"취소공고", "CANCELLATION"})
    void 취소된_공고의_신청자격은_안내하지_않는다(String publicationType) {
        latest("PUBLISHED", publicationType, false, 11L);

        assertThat(service.guide(REQUESTED)).isEqualTo(
                EligibilityGuideResponse.unavailable(LATEST, EligibilityAvailability.CANCELLED));
        verifyNoInteractions(codec);
    }

    @Test
    void 정정_전_공고로_물어도_최신_정정공고의_공개본을_지역_이름으로_풀어_안내한다() {
        latest("PUBLISHED", "정정공고", false, 11L);
        // 거주지가 서울(11)로 정해진 공개본. 시도의 검색용 이름은 '서울특별시 전체'다.
        when(codec.content("공개본", 5)).thenReturn(EligibilityFixtures.d11());
        when(references.incomeStandards()).thenReturn(Map.of());
        when(regions.findByKeyword("")).thenReturn(
                List.of(new RegionSearchResult("11", "서울특별시", null, "서울특별시 전체")));

        EligibilityGuideResponse response = service.guide(REQUESTED);

        assertThat(response.announcementId()).isEqualTo(LATEST);
        assertThat(response.availability()).isEqualTo(EligibilityAvailability.AVAILABLE);
        assertThat(response.targets()).singleElement().satisfies(target -> assertThat(target.applicants())
                .isNotEmpty().allSatisfy(applicant -> assertThat(applicant.who()).contains("서울특별시 거주")));
    }

    private void latest(String releaseStatus, String publicationType, boolean deleted, Long ruleSetId) {
        when(announcements.rootId(REQUESTED)).thenReturn(ROOT);
        when(announcements.latest(ROOT)).thenReturn(new Current(LATEST, "공고", releaseStatus, publicationType, deleted,
                null, null, ruleSetId, 1L, 5, ruleSetId == null ? null : "공개본"));
    }
}
