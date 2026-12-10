package com.toadzip.backend.ingest.lh.collection.controller;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.collection.dto.ExternalDataCollectionReport;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.service.LhAnnouncementCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementExternalCollectionService;
import com.toadzip.backend.writeownership.exception.WriteOwnershipUnavailableException;
import com.toadzip.backend.ingest.pipeline.configuration.DataPipelineExecutionWebConfiguration;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@WebMvcTest(LhAnnouncementCollectionController.class)
@Import(LhAnnouncementCollectionControllerTest.LockWebConfiguration.class)
@AutoConfigureMockMvc(addFilters = false)
class LhAnnouncementCollectionControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LhAnnouncementExternalCollectionService collectionService;

    @MockitoBean
    private LhAnnouncementCatalogCollectionService catalogCollectionService;

    @MockitoBean
    private WriteOwnershipService ownershipService;

    @TestConfiguration
    static class LockWebConfiguration {
        @Bean
        WebMvcConfigurer executionLockConfigurer(WriteOwnershipService ownershipService) {
            return new DataPipelineExecutionWebConfiguration(ownershipService);
        }
    }

    @Test
    void LH_공고목록만_단독_수집한다() throws Exception {
        when(catalogCollectionService.collect())
                .thenReturn(new ExternalDataCollectionReport("lh-announcement-catalog", 212, 0, 1));

        mockMvc.perform(post("/api/admin/ingest/lh/announcements/catalog"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operation").value("lh-announcement-catalog"))
                .andExpect(jsonPath("$.storedRowCount").value(212))
                .andExpect(jsonPath("$.externalApiCallCount").value(1));
    }

    @Test
    void LH_공고목록_조회에_실패하면_502를_반환한다() throws Exception {
        when(catalogCollectionService.collect())
                .thenReturn(new ExternalDataCollectionReport("lh-announcement-catalog", 0, 1, 2));

        mockMvc.perform(post("/api/admin/ingest/lh/announcements/catalog"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.storedRowCount").value(0))
                .andExpect(jsonPath("$.failedRequestCount").value(1));
    }

    @Test
    void LH_상세_원본을_단독_수집한다() throws Exception {
        when(collectionService.collect(ExternalDataSource.LH_ANNOUNCEMENT_DETAIL))
                .thenReturn(new ExternalDataCollectionReport("lh-announcement-detail", 1, 0, 1));

        mockMvc.perform(post("/api/admin/ingest/lh/announcements/details"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operation").value("lh-announcement-detail"))
                .andExpect(jsonPath("$.storedRowCount").value(1));
    }

    @Test
    void LH_상세_수집의_중복_실행은_409를_반환한다() throws Exception {
        when(collectionService.collect(ExternalDataSource.LH_ANNOUNCEMENT_DETAIL))
                .thenThrow(new WriteOwnershipUnavailableException(
                        "lh-announcement-detail 수집이 이미 실행 중입니다."
                ));

        mockMvc.perform(post("/api/admin/ingest/lh/announcements/details"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INGEST_ALREADY_RUNNING"))
                .andExpect(jsonPath("$.message").value("lh-announcement-detail 수집이 이미 실행 중입니다."))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void LH_상세_수집이_실패하면_502와_수집_결과를_반환한다() throws Exception {
        when(collectionService.collect(ExternalDataSource.LH_ANNOUNCEMENT_DETAIL))
                .thenReturn(new ExternalDataCollectionReport("lh-announcement-detail", 2, 1, 4));

        mockMvc.perform(post("/api/admin/ingest/lh/announcements/details"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.storedRowCount").value(2))
                .andExpect(jsonPath("$.failedRequestCount").value(1));
    }

    @Test
    void 공고_한_건의_LH_상세_강제_갱신_API는_제공하지_않는다() throws Exception {
        mockMvc.perform(post("/api/admin/ingest/lh/announcements/details/2026000123/refresh"))
                .andExpect(status().isNotFound());

        verifyNoInteractions(collectionService);
    }
}
