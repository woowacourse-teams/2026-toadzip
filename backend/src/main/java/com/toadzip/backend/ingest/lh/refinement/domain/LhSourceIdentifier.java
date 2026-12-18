package com.toadzip.backend.ingest.lh.refinement.domain;

import com.toadzip.backend.announcement.domain.SourceKey;
import java.util.Collection;

/**
 * LH 원천에서 만든 식별자 규칙이다. LH 원천 행은 LH 공고 원천 키 뒤에 종류와 순번을 붙인 "LH:{LH 공고}:{종류}:{순번}"을 쓴다.
 */
public final class LhSourceIdentifier {

    private LhSourceIdentifier() {
    }

    public static String source(String panId, String datasetType, Integer sourceOrder) {
        return rowPrefix(panId) + datasetType + ":" + sourceOrder;
    }

    public static boolean isLhSourceOfAny(String identifier, Collection<String> panIds) {
        return identifier != null && panIds.stream().anyMatch(panId -> identifier.startsWith(rowPrefix(panId)));
    }

    private static String rowPrefix(String panId) {
        return SourceKey.lh(panId).value() + ":";
    }
}
