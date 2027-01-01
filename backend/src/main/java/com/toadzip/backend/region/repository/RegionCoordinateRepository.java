package com.toadzip.backend.region.repository;

import com.toadzip.backend.housing.domain.MapCoordinate;
import com.toadzip.backend.housing.map.domain.MapClusteringGroupKey;
import com.toadzip.backend.housing.map.repository.MapClusteringRegionPointPolicyRepository;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class RegionCoordinateRepository {

    private final MapClusteringRegionPointPolicyRepository pointPolicyRepository;
    private final NeighborhoodCoordinateRepository neighborhoodCoordinateRepository;
    private final NeighborhoodPointCatalog neighborhoodPointCatalog;

    public RegionCoordinateRepository(MapClusteringRegionPointPolicyRepository pointPolicyRepository,
            NeighborhoodCoordinateRepository neighborhoodCoordinateRepository,
            NeighborhoodPointCatalog neighborhoodPointCatalog) {
        this.pointPolicyRepository = pointPolicyRepository;
        this.neighborhoodCoordinateRepository = neighborhoodCoordinateRepository;
        this.neighborhoodPointCatalog = neighborhoodPointCatalog;
    }

    public Optional<MapCoordinate> findByRegionCode(String regionCode) {
        if (regionCode == null) {
            return Optional.empty();
        }
        if (regionCode.matches("[0-9]{8}00") && !regionCode.endsWith("00000")) {
            return neighborhoodCoordinateRepository.findByCode(regionCode)
                    .or(() -> neighborhoodPointCatalog.findByCode(regionCode));
        }
        if (regionCode.matches("\\d{2}")) {
            return pointPolicyRepository.current().coordinate(new MapClusteringGroupKey("METROPOLITAN:" + regionCode));
        }
        if (regionCode.matches("\\d{5}")) {
            return pointPolicyRepository.current().coordinate(new MapClusteringGroupKey("BASIC_REGION:" + regionCode));
        }
        return Optional.empty();
    }
}
