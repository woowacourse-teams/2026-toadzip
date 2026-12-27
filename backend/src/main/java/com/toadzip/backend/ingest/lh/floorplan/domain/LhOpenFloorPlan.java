package com.toadzip.backend.ingest.lh.floorplan.domain;

import java.math.BigDecimal;

/**
 * LH가 공공데이터로 공개한 평면도 한 장. 그림은 줄여서 서비스가 직접 내보낸다.
 *
 * @param image 사이트 안 그림 경로
 */
public record LhOpenFloorPlan(String roadAddress, String typeName, BigDecimal exclusiveArea, String image) {
}
