package com.toadzip.backend.search.service;

import com.toadzip.backend.housing.domain.MapCoordinate;
import com.toadzip.backend.region.repository.RegionCoordinateRepository;
import com.toadzip.backend.region.repository.RegionDisplayOrder;
import com.toadzip.backend.region.repository.RegionSearchRepository;
import com.toadzip.backend.region.repository.RegionSearchResult;
import com.toadzip.backend.search.domain.IntegratedSearchQuery;
import com.toadzip.backend.search.domain.RegionKeywordMatch;
import com.toadzip.backend.search.domain.SearchMatch;
import com.toadzip.backend.search.domain.SearchPage;
import com.toadzip.backend.search.domain.SearchSourceItem;
import com.toadzip.backend.search.domain.SearchType;
import com.toadzip.backend.search.dto.request.IntegratedSearchRequest;
import com.toadzip.backend.search.dto.response.IntegratedSearchResponse;
import com.toadzip.backend.search.dto.response.SearchFailureResponse;
import com.toadzip.backend.search.dto.response.SearchResultItemResponse;
import com.toadzip.backend.search.exception.InvalidSearchRequestException;
import com.toadzip.backend.search.repository.IntegratedSearchCondition;
import com.toadzip.backend.search.repository.InternalSearchRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class IntegratedSearchService {

    private static final Logger log = LoggerFactory.getLogger(IntegratedSearchService.class);
    private static final ZoneId SEOUL_ZONE = ZoneId.of("Asia/Seoul");

    private final InternalSearchRepository internalSearchRepository;
    private final RegionSearchRepository regionSearchRepository;
    private final RegionCoordinateRepository regionCoordinateRepository;
    private final Clock clock;

    public IntegratedSearchService(
            InternalSearchRepository internalSearchRepository,
            RegionSearchRepository regionSearchRepository,
            RegionCoordinateRepository regionCoordinateRepository,
            Clock clock
    ) {
        this.internalSearchRepository = internalSearchRepository;
        this.regionSearchRepository = regionSearchRepository;
        this.regionCoordinateRepository = regionCoordinateRepository;
        this.clock = clock;
    }

    public IntegratedSearchResponse search(IntegratedSearchRequest request) {
        IntegratedSearchQuery query = query(request);
        IntegratedSearchCondition condition = new IntegratedSearchCondition(
                query.match(),
                query.rentalTypes(),
                query.applicationStatuses(),
                query.hasActiveAnnouncement(),
                LocalDate.ofInstant(clock.instant(), SEOUL_ZONE)
        );
        List<SearchFailureResponse> failures = new ArrayList<>();
        List<SearchSourceItem> results = new ArrayList<>();
        if (query.includes(SearchType.ANNOUNCEMENT)) {
            addAnnouncements(results, failures, condition, query.fetchLimit());
        }
        if (query.includes(SearchType.COMPLEX)) {
            addComplexes(results, failures, condition, query.fetchLimit());
        }
        if (query.includes(SearchType.REGION)) {
            addRegions(results, failures, query.match());
        }

        List<SearchSourceItem> ranked = query.rank(results, RegionDisplayOrder::key);
        SearchPage page = query.pageOf(ranked);
        return new IntegratedSearchResponse(
                query.match().normalizedQuery(),
                itemsOfType(page, SearchType.ANNOUNCEMENT),
                itemsOfType(page, SearchType.COMPLEX),
                regionItems(page, failures),
                failures,
                query.page(),
                query.responseSize(),
                page.hasNext(),
                totalCount(query, condition, ranked, failures)
        );
    }

    private IntegratedSearchQuery query(IntegratedSearchRequest request) {
        if (request == null) {
            throw new InvalidSearchRequestException("검색 요청이 필요합니다.");
        }
        return IntegratedSearchQuery.of(request.query(), request.preview(), request.page(), request.size(),
                request.type(), request.rentalTypes(), request.applicationStatuses(), request.hasActiveAnnouncement());
    }

    private Long totalCount(
            IntegratedSearchQuery query,
            IntegratedSearchCondition condition,
            List<SearchSourceItem> ranked,
            List<SearchFailureResponse> failures
    ) {
        if (!query.reportsTotalCount(!failures.isEmpty())) {
            return null;
        }
        try {
            return switch (query.type()) {
                case ANNOUNCEMENT -> internalSearchRepository.countAnnouncements(condition);
                case COMPLEX -> internalSearchRepository.countComplexes(condition);
                case REGION -> (long) ranked.size();
            };
        } catch (RuntimeException exception) {
            log.error("{} 검색 건수 집계에 실패했습니다.", query.type(), exception);
            return null;
        }
    }

    private void addAnnouncements(
            List<SearchSourceItem> results,
            List<SearchFailureResponse> failures,
            IntegratedSearchCondition condition,
            int limit
    ) {
        try {
            results.addAll(internalSearchRepository.findAnnouncements(condition, limit));
        } catch (RuntimeException exception) {
            log.error("공고 통합 검색에 실패했습니다.", exception);
            failures.add(failure(SearchType.ANNOUNCEMENT));
        }
    }

    private void addComplexes(
            List<SearchSourceItem> results,
            List<SearchFailureResponse> failures,
            IntegratedSearchCondition condition,
            int limit
    ) {
        try {
            results.addAll(internalSearchRepository.findComplexes(condition, limit));
        } catch (RuntimeException exception) {
            log.error("단지 통합 검색에 실패했습니다.", exception);
            failures.add(failure(SearchType.COMPLEX));
        }
    }

    private void addRegions(
            List<SearchSourceItem> results,
            List<SearchFailureResponse> failures,
            SearchMatch match
    ) {
        try {
            List<SearchSourceItem> regions = matchingRegions(match);
            results.addAll(regions);
        } catch (RuntimeException exception) {
            log.error("지역 통합 검색에 실패했습니다.", exception);
            failures.add(failure(SearchType.REGION));
        }
    }

    private List<SearchSourceItem> matchingRegions(SearchMatch match) {
        List<List<RegionSearchResult>> matchesByToken = new ArrayList<>();
        for (String token : match.withOfficialProvinceNames().tokens()) {
            matchesByToken.add(regionSearchRepository.findByKeyword(token));
        }
        return RegionKeywordMatch.matchingAllTokens(matchesByToken, RegionSearchResult::regionCode).stream()
                .map(this::regionSource)
                .toList();
    }

    private SearchSourceItem regionSource(RegionSearchResult region) {
        Optional<MapCoordinate> coordinate = Optional.empty();
        if (!RegionKeywordMatch.isNeighborhood(region.regionCode())) {
            coordinate = regionCoordinateRepository.findByRegionCode(region.regionCode());
        }
        return new SearchSourceItem(
                SearchType.REGION,
                region.regionCode(),
                region.displayName(),
                region.provinceName(),
                region.displayName(),
                coordinate.map(point -> point.latitude()).orElse(null),
                coordinate.map(point -> point.longitude()).orElse(null),
                null,
                null,
                region.regionCode(),
                false
        );
    }

    private SearchFailureResponse failure(SearchType type) {
        return new SearchFailureResponse(type, type.failureMessage());
    }

    private SearchResultItemResponse response(SearchSourceItem item) {
        return new SearchResultItemResponse(
                item.type(),
                item.id(),
                item.title(),
                item.subtitle(),
                item.latitude(),
                item.longitude(),
                item.publishedAt(),
                item.applicationStatus(),
                item.regionCode(),
                item.pastAnnouncement()
        );
    }

    private List<SearchResultItemResponse> itemsOfType(SearchPage page, SearchType type) {
        return page.itemsOf(type).stream().map(this::response).toList();
    }

    private List<SearchResultItemResponse> regionItems(SearchPage page, List<SearchFailureResponse> failures) {
        return itemsOfType(page, SearchType.REGION).stream().map(item -> locateNeighborhood(item, failures)).toList();
    }

    private SearchResultItemResponse locateNeighborhood(SearchResultItemResponse item,
            List<SearchFailureResponse> failures) {
        if (item.regionCode() == null || !RegionKeywordMatch.isNeighborhood(item.regionCode())) {
            return item;
        }
        try {
            return regionCoordinateRepository.findByRegionCode(item.regionCode()).map(point ->
                    new SearchResultItemResponse(item.type(), item.id(), item.title(), item.subtitle(),
                            point.latitude(), point.longitude(), item.publishedAt(), item.applicationStatus(),
                            item.regionCode(), item.pastAnnouncement())).orElse(item);
        } catch (RuntimeException exception) {
            log.error("읍면동 검색 좌표 조회에 실패했습니다: {}", item.regionCode(), exception);
            if (failures.stream().noneMatch(value -> value.type() == SearchType.REGION)) {
                failures.add(new SearchFailureResponse(SearchType.REGION, "지역 위치 정보를 불러오지 못했습니다."));
            }
            return item;
        }
    }
}
