package com.toadzip.backend.region.repository;

import com.toadzip.backend.housing.domain.MapCoordinate;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Repository;

/** 읍·면·동마다 그 안에 놓인 지점 하나. scripts/regions/import_neighborhood_points.py로 만든다. */
@Repository
public class NeighborhoodPointCatalog {

    private static final String HEADER = "regionCode,latitude,longitude";
    private static final int COLUMN_COUNT = 3;

    private final Map<String, MapCoordinate> points;

    NeighborhoodPointCatalog(@Value("classpath:region/neighborhood-points.csv") Resource resource) {
        points = load(resource);
    }

    public Optional<MapCoordinate> findByCode(String code) {
        return Optional.ofNullable(points.get(code));
    }

    private static Map<String, MapCoordinate> load(Resource resource) {
        try (var reader = new BufferedReader(new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            if (!HEADER.equals(reader.readLine())) {
                throw new IllegalStateException("Invalid neighborhood point catalog header");
            }
            Map<String, MapCoordinate> points = new HashMap<>();
            reader.lines().forEach(line -> add(points, line));
            return Map.copyOf(points);
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read neighborhood point catalog", exception);
        }
    }

    private static void add(Map<String, MapCoordinate> points, String line) {
        String[] cells = line.split(",", -1);
        if (cells.length != COLUMN_COUNT || !cells[0].matches("[0-9]{8}00")) {
            throw new IllegalStateException("Invalid neighborhood point row: " + line);
        }
        var point = new MapCoordinate(new BigDecimal(cells[1]), new BigDecimal(cells[2]));
        if (points.putIfAbsent(cells[0], point) != null) {
            throw new IllegalStateException("Duplicate neighborhood point: " + cells[0]);
        }
    }
}
