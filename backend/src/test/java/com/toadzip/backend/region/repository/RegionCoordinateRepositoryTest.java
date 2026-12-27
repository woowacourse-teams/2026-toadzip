package com.toadzip.backend.region.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.toadzip.backend.housing.domain.MapCoordinate;
import com.toadzip.backend.housing.map.repository.CsvMapClusteringRegionPointPolicyRepository;
import com.toadzip.backend.housing.map.repository.CsvMapClusteringRegionPolicyRepository;
import com.toadzip.backend.housing.map.repository.CsvMapClusteringZoomPolicyRepository;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class RegionCoordinateRepositoryTest {

    private NeighborhoodCoordinateRepository complexCenters;
    private RegionCoordinateRepository repository;

    @BeforeEach
    void setUp() {
        var zoomRepository = new CsvMapClusteringZoomPolicyRepository(
                classpath("map-clustering/stage-transitions.csv")
        , new ClassPathResource("map-clustering/stage-transitions-mobile.csv"));
        var regionRepository = new CsvMapClusteringRegionPolicyRepository(
                classpath("map-clustering/groups.csv"),
                classpath("map-clustering/memberships.csv"),
                classpath("region/regions.csv"),
                zoomRepository
        );
        complexCenters = mock(NeighborhoodCoordinateRepository.class);
        repository = new RegionCoordinateRepository(new CsvMapClusteringRegionPointPolicyRepository(
                classpath("map-clustering/representative-points.csv"), regionRepository
        ), complexCenters, new NeighborhoodPointCatalog(classpath("region/neighborhood-points.csv")));
    }

    @Test
    void 수원시_코드와_정확히_일치하는_기초지역_대표좌표를_반환한다() {
        MapCoordinate coordinate = repository.findByRegionCode("41110").orElseThrow();

        assertEquals(new BigDecimal("37.27532584"), coordinate.latitude());
        assertEquals(new BigDecimal("127.01641895"), coordinate.longitude());
    }

    @Test
    void 경기도_코드와_정확히_일치하는_광역지역_대표좌표를_반환한다() {
        MapCoordinate coordinate = repository.findByRegionCode("41").orElseThrow();

        assertEquals(new BigDecimal("37.44627299"), coordinate.latitude());
        assertEquals(new BigDecimal("127.02967758"), coordinate.longitude());
    }

    @Test
    void 장안구에_자체_대표좌표가_없으면_부모인_수원시_좌표를_대신_사용하지_않는다() {
        assertTrue(repository.findByRegionCode("41111").isEmpty());
    }

    @Test
    void 단지가_없는_읍면동은_그_동네_안의_지점을_반환한다() {
        MapCoordinate garibong = repository.findByRegionCode("1153010300").orElseThrow();

        assertEquals(37.48, garibong.latitude().doubleValue(), 0.01);
        assertEquals(126.89, garibong.longitude().doubleValue(), 0.01);
    }

    @Test
    void 단지가_있는_읍면동은_단지들의_가운데를_반환한다() {
        var center = new MapCoordinate(new BigDecimal("37.5"), new BigDecimal("126.9"));
        when(complexCenters.findByCode("1153010300")).thenReturn(Optional.of(center));

        assertEquals(center, repository.findByRegionCode("1153010300").orElseThrow());
    }

    @Test
    void 목록에_있는_모든_읍면동에_지점이_있다() throws IOException {
        try (var lines = Files.lines(classpath("region/neighborhoods.csv").getFile().toPath())) {
            List<String> codes = lines.skip(1).map(line -> line.substring(0, line.indexOf(','))).toList();

            assertEquals(5067, codes.size());
            assertEquals(List.of(), codes.stream().filter(code -> repository.findByRegionCode(code).isEmpty()).toList());
        }
    }

    @Test
    void 존재하지_않거나_유효하지_않은_코드는_좌표를_반환하지_않는다() {
        assertTrue(repository.findByRegionCode("99999").isEmpty());
        assertTrue(repository.findByRegionCode("4111000000").isEmpty());
        assertTrue(repository.findByRegionCode("수원시").isEmpty());
        assertTrue(repository.findByRegionCode(null).isEmpty());
    }

    private static ClassPathResource classpath(String path) {
        return new ClassPathResource(path);
    }
}
