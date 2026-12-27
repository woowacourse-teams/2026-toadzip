package com.toadzip.backend.announcement.home.service;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.home.dto.HomeListPreview.BuildingMatch;
import com.toadzip.backend.announcement.home.dto.HomeListPreview.RegisteredBuilding;
import com.toadzip.backend.announcement.home.dto.KnownBuilding;
import com.toadzip.backend.announcement.home.dto.RecruitedHomesRequest;
import com.toadzip.backend.announcement.home.service.BuildingAddress.Place;
import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.dto.request.AdminHousingComplexCreateRequest;
import com.toadzip.backend.housing.dto.request.AdminHousingComplexCreateRequest.AddressRequest;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.housing.service.AdminHousingComplexRegistrationService;
import com.toadzip.backend.location.domain.RoadNumberAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 주택목록의 건물을 제품 단지로 정한다. 건물은 이름이 아니라 도로명주소와 공급유형으로 찾는다. 이미 있는 단지의 이름과 주택형은 바꾸지 않는다.
 */
@Component
@RequiredArgsConstructor
class PurchasedBuildings {

    private final HousingComplexRepository complexes;
    private final AdminHousingComplexRegistrationService registration;
    private final KnownBuildings knownBuildings;

    /** 건물마다 단지로 정할 근거. addresses와 같은 순서다. */
    List<BuildingMatch> match(List<String> addresses) {
        List<Optional<Place>> places = addresses.stream().map(PurchasedBuildings::place).toList();
        Map<Place, List<KnownBuilding>> known = new HashMap<>();
        knownBuildings.findAllAt(places.stream().flatMap(Optional::stream).map(place -> place.road() + " " + place.number())
                .distinct().toList()).forEach(building -> place(building.roadAddress())
                        .ifPresent(place -> known.computeIfAbsent(place, ignored -> new ArrayList<>()).add(building)));
        return IntStream.range(0, places.size()).mapToObj(index -> match(registeredAt(addresses.get(index)),
                places.get(index).map(known::get).orElse(null))).toList();
    }

    /** 한 주소의 필지가 둘 이상이면 어느 필지의 건물인지 알 수 없어 비워 둔다. */
    private static BuildingMatch match(List<RegisteredBuilding> registered, List<KnownBuilding> known) {
        if (known == null || known.stream().map(KnownBuilding::pnu).distinct().count() != 1) {
            return new BuildingMatch(registered, null, null);
        }
        List<Integer> households = known.stream().map(KnownBuilding::totalHouseholdCount).toList();
        return new BuildingMatch(registered, known.getFirst().pnu(),
                households.contains(null) ? null : households.stream().mapToInt(Integer::intValue).sum());
    }

    /** 같은 도로명주소에 이미 등록된 단지. 공급유형이 다른 단지도 함께 돌려주어 관리자가 고르게 한다. */
    private List<RegisteredBuilding> registeredAt(String address) {
        return RoadNumberAddress.parse(address).stream().flatMap(road -> complexes.findAllActiveByRoad(road.road()).stream())
                .filter(complex -> RoadNumberAddress.samePlace(address, complex.getAddress().getRoadAddress()))
                .map(complex -> new RegisteredBuilding(complex.getId(), complex.getName(),
                        complex.getAddress().getRoadAddress(), complex.getSupplyType().name())).toList();
    }

    private static Optional<Place> place(String address) {
        return BuildingAddress.parse(address, "").map(BuildingAddress::place);
    }

    /** 요청 순서대로 단지를 정한다. 고른 단지는 ID 순서로 잠가 다른 저장과 엇갈려 기다리지 않게 한다. */
    List<HousingComplex> resolve(Announcement announcement, List<RecruitedHomesRequest.Building> requested) {
        Map<Long, HousingComplex> chosen = new TreeMap<>();
        requested.stream().map(RecruitedHomesRequest.Building::housingComplexId).filter(Objects::nonNull).sorted().distinct()
                .forEach(id -> chosen.put(id, complexes.findByIdForUpdate(id)
                        .orElseThrow(() -> new AdminDataConflictException("고른 단지가 없습니다. 목록을 다시 불러오세요."))));
        chosen.values().forEach(HousingComplex::requireOutOfTrash);
        List<HousingComplex> result = new ArrayList<>();
        for (RecruitedHomesRequest.Building building : requested) {
            if ((building.housingComplexId() == null) == (building.address() == null)) {
                throw new AdminDataInvalidException("건물마다 이미 등록된 단지를 고르거나 새 건물의 주소를 정해야 합니다.");
            }
            result.add(building.housingComplexId() != null ? chosen.get(building.housingComplexId())
                    : register(announcement, building));
        }
        return result;
    }

    private HousingComplex register(Announcement announcement, RecruitedHomesRequest.Building building) {
        if (building.name() == null || building.name().isBlank()) {
            throw new AdminDataInvalidException("새 건물의 이름이 필요합니다.");
        }
        requireNewPlace(announcement, building.address());
        long id = registration.register(new AdminHousingComplexCreateRequest(building.name().strip(),
                announcement.getSupplyType(), announcement.getProvider(), building.address(),
                building.totalHouseholdCount(), null, null, building.buildingType(), null, building.hasElevator(), null, null, null)).housingComplexId();
        return complexes.findById(id).orElseThrow();
    }

    /** 이름이 다르면 단지 중복 규칙에 걸리지 않으므로 같은 주소의 같은 공급유형 건물을 여기서 막는다. */
    private void requireNewPlace(Announcement announcement, AddressRequest address) {
        RoadNumberAddress road = RoadNumberAddress.parse(address.roadAddress())
                .orElseThrow(() -> new AdminDataInvalidException("새 건물은 도로명주소가 필요합니다: " + address.roadAddress()));
        complexes.findAllActiveByRoadName(address.provinceCode(), road.road()).stream()
                .filter(complex -> complex.getSupplyType() == announcement.getSupplyType()
                        && RoadNumberAddress.samePlace(address.roadAddress(), complex.getAddress().getRoadAddress()))
                .findFirst().ifPresent(complex -> {
                    throw new AdminDataConflictException("같은 주소에 이미 등록된 건물이 있습니다: " + complex.getName());
                });
    }
}
