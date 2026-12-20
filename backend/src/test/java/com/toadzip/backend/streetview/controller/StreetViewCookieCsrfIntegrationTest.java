package com.toadzip.backend.streetview.controller;

import static com.toadzip.backend.streetview.StreetViewFixtures.complex;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.global.config.RealCsrfTokenRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@IntegrationTest
@Transactional
class StreetViewCookieCsrfIntegrationTest {
    @Autowired private ApplicationContext context;
    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcClient jdbc;
    @Autowired private ObjectMapper mapper;

    @BeforeEach
    void setUp() {
        // 다른 테스트의 csrf()가 감싼 저장소를 되돌려 실제 CSRF 쿠키 저장소로 검증한다.
        RealCsrfTokenRepository.restore(context);
    }

    @Test
    void 익명_클라이언트는_실제_CSRF_쿠키와_반환된_헤더로_보고한다() throws Exception {
        long complexId = complex(jdbc);
        var tokenResult = mockMvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
        var token = mapper.readTree(tokenResult.getResponse().getContentAsString());
        String body = """
                {"attemptId":"%s","complexId":%d,"policyRevision":42,"type":"STARTED",
                "phase":"DOCUMENT","reasonCode":null,"durationMs":0}
                """.formatted(UUID.randomUUID(), complexId);
        mockMvc.perform(post("/api/v1/street-view/events").contentType(MediaType.APPLICATION_JSON)
                        .cookie(tokenResult.getResponse().getCookie("XSRF-TOKEN"))
                        .header(token.get("headerName").asText(), token.get("token").asText()).content(body))
                .andExpect(status().isNoContent());
    }
}
