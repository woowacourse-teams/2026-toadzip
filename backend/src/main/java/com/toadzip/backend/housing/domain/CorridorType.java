package com.toadzip.backend.housing.domain;

public enum CorridorType {
    STAIR,
    CORRIDOR,
    MIXED,
    UNKNOWN;

    /** 저장값은 정식 코드이거나, 코드로 바꾸기 전에 쓰던 한글 이름이다. */
    public static CorridorType fromStoredValue(String value) {
        return switch (value) {
            case "STAIR", "계단식" -> STAIR;
            case "CORRIDOR", "복도식" -> CORRIDOR;
            case "MIXED", "혼합식" -> MIXED;
            case "UNKNOWN", "미상" -> UNKNOWN;
            default -> throw new IllegalArgumentException("알 수 없는 복도유형 코드다.");
        };
    }
}
