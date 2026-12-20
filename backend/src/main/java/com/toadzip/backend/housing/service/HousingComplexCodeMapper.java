package com.toadzip.backend.housing.service;

import java.util.function.Function;

import org.springframework.stereotype.Component;

import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.BuildingType;
import com.toadzip.backend.housing.domain.CorridorType;
import com.toadzip.backend.housing.domain.HeatingType;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.dto.response.AgencyResponse;

/**
 * 조회 SQL이 문자열로 읽은 저장값을 응답 코드로 바꾼다. 어떤 저장값이 어떤 코드인지는 각 enum이 안다.
 * 모르는 저장값은 요청이 아니라 저장된 데이터의 문제이므로 서버 상태 오류로 알린다.
 */
@Component
public class HousingComplexCodeMapper {

    public String toRentalType(String storedValue) {
        return codeOrNull(storedValue, RentalType::fromStoredValue, "지원하지 않는 공급유형 저장값이다.");
    }

    public AgencyResponse toAgency(String storedValue) {
        AgencyCode agency = read(storedValue, AgencyCode::fromStoredValue, "지원하지 않는 공급기관 저장값이다.");
        return new AgencyResponse(agency.name(), agency.displayName());
    }

    public String toHeatingType(String storedValue) {
        return codeOrNull(storedValue, HeatingType::fromStoredValue, "지원하지 않는 난방유형 저장값이다.");
    }

    public String toBuildingType(String storedValue) {
        return codeOrNull(storedValue, BuildingType::fromStoredValue, "지원하지 않는 건물유형 저장값이다.");
    }

    public String toCorridorType(String storedValue) {
        return codeOrNull(storedValue, CorridorType::fromStoredValue, "지원하지 않는 복도유형 저장값이다.");
    }

    /** 단지의 대표·현재 공고 구분. 취소공고는 조회 SQL이 빼므로 올 수 없고, 오면 응답에 싣지 않고 알린다. */
    public String toPublicationType(String storedValue) {
        AnnouncementPublicationType publicationType = read(
                storedValue, AnnouncementPublicationType::fromStoredValue, "지원하지 않는 공고구분 저장값이다.");
        if (publicationType == AnnouncementPublicationType.CANCELLATION) {
            throw new IllegalStateException("지원하지 않는 공고구분 저장값이다.");
        }
        return publicationType.name();
    }

    /** 비어 있는 저장값은 응답에서도 비워 둔다. */
    private <T extends Enum<T>> String codeOrNull(
            String storedValue, Function<String, T> fromStoredValue, String unsupportedMessage) {
        if (storedValue == null) {
            return null;
        }
        return read(storedValue, fromStoredValue, unsupportedMessage).name();
    }

    private <T extends Enum<T>> T read(
            String storedValue, Function<String, T> fromStoredValue, String unsupportedMessage) {
        try {
            return fromStoredValue.apply(storedValue);
        }
        catch (IllegalArgumentException unknown) {
            throw new IllegalStateException(unsupportedMessage, unknown);
        }
    }
}
