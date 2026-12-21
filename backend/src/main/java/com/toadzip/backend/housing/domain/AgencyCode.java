package com.toadzip.backend.housing.domain;

import com.toadzip.backend.global.persistence.LegacyStoredValue;
import java.util.Arrays;
import java.util.List;

/**
 * 공급기관. 공고 원천을 수집하는 기관은 원천 키 접두사와 화면의 기관별 집계가 이 값에서 나오므로, 기관을 더할 때 상수 하나만 더한다.
 */
public enum AgencyCode implements LegacyStoredValue {
    LH("한국토지주택공사", true),
    SH("서울주택도시공사", true),
    GH("경기주택도시공사", true),
    ETC("기타", false);

    private final String displayName;
    private final boolean collected;

    AgencyCode(String displayName, boolean collected) {
        this.displayName = displayName;
        this.collected = collected;
    }

    public static AgencyCode fromStoredValue(String value) {
        return Arrays.stream(values())
                .filter(agency -> agency.name().equals(value) || agency.displayName.equals(value))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("알 수 없는 공급기관 코드다."));
    }

    /** 공고 원천을 수집하는 기관. 선언 순서다. */
    public static List<AgencyCode> collected() {
        return Arrays.stream(values()).filter(AgencyCode::isCollected).toList();
    }

    public String displayName() {
        return displayName;
    }

    /** 공고 원천을 수집하는 기관인지. 수집하지 않는 기관의 공고는 관리자가 등록한다. */
    public boolean isCollected() {
        return collected;
    }

    @Override
    public String legacyStoredValue() {
        return displayName;
    }
}
