package com.toadzip.backend.search.domain;

import static com.toadzip.backend.search.domain.IntegratedSearchQueryTest.item;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SearchPageTest {

    @Test
    void 미리보기는_유형마다_3개까지만_담는다() {
        var ranked = List.of(item(SearchType.ANNOUNCEMENT, "1", "a"), item(SearchType.ANNOUNCEMENT, "2", "b"),
                item(SearchType.ANNOUNCEMENT, "3", "c"), item(SearchType.ANNOUNCEMENT, "4", "d"),
                item(SearchType.COMPLEX, "1", "e"));

        var page = SearchPage.preview(ranked);

        assertThat(page.items()).extracting(SearchSourceItem::title).containsExactly("a", "b", "c", "e");
        assertThat(page.hasNext()).isTrue();
    }

    @Test
    void 미리보기는_모두_8개까지만_담고_남은_결과가_있으면_다음이_있다() {
        List<SearchSourceItem> ranked = new ArrayList<>();
        for (SearchType type : SearchType.values()) {
            for (int index = 0; index < 3; index++) {
                ranked.add(item(type, type + "-" + index, type + "-" + index));
            }
        }

        var page = SearchPage.preview(ranked);

        assertThat(page.items()).hasSize(8);
        assertThat(page.items().getLast().id()).isEqualTo("REGION-1");
        assertThat(page.hasNext()).isTrue();
    }

    @Test
    void 미리보기에_모두_담기면_다음이_없다() {
        var ranked = List.of(item(SearchType.ANNOUNCEMENT, "1", "a"), item(SearchType.REGION, "11", "b"));

        assertThat(SearchPage.preview(ranked).hasNext()).isFalse();
    }

    @Test
    void 페이지는_결과_끝을_넘으면_비고_다음이_없다() {
        var ranked = List.of(item(SearchType.REGION, "1", "a"), item(SearchType.REGION, "2", "b"),
                item(SearchType.REGION, "3", "c"));

        assertThat(SearchPage.slice(ranked, 1, 2).items()).extracting(SearchSourceItem::id).containsExactly("3");
        assertThat(SearchPage.slice(ranked, 1, 2).hasNext()).isFalse();
        assertThat(SearchPage.slice(ranked, 0, 2).hasNext()).isTrue();
        assertThat(SearchPage.slice(ranked, 5, 2).items()).isEmpty();
    }
}
