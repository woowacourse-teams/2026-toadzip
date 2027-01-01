package com.toadzip.backend.ingest.floorplan.dto;

/**
 * @param complexCount 평면도가 있는 제품 단지 수
 * @param floorPlanCount 단지에 보이는 평면도 수
 * @param changedComplexCount 이번에 평면도가 바뀐 단지 수
 * @param unlinkedSourceCount 평면도는 있으나 제품 단지를 정하지 못한 공고 단지 수
 */
public record FloorPlanRefinementReport(
        int complexCount, int floorPlanCount, int changedComplexCount, int unlinkedSourceCount
) {
}
