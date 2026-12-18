package com.toadzip.backend.ingest.location.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(LocationSummaryImportController.class)
@AutoConfigureMockMvc(addFilters = false)
class LocationSummaryImportControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void 위치정보요약DB_적재는_지원_종료로_410을_반환한다() throws Exception {
        mockMvc.perform(multipart("/api/admin/ingest/juso/location-summaries")
                        .file(new MockMultipartFile("file", "202605.zip", "application/zip", new byte[] {1})))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("INGEST_OPERATION_RETIRED"))
                .andExpect(jsonPath("$.message").value("마이홈 단지 수집·신규 단지 등록과 위치정보 적재는 지원을 종료했습니다. 단지·주택형은 공고와 PDF 보정으로만 바뀝니다."));
    }
}
