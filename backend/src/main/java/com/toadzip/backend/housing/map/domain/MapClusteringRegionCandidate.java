package com.toadzip.backend.housing.map.domain;

import com.toadzip.backend.housing.domain.MapCoordinate;
import java.util.Objects;

public record MapClusteringRegionCandidate(
        MapClusteringRegionGroup group,
        MapCoordinate representativePoint
) {

    public MapClusteringRegionCandidate {
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(representativePoint, "representativePoint");
    }
}
