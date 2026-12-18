package com.toadzip.backend.housing.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.toadzip.backend.housing.dto.response.HousingComplexListItemResponse;
import com.toadzip.backend.housing.dto.response.HousingComplexMapItemResponse;
import com.toadzip.backend.housing.dto.response.RepresentativeAnnouncementResponse;
import com.toadzip.backend.housing.repository.ComplexSummaryRow;
import com.toadzip.backend.region.repository.RegionCodeResolver;

@Component
public class HousingComplexSummaryMapper {

    private final HousingComplexCodeMapper codeMapper;

    private final RegionCodeResolver regionCodeResolver;

    @Autowired
    public HousingComplexSummaryMapper(
            HousingComplexCodeMapper codeMapper,
            RegionCodeResolver regionCodeResolver
    ) {
        this.codeMapper = codeMapper;
        this.regionCodeResolver = regionCodeResolver;
    }

    HousingComplexSummaryMapper(HousingComplexCodeMapper codeMapper) {
        this(codeMapper, (provinceCode, cityCountyDistrictCode) -> Optional.empty());
    }

    public HousingComplexMapItemResponse toMapItem(ComplexSummaryRow row) {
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

    public List<HousingComplexListItemResponse> toListItems(List<ComplexSummaryRow> rows, LocalDate today) {
        return rows.stream().map(row -> toListItem(row, today)).toList();
    }

    private HousingComplexListItemResponse toListItem(ComplexSummaryRow row, LocalDate today) {
        return new HousingComplexListItemResponse(
                row.complexId(),
                row.imageUrl(),
                resolveRegionName(row),
                row.name(),
                codeMapper.toRentalType(row.rentalType()),
                codeMapper.toAgency(row.agencyCode()),
                row.exclusiveAreaMin(),
                row.exclusiveAreaMax(),
                toLongExact(row.depositMin()),
                toLongExact(row.depositMax()),
                toLongExact(row.monthlyRentMin()),
                toLongExact(row.monthlyRentMax()),
                toRepresentativeAnnouncement(row, today)
        );
    }

    private String resolveRegionName(ComplexSummaryRow row) {
        return regionCodeResolver.resolve(row.provinceCode(), row.cityCountyDistrictCode())
                .orElseThrow(() -> new IllegalStateException("저장된 단지 지역코드를 해석할 수 없다."));
    }

    private RepresentativeAnnouncementResponse toRepresentativeAnnouncement(
            ComplexSummaryRow row,
            LocalDate today
    ) {
        if (row.announcementId() == null) {
            return null;
        }
        String applicationStatus = row.applicationStatus();
        return new RepresentativeAnnouncementResponse(
                row.announcementId(),
                codeMapper.toPublicationType(row.publicationType()),
                applicationStatus,
                row.applicationEndDate(),
                dDay(row, today, applicationStatus)
        );
    }

    private Integer dDay(ComplexSummaryRow row, LocalDate today, String applicationStatus) {
        LocalDate applicationEndDate = row.confirmedApplicationEndDate();
        if (applicationEndDate == null || "CANCELLED".equals(applicationStatus)
                || "CLOSED".equals(applicationStatus) || "CONDITIONAL".equals(applicationStatus)) {
            return null;
        }
        if ("BEFORE_APPLICATION".equals(applicationStatus)) {
            return Math.toIntExact(ChronoUnit.DAYS.between(today, row.applicationStartDate()));
        }
        return Math.toIntExact(ChronoUnit.DAYS.between(today, applicationEndDate));
    }

    private Long toLongExact(BigDecimal value) {
        if (value == null) {
            return null;
        }
        return value.longValueExact();
    }
}
