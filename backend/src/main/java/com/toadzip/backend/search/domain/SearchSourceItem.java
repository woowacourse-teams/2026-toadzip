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
    boolean matches(SearchMatch match) {
        return match.matches(title, subtitle, address);
    }

    /** 지역은 일치도로 가르지 않고 공식 지역 순서로만 둔다. */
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

    String regionOrder(UnaryOperator<String> regionOrderKey) {
        if (type == SearchType.REGION) {
            return regionOrderKey.apply(regionCode);
        }
        return "";
    }
}
