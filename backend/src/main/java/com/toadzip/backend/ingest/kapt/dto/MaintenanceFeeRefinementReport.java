package com.toadzip.backend.ingest.kapt.dto;

/**
 * @param linkedComplexCount K-apt 단지에 이어진 제품 단지 수
 * @param complexCount 관리비가 보이는 제품 단지 수
 * @param changedComplexCount 이번에 관리비가 바뀐 제품 단지 수
 */
public record MaintenanceFeeRefinementReport(int linkedComplexCount, int complexCount, int changedComplexCount) {
}
