package com.toadzip.backend.search.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class LocationSearchUnavailableException extends BusinessException {

    public LocationSearchUnavailableException() {
        super(SearchErrorCode.LOCATION_SEARCH_UNAVAILABLE, "위치 검색을 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }
}
