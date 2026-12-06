package com.toadzip.backend.ingest.lh.refinement.service;

import com.toadzip.backend.announcement.domain.PdfExtractionInput.SourceSupplyRow;
import com.toadzip.backend.announcement.repository.LhSourceSupplyRows;
import com.toadzip.backend.ingest.lh.refinement.domain.LhSourceIdentifier;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 정제가 읽는 LH 공급 원천 행(LhCurrentSupplies)을 공고 쪽이 쓰는 원천 공급 행으로 옮긴다. */
@Component
@RequiredArgsConstructor
class LhCurrentSupplyRows implements LhSourceSupplyRows {

    private final LhCurrentSupplies supplies;

    @Override
    public List<SourceSupplyRow> of(String panId) {
        return supplies.of(panId).stream().map(supply -> new SourceSupplyRow("LH", supply.getSourceOrder(),
                LhSourceIdentifier.supply(supply.getPanId(), supply.getSourceOrder()), supply.getComplexLabel(),
                supply.getTypeName(), supply.getExclusiveArea(), supply.getSupplyArea(),
                supply.getSuppliedUnitCount(), supply.getTotalUnitCount())).toList();
    }
}
