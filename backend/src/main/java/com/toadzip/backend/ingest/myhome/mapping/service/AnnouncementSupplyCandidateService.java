package com.toadzip.backend.ingest.myhome.mapping.service;

import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.housing.repository.HousingTypeRepository;
import com.toadzip.backend.ingest.exception.InvalidIngestRequestException;
import com.toadzip.backend.ingest.myhome.mapping.dto.AnnouncementSupplyMatching.HousingTypeOption;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 관리자가 공급행을 연결할 단지의 주택형 후보를 찾는다. 저장하지 않는다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AnnouncementSupplyCandidateService {
    private final HousingComplexRepository complexes;
    private final HousingTypeRepository types;
    private final SupplyMatchingFingerprint fingerprints;

    public List<HousingTypeOption> housingTypes(long complexId) {
        var complex = complexes.findById(complexId)
                .filter(value -> !value.isAdminDeleted())
                .orElseThrow(() -> new InvalidIngestRequestException("선택한 단지가 없습니다."));
        return types.findAllByHousingComplex(complex).stream()
                .sorted(Comparator.comparing(HousingType::getId))
                .map(value -> new HousingTypeOption(value.getId(), value.getName(),
                        value.getExclusiveArea(), value.getSupplyArea(), value.getTotalHouseholdCount(),
                        fingerprints.target(value), value.announcementValues().basicDeposit(),
                        value.announcementValues().basicMonthlyRent(), value.getRentalConditionSource())).toList();
    }
}
