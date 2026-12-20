package com.toadzip.backend.housing.domain;

public enum BuildingType {
    APARTMENT,
    OFFICETEL,
    ETC;

    /** 저장값은 정식 코드이거나, 코드로 바꾸기 전에 쓰던 한글 이름이다. */
    public static BuildingType fromStoredValue(String value) {
        return switch (value) {
            case "APARTMENT", "아파트" -> APARTMENT;
            case "OFFICETEL", "오피스텔" -> OFFICETEL;
            case "ETC", "기타" -> ETC;
            default -> throw new IllegalArgumentException("알 수 없는 건물유형 코드다.");
        };
    }
}
