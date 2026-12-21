package com.toadzip.backend.housing.domain;

public enum HeatingType {
    INDIVIDUAL,
    CENTRAL,
    DISTRICT,
    ETC;

    /** 저장값은 정식 코드이거나, 코드로 바꾸기 전에 쓰던 한글 이름이다. */
    public static HeatingType fromStoredValue(String value) {
        return switch (value) {
            case "INDIVIDUAL", "개별난방" -> INDIVIDUAL;
            case "CENTRAL", "중앙난방" -> CENTRAL;
            case "DISTRICT", "지역난방" -> DISTRICT;
            case "ETC", "기타" -> ETC;
            default -> throw new IllegalArgumentException("알 수 없는 난방유형 코드다.");
        };
    }
}
