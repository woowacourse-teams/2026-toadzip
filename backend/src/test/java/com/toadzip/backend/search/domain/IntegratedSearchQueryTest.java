package com.toadzip.backend.search.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.search.exception.InvalidSearchRequestException;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class IntegratedSearchQueryTest {

    @Test
    void 유형을_고르지_않으면_기본은_미리보기다() {
        var query = query(null, null, null, null);

        assertThat(query.preview()).isTrue();
        assertThat(query.fetchLimit()).isEqualTo(4);
        assertThat(query.responseSize()).isEqualTo(8);
    }

    @Test
    void 유형을_고르면_미리보기를_요청해도_페이지로_찾는다() {
        var query = query(true, null, null, SearchType.COMPLEX);

        assertThat(query.preview()).isFalse();
        assertThat(query.size()).isEqualTo(5);
        assertThat(query.page()).isZero();
    }

    @Test
    void 전체_검색은_페이지당_20개만_허용한다() {
        assertThat(query(false, 1, null, null).size()).isEqualTo(20);
        assertThat(query(false, 1, 20, null).size()).isEqualTo(20);
        assertThatThrownBy(() -> query(false, 1, 19, null))
                .isInstanceOf(InvalidSearchRequestException.class)
                .hasMessage("전체 검색은 페이지당 20개를 제공합니다.");
    }

    @Test
    void 페이지_검색은_이번_페이지까지와_다음_하나를_가져온다() {
        assertThat(query(null, 2, 7, SearchType.ANNOUNCEMENT).fetchLimit()).isEqualTo(22);
        assertThat(query(null, 2, 7, SearchType.ANNOUNCEMENT).responseSize()).isEqualTo(7);
    }

    @Test
    void 검색어_오류는_검색어_규칙의_문구로_거절한다() {
        assertThatThrownBy(() -> IntegratedSearchQuery.of("a", null, null, null, null, null, null, null))
                .isInstanceOf(InvalidSearchRequestException.class)
                .hasMessage("검색어는 공백 제외 2자 이상 50자 이하여야 한다.");
        assertThatThrownBy(() -> IntegratedSearchQuery.of(null, null, null, null, null, null, null, null))
                .isInstanceOf(InvalidSearchRequestException.class)
                .hasMessage("검색어가 필요하다.");
    }

    @Test
    void 전체_건수는_유형을_골랐고_실패가_없을_때만_알린다() {
        assertThat(query(null, null, null, SearchType.REGION).reportsTotalCount(false)).isTrue();
        assertThat(query(null, null, null, SearchType.REGION).reportsTotalCount(true)).isFalse();
        assertThat(query(false, null, null, null).reportsTotalCount(false)).isFalse();
    }

    @Test
    void 유형을_고르면_그_유형만_찾는다() {
        var typed = query(null, null, null, SearchType.COMPLEX);

        assertThat(typed.includes(SearchType.COMPLEX)).isTrue();
        assertThat(typed.includes(SearchType.ANNOUNCEMENT)).isFalse();
        assertThat(query(null, null, null, null).includes(SearchType.REGION)).isTrue();
    }

    @Test
    void 유형별_검색의_100페이지에서는_결과가_남아도_다음을_열지_않는다() {
        var ranked = items(SearchType.REGION, 102);

        assertThat(query(null, 100, 1, SearchType.REGION).pageOf(ranked).hasNext()).isFalse();
        assertThat(query(null, 99, 1, SearchType.REGION).pageOf(ranked).hasNext()).isTrue();
    }

    @Test
    void 전체_검색은_100페이지에서도_남은_결과가_있으면_다음이_있다() {
        var ranked = items(SearchType.REGION, 2_100);

        var page = query(false, 100, 20, null).pageOf(ranked);

        assertThat(page.hasNext()).isTrue();
        assertThat(page.items()).hasSize(20);
    }

    @Test
    void 공고만_찾을_때는_검색어와_맞지_않아도_저장소_순서를_그대로_둔다() {
        var results = List.of(item(SearchType.ANNOUNCEMENT, "2", "다른 공고"), item(SearchType.ANNOUNCEMENT, "1", "서울"));

        assertThat(query(null, null, null, SearchType.ANNOUNCEMENT).rank(results, code -> code))
                .containsExactlyElementsOf(results);
    }

    private static IntegratedSearchQuery query(Boolean preview, Integer page, Integer size, SearchType type) {
        return IntegratedSearchQuery.of("서울", preview, page, size, type, null, null, null);
    }

    private static List<SearchSourceItem> items(SearchType type, int count) {
        return IntStream.range(0, count).mapToObj(index -> item(type, Integer.toString(index), "서울 " + index))
                .toList();
    }

    static SearchSourceItem item(SearchType type, String id, String title) {
        return new SearchSourceItem(type, id, title, null, null, null, null, null, null, null, false);
    }
}
