package com.toadzip.backend.housing.map.domain;

import com.toadzip.backend.housing.domain.MapCoordinate;
import java.util.Objects;

public record MapClusteringRegionPoint(
        MapClusteringGroupKey groupKey,
        MapCoordinate coordinate
) {

    public MapClusteringRegionPoint {
        Objects.requireNonNull(groupKey, "groupKey");
        Objects.requireNonNull(coordinate, "coordinate");
    }
}
