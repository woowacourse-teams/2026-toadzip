package com.toadzip.backend.ingest.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * 지원을 끝낸 마이홈 매핑·신규 단지 등록·위치정보 적재 API를 받는 핸들러가 앱 전체에 하나도 없는지 고정한다. 컨트롤러 일부만 띄우는
 * 테스트는 그 밖의 컨트롤러가 남아 있어도 404를 주므로, 등록된 요청 경로 전체에서 확인한다.
 */
@SpringBootTest(properties = "spring.main.web-application-type=servlet")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RemovedIngestApiMappingTest {

    /** 이 경로와 그 아래 경로는 받지 않는다. */
    private static final List<String> REMOVED_PREFIXES = List.of(
            "/api/admin/ingest/myhome/complex-mappings",
            "/api/admin/ingest/myhome/announcement-mappings",
            "/api/admin/ingest/myhome/initial-registration",
            "/api/admin/ingest/juso/location-summaries");

    /** 공급 매칭의 단지 후보 검색. PDF 보정이 쓰는 그 아래 주택형 후보 경로는 남는다. */
    private static final String REMOVED_COMPLEX_SEARCH = "/api/admin/ingest/announcement-supply-matches/complexes";

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    @Test
    void 지원을_끝낸_마이홈_매핑과_신규_단지_등록_경로를_받는_핸들러가_없다() {
        List<String> patterns = mappings.getHandlerMethods().keySet().stream()
                .flatMap(info -> info.getPatternValues().stream())
                .toList();

        assertThat(patterns).contains(REMOVED_COMPLEX_SEARCH + "/{complexId}/housing-types");
        assertThat(patterns).noneMatch(pattern -> REMOVED_PREFIXES.stream()
                .anyMatch(prefix -> pattern.equals(prefix) || pattern.startsWith(prefix + "/")));
        assertThat(patterns).doesNotContain(REMOVED_COMPLEX_SEARCH);
    }
}
