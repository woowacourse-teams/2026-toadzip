package com.toadzip.backend.housing.map.service;

import com.toadzip.backend.housing.map.dto.HousingComplexMapItemResponse;
import com.toadzip.backend.housing.repository.ComplexSummaryRow;
import com.toadzip.backend.housing.service.HousingComplexCodeMapper;
import java.math.BigDecimal;
import org.springframework.stereotype.Component;

@Component
final class HousingMapItemMapper {

    private final HousingComplexCodeMapper codeMapper;

    HousingMapItemMapper(HousingComplexCodeMapper codeMapper) {
        this.codeMapper = codeMapper;
    }

    HousingComplexMapItemResponse toMapItem(ComplexSummaryRow row) {
        return new HousingComplexMapItemResponse(
                row.complexId(),
                row.name(),
                row.latitude(),
                row.longitude(),
                codeMapper.toRentalType(row.rentalType()),
                codeMapper.toAgency(row.agencyCode()),
                row.exclusiveAreaMin(),
                row.exclusiveAreaMax(),
                toLongExact(row.depositMin()),
                toLongExact(row.depositMax()),
                toLongExact(row.monthlyRentMin()),
                toLongExact(row.monthlyRentMax()),
                row.applicationStatus()
        );
    }

    private Long toLongExact(BigDecimal value) {
        if (value == null) {
            return null;
        }
        return value.longValueExact();
    }
}
