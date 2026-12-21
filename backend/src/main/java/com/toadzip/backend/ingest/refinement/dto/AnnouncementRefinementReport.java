package com.toadzip.backend.ingest.refinement.dto;

import com.toadzip.backend.ingest.domain.IngestStepReport;
import com.toadzip.backend.ingest.domain.SourceRefinementFailure;
import java.util.List;
import java.util.Map;

/**
 * 기관 공고 정제 한 번의 결과. 기관 공통이다. reviewRequired는 사람이 정한 공고라 원천 값을 덮지 않고 원천 확인으로 넘긴 수,
 * revisionsLinked는 정정·취소공고를 원공고에 이은 수, revisionsUnlinked는 원공고를 하나로 정하지 못해 잇지 않은 수다. 실패한 원천은 그
 * 원천만 되돌리고 다음 원천을 계속 정제한다.
 *
 * @param held 공고를 만들거나 고치지 않고 보류한 이유별 수({@code RefinementOutcome}의 보류 값 이름). 보류가 없는 이유는 넣지 않는다.
 * @param agencyComplexes 준비 단지를 맞춘 집계. 준비 단지를 세지 않는 기관은 null이다.
 */
public record AnnouncementRefinementReport(
        int targetCount, int created, int updated, int unchanged, int reviewRequired, int trashed,
        Map<String, Integer> held, int revisionsLinked, int revisionsUnlinked, int failed,
        List<SourceRefinementFailure> failures, ComplexCounts agencyComplexes
) implements IngestStepReport {

    public AnnouncementRefinementReport withAgencyComplexes(ComplexCounts counts) {
        return new AnnouncementRefinementReport(targetCount, created, updated, unchanged, reviewRequired, trashed, held,
                revisionsLinked, revisionsUnlinked, failed, failures, counts);
    }

    @Override
    public int stepFailureCount() {
        return failed;
    }

    @Override
    public boolean stepFailedEntirely() {
        return targetCount > 0 && failed >= targetCount;
    }

    public record ComplexCounts(int created, int updated, int absent, int inherited, int auto, int unlinked) {
    }
}
