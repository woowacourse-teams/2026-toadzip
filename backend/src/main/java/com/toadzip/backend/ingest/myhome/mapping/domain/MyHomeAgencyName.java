package com.toadzip.backend.ingest.myhome.mapping.domain;

import com.toadzip.backend.housing.domain.AgencyCode;
import java.util.Locale;
import java.util.Set;

/**
 * 마이홈 원천의 공급기관명을 제품 공급기관으로 옮긴다. 마이홈은 LH를 "LH", "LH서울"처럼 지역본부를 붙여 적고
 * SH는 "SH공사"로 적는다. 이름이 없거나 세 기관이 아니면 기타로 본다.
 */
public final class MyHomeAgencyName {

    private static final String LH_PREFIX = "LH";
    private static final String LH_FULL_NAME = "한국토지주택공사";
    private static final Set<String> SH_NAMES = Set.of("SH공사", "서울주택도시공사");
    private static final String GH_FULL_NAME = "경기주택도시공사";

    private MyHomeAgencyName() {
    }

    public static AgencyCode agencyOf(String name) {
        if (name == null || name.isBlank()) {
            return AgencyCode.ETC;
        }
        String normalized = name.strip();
        if (normalized.toUpperCase(Locale.ROOT).startsWith(LH_PREFIX) || LH_FULL_NAME.equals(normalized)) {
            return AgencyCode.LH;
        }
        if (SH_NAMES.contains(normalized)) {
            return AgencyCode.SH;
        }
        if (GH_FULL_NAME.equals(normalized)) {
            return AgencyCode.GH;
        }
        return AgencyCode.ETC;
    }
}
