package com.toadzip.backend.ingest.lh.floorplan.repository;

import com.toadzip.backend.ingest.lh.floorplan.domain.LhOpenFloorPlan;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Repository;

/** 저장소에 넣어 둔 LH 분양전환 공공임대 평면도 목록. frontend/scripts/lh-floor-plans/convert.py가 그림과 함께 만든다. */
@Repository
public class LhOpenFloorPlanCatalog {

    private static final String HEADER = "road_address,type_name,exclusive_area,image";
    private static final int COLUMN_COUNT = 4;
    private static final String IMAGE_DIRECTORY = "/floor-plans/lh/";

    private final Map<String, List<LhOpenFloorPlan>> byRoadAddress;

    LhOpenFloorPlanCatalog(@Value("classpath:floor-plans/lh-public-rental.csv") Resource resource) {
        byRoadAddress = load(resource);
    }

    /** 단지 도로명주소마다 그 단지의 평면도 전부. */
    public Map<String, List<LhOpenFloorPlan>> byRoadAddress() {
        return byRoadAddress;
    }

    private static Map<String, List<LhOpenFloorPlan>> load(Resource resource) {
        try (var reader = new BufferedReader(
                new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            if (!HEADER.equals(reader.readLine())) {
                throw new IllegalStateException("Invalid LH floor plan catalog header");
            }
            return reader.lines().map(LhOpenFloorPlanCatalog::floorPlan).collect(
                    Collectors.groupingBy(LhOpenFloorPlan::roadAddress, LinkedHashMap::new, Collectors.toList()));
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read LH floor plan catalog", exception);
        }
    }

    private static LhOpenFloorPlan floorPlan(String line) {
        String[] cells = line.split(",", -1);
        if (cells.length != COLUMN_COUNT || cells[0].isBlank() || cells[1].isBlank() || cells[3].isBlank()) {
            throw new IllegalStateException("Invalid LH floor plan row: " + line);
        }
        return new LhOpenFloorPlan(cells[0], cells[1], new BigDecimal(cells[2]), IMAGE_DIRECTORY + cells[3]);
    }
}
