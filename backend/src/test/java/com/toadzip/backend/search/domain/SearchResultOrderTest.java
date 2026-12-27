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
    void 이름이_검색어로_시작하는_지역이_이름에_검색어를_품은_지역보다_앞선다() {
        var ranked = rankRegions("수원", region("3017011400", "대전광역시 서구 가수원동"),
                region("41111", "경기도 수원시 장안구"), region("41110", "경기도 수원시"));

        assertThat(ranked).containsExactly("41110", "41111", "3017011400");
    }

    @Test
    void 이름이_검색어로_시작하는_지역은_시도_시군구_읍면동_순이다() {
        var ranked = rankRegions("부산", region("1277036000", "전남광주통합특별시 장흥군 부산면"),
                region("26", "부산광역시 전체"), region("41999", "경기도 부산시"));

        assertThat(ranked).containsExactly("26", "41999", "1277036000");
    }

    @Test
    void 이름이_검색어로_시작하지_않는_지역도_시군구_읍면동_순이다() {
        var ranked = rankRegions("부산", region("2611010100", "부산광역시 중구 영주동"),
                region("26710", "부산광역시 기장군"), region("26110", "부산광역시 중구"));

        assertThat(ranked).containsExactly("26110", "26710", "2611010100");
    }

    @Test
    void 합쳐진_시도는_이름_가운데에_검색어가_있어도_앞선다() {
        var ranked = rankRegions("광주", region("41610", "경기도 광주시"), region("12", "전남광주통합특별시 전체"));

        assertThat(ranked).containsExactly("12", "41610");
    }

    @Test
    void 여러_단어로_찾으면_단어_순서와_관계없이_그_이름의_지역이_앞선다() {
        var regions = new SearchSourceItem[] {region("1114010100", "서울특별시 중구 무교동"),
                region("11140", "서울특별시 중구")};

        assertThat(rankRegions("서울 중구", regions)).containsExactly("11140", "1114010100");
        assertThat(rankRegions("중구 서울", regions)).containsExactly("11140", "1114010100");
    }

    @Test
    void 같은_단계의_지역은_지역_표시_순서로_둔다() {
        var order = Map.of("11140", "02", "26110", "01");

        var ranked = SearchResultOrder.rank(List.of(region("11140", "서울특별시 중구"), region("26110", "부산광역시 중구")),
                SearchMatch.from("중구"), order::get);

        assertThat(ranked).extracting(SearchSourceItem::id).containsExactly("26110", "11140");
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

    private static List<String> rankRegions(String query, SearchSourceItem... regions) {
        return SearchResultOrder.rank(List.of(regions), SearchMatch.from(query), CODE_ORDER).stream()
                .map(SearchSourceItem::id).toList();
    }

    private static SearchSourceItem region(String code, String title) {
        return new SearchSourceItem(SearchType.REGION, code, title, null, null, null, null, null, null, code, false);
    }

    private static SearchSourceItem announcement(String id, ApplicationStatus status, boolean past) {
        return new SearchSourceItem(SearchType.ANNOUNCEMENT, id, "서울 공고", null, null, null, null, null, status, null,
                past);
    }
}
