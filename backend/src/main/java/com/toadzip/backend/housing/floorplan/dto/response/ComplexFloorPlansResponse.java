package com.toadzip.backend.housing.floorplan.dto.response;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.floorplan.domain.ComplexFloorPlans;
import com.toadzip.backend.housing.floorplan.domain.ComplexFloorPlans.Unit;
import com.toadzip.backend.housing.floorplan.domain.FloorPlan;
import com.toadzip.backend.housing.floorplan.domain.FloorPlanSourceKind;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record ComplexFloorPlansResponse(long complexId, List<FloorPlanResponse> floorPlans) {

    public static ComplexFloorPlansResponse of(long complexId, ComplexFloorPlans plans, List<Unit> units) {
        return new ComplexFloorPlansResponse(complexId, plans.plans().stream()
                .map(plan -> FloorPlanResponse.of(plans.nameOf(plan), plan, plans.unitsOf(plan, units))).toList());
    }

    public record FloorPlanResponse(
            @Schema(description = "주택형 이름. 신청 대상은 이름이 겹칠 때와 주거약자용일 때만 붙는다") String typeName,
            @Schema(description = "기관이 그림과 함께 적은 전용면적(㎡). 적지 않았으면 null") BigDecimal exclusiveArea,
            @Schema(description = "평면도 그림 주소. 서비스가 직접 내보내는 그림은 `/floor-plans/`로 시작하는 사이트 안 경로") String imageUrl,
            @Schema(description = "투시도 그림 주소. 없으면 null") String perspectiveImageUrl,
            @Schema(description = "이 평면도로 볼 수 있는 단지 주택형. 확인하지 못하면 비어 있다") List<Long> housingTypeIds,
            FloorPlanSourceResponse source
    ) {

        private static FloorPlanResponse of(String name, FloorPlan plan, List<Long> housingTypeIds) {
            var source = plan.source();
            return new FloorPlanResponse(name, plan.exclusiveArea(), plan.imageUrl(), plan.perspectiveImageUrl(),
                    housingTypeIds, new FloorPlanSourceResponse(source.agency(), source.kind(), source.name(),
                    source.publishedDate(), source.url()));
        }
    }

    public record FloorPlanSourceResponse(
            AgencyCode agency,
            @Schema(description = "기관 공고면 ANNOUNCEMENT, 공공데이터면 OPEN_DATA") FloorPlanSourceKind kind,
            @Schema(description = "공고나 공공데이터 이름") String name,
            @Schema(description = "게시일. 모르면 null") LocalDate publishedDate,
            @Schema(description = "공고나 공공데이터 원문 주소") String url
    ) {
    }
}
