package com.toadzip.backend.ingest.controller;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.ingest.lh.collection.announcementcatalog.service.LhAnnouncementCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.controller.LhAnnouncementCollectionController;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementExternalCollectionService;
import com.toadzip.backend.ingest.myhome.mapping.controller.AnnouncementSupplyMatchingController;
import com.toadzip.backend.ingest.myhome.mapping.service.AnnouncementSupplyCandidateService;
import com.toadzip.backend.ingest.pipeline.controller.DataPipelineController;
import com.toadzip.backend.ingest.pipeline.service.DataPipelineExecutionQueryService;
import com.toadzip.backend.ingest.pipeline.service.DataPipelineExecutionService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest({DataPipelineController.class, LhAnnouncementCollectionController.class,
        AnnouncementSupplyMatchingController.class})
@AutoConfigureMockMvc(addFilters = false)
class RemovedIngestApiControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DataPipelineExecutionService executionService;

    @MockitoBean
    private DataPipelineExecutionQueryService executionQuery;

    @MockitoBean
    private AnnouncementSupplyCandidateService candidates;

    @MockitoBean
    private LhAnnouncementExternalCollectionService lhCollectionService;

    @MockitoBean
    private LhAnnouncementCatalogCollectionService lhCatalogCollectionService;

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/admin/ingest/lh/announcements/supplies",
            "/api/admin/ingest/myhome/complex-mappings/failures",
            "/api/admin/ingest/myhome/complex-mappings/failures/page",
            "/api/admin/ingest/myhome/complex-mappings/failures/history",
            "/api/admin/ingest/myhome/announcement-mappings/failures",
            "/api/admin/ingest/myhome/announcement-mappings/failures/page",
            "/api/admin/ingest/myhome/announcement-mappings/failures/history",
            "/api/admin/ingest/myhome/initial-registration",
            "/api/admin/ingest/myhome/initial-registration/targets",
            "/api/admin/ingest/announcement-supply-matches/complexes",
            "/api/admin/ingest/lh/announcement-enrichments/failures",
            "/api/admin/ingest/lh/announcement-enrichments/failures/page",
            "/api/admin/ingest/announcement-supply-matches/21026",
            "/api/admin/ingest/announcement-supply-matches/21026/lh-links"
    })
    void 삭제한_조회_API는_제공하지_않는다(String path) throws Exception {
        mockMvc.perform(get(path)).andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @CsvSource({
            "/api/admin/ingest/myhome/announcement-mappings, 404",
            "/api/admin/ingest/lh/announcement-enrichments, 404",
            "/api/admin/ingest/pipelines/announcement-registration/url, 404",
            "/api/admin/ingest/announcement-supply-matches/21026/refine, 404",
            "/api/admin/ingest/announcement-supply-matches/21026/rerun, 404",
            "/api/admin/ingest/announcement-supply-matches/21026/release, 404",
            "/api/admin/ingest/announcement-supply-matches/21026/exclusion, 404",
            "/api/admin/ingest/announcement-supply-matches/21026/split, 404",
            "/api/admin/ingest/announcement-supply-matches/21026/lh-links, 404",
            "/api/admin/ingest/lh/announcements/supplies, 404",
            "/api/admin/ingest/lh/announcements/supplies/21026/verified-replacement, 404",
            "/api/admin/ingest/announcement-supply-matches/21026/lh-links/release, 404"
    })
    void 지원을_종료한_마이홈_공고_정제와_그_보정_API는_제공하지_않는다(String path, int expected) throws Exception {
        mockMvc.perform(post(path)).andExpect(status().is(expected));

        verifyNoInteractions(executionService, candidates, lhCollectionService);
    }

    @ParameterizedTest
    @CsvSource({
            "POST, /api/admin/ingest/myhome/complexes",
            "POST, /api/admin/ingest/myhome/complex-mappings",
            "POST, /api/admin/ingest/myhome/initial-registration",
            "POST, /api/admin/ingest/juso/location-summaries",
            "GET, /api/admin/ingest/myhome/complex-merges/candidates",
            "POST, /api/admin/ingest/myhome/complex-merges/preview",
            "POST, /api/admin/ingest/myhome/complex-merges",
            "GET, /api/admin/ingest/myhome/complex-merges/00000000-0000-0000-0000-000000000001",
            "POST, /api/admin/ingest/myhome/complex-merges/00000000-0000-0000-0000-000000000001/revert"
    })
    void 지원을_종료한_마이홈_단지_수집_정제_신규_등록과_단지_합치기_API는_제공하지_않는다(String method, String path) throws Exception {
        mockMvc.perform(request(HttpMethod.valueOf(method), path)).andExpect(status().isNotFound());

        verifyNoInteractions(executionService);
    }
}
