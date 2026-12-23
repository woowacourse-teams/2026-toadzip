package com.toadzip.backend.housing.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.dto.request.AdminHousingComplexCreateRequest;
import com.toadzip.backend.housing.dto.request.AdminHousingComplexCreateRequest.AddressRequest;
import com.toadzip.backend.housing.dto.response.AdminHousingComplexCreateResponse;
import com.toadzip.backend.region.exception.InvalidRegionCodeException;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.region.repository.RegionCodeResolver;
import java.util.function.Supplier;

@Service
public class AdminHousingComplexRegistrationService {

    private final HousingComplexRepository housingComplexRepository;

    private final HousingComplexSourceIdentifierGenerator identifierGenerator;

    private final RegionCodeResolver regionCodeResolver;

    private final DuplicateComplexCheck duplicates;

    public AdminHousingComplexRegistrationService(
            HousingComplexRepository housingComplexRepository,
            HousingComplexSourceIdentifierGenerator identifierGenerator,
            RegionCodeResolver regionCodeResolver,
            DuplicateComplexCheck duplicates
    ) {
        this.housingComplexRepository = housingComplexRepository;
        this.identifierGenerator = identifierGenerator;
        this.regionCodeResolver = regionCodeResolver;
        this.duplicates = duplicates;
    }

    @Transactional
    public AdminHousingComplexCreateResponse register(AdminHousingComplexCreateRequest request) {
        return register(request, identifierGenerator::generate);
    }

    /** 자동 공개가 공고문으로 확인한 새 단지를 등록한다. 관리자 등록과 같은 규칙으로 확인하고 출처만 다르게 남긴다. */
    @Transactional
    public AdminHousingComplexCreateResponse registerFromAnnouncement(AdminHousingComplexCreateRequest request) {
        return register(request, identifierGenerator::generateForAnnouncement);
    }

    private AdminHousingComplexCreateResponse register(AdminHousingComplexCreateRequest request,
            Supplier<String> identifier) {
        validateRegionCode(request.address());
        Address address = createAddress(request.address());
        duplicates.requireNoOther(null, request.name(), request.rentalType(), address.getRoadAddress());
        HousingComplex housingComplex = housingComplexRepository.save(
                createHousingComplex(request, identifier.get(), address));
        return new AdminHousingComplexCreateResponse(
                housingComplex.getId(),
                housingComplex.getName(),
                address.getRoadAddress()
        );
    }

    private void validateRegionCode(AddressRequest request) {
        if (regionCodeResolver.resolve(request.provinceCode(), request.cityCountyDistrictCode()).isPresent()) {
            return;
        }
        throw new InvalidRegionCodeException();
    }

    private HousingComplex createHousingComplex(
            AdminHousingComplexCreateRequest request,
            String identifier,
            Address address
    ) {
        return HousingComplex.create(
                request.name(),
                identifier,
                request.rentalType(),
                address,
                request.totalHouseholdCount(),
                request.agencyCode(),
                request.completionDate(),
                name(request.heatingType()),
                name(request.buildingType()),
                name(request.corridorType()),
                request.hasElevator(),
                request.totalParkingCount(),
                request.overviewImageUrl(),
                request.moveOutCountLastYear()
        );
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }

    private Address createAddress(AddressRequest request) {
        return Address.create(
                request.roadAddress(),
                request.pnu(),
                request.legalDongCode(),
                request.provinceCode(),
                request.cityCountyDistrictCode(),
                request.latitude(),
                request.longitude()
        );
    }
}
