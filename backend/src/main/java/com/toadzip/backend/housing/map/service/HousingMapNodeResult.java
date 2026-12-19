package com.toadzip.backend.housing.map.service;

import com.toadzip.backend.housing.map.dto.HousingMapNodeResponse;
import com.toadzip.backend.housing.map.dto.HousingMapRepresentation;
import java.util.List;

record HousingMapNodeResult(
        HousingMapRepresentation representation,
        List<HousingMapNodeResponse> nodes
) {

    HousingMapNodeResult {
        nodes = List.copyOf(nodes);
    }
}
