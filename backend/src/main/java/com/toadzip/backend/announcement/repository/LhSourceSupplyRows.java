package com.toadzip.backend.announcement.repository;

import com.toadzip.backend.announcement.domain.PdfExtractionInput.SourceSupplyRow;
import java.util.List;

/** LH 공고의 원천 공급 행. LH 원천을 수집·정제하는 쪽이 구현하고, 정제가 공급행으로 펼치는 것과 같은 행을 돌려준다. */
public interface LhSourceSupplyRows {

    /** 최신 공고목록에 그 공고 ID가 하나만 있을 때 그 공고의 원천 공급 행. 목록에 없거나 여럿이면 비어 있다. */
    List<SourceSupplyRow> of(String panId);
}
