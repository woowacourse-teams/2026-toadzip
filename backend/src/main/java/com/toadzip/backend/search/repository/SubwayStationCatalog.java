package com.toadzip.backend.search.repository;

import com.toadzip.backend.housing.domain.MapCoordinate;
import com.toadzip.backend.search.domain.SearchMatch;
import com.toadzip.backend.search.domain.SubwayStation;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Repository;

/** 저장소에 넣어 둔 전국 도시철도역 목록. scripts/stations/import_catalog.py로 만든다. */
@Repository
public class SubwayStationCatalog {

    private static final String HEADER = "stationId,name,alternativeName,lines,regionName,latitude,longitude";
    private static final int COLUMN_COUNT = 7;

    private final List<SubwayStation> stations;

    SubwayStationCatalog(@Value("classpath:station/stations.csv") Resource resource) {
        stations = load(resource);
    }

    /** 잘 맞는 역, 노선이 많은 역 순이다. 그다음은 지역 게재 순서인 목록 순서를 따른다. */
    public List<SubwayStation> search(SearchMatch match) {
        return stations.stream()
                .filter(station -> station.rank(match).isPresent())
                .sorted(Comparator.comparingInt((SubwayStation station) -> station.rank(match).orElseThrow())
                        .thenComparing(station -> station.lines().size(), Comparator.reverseOrder()))
                .toList();
    }

    private static List<SubwayStation> load(Resource resource) {
        try (var reader = new BufferedReader(new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            if (!HEADER.equals(reader.readLine())) {
                throw new IllegalStateException("Invalid subway station catalog header");
            }
            List<SubwayStation> stations = reader.lines().map(SubwayStationCatalog::station).toList();
            requireUniqueIds(stations);
            return stations;
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read subway station catalog", exception);
        }
    }

    private static SubwayStation station(String line) {
        String[] cells = line.split(",", -1);
        if (cells.length != COLUMN_COUNT || cells[0].isBlank() || cells[1].isBlank() || cells[3].isBlank()
                || cells[4].isBlank()) {
            throw new IllegalStateException("Invalid subway station row: " + line);
        }
        return new SubwayStation(cells[0], cells[1], cells[2], List.of(cells[3].split("\\|")), cells[4],
                new MapCoordinate(new BigDecimal(cells[5]), new BigDecimal(cells[6])));
    }

    private static void requireUniqueIds(List<SubwayStation> stations) {
        Set<String> ids = new HashSet<>();
        stations.forEach(station -> {
            if (!ids.add(station.id())) {
                throw new IllegalStateException("Duplicate subway station: " + station.id());
            }
        });
    }
}
