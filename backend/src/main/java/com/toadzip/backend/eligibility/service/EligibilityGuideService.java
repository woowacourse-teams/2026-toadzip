package com.toadzip.backend.eligibility.service;

import com.toadzip.backend.eligibility.domain.EligibilityAvailability;
import com.toadzip.backend.eligibility.domain.EligibilityContent;
import com.toadzip.backend.eligibility.domain.EligibilityGuide;
import com.toadzip.backend.eligibility.dto.EligibilityGuideResponse;
import com.toadzip.backend.eligibility.exception.EligibilityNotFoundException;
import com.toadzip.backend.eligibility.repository.EligibilityAnnouncementRepository;
import com.toadzip.backend.eligibility.repository.EligibilityAnnouncementRepository.Current;
import com.toadzip.backend.eligibility.repository.EligibilityJsonCodec;
import com.toadzip.backend.eligibility.repository.EligibilityReferenceRepository;
import com.toadzip.backend.region.repository.RegionSearchRepository;
import com.toadzip.backend.region.repository.RegionSearchResult;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 공개한 신청자격을 회원 정보 없이 읽는다. 판정은 하지 않는다. */
@Service
@Transactional(readOnly = true)
public class EligibilityGuideService {
    private final EligibilityAnnouncementRepository announcements;
    private final EligibilityReferenceRepository references;
    private final EligibilityJsonCodec codec;
    private final RegionSearchRepository regions;

    public EligibilityGuideService(EligibilityAnnouncementRepository announcements,
            EligibilityReferenceRepository references, EligibilityJsonCodec codec, RegionSearchRepository regions) {
        this.announcements = announcements;
        this.references = references;
        this.codec = codec;
        this.regions = regions;
    }

    /** 공개 전이거나 휴지통에 있는 공고는 있는지도 알리지 않는다. */
    public EligibilityGuideResponse guide(long announcementId) {
        Current current = announcements.latest(announcements.rootId(announcementId));
        EligibilityAvailability availability = current.availability();
        if (availability == EligibilityAvailability.NOT_PUBLISHED) {
            throw new EligibilityNotFoundException();
        }
        if (!availability.isAvailable()) {
            return EligibilityGuideResponse.unavailable(current.id(), availability);
        }
        EligibilityContent content = codec.content(current.snapshot(), current.contentSchemaVersion());
        return EligibilityGuideResponse.of(
                current.id(), EligibilityGuide.of(content, references.incomeStandards(), regionNames()));
    }

    private Map<String, String> regionNames() {
        return regions.findByKeyword("").stream().collect(Collectors.toMap(
                RegionSearchResult::regionCode, EligibilityGuideService::name, (first, ignored) -> first));
    }

    /** 시도 하나를 가리키는 지역의 검색용 이름은 '대전광역시 전체'라 거주지로 읽으면 어색하다. */
    private static String name(RegionSearchResult region) {
        return region.districtName() == null ? region.provinceName() : region.displayName();
    }
}
