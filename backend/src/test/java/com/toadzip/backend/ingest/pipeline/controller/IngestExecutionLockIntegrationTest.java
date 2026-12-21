package com.toadzip.backend.ingest.pipeline.controller;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.service.LhLeaseCatalogCollectionService;
import com.toadzip.backend.writeownership.repository.WriteOwnershipLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@IntegrationTest
class IngestExecutionLockIntegrationTest {

    @Autowired private WebApplicationContext context;
    private MockMvc mockMvc;

    @Autowired
    private WriteOwnershipLock executionLock;

    @Autowired
    private LhLeaseCatalogCollectionService collectionService;

    @BeforeEach
    void unfilteredMockMvc() {
        // 보안 필터를 빼고 컨트롤러만 확인한다. 필터 설정이 다른 컨텍스트를 새로 띄우지 않도록 공용 컨텍스트로 만든다.
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void 파이프라인이_실행_중이면_단건_재수집도_대상을_읽기_전에_거부한다() throws Exception {
        try (WriteOwnershipLock.Lease ignored = executionLock.tryAcquire().orElseThrow()) {
            mockMvc.perform(post("/api/admin/ingest/failure-reviews/refinement/1/retry").param("mode", "RECOLLECT"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INGEST_ALREADY_RUNNING"));
        }
    }

    @Test
    void 파이프라인이_실행_중이면_기존_개별_ingest_API도_거부한다() throws Exception {
        try (WriteOwnershipLock.Lease ignored = executionLock.tryAcquire().orElseThrow()) {
            mockMvc.perform(post("/api/admin/ingest/lh/lease-catalog"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INGEST_ALREADY_RUNNING"));
        }

        verifyNoInteractions(collectionService);
    }
}
