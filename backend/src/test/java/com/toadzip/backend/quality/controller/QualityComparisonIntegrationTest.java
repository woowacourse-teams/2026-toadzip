package com.toadzip.backend.quality.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.quality.domain.QualityResource;
import com.toadzip.backend.quality.repository.QualityComparisonRepository;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.HousingTypeFixtures;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.housing.repository.HousingTypeRepository;
import com.toadzip.backend.ingest.collection.fixture.LhSourceViews;
import com.toadzip.backend.ingest.collection.fixture.MyHomeSourceViews;
import com.toadzip.backend.ingest.collection.fixture.repository.LhLeaseCatalogSourceFixtures;
import com.toadzip.backend.ingest.collection.fixture.repository.MyHomeComplexSourceFixtures;
import com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementBoard;
import com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementSnapshot;
import com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementSource;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.domain.LhCatalogSourceSnapshot;
import com.toadzip.backend.ingest.myhome.collection.complex.domain.MyHomeComplexSourceSnapshot;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import com.toadzip.backend.ingest.source.dto.IngestSourceCategory;
import com.toadzip.backend.ingest.source.repository.IngestSourceQueryRepository;
import com.toadzip.backend.ingest.source.repository.IngestSourceRows;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@SpringBootTest(properties = "spring.main.web-application-type=servlet")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@Sql("/db/migration/V20261016_01__quality_comparison_workflow.sql")
class QualityComparisonIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private HousingComplexRepository complexes;
    @Autowired private HousingTypeRepository types;
    @Autowired private EntityManager entities;
    @Autowired private QualityComparisonRepository comparisons;
    @Autowired private MyHomeComplexSourceFixtures sourceRows;
    @Autowired private LhLeaseCatalogSourceFixtures catalogRows;
    @Autowired private IngestSourceQueryRepository rawSources;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private WriteOwnershipService ownership;

    @BeforeEach
    void lease() {
        when(ownership.acquire()).thenAnswer(invocation -> mock(
                WriteOwnershipService.Execution.class));
    }

    @Test
    void 단지_기본_비교_확인은_단지가_아닌_대상_경로에_없다() throws Exception {
        mvc.perform(post("/api/admin/quality/ANNOUNCEMENT/1/comparison/checks/legacy")
                        .with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void 주택형만_선택_수정하고_이후_오래된_요청은_거부한다() throws Exception {
        var type = type();
        long id = type.getHousingComplex().getId();
        String target = "type:" + type.getId();
        var before = detail(id, target);
        mvc.perform(put(root(id)).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                                "target", target, "snapshotToken", before.get("snapshotToken").asText(),
                                "values", Map.of("householdCount", 0), "evidenceNote", "주택형 전체 세대수 확인"))))
                .andExpect(status().isOk());
        entities.clear();
        assertThat(types.findById(type.getId()).orElseThrow().getTotalHouseholdCount()).isZero();
        assertThat(complexes.findById(id).orElseThrow().getTotalHouseholdCount()).isEqualTo(120);
        mvc.perform(put(root(id)).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                                "target", target, "snapshotToken", before.get("snapshotToken").asText(),
                                "values", Map.of("name", "오래된 수정"), "evidenceNote", "오래된 화면"))))
                .andExpect(status().isConflict());
        var history = mvc.perform(get("/api/admin/housing-complexes/" + id + "/changes")
                .with(user("admin").roles("ADMIN"))).andReturn().getResponse().getContentAsString();
        assertThat(history).contains("comparisonEvidence", "주택형 전체 세대수 확인", "type:");
    }

    @Test
    void 휴지통_단지는_비교하거나_고치지_않고_휴지통_오류로_응답한다() throws Exception {
        var type = type();
        var complex = type.getHousingComplex();
        long id = complex.getId();
        String target = "type:" + type.getId();
        var before = detail(id, target);
        complex.moveToTrash(Instant.parse("2026-12-01T00:00:00Z"));
        complexes.saveAndFlush(complex);

        mvc.perform(get(root(id)).param("target", target).with(user("admin").roles("ADMIN")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADMIN_DATA_TRASHED"));
        mvc.perform(put(root(id)).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                                "target", target, "snapshotToken", before.get("snapshotToken").asText(),
                                "values", Map.of("householdCount", 0), "evidenceNote", "휴지통 단지 수정"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADMIN_DATA_TRASHED"));
        entities.clear();
        assertThat(types.findById(type.getId()).orElseThrow().getTotalHouseholdCount()).isNull();
    }

    @Test
    void 다른_단지의_주택형과_잘못된_값을_거부한다() throws Exception {
        var first = type();
        var other = type();
        long id = first.getHousingComplex().getId();
        mvc.perform(get(root(id)).param("target", "type:" + other.getId())
                .with(user("admin").roles("ADMIN"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("이 단지에 속한 주택형을 선택해 주세요."));
        var before = detail(id, "type:" + first.getId());
        mvc.perform(put(root(id)).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                                "target", "type:" + first.getId(),
                                "snapshotToken", before.get("snapshotToken").asText(),
                                "values", Map.of("householdCount", -1), "evidenceNote", "음수 거부"))))
                .andExpect(status().isBadRequest());
        mvc.perform(put(root(id)).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                                "target", "type:" + first.getId(),
                                "snapshotToken", before.get("snapshotToken").asText(),
                                "values", Map.of("householdCount", "열 세대"), "evidenceNote", "형식 거부"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("수정값의 형식·단위를 확인해 주세요."));
    }

    @Test
    void 숫자나_대상_종류가_잘못된_요청은_500이_아니라_400으로_거부한다() throws Exception {
        var type = type();
        long id = type.getHousingComplex().getId();
        mvc.perform(get("/api/admin/quality/UNKNOWN/" + id + "/comparison").param("target", "basic")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(get("/api/admin/quality/COMPLEX/숫자아님/comparison").param("target", "basic")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(get(root(id)).param("target", "type:99999999999999999999")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 수정할_값이_비어_있으면_field가_있는_VALIDATION_FAILED로_거부한다() throws Exception {
        var type = type();
        long id = type.getHousingComplex().getId();
        var before = detail(id, "type:" + type.getId());
        mvc.perform(put(root(id)).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                                "target", "type:" + type.getId(),
                                "snapshotToken", before.get("snapshotToken").asText(),
                                "values", Map.of(), "evidenceNote", "빈 값 거부"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("values"))
                .andExpect(jsonPath("$.errors[0].reason").value("수정할 항목을 선택해 주세요."));
    }

    @Test
    void 권한_CSRF_근거와_원천의_분류를_검증한다() throws Exception {
        var type = type();
        long id = type.getHousingComplex().getId();
        mvc.perform(get(root(id))).andExpect(status().isUnauthorized());
        var snapshot = detail(id, "type:" + type.getId());
        var body = json.writeValueAsString(Map.of("target", "type:" + type.getId(),
                "snapshotToken", snapshot.get("snapshotToken").asText(), "category", "LH_ANNOUNCEMENT_DETAIL",
                "sourceKey", "wrong", "evidenceNote", "분류 검증"));
        mvc.perform(post(root(id) + "/sources").with(user("admin").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post(root(id) + "/sources").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
    }

    @Test
    void 확인한_뒤_원천_값이_바뀌면_오래된_화면의_수정을_거절한다() throws Exception {
        var type = type();
        long id = type.getHousingComplex().getId();
        String target = "type:" + type.getId();
        String key = source();
        var before = detail(id, target);
        var linked = json.readTree(mvc.perform(post(root(id) + "/sources").with(user("admin").roles("ADMIN"))
                .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                        "target", target, "snapshotToken", before.get("snapshotToken").asText(),
                        "category", "MYHOME_COMPLEX", "sourceKey", key, "evidenceNote", "주택형과 주소 확인"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");
        mvc.perform(post(root(id) + "/checks").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("target", target,
                        "snapshotToken", linked.get("snapshotToken").asText(), "evidenceNote", "원천 확인 기록"))))
                .andExpect(status().isOk());
        entities.createNativeQuery("UPDATE myhome_complex_source_rows SET hshld_co = 321").executeUpdate();
        mvc.perform(put(root(id)).with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("target", target,
                        "snapshotToken", linked.get("snapshotToken").asText(), "values", Map.of("name", "덮어쓰기"),
                        "evidenceNote", "오래된 원천으로 수정 시도")))).andExpect(status().isConflict());
        assertThat(types.findById(type.getId()).orElseThrow().getName()).isEqualTo("26A");
    }

    @Test
    void 오래된_스냅샷으로는_원천을_연결하거나_해제하지_않는다() throws Exception {
        var type = type();
        long id = type.getHousingComplex().getId();
        String target = "type:" + type.getId();
        String key = source();
        var before = detail(id, target);
        var linked = linkSource(id, target, before, key);
        String stale = linkBody(target, before, "MYHOME_COMPLEX", key);
        String message = "등록값 또는 DB 원천이 변경되었습니다. 입력을 보관하고 다시 조회하세요.";

        mvc.perform(post(root(id) + "/sources").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(stale))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ADMIN_DATA_STALE"))
                .andExpect(jsonPath("$.message").value(message));
        mvc.perform(delete(root(id) + "/sources").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(stale))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ADMIN_DATA_STALE"))
                .andExpect(jsonPath("$.message").value(message));

        assertThat(detail(id, target).get("snapshotToken")).isEqualTo(linked.get("snapshotToken"));
        assertThat(actions(id)).containsExactly("LINK_COMPARISON_SOURCE");
    }

    @Test
    void 오래된_단지_기본_비교로는_원천_확인을_기록하지_않는다() throws Exception {
        long id = type().getHousingComplex().getId();
        String basicPath = "/api/admin/housing-complexes/" + id + "/verification/comparison";
        var before = json.readTree(mvc.perform(get(basicPath).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");
        mvc.perform(post(basicPath + "/sources").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                        "snapshotToken", before.get("snapshotToken").asText(), "category", "MYHOME_COMPLEX",
                        "sourceKey", source(), "evidenceNote", "단지 원천 연결")))).andExpect(status().isOk());

        mvc.perform(post(root(id) + "/checks/legacy").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                                "target", "basic", "snapshotToken", before.get("snapshotToken").asText(),
                                "evidenceNote", "오래된 단지 비교 확인"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ADMIN_DATA_STALE"))
                .andExpect(jsonPath("$.message").value("단지 등록값 또는 원천이 변경되었습니다. 다시 비교해 주세요."));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_data_changes WHERE resource_type = 'COMPLEX' "
                + "AND resource_id = ? AND action = 'CHECK_COMPARISON_SOURCES'", Integer.class, id)).isZero();
    }

    @Test
    void 직접_연결한_원천만_해제하고_연결과_해제를_기록한다() throws Exception {
        var type = type();
        long id = type.getHousingComplex().getId();
        String target = "type:" + type.getId();
        String key = source();
        var linked = linkSource(id, target, detail(id, target), key);
        var unlinked = json.readTree(mvc.perform(delete(root(id) + "/sources").with(user("admin").roles("ADMIN"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(linkBody(target, linked, "MYHOME_COMPLEX", key)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");

        mvc.perform(delete(root(id) + "/sources").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(linkBody(target, unlinked, "MYHOME_COMPLEX", key)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ADMIN_DATA_CONFLICT"))
                .andExpect(jsonPath("$.message").value("직접 연결한 원천만 해제할 수 있습니다."));

        assertThat(unlinked.get("sources").findValuesAsString("sourceKey")).doesNotContain(key);
        assertThat(actions(id)).containsExactly("LINK_COMPARISON_SOURCE", "UNLINK_COMPARISON_SOURCE");
    }

    @Test
    void LH_카탈로그를_같은_내용으로_재수집하면_단지와_주택형의_연결과_확인_기록이_유지된다() throws Exception {
        var type = type();
        long id = type.getHousingComplex().getId();
        String target = "type:" + type.getId();
        catalogRow("카탈로그 연결 단지", "10000000");
        catalogRow("다른 카탈로그 단지", "20000000");
        String key = catalogKey();
        var before = detail(id, target);
        mvc.perform(post(root(id) + "/sources").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                        "target", target, "snapshotToken", before.get("snapshotToken").asText(),
                        "category", "LH_LEASE_CATALOG", "sourceKey", key, "evidenceNote", "주택형 원천 확인"))))
                .andExpect(status().isOk());
        String basicPath = "/api/admin/housing-complexes/" + id + "/verification/comparison";
        var basic = json.readTree(mvc.perform(get(basicPath).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");
        mvc.perform(post(basicPath + "/sources").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                        "snapshotToken", basic.get("snapshotToken").asText(), "category", "LH_LEASE_CATALOG",
                        "sourceKey", key, "evidenceNote", "단지 원천 확인")))).andExpect(status().isOk());
        var linked = detail(id, target);
        mvc.perform(post(root(id) + "/checks").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                        "target", target, "snapshotToken", linked.get("snapshotToken").asText(),
                        "evidenceNote", "재수집 전 원천 확인")))).andExpect(status().isOk());
        long previousId = linked.at("/sources/0/rows/0/id").asLong();

        // 실제 저장기처럼 전부 삭제·삽입하되 응답 순서와 수집 시각도 바꾼다.
        catalogRows.deleteAll();
        catalogRow("다른 카탈로그 단지", "20000000");
        catalogRow("카탈로그 연결 단지", "10000000");
        entities.createNativeQuery("UPDATE lh_lease_catalog_source_rows SET collected_at = CURRENT_TIMESTAMP")
                .executeUpdate();

        var recollected = detail(id, target);
        assertThat(catalogKey()).isEqualTo(key);
        assertThat(recollected.at("/sources/0/rows").size()).isEqualTo(1);
        assertThat(recollected.at("/sources/0/rows/0/id").asLong()).isNotEqualTo(previousId);
        var base = json.readTree(mvc.perform(get(basicPath).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");
        assertThat(base.at("/sources/0/data/raw/deposit_text").asText()).isEqualTo("10000000");

        entities.createNativeQuery("UPDATE lh_lease_catalog_source_rows SET deposit_text = '11000000' "
                + "WHERE complex_label = '카탈로그 연결 단지'").executeUpdate();
        assertThat(catalogKey()).isEqualTo(key);
        catalogRows.deleteAll();
        assertThat(detail(id, target).at("/sources/0/rows").isEmpty()).isTrue();
    }

    @Test
    void 기존_숫자키와_중복행의_연결을_이관하고_확인_근거와_다른_분류는_보존한다() throws Exception {
        var type = type();
        long id = type.getHousingComplex().getId();
        String target = "type:" + type.getId();
        var category = IngestSourceCategory.LH_LEASE_CATALOG;
        var resource = QualityResource.COMPLEX;
        long first = catalogRow("카탈로그 연결 단지", "10000000");
        long second = catalogRow("카탈로그 연결 단지", "20000000");
        var expected = new ArrayList<Map<String, Object>>();
        for (long rowId : List.of(first, second)) {
            String key = rawSources.findById(category, rowId).orElseThrow().sourceKey();
            assertThat(key).startsWith("lh-lease:");
            entities.createNativeQuery("""
                    INSERT INTO complex_comparison_links
                    (housing_complex_id, category, source_key, evidence_note, actor, linked_at)
                    VALUES (:id, 'LH_LEASE_CATALOG', :key, '기존 단지 근거', 'original-admin', CURRENT_TIMESTAMP)
                    """).setParameter("id", id).setParameter("key", Long.toString(rowId)).executeUpdate();
            comparisons.link(resource, id, target, category, Long.toString(rowId), "기존 주택형 근거", "original-admin");
            expected.add(Map.of("category", category.name(), "sourceKey", key,
                    "rows", json.readTree(comparisons.fingerprint(category, key))));
        }
        var legacy = json.valueToTree(expected).deepCopy();
        ((ObjectNode) legacy.get(0)).put("sourceKey", Long.toString(first));
        ((ObjectNode) legacy.get(1)).put("sourceKey", Long.toString(second));
        comparisons.check(resource, id, target, json.writeValueAsString(legacy), "{}", "기존 확인 근거", "original-admin");
        comparisons.link(resource, id, target,
                IngestSourceCategory.MYHOME_COMPLEX,
                Long.toString(first), "다른 분류", "original-admin");
        comparisons.link(resource, id, target, category, "9223372036854775807", "이미 소실된 원천", "original-admin");

        for (int run = 0; run < 2; run++) {
            jdbc.execute((ConnectionCallback<Void>) connection -> {
                ScriptUtils.executeSqlScript(connection,
                        new ClassPathResource(
                                "db/migration/V20261019_01__stable_lh_lease_comparison_keys.sql"));
                return null;
            });
        }

        var keys = expected.stream().map(item -> (String) item.get("sourceKey")).toList();
        assertThat(keys).doesNotHaveDuplicates();
        assertThat(jdbc.queryForList("SELECT source_key FROM complex_comparison_links WHERE housing_complex_id = ?",
                String.class, id)).containsExactlyInAnyOrderElementsOf(keys);
        var links = comparisons.links(resource, id, target);
        assertThat(links.stream().filter(link -> link.category() == category).map(link -> link.sourceKey()).toList())
                .containsExactlyInAnyOrder(keys.get(0), keys.get(1), "9223372036854775807");
        assertThat(links.stream().filter(link -> link.category()
                == IngestSourceCategory.MYHOME_COMPLEX).findFirst().orElseThrow()
                .sourceKey()).isEqualTo(Long.toString(first));
        assertThat(json.readTree(jdbc.queryForObject("SELECT evidence::text FROM admin_comparison_checks "
                + "WHERE resource_id = ? AND target = ?", String.class, id, target))).isEqualTo(json.valueToTree(expected));
        assertThat(jdbc.queryForObject("SELECT evidence_note || ':' || actor FROM admin_comparison_checks "
                + "WHERE resource_id = ? AND target = ?", String.class, id, target))
                .isEqualTo("기존 확인 근거:original-admin");
        catalogRows.deleteAll();
        catalogRow("카탈로그 연결 단지", "10000000");
        catalogRow("카탈로그 연결 단지", "20000000");
    }

    private long catalogRow(String name, String deposit) {
        var row = LhSourceViews.catalog(0, Instant.parse("2026-10-15T00:00:00Z"), new LhCatalogSourceSnapshot(
                "서울 중구", "행복주택", name, "120", "26.12", "10", deposit, "100000"));
        return catalogRows.save(row).getId();
    }

    private String catalogKey() throws Exception {
        var response = mvc.perform(get("/api/admin/ingest/sources").param("category", "LH_LEASE_CATALOG")
                .param("keyword", "카탈로그 연결 단지").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).at("/data/items/0/sourceKey").asText();
    }

    @Test
    void 공고의_수집_실행과_누락_횟수만_바뀌면_원천값_변경으로_보지_않는다() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        for (UUID record : List.of(first, second)) {
            entities.createNativeQuery("""
                    INSERT INTO source_collection_records
                    (id, version, source, started_at, finished_at, status, stored_row_count)
                    VALUES (:id, 0, 'MYHOME_ANNOUNCEMENT', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'SUCCESS', 1)
                    """).setParameter("id", record).executeUpdate();
        }
        entities.createNativeQuery("""
                INSERT INTO myhome_announcement_source_bundles(version, pblanc_id, last_collection_record_id)
                VALUES (0, 'quality-metadata-test', :record)
                """).setParameter("record", first).executeUpdate();
        entities.createNativeQuery("""
                INSERT INTO myhome_announcement_source_rows
                (source_id, collection_record_id, source_order, pblanc_id, house_sn, pblanc_nm,
                active, consecutive_miss_count)
                SELECT id, :record, 0, pblanc_id, 1, '동일 공고', true, 0
                FROM myhome_announcement_source_bundles WHERE pblanc_id = 'quality-metadata-test'
                """).setParameter("record", first).executeUpdate();
        String query = "SELECT raw::text FROM ("
                + IngestSourceRows.NORMALIZED_ROWS
                + ") sources WHERE category = 'MYHOME_ANNOUNCEMENT' AND raw ->> 'pblanc_id' = 'quality-metadata-test'";
        Object before = entities.createNativeQuery(query).getSingleResult();
        String key = "21:quality-metadata-test1:1";
        var category = IngestSourceCategory.MYHOME_ANNOUNCEMENT;
        var checked = json.readTree(comparisons.fingerprint(category, key));
        assertThat(checked.size()).isEqualTo(1);
        assertThat(checked.get(0)).isEqualTo(json.readTree((String) before));
        entities.createNativeQuery("""
                UPDATE myhome_announcement_source_rows SET collection_record_id = :record,
                collected_at = CURRENT_TIMESTAMP, last_seen_run_id = 'next-run', consecutive_miss_count = 1
                WHERE pblanc_id = 'quality-metadata-test'
                """).setParameter("record", second).executeUpdate();
        assertThat(entities.createNativeQuery(query).getSingleResult()).isEqualTo(before);
        assertThat(json.readTree(comparisons.fingerprint(category, key))).isEqualTo(checked);
        entities.createNativeQuery("""
                UPDATE myhome_announcement_source_rows SET active = false WHERE pblanc_id = 'quality-metadata-test'
                """).executeUpdate();
        assertThat(entities.createNativeQuery(query).getSingleResult()).isNotEqualTo(before);
    }

    @Test
    void 공고_기본정보는_비교_화면에서_고치고_공급대상_칸은_보기만_한다() throws Exception {
        long complexId = type().getHousingComplex().getId();
        String request = """
                {"housingComplexId":%d,"name":"비교 공고","rentalType":"HAPPY_HOUSING",
                "recruitmentType":"NEW","agencyCode":"LH","postedDate":"2026-09-01",
                "applicationStartDate":"2026-09-10","applicationEndDate":"2026-09-20",
                "winnerAnnouncementDate":"2026-10-01","originalUrl":"https://example.com/notice",
                "receptionPlaces": [{"name":"LH","method":"ONLINE","contact":"1600-1004"}],
                "supplyRow":{"sourceComplexName":"비교 단지","sourceHousingTypeName":"26A",
                "supplyPnu":"1114010300100010000","supplyCategory":"NEW_SUPPLY","totalSupplyHouseholdCount":5}}
                """.formatted(complexId);
        long id = json.readTree(mvc.perform(post("/api/admin/announcements").with(user("admin").roles("ADMIN"))
                .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .at("/data/announcementId").asLong();
        String path = "/api/admin/quality/ANNOUNCEMENT/" + id + "/comparison";
        var first = json.readTree(mvc.perform(get(path).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");
        mvc.perform(put(path).with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("target", "basic",
                        "snapshotToken", first.get("snapshotToken").asText(),
                        "values", Map.of("name", "원문 확인 공고"), "evidenceNote", "공식 공고명 확인"))))
                .andExpect(status().isOk());
        // 공급정보 비교 단위는 공급표 칸(cell:{id})이다. 고치기는 공급 보정 작업대에서 한다.
        var cell = first.at("/detail/supplySheet/cells/0");
        String target = cell.get("key").asText();
        assertThat(target).isEqualTo("cell:" + cell.get("id").asLong());
        var before = json.readTree(mvc.perform(get(path).param("target", target).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");
        mvc.perform(put(path).with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("target", target,
                        "snapshotToken", before.get("snapshotToken").asText(), "values",
                        Map.of("rentalDeposit", "999999999999999999"), "evidenceNote", "해당 공급대상 원 단위 확인"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("공급정보는 공급 보정 작업대에서 고쳐 주세요."));
        var after = json.readTree(mvc.perform(get(path).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");
        assertThat(after.at("/detail/supplySheet")).isEqualTo(first.at("/detail/supplySheet"));
        // 옛 공급대상 단위(target:{id})는 이 공고의 비교 단위가 아니다.
        mvc.perform(get(path).param("target", "target:" + cell.get("id").asLong()).with(user("admin").roles("ADMIN")))
                .andExpect(status().isBadRequest());
        assertThat(complexes.findById(complexId).orElseThrow().getTotalHouseholdCount()).isEqualTo(120);
    }

    @Test
    void GH_공고의_비교_화면에는_공고_식별자가_같은_GH_원천이_자동으로_붙는다() throws Exception {
        LocalDate posted = LocalDate.of(2026, 11, 2);
        String url = "https://example.com/gh/900020";
        entities.persist(GhAnnouncementSource.from(new GhAnnouncementSnapshot(GhAnnouncementBoard.RENTAL_HOUSE,
                "900020", "01", "GH 비교 공고", "국민임대", "남양주시", posted, null, "접수중", url,
                "https://example.com/gh/list", null, null, null, null, null), Instant.parse("2026-11-02T00:00:00Z")));
        var announcement = AnnouncementFixture.unconfirmed("GH:900020", "GH 비교 공고", AgencyCode.GH, posted, url);
        entities.persist(announcement);
        entities.flush();

        var sources = json.readTree(mvc.perform(get("/api/admin/quality/ANNOUNCEMENT/" + announcement.getId()
                        + "/comparison").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data/sources");

        assertThat(sources.size()).isOne();
        assertThat(sources.at("/0/category").asText()).isEqualTo("GH_ANNOUNCEMENT");
        assertThat(sources.at("/0/sourceKey").asText()).isEqualTo("GH:900020");
        assertThat(sources.at("/0/automatic").asBoolean()).isTrue();
        assertThat(sources.at("/0/rows/0/raw/title").asText()).isEqualTo("GH 비교 공고");
    }

    private String source() throws Exception {
        var source = MyHomeSourceViews.complex(
                new MyHomeComplexSourceSnapshot(
                        991421L, "한국토지주택공사", "11", "서울", "11140", "중구", "검토 원천 421",
                        "서울특별시 중구 세종대로 110", "1114010300100010000", "20200101", 120, "행복주택", "26A",
                        new BigDecimal("26.1234"), null, "아파트", "지역난방", "계단식", "미설치", 0,
                        null, null, null));
        source = MyHomeSourceViews.collectedAt(source, Instant.parse("2026-10-15T00:00:00Z"));
        sourceRows.save(source);
        String response = mvc.perform(get("/api/admin/ingest/sources").param("category", "MYHOME_COMPLEX")
                .param("keyword", "검토 원천 421").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).at("/data/items/0/sourceKey").asText();
    }

    private JsonNode linkSource(long id, String target, JsonNode snapshot, String key) throws Exception {
        return json.readTree(mvc.perform(post(root(id) + "/sources").with(user("admin").roles("ADMIN"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(linkBody(target, snapshot, "MYHOME_COMPLEX", key)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");
    }

    private String linkBody(String target, JsonNode snapshot, String category, String key) {
        return json.writeValueAsString(Map.of("target", target, "snapshotToken",
                snapshot.get("snapshotToken").asText(), "category", category, "sourceKey", key,
                "evidenceNote", "원천 연결 검증"));
    }

    private List<String> actions(long id) {
        return jdbc.queryForList("SELECT action FROM admin_data_changes WHERE resource_type = 'COMPLEX' "
                + "AND resource_id = ? AND action LIKE '%COMPARISON_SOURCE' ORDER BY id", String.class, id);
    }

    private JsonNode detail(long id, String target) throws Exception {
        return json.readTree(mvc.perform(get(root(id)).param("target", target)
                .with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("data");
    }

    private String root(long id) {
        return "/api/admin/quality/COMPLEX/" + id + "/comparison";
    }

    private HousingType type() {
        var complex = complexes.saveAndFlush(HousingComplex.create("주택형 비교", "manual:" + UUID.randomUUID(),
                RentalType.HAPPY_HOUSING, Address.create("서울특별시 중구 세종대로 110", "1114010300100010000",
                        "1114010300", "11", "11140", new BigDecimal("37.5665"), new BigDecimal("126.978")),
                120, AgencyCode.LH, null, null, null, null, null, 0, null, null));
        return types.saveAndFlush(HousingTypeFixtures.createFromAnnouncement(complex, "manual:" + UUID.randomUUID(),
                "26A", new BigDecimal("26.1234"), null, null));
    }
}
