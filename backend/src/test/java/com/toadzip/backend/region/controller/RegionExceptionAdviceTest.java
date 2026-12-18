package com.toadzip.backend.region.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

import com.toadzip.backend.region.exception.InvalidRegionCodeException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class RegionExceptionAdviceTest {

    private final RegionExceptionAdvice advice = new RegionExceptionAdvice();

    @Test
    void 유효하지_않은_지역코드는_고정된_오류_계약으로_변환한다() {
        var response = advice.handleInvalidRegionCode(
                new InvalidRegionCodeException(),
                new MockHttpServletRequest()
        );

        assertThat(response.getStatusCode()).isEqualTo(BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("INVALID_REGION_CODE");
        assertThat(response.getBody().message()).isEqualTo("지역 코드를 확인해 주세요.");
        assertThat(response.getBody().traceId()).isNotBlank();
    }
}
