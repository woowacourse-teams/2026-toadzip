package com.toadzip.backend.search.domain;

import java.util.Comparator;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * 유형을 섞어 보여 줄 때의 순서: 일치도 → 유형 → 공고 단계 → 지역 이름과 단계 → 지역 표시 순서 → 제목 → ID.
 * 검색어와 맞지 않는 결과는 뺀다.
 */
final class SearchResultOrder {

    private SearchResultOrder() {
    }

    static List<SearchSourceItem> rank(List<SearchSourceItem> results, SearchMatch match,
            UnaryOperator<String> regionOrderKey) {
        return results.stream()
                .filter(item -> item.matches(match))
                .map(item -> new RankedItem(item, item.rank(match), item.regionPrecedence(match)))
                .sorted(order(regionOrderKey))
                .map(RankedItem::source)
                .toList();
    }

    private static Comparator<RankedItem> order(UnaryOperator<String> regionOrderKey) {
        return Comparator.comparingInt(RankedItem::rank)
                .thenComparingInt(item -> item.source().type().ordinal())
                .thenComparingInt(item -> item.source().announcementPhase())
                .thenComparingInt(RankedItem::regionPrecedence)
                .thenComparing(item -> item.source().regionOrder(regionOrderKey))
                .thenComparing(item -> item.source().title())
                .thenComparing(item -> item.source().id());
    }

    private record RankedItem(SearchSourceItem source, int rank, int regionPrecedence) {
    }
}
