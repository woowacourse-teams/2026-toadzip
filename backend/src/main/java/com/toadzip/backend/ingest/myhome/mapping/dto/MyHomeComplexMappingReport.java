package com.toadzip.backend.ingest.myhome.mapping.dto;

import com.toadzip.backend.ingest.domain.IngestStepReport;

public record MyHomeComplexMappingReport(
        int createdComplexCount,
        int updatedComplexCount,
        int unchangedComplexCount,
        int createdHousingTypeCount,
        int updatedHousingTypeCount,
        int unchangedHousingTypeCount,
        int deletedHousingTypeCount,
        int failedSourceRowCount,
        int rateLimitedSourceRowCount, // 기존 응답 호환: 로컬 좌표 조회에서는 항상 0
        int operationalFailedSourceRowCount
) implements IngestStepReport {

    public MyHomeComplexMappingReport(
            int createdComplexCount,
            int updatedComplexCount,
            int unchangedComplexCount,
            int createdHousingTypeCount,
            int updatedHousingTypeCount,
            int unchangedHousingTypeCount,
            int deletedHousingTypeCount,
            int failedSourceRowCount
    ) {
        this(
                createdComplexCount,
                updatedComplexCount,
                unchangedComplexCount,
                createdHousingTypeCount,
                updatedHousingTypeCount,
                unchangedHousingTypeCount,
                deletedHousingTypeCount,
                failedSourceRowCount,
                0,
                0
        );
    }

    public MyHomeComplexMappingReport {
        if (createdComplexCount < 0
                || updatedComplexCount < 0
                || unchangedComplexCount < 0
                || createdHousingTypeCount < 0
                || updatedHousingTypeCount < 0
                || unchangedHousingTypeCount < 0
                || deletedHousingTypeCount < 0
                || failedSourceRowCount < 0
                || rateLimitedSourceRowCount < 0
                || rateLimitedSourceRowCount > failedSourceRowCount
                || operationalFailedSourceRowCount < 0
                || operationalFailedSourceRowCount > failedSourceRowCount
                || rateLimitedSourceRowCount > operationalFailedSourceRowCount) {
            throw new IllegalArgumentException("매핑 결과 개수는 음수일 수 없습니다.");
        }
    }

    public static MyHomeComplexMappingReport failedRows(int count) {
        return new MyHomeComplexMappingReport(0, 0, 0, 0, 0, 0, 0, count);
    }

    public static MyHomeComplexMappingReport operationalFailedRows(int count) {
        return new MyHomeComplexMappingReport(0, 0, 0, 0, 0, 0, 0, count, 0, count);
    }

    public MyHomeComplexMappingReport plus(MyHomeComplexMappingReport other) {
        return new MyHomeComplexMappingReport(
                createdComplexCount + other.createdComplexCount,
                updatedComplexCount + other.updatedComplexCount,
                unchangedComplexCount + other.unchangedComplexCount,
                createdHousingTypeCount + other.createdHousingTypeCount,
                updatedHousingTypeCount + other.updatedHousingTypeCount,
                unchangedHousingTypeCount + other.unchangedHousingTypeCount,
                deletedHousingTypeCount + other.deletedHousingTypeCount,
                failedSourceRowCount + other.failedSourceRowCount,
                rateLimitedSourceRowCount + other.rateLimitedSourceRowCount,
                operationalFailedSourceRowCount + other.operationalFailedSourceRowCount
        );
    }

    /** 운영 실패 행만 단계 실패다. 나머지 정제하지 못한 행은 경고다. */
    @Override
    public int stepFailureCount() {
        return operationalFailedSourceRowCount;
    }

    @Override
    public int stepRateLimitedFailureCount() {
        return rateLimitedSourceRowCount;
    }

    @Override
    public int stepWarningCount() {
        return failedSourceRowCount - operationalFailedSourceRowCount;
    }
}
