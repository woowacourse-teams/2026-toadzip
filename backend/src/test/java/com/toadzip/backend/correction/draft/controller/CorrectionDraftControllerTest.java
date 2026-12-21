package com.toadzip.backend.correction.draft.controller;

import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.correction.draft.exception.CorrectionDraftConflictException;
import com.toadzip.backend.correction.draft.service.CorrectionDraftService;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CorrectionDraftController.class)
@AutoConfigureMockMvc(addFilters = false)
class CorrectionDraftControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CorrectionDraftService service;

    @Test
    void 초안_충돌은_저장된_초안의_revision을_함께_응답한다() throws Exception {
        Instant updatedAt = Instant.parse("2026-12-19T00:00:00Z");
        doThrow(new CorrectionDraftConflictException(7L, updatedAt))
                .when(service).delete(1L, "admin", 3L);

        mockMvc.perform(delete("/api/admin/announcements/1/correction-draft")
                        .param("expectedRevision", "3")
                        .principal(() -> "admin"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_CORRECTION_DRAFT_CONFLICT"))
                .andExpect(jsonPath("$.currentRevision").value(7))
                .andExpect(jsonPath("$.currentUpdatedAt").exists())
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }
}
