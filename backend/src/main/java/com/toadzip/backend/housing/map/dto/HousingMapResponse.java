package com.toadzip.backend.housing.map.dto;

import java.util.List;

public record HousingMapResponse(
        int resolvedStage,
        HousingMapRepresentation representation,
        String policyVersion,
        String regionDatasetVersion,
        List<HousingMapNodeResponse> nodes
) {

    public HousingMapResponse {
        nodes = List.copyOf(nodes);
    }
}
