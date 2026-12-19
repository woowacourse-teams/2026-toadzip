package com.toadzip.backend.ingest.gh.refinement.service;

import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.announcement.complex.domain.ComplexLinkMethod;
import com.toadzip.backend.announcement.complex.repository.AgencyComplexRepository;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.ingest.gh.refinement.domain.GhLotAddress;
import com.toadzip.backend.ingest.refinement.domain.AgencyAnnouncementTranslation;
import com.toadzip.backend.ingest.refinement.domain.ComplexHint;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * GH 지구를 준비 단지로 맞추고, 새로 만든 준비 단지만 제품 단지 하나를 미리 고른다(AUTO). 이미 붙은 연결은 다시 계산하지 않는다.
 * 준비 단지의 주소 칸에는 지구 소재지(지번)를 그대로 두므로 도로명 주소로 쓰지 않는다. 지구 모집호수는 단지 총 세대수가 아니라 비운다.
 */
@Component
@RequiredArgsConstructor
public class GhAnnouncementComplexLinker {

    private static final String ACTOR = "GH 공고 정제";

    private final AgencyComplexRepository agencyComplexes;
    private final HousingComplexRepository housingComplexes;
    private final Clock clock;

    /**
     * 정제 실행 하나 동안 쓸 준비 단지 관찰자. 단지 색인은 실행당 한 번, 지구를 읽은 공고가 처음 나올 때 그 정제 트랜잭션 안에서 만든다.
     * 지구를 못 읽은 원천은 준비 단지를 그대로 둔다.
     */
    public BiConsumer<Announcement, AgencyAnnouncementTranslation> observer() {
        GhComplexIndex[] index = new GhComplexIndex[1];
        return (announcement, translation) -> {
            if (translation.complexHints() == null) {
                return;
            }
            if (index[0] == null) {
                index[0] = GhComplexIndex.of(housingComplexes.findAll());
            }
            observe(announcement, translation.complexHints(),
                    Optional.ofNullable(translation.snapshot().supplyType()), index[0]);
        };
    }

    /**
     * 이 공고의 준비 단지를 지구 순서대로 돌려준다. 같은 이름의 지구는 처음 나온 소재지로 한 준비 단지로 본다.
     * 원천에서 빠진 지구의 준비 단지는 빠진 것으로 표시한다.
     */
    Map<String, AgencyComplex> observe(Announcement announcement, List<ComplexHint> districts,
            Optional<RentalType> supplyType, GhComplexIndex index) {
        Map<String, AgencyComplex> stored = agencyComplexes.findAllByAnnouncementOrderByIdAsc(announcement)
                .stream().collect(Collectors.toMap(AgencyComplex::getSourceComplexName, Function.identity(),
                        (first, second) -> first, LinkedHashMap::new));
        Map<String, String> observed = new LinkedHashMap<>();
        districts.forEach(district -> observed.putIfAbsent(district.name(), district.address()));
        Map<String, AgencyComplex> result = new LinkedHashMap<>();
        for (Map.Entry<String, String> district : observed.entrySet()) {
            String name = district.getKey();
            String location = district.getValue();
            AgencyComplex complex = stored.remove(name);
            if (complex == null) {
                complex = agencyComplexes.save(AgencyComplex.observe(announcement, name, location, null));
                link(complex, location, supplyType, index);
            }
            else {
                complex.observeAgain(location, null);
            }
            result.put(name, complex);
        }
        stored.values().forEach(AgencyComplex::markAbsentFromSource);
        return result;
    }

    private void link(AgencyComplex complex, String location, Optional<RentalType> supplyType,
            GhComplexIndex index) {
        Optional<GhLotAddress> lot = GhLotAddress.parse(location);
        if (lot.isEmpty() || supplyType.isEmpty()) {
            return;
        }
        index.soleCandidate(lot.get(), supplyType.get()).flatMap(housingComplexes::findById)
                .filter(found -> !found.isAdminDeleted())
                .ifPresent(found -> complex.linkBySource(found, ComplexLinkMethod.AUTO, ACTOR, clock.instant()));
    }
}
