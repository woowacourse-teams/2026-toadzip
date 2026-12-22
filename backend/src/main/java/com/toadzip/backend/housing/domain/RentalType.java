package com.toadzip.backend.housing.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.global.persistence.LegacyStoredValue;
import java.util.Arrays;

public enum RentalType implements LegacyStoredValue {
    HAPPY_HOUSING("행복주택"),
    NATIONAL_RENTAL("국민임대"),
    PERMANENT_RENTAL("영구임대"),
    /** 분양전환 공공임대(5·10년). LH 원천이 둘을 구분하지 않아 하나로 둔다. */
    PUBLIC_RENTAL("공공임대"),
    PUBLIC_RENTAL_50Y("50년공공임대"),
    INTEGRATED_PUBLIC_RENTAL("통합공공임대"),
    REDEVELOPMENT_RENTAL("재개발임대"),
    LONG_TERM_JEONSE("장기전세"),
    /** 이미 지어진 집을 사거나 새로 짓게 해 산 집을 빌려준다. 단지는 건물 하나(도로명주소)다. */
    PURCHASED_RENTAL("매입임대"),
    ETC("기타");

    private final String legacyStoredValue;

    RentalType(String legacyStoredValue) {
        this.legacyStoredValue = legacyStoredValue;
    }

    public static RentalType fromStoredValue(String value) {
        return switch (value) {
            case "HAPPY_HOUSING", "행복주택" -> HAPPY_HOUSING;
            case "NATIONAL_RENTAL", "국민임대" -> NATIONAL_RENTAL;
            case "PERMANENT_RENTAL", "영구임대" -> PERMANENT_RENTAL;
            case "PUBLIC_RENTAL", "공공임대", "PUBLIC_RENTAL_5Y", "5년임대", "PUBLIC_RENTAL_10Y", "10년임대" -> PUBLIC_RENTAL;
            case "PUBLIC_RENTAL_50Y", "50년공공임대" -> PUBLIC_RENTAL_50Y;
            case "INTEGRATED_PUBLIC_RENTAL", "통합공공임대" -> INTEGRATED_PUBLIC_RENTAL;
            case "REDEVELOPMENT_RENTAL", "재개발임대" -> REDEVELOPMENT_RENTAL;
            case "LONG_TERM_JEONSE", "장기전세" -> LONG_TERM_JEONSE;
            case "PURCHASED_RENTAL", "매입임대" -> PURCHASED_RENTAL;
            case "ETC", "기타" -> ETC;
            default -> throw new IllegalArgumentException("알 수 없는 임대유형 코드다.");
        };
    }

    /** 요청의 공급유형 코드. 합치기 전 공공임대 5·10년 코드도 공공임대로 받는다. */
    @JsonCreator
    public static RentalType fromCode(String code) {
        return switch (code) {
            case "PUBLIC_RENTAL_5Y", "PUBLIC_RENTAL_10Y" -> PUBLIC_RENTAL;
            default -> Arrays.stream(values())
                    .filter(type -> type.name().equals(code))
                    .findFirst()
                    // 응답에 이 문구가 그대로 나가므로 내부 클래스 이름을 쓰지 않는다.
                    .orElseThrow(() -> new AdminDataInvalidException("알 수 없는 공급유형 코드입니다."));
        };
    }

    /**
     * 이 유형의 공고가 complexType 단지의 집을 모집하는지. 공고와 단지는 같은 유형 이름을 쓰는데 재개발임대만 다르다. 공고는 재개발임대라 부르고
     * 마이홈은 그 단지를 다른 50년 임대와 함께 '50년임대'로 준다.
     */
    public boolean recruits(RentalType complexType) {
        return this == complexType || this == REDEVELOPMENT_RENTAL && complexType == PUBLIC_RENTAL_50Y;
    }

    @Override
    public String legacyStoredValue() {
        return legacyStoredValue;
    }
}
