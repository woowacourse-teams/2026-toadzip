package com.toadzip.backend.housing.map.repository;

import com.toadzip.backend.housing.map.domain.MapClusteringGroupKey;

public record MapClusteringRegionCountRow(
        MapClusteringGroupKey groupKey,
        long uniqueComplexCount
) {
}
