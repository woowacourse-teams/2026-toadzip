package com.toadzip.backend.housing.service;

import org.springframework.stereotype.Component;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.dto.response.AgencyResponse;

@Component
public class HousingComplexCodeMapper {

    public String toRentalType(String storedValue) {
        if (storedValue == null) {
            return null;
        }
        return switch (storedValue) {
            case "HAPPY_HOUSING", "행복주택" -> "HAPPY_HOUSING";
            case "NATIONAL_RENTAL", "국민임대" -> "NATIONAL_RENTAL";
            case "PERMANENT_RENTAL", "영구임대" -> "PERMANENT_RENTAL";
            case "PUBLIC_RENTAL", "공공임대", "PUBLIC_RENTAL_5Y", "5년임대", "PUBLIC_RENTAL_10Y", "10년임대" -> "PUBLIC_RENTAL";
            case "PUBLIC_RENTAL_50Y", "50년공공임대" -> "PUBLIC_RENTAL_50Y";
            case "LONG_TERM_JEONSE", "장기전세" -> "LONG_TERM_JEONSE";
            case "INTEGRATED_PUBLIC_RENTAL", "통합공공임대" -> "INTEGRATED_PUBLIC_RENTAL";
            case "REDEVELOPMENT_RENTAL", "재개발임대" -> "REDEVELOPMENT_RENTAL";
            case "ETC", "기타" -> "ETC";
            default -> throw new IllegalStateException("지원하지 않는 공급유형 저장값이다.");
        };
    }

    public AgencyResponse toAgency(String storedValue) {
        AgencyCode agency;
        try {
            agency = AgencyCode.fromStoredValue(storedValue);
        }
        catch (IllegalArgumentException unknown) {
            throw new IllegalStateException("지원하지 않는 공급기관 저장값이다.", unknown);
        }
        return new AgencyResponse(agency.name(), agency.displayName());
    }

    public String toHeatingType(String storedValue) {
        if (storedValue == null) {
            return null;
        }
        return switch (storedValue) {
            case "INDIVIDUAL", "개별난방" -> "INDIVIDUAL";
            case "CENTRAL", "중앙난방" -> "CENTRAL";
            case "DISTRICT", "지역난방" -> "DISTRICT";
            case "ETC", "기타" -> "ETC";
            default -> throw new IllegalStateException("지원하지 않는 난방유형 저장값이다.");
        };
    }

    public String toBuildingType(String storedValue) {
        if (storedValue == null) {
            return null;
        }
        return switch (storedValue) {
            case "APARTMENT", "아파트" -> "APARTMENT";
            case "OFFICETEL", "오피스텔" -> "OFFICETEL";
            case "ETC", "기타" -> "ETC";
            default -> throw new IllegalStateException("지원하지 않는 건물유형 저장값이다.");
        };
    }

    public String toCorridorType(String storedValue) {
        if (storedValue == null) {
            return null;
        }
        return switch (storedValue) {
            case "STAIR", "계단식" -> "STAIR";
            case "CORRIDOR", "복도식" -> "CORRIDOR";
            case "MIXED", "혼합식" -> "MIXED";
            case "UNKNOWN", "미상" -> "UNKNOWN";
            default -> throw new IllegalStateException("지원하지 않는 복도유형 저장값이다.");
        };
    }

    public String toPublicationType(String storedValue) {
        return switch (storedValue) {
            case "ORIGINAL", "원공고" -> "ORIGINAL";
            case "CORRECTION", "정정공고" -> "CORRECTION";
            default -> throw new IllegalStateException("지원하지 않는 공고구분 저장값이다.");
        };
    }
}
