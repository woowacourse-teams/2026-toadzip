package com.toadzip.backend.announcement.result.domain;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** 한 시·군·구에서 같은 날 공고한 같은 유형의 모집. 신청할 곳마다의 결과를 담고 합계를 안다. */
public record RecruitmentRound(LocalDate announcementDate, List<RecruitmentResult> results) {

    public RecruitmentRound {
        if (results.isEmpty()) {
            throw new IllegalArgumentException("모집 회차에는 결과가 있어야 합니다.");
        }
        results = results.stream().sorted(Comparator.comparing(RecruitmentResult::unitName)).toList();
    }

    /** 이 회차에서 이름이 같은 신청할 곳의 결과. 면적마다 따로 모집했으면 여럿이다. */
    Optional<RecruitmentRound> ofUnit(String unitName) {
        List<RecruitmentResult> ofUnit = results.stream().filter(result -> result.isOf(unitName)).toList();
        if (ofUnit.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new RecruitmentRound(announcementDate, ofUnit));
    }

    public int recruitCount() {
        return results.stream().mapToInt(RecruitmentResult::recruitCount).sum();
    }

    public int applicantCount() {
        return results.stream().mapToInt(RecruitmentResult::applicantCount).sum();
    }
}
