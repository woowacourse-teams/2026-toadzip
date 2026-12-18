package com.toadzip.backend.ingest.myhome.mapping.controller;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

@WebMvcTest(MyHomeInitialRegistrationController.class)
@AutoConfigureMockMvc(addFilters = false)
class MyHomeInitialRegistrationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @ParameterizedTest
    @CsvSource({
            "GET, ''",
            "GET, /locations",
            "GET, /information",
            "GET, /failures",
            "POST, /register",
            "POST, /retry",
            "POST, /refresh",
            "POST, /information",
            "POST, /locations"
    })
    void 신규_단지_등록은_지원_종료로_410을_반환한다(String method, String path) throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.request(HttpMethod.valueOf(method),
                        "/api/admin/ingest/myhome/initial-registration" + path))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("INGEST_OPERATION_RETIRED"))
                .andExpect(jsonPath("$.message").value("마이홈 단지 수집·신규 단지 등록과 위치정보 적재는 지원을 종료했습니다. 단지·주택형은 공고와 PDF 보정으로만 바뀝니다."));
    }
}
