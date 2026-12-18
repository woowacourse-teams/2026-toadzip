package com.toadzip.backend.ingest.myhome.mapping.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.ingest.myhome.mapping.service.AnnouncementSupplyCandidateService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AnnouncementSupplyMatchingController.class)
@AutoConfigureMockMvc(addFilters = false)
class AnnouncementSupplyMatchingControllerTest {

    private static final String PATH = "/api/admin/ingest/announcement-supply-matches/complexes";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AnnouncementSupplyCandidateService candidates;

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void 비어_있는_검색어는_field가_있는_VALIDATION_FAILED를_반환한다(String query) throws Exception {
        mockMvc.perform(get(PATH).param("query", query))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("요청값이 올바르지 않습니다."))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("query"))
                .andExpect(jsonPath("$.errors[0].reason").value("단지 이름 또는 주소를 입력해 주세요."));

        verifyNoInteractions(candidates);
    }

    @Test
    void 검색어는_100자까지만_허용한다() throws Exception {
        when(candidates.complexes(any(), any())).thenReturn(List.of());

        mockMvc.perform(get(PATH).param("query", "가".repeat(100))).andExpect(status().isOk());
        mockMvc.perform(get(PATH).param("query", "가".repeat(101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("query"))
                .andExpect(jsonPath("$.errors[0].reason").value("단지 이름 또는 주소는 100자 이하여야 합니다."));

        verify(candidates).complexes("가".repeat(100), "");
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "1234-5", "1234567890123456789012345678901", "１２３"})
    void 숫자가_아니거나_30자를_넘는_PNU는_field가_있는_VALIDATION_FAILED를_반환한다(String pnu) throws Exception {
        mockMvc.perform(get(PATH).param("query", "서울").param("pnu", pnu))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("pnu"))
                .andExpect(jsonPath("$.errors[0].reason").value("PNU는 숫자 1~30자로 입력해 주세요."));

        verifyNoInteractions(candidates);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1", " 1111010100100010000 ", "123456789012345678901234567890"})
    void 비어_있거나_앞뒤_공백이_있는_숫자_PNU는_통과한다(String pnu) throws Exception {
        when(candidates.complexes(any(), any())).thenReturn(List.of());

        mockMvc.perform(get(PATH).param("query", "서울").param("pnu", pnu)).andExpect(status().isOk());

        verify(candidates).complexes("서울", pnu);
    }
}
