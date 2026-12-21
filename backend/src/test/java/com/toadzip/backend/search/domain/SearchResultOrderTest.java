package com.toadzip.backend.search.domain;

import static com.toadzip.backend.search.domain.IntegratedSearchQueryTest.item;
import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

class SearchResultOrderTest {
    private static final SearchMatch SEOUL = SearchMatch.from("서울");
    private static final UnaryOperator<String> CODE_ORDER = code -> code;

    @Test
    void 검색어와_맞지_않는_결과는_뺀다() {
        var ranked = SearchResultOrder.rank(List.of(item(SearchType.COMPLEX, "1", "부산 단지"),
                item(SearchType.COMPLEX, "2", "서울 단지")), SEOUL, CODE_ORDER);

        assertThat(ranked).extracting(SearchSourceItem::id).containsExactly("2");
    }

    @Test
    void 일치도가_같으면_공고_단지_지역_순이다() {
        var ranked = SearchResultOrder.rank(List.of(region("11", "서울 지역"), item(SearchType.COMPLEX, "1", "서울"),
                item(SearchType.ANNOUNCEMENT, "1", "서울")), SEOUL, CODE_ORDER);

        assertThat(ranked).extracting(SearchSourceItem::type)
                .containsExactly(SearchType.ANNOUNCEMENT, SearchType.COMPLEX, SearchType.REGION);
    }

    @Test
    void 정확히_일치하는_결과가_유형보다_앞선다() {
        var ranked = SearchResultOrder.rank(List.of(item(SearchType.ANNOUNCEMENT, "1", "서울 공고"),
                item(SearchType.COMPLEX, "1", "서울")), SEOUL, CODE_ORDER);

        assertThat(ranked).extracting(SearchSourceItem::type)
                .containsExactly(SearchType.COMPLEX, SearchType.ANNOUNCEMENT);
    }

    @Test
    void 지역은_일치도와_관계없이_같은_순위로_보고_지역_표시_순서로_둔다() {
        var order = Map.of("11", "02", "26", "01");

        var ranked = SearchResultOrder.rank(List.of(region("11", "서울"), region("26", "서울 아닌 서울지역")), SEOUL,
                order::get);

        assertThat(ranked).extracting(SearchSourceItem::id).containsExactly("26", "11");
    }

    @Test
    void 같은_순위의_공고는_진행_중_끝난_과거_순이다() {
        var ranked = SearchResultOrder.rank(List.of(announcement("past", ApplicationStatus.APPLYING, true),
                announcement("cancelled", ApplicationStatus.CANCELLED, false),
                announcement("closed", ApplicationStatus.CLOSED, false),
                announcement("unknown", null, false),
                announcement("conditional", ApplicationStatus.CONDITIONAL, false)),
                SEOUL, CODE_ORDER);

        assertThat(ranked).extracting(SearchSourceItem::id)
                .containsExactly("conditional", "unknown", "cancelled", "closed", "past");
    }

    @Test
    void 나머지가_같으면_제목_다음_ID_순이다() {
        var ranked = SearchResultOrder.rank(List.of(item(SearchType.COMPLEX, "2", "서울 나"),
                item(SearchType.COMPLEX, "3", "서울 가"), item(SearchType.COMPLEX, "1", "서울 가")), SEOUL, CODE_ORDER);

        assertThat(ranked).extracting(SearchSourceItem::id).containsExactly("1", "3", "2");
    }

    private static SearchSourceItem region(String code, String title) {
        return new SearchSourceItem(SearchType.REGION, code, title, null, null, null, null, null, null, code, false);
    }

    private static SearchSourceItem announcement(String id, ApplicationStatus status, boolean past) {
        return new SearchSourceItem(SearchType.ANNOUNCEMENT, id, "서울 공고", null, null, null, null, null, status, null,
                past);
    }
}
