package com.toadzip.backend.announcement.result.domain;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 한 시·군·구에서 같은 유형으로 모집한 지난 결과. 기존 임차인만 받은 모집은 빠진다. */
public final class PastResults {

    private final List<RecruitmentRound> latestFirst;

    private PastResults(List<RecruitmentRound> latestFirst) {
        this.latestFirst = latestFirst;
    }

    public static PastResults of(List<RecruitmentResult> results) {
        Map<LocalDate, List<RecruitmentResult>> byDate = results.stream()
                .filter(result -> !result.isForSittingTenants())
                .collect(Collectors.groupingBy(RecruitmentResult::announcementDate));
        return new PastResults(byDate.entrySet().stream()
                .map(round -> new RecruitmentRound(round.getKey(), round.getValue()))
                .sorted(Comparator.comparing(RecruitmentRound::announcementDate).reversed()).toList());
    }

    /** 최근 회차부터 정한 수만큼. */
    public List<RecruitmentRound> latest(int count) {
        return latestFirst.stream().limit(count).toList();
    }

    /** 이름이 같은 신청할 곳만 모은 회차. 최근 회차부터다. */
    public List<RecruitmentRound> ofUnit(String unitName, int count) {
        return latestFirst.stream().flatMap(round -> round.ofUnit(unitName).stream()).limit(count).toList();
    }
}
