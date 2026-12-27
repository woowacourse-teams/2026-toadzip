package com.toadzip.backend.search.service;

import com.toadzip.backend.search.domain.LocationSearchType;
import com.toadzip.backend.search.domain.SearchMatch;
import com.toadzip.backend.search.domain.SubwayStation;
import com.toadzip.backend.search.dto.request.LocationSearchRequest;
import com.toadzip.backend.search.dto.response.LocationSearchItemResponse;
import com.toadzip.backend.search.dto.response.LocationSearchResponse;
import com.toadzip.backend.search.exception.InvalidSearchRequestException;
import com.toadzip.backend.search.repository.LocationSearchItem;
import com.toadzip.backend.search.repository.LocationSearchPage;
import com.toadzip.backend.search.repository.NaverLocationSearchRepository;
import com.toadzip.backend.search.repository.SubwayStationCatalog;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

@Service
public class LocationSearchService {

    private final NaverLocationSearchRepository regionRepository;
    private final SubwayStationCatalog stationCatalog;

    public LocationSearchService(NaverLocationSearchRepository regionRepository, SubwayStationCatalog stationCatalog) {
        this.regionRepository = regionRepository;
        this.stationCatalog = stationCatalog;
    }

    public LocationSearchResponse search(LocationSearchRequest request) {
        SearchMatch match = match(request.query());
        int page = Objects.requireNonNullElse(request.page(), 0);
        int size = Objects.requireNonNullElse(request.size(), 5);
        LocationSearchPage result = search(match, request.type(), page, size);
        return new LocationSearchResponse(result.items().stream().map(this::response).toList(),
                page, size, result.hasNext(), result.totalCount());
    }

    private LocationSearchPage search(SearchMatch match, LocationSearchType type, int page, int size) {
        if (type == LocationSearchType.SUBWAY_STATION) {
            return stations(match, page, size);
        }
        return regionRepository.searchRegions(match.normalizedQuery(), page, size);
    }

    private LocationSearchPage stations(SearchMatch match, int page, int size) {
        List<SubwayStation> found = stationCatalog.search(match);
        int start = Math.min(page * size, found.size());
        int end = Math.min(start + size, found.size());
        List<LocationSearchItem> items = found.subList(start, end).stream()
                .map(station -> new LocationSearchItem(LocationSearchType.SUBWAY_STATION, station.id(),
                        station.title(match), station.description(), station.coordinate()))
                .toList();
        return new LocationSearchPage(items, end < found.size(), (long) found.size());
    }

    private SearchMatch match(String query) {
        try {
            return SearchMatch.from(query);
        } catch (IllegalArgumentException exception) {
            throw new InvalidSearchRequestException(exception.getMessage());
        }
    }

    private LocationSearchItemResponse response(LocationSearchItem item) {
        return new LocationSearchItemResponse(item.type(), item.id(), item.title(), item.subtitle(),
                item.coordinate().latitude(), item.coordinate().longitude());
    }
}
