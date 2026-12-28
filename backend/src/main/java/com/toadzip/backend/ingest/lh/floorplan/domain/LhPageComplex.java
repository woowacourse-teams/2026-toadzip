package com.toadzip.backend.ingest.lh.floorplan.domain;

import java.math.BigDecimal;
import java.util.List;

/**
 * LH 공고 페이지의 단지 탭 하나. 이름과 소재지는 페이지에 적힌 그대로다.
 *
 * @param lhComplexNumber LH가 단지에 붙인 번호. 평면도 항목에만 적혀 있어 평면도가 없는 탭은 비어 있다.
 */
public record LhPageComplex(String name, String address, String lhComplexNumber, List<LhPageFloorPlan> floorPlans) {

    /** 주택형 이름, 같은 탭의 주택형 안내에 적힌 전용면적, 평면도와 투시도 그림 주소. 면적과 투시도는 없을 수 있다. */
    public record LhPageFloorPlan(
            String typeName, BigDecimal exclusiveArea, String imageUrl, String perspectiveImageUrl
    ) {
    }
}
