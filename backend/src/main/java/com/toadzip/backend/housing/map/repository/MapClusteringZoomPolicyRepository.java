package com.toadzip.backend.housing.map.repository;

import com.toadzip.backend.housing.map.domain.MapClusteringProfile;
import com.toadzip.backend.housing.map.domain.MapClusteringZoomPolicy;

public interface MapClusteringZoomPolicyRepository {

    default MapClusteringZoomPolicy current() {
        return current(MapClusteringProfile.DEFAULT);
    }

    MapClusteringZoomPolicy current(MapClusteringProfile profile);
}
