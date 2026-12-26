package com.toadzip.backend.search.domain;

import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.function.UnaryOperator;

public record SearchSourceItem(
        SearchType type,
        String id,
        String title,
        String subtitle,
        String address,
        BigDecimal latitude,
        BigDecimal longitude,
        LocalDate publishedAt,
        ApplicationStatus applicationStatus,
        String regionCode,
        boolean pastAnnouncement
) {
    /** 가장 긴 지역 코드(10자리)보다 커서, 상위 지역 이름으로만 걸린 지역은 모두 뒤로 간다. */
    private static final int INHERITED_NAME_PENALTY = 100;

    boolean matches(SearchMatch match) {
        if (type == SearchType.REGION) {
            return match.withOfficialProvinceNames().matches(title, subtitle, address);
        }
        return match.matches(title, subtitle, address);
    }

    /** 지역은 이 일치도로 가르지 않고 {@link #regionPrecedence}로 순서를 정한다. */
    int rank(SearchMatch match) {
        if (type == SearchType.REGION) {
            return 0;
        }
        return match.rank(title, subtitle, address);
    }

    /** 저장소 정렬과 같게 공고중·접수중, 접수마감 목록의 공고, 과거 공고 순으로 둔다. */
    int announcementPhase() {
        if (pastAnnouncement) {
            return 2;
        }
        if (applicationStatus != null && applicationStatus.isFinished()) {
            return 1;
        }
        return 0;
    }

    /** 자기 이름으로 걸린 지역을 앞에 두고, 그 안팎에서 시도, 시군구, 읍면동 순으로 둔다. 작을수록 앞이다. */
    int regionPrecedence(SearchMatch match) {
        if (type != SearchType.REGION) {
            return 0;
        }
        if (RegionKeywordMatch.isNamedBy(match.withOfficialProvinceNames(), regionCode, title)) {
            return regionCode.length();
        }
        return INHERITED_NAME_PENALTY + regionCode.length();
    }

    String regionOrder(UnaryOperator<String> regionOrderKey) {
        if (type == SearchType.REGION) {
            return regionOrderKey.apply(regionCode);
        }
        return "";
    }
}
