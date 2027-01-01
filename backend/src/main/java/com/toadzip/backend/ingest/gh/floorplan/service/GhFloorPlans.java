package com.toadzip.backend.ingest.gh.floorplan.service;

import com.toadzip.backend.announcement.complex.domain.LinkedAgencyComplex;
import com.toadzip.backend.announcement.complex.repository.AgencyComplexRepository;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.floorplan.domain.FloorPlan;
import com.toadzip.backend.housing.floorplan.domain.FloorPlanSource;
import com.toadzip.backend.housing.floorplan.domain.UnitCode;
import com.toadzip.backend.housing.floorplan.repository.HiddenFloorPlanRepository;
import com.toadzip.backend.ingest.floorplan.domain.AgencyFloorPlans;
import com.toadzip.backend.ingest.floorplan.domain.CollectedFloorPlans;
import com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementSource;
import com.toadzip.backend.ingest.gh.collection.repository.GhAnnouncementSourceRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 저장한 GH 공고 원천의 평면도를 제품 단지에 잇는다. 공고 수집이 지구 JSON에 그림 주소를 이미 담아 두어 따로 받지 않는다.
 * 주택형 상세의 그림은 평면도(`atchFlag=gp`)와 단지 조감도(`tdp`)가 섞여 있어 평면도만 쓴다. 이번에 모집하지 않는 형은 주택형 상세가
 * 없으므로, 지구 그림 가운데 이름에 형과 '평면도'가 함께 적힌 것으로 채운다. GH가 주택형 상세의 그림을 지워 관리자가 숨긴 형도 같다.
 */
@Component
@RequiredArgsConstructor
class GhFloorPlans implements AgencyFloorPlans {

    private static final String FLOOR_PLAN_FLAG = "atchFlag=gp";
    private static final String FLOOR_PLAN_LABEL = "평면도";
    private static final Pattern AREA = Pattern.compile("\\d{1,3}(?:\\.\\d+)?");

    private final GhAnnouncementSourceRepository sources;
    private final AgencyComplexRepository agencyComplexes;
    private final HiddenFloorPlanRepository hiddenFloorPlans;
    private final ObjectMapper mapper;

    @Override
    public void addTo(CollectedFloorPlans collected) {
        Map<String, List<LinkedAgencyComplex>> links = agencyComplexes.findAllLinked(AgencyCode.GH).stream()
                .collect(Collectors.groupingBy(LinkedAgencyComplex::announcementKey));
        Map<Long, Set<String>> hidden = hiddenFloorPlans.findImageUrlsByComplex();
        for (GhAnnouncementSource source : sources.findAll()) {
            if (source.getDistricts() == null) {
                continue;
            }
            FloorPlanSource origin = FloorPlanSource.announcement(AgencyCode.GH, source.getSourceKey(),
                    source.getTitle(), source.getPostedDate(), source.getOriginalUrl());
            for (JsonNode district : mapper.readTree(source.getDistricts())) {
                Optional<Long> complexId = complexId(links.getOrDefault(source.getSourceKey(), List.of()), district);
                Set<String> hiddenImages = complexId.map(hidden::get).orElse(Set.of());
                collected.add(complexId, floorPlans(district, origin, hiddenImages));
            }
        }
    }

    private Optional<Long> complexId(List<LinkedAgencyComplex> links, JsonNode district) {
        String name = district.path("name").asString("");
        return links.stream().filter(link -> link.sourceComplexName().equals(name))
                .map(LinkedAgencyComplex::housingComplexId).findFirst();
    }

    private List<FloorPlan> floorPlans(JsonNode district, FloorPlanSource origin, Set<String> hiddenImages) {
        List<FloorPlan> plans = new ArrayList<>();
        for (JsonNode housingType : district.path("housingTypes")) {
            // "36B 청년(주거약자)"처럼 형 코드 뒤에 신청 대상이 붙는다.
            String typeName = housingType.path("name").asString("");
            for (JsonNode image : housingType.path("detail").path("images")) {
                String url = image.asString("");
                if (!typeName.isBlank() && url.contains(FLOOR_PLAN_FLAG) && !hiddenImages.contains(url)) {
                    plans.add(new FloorPlan(typeName, exclusiveArea(housingType), url, null, origin));
                }
            }
        }
        Set<UnitCode> recruited = plans.stream().flatMap(plan -> UnitCode.read(plan.typeName()).stream())
                .collect(Collectors.toSet());
        labeledFloorPlans(district, origin).stream()
                .filter(plan -> UnitCode.read(plan.typeName()).stream()
                        .noneMatch(code -> recruited.stream().anyMatch(code::mayBeVariantOf)))
                .forEach(plans::add);
        return plans;
    }

    private static BigDecimal exclusiveArea(JsonNode housingType) {
        String area = housingType.path("exclusiveArea").asString("");
        if (AREA.matcher(area).matches()) {
            return new BigDecimal(area);
        }
        return null;
    }

    private List<FloorPlan> labeledFloorPlans(JsonNode district, FloorPlanSource origin) {
        List<FloorPlan> plans = new ArrayList<>();
        for (JsonNode image : district.path("images")) {
            String label = image.path("name").asString("");
            // "평면도(49형)", "18타입 세대평면도", "평면도[22B_고령자]"에서 형과 신청 대상만 남긴다.
            String typeName = label.replaceAll("세대평면도|평면도|[()\\[\\]_]", " ").strip().replace("타입", "형");
            String url = image.path("url").asString("");
            if (label.contains(FLOOR_PLAN_LABEL) && !UnitCode.read(typeName).isEmpty() && !url.isBlank()) {
                plans.add(new FloorPlan(typeName, url, null, origin));
            }
        }
        return plans;
    }
}
