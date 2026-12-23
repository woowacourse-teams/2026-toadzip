package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.correction.apply.domain.AnnouncedComplexName;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 주소를 적지 않은 공고문 단지(서울주택도시공사 장기전세 등)에 관리자가 확인할 후보로 보일, 이름이 같은 기존 단지. 같은 공급유형의
 * 휴지통 밖 단지만 본다. 이름만으로 단지를 정하지 않으므로 자동 공개는 이 후보로 연결하지 않는다.
 */
@Component
@RequiredArgsConstructor
class SameNameComplexes {
    private final HousingComplexRepository complexes;

    /** 한 공고의 단지 이름을 모두 견줄 단지들. 공고 하나를 찾는 동안 한 번만 읽고 등록된 이름도 한 번만 정리한다. */
    Registered registered(RentalType supplyType) {
        if (supplyType == null) {
            return new Registered(Map.of());
        }
        return new Registered(complexes.findAllBySupplyTypeAndAdminDeletedFalseOrderByIdAsc(supplyType).stream()
                .collect(Collectors.groupingBy(complex -> AnnouncedComplexName.coreOf(complex.getName()))));
    }

    /** 표기 차이를 뺀 이름으로 묶은 단지들. */
    record Registered(Map<String, List<HousingComplex>> byCore) {

        List<HousingComplex> namedLike(Set<String> announcedNames) {
            return announcedNames.stream().map(AnnouncedComplexName::new).flatMap(this::meant).distinct()
                    .sorted(Comparator.comparing(HousingComplex::getId)).toList();
        }

        private Stream<HousingComplex> meant(AnnouncedComplexName name) {
            return name.cores().stream().flatMap(core -> byCore.getOrDefault(core, List.of()).stream())
                    .filter(complex -> mayMean(name, complex));
        }

        private static boolean mayMean(AnnouncedComplexName name, HousingComplex complex) {
            String roadAddress = complex.getAddress() == null ? null : complex.getAddress().getRoadAddress();
            return name.mayMean(complex.getName(), roadAddress);
        }
    }
}
