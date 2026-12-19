package com.toadzip.backend.search.domain;

import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.search.exception.InvalidSearchRequestException;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * 통합 검색 요청을 해석한 조건. 유형을 고르지 않으면 입력 중 미리보기나 20개씩 전체 검색을,
 * 유형을 고르면 그 유형만 저장소 순서대로 페이지를 나눠 찾는다.
 */
public record IntegratedSearchQuery(
        SearchMatch match,
        boolean preview,
        int page,
        int size,
        SearchType type,
        Set<RentalType> rentalTypes,
        Set<ApplicationStatus> applicationStatuses,
        Boolean hasActiveAnnouncement
) {
    private static final int PAGE_SIZE = 20;
    private static final int TYPE_PAGE_SIZE = 5;
    private static final int MAX_PAGE = 100;

    public static IntegratedSearchQuery of(String query, Boolean preview, Integer page, Integer size, SearchType type,
            List<RentalType> rentalTypes, List<ApplicationStatus> applicationStatuses, Boolean hasActiveAnnouncement) {
        SearchMatch match = match(query);
        boolean previewing = type == null && (preview == null || preview);
        int pageNumber = Objects.requireNonNullElse(page, 0);
        int pageSize = pageSize(type, size);
        return new IntegratedSearchQuery(match, previewing, pageNumber, pageSize, type, immutableSet(rentalTypes),
                immutableSet(applicationStatuses), hasActiveAnnouncement);
    }

    public boolean includes(SearchType requestedType) {
        return type == null || type == requestedType;
    }

    /** 저장소가 이번 페이지까지의 결과와 다음이 있는지 알 만큼만 가져온다. */
    public int fetchLimit() {
        if (preview) {
            return SearchPage.PREVIEW_TYPE_LIMIT + 1;
        }
        return (page + 1) * size + 1;
    }

    public int responseSize() {
        if (preview) {
            return SearchPage.PREVIEW_TOTAL_LIMIT;
        }
        return size;
    }

    /** 전체 건수는 유형을 골랐고 실패한 검색이 없을 때만 알린다. */
    public boolean reportsTotalCount(boolean anyFailure) {
        return type != null && !anyFailure;
    }

    /** 공고·단지만 찾을 때는 저장소 순서를 그대로 두고 페이지를 나눈다. 저장소가 결과를 앞에서부터 늘려 가져오기 때문이다. */
    public List<SearchSourceItem> rank(List<SearchSourceItem> results, UnaryOperator<String> regionOrderKey) {
        if (type == SearchType.ANNOUNCEMENT || type == SearchType.COMPLEX) {
            return List.copyOf(results);
        }
        return SearchResultOrder.rank(results, match, regionOrderKey);
    }

    /** 유형별 검색의 마지막 허용 페이지(100)에서는 다음 페이지를 열지 않는다. */
    public SearchPage pageOf(List<SearchSourceItem> ranked) {
        if (preview) {
            return SearchPage.preview(ranked);
        }
        SearchPage result = SearchPage.slice(ranked, page, size);
        if (type != null && page == MAX_PAGE) {
            return result.withoutNext();
        }
        return result;
    }

    private static SearchMatch match(String query) {
        try {
            return SearchMatch.from(query);
        } catch (IllegalArgumentException exception) {
            throw new InvalidSearchRequestException(exception.getMessage());
        }
    }

    private static int pageSize(SearchType type, Integer size) {
        if (type != null) {
            return Objects.requireNonNullElse(size, TYPE_PAGE_SIZE);
        }
        if (size != null && size != PAGE_SIZE) {
            throw new InvalidSearchRequestException("전체 검색은 페이지당 20개를 제공합니다.");
        }
        return PAGE_SIZE;
    }

    private static <T> Set<T> immutableSet(List<T> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(values);
    }
}
