package com.toadzip.backend.search.domain;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** 순서를 정한 검색 결과에서 이번에 보여 줄 부분과 다음 페이지가 있는지. */
public record SearchPage(List<SearchSourceItem> items, boolean hasNext) {
    static final int PREVIEW_TOTAL_LIMIT = 8;
    static final int PREVIEW_TYPE_LIMIT = 3;

    public SearchPage {
        items = List.copyOf(items);
    }

    /** 입력 중 미리보기: 유형마다 3개, 모두 8개까지. 보여 주지 못한 결과가 있으면 다음이 있다. */
    static SearchPage preview(List<SearchSourceItem> ranked) {
        Map<SearchType, Integer> counts = new EnumMap<>(SearchType.class);
        List<SearchSourceItem> items = new ArrayList<>();
        for (SearchSourceItem item : ranked) {
            int count = counts.getOrDefault(item.type(), 0);
            if (count >= PREVIEW_TYPE_LIMIT) {
                continue;
            }
            counts.put(item.type(), count + 1);
            items.add(item);
            if (items.size() == PREVIEW_TOTAL_LIMIT) {
                break;
            }
        }
        return new SearchPage(items, ranked.size() > items.size());
    }

    static SearchPage slice(List<SearchSourceItem> ranked, int page, int size) {
        int start = Math.min(page * size, ranked.size());
        int end = Math.min(start + size, ranked.size());
        return new SearchPage(ranked.subList(start, end), end < ranked.size());
    }

    SearchPage withoutNext() {
        return new SearchPage(items, false);
    }

    public List<SearchSourceItem> itemsOf(SearchType type) {
        return items.stream().filter(item -> item.type() == type).toList();
    }
}
