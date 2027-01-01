package com.toadzip.backend.housing.floorplan.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.global.config.IntegrationTest;
import java.util.List;
import java.util.UUID;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@IntegrationTest
class AdminFloorPlanIntegrationTest {

    private static final String YOUTH = "https://example.com/youth.jpg";
    private static final String TYPE_36A = "https://example.com/36a.jpg";

    @Autowired private JdbcClient jdbc;
    @Autowired private MockMvc mockMvc;
    private long complexId;
    private long small;
    private long large;

    @BeforeEach
    void prepare() {
        cleanUp();
        complexId = complex("화성 행복주택");
        small = housingType(complexId, "16", "16.94");
        large = housingType(complexId, "36A", "36.70");
        floorPlan(complexId, 0, "36A", TYPE_36A);
        floorPlan(complexId, 1, "청년", YOUTH);
    }

    @AfterEach
    void cleanUp() {
        jdbc.sql("TRUNCATE housing_complexes, admin_data_changes CASCADE").update();
    }

    @Test
    void 자동으로_이은_것과_관리자가_정한_것을_나눠_보여_준다() throws Exception {
        send(get(plans(complexId))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(0))
                .andExpect(jsonPath("$.data.floorPlans[0].housingTypeIds").value(Matchers.contains((int) large)))
                .andExpect(jsonPath("$.data.floorPlans[1].housingTypeIds").isEmpty())
                .andExpect(jsonPath("$.data.housingTypes[*].id").value(Matchers.contains((int) small, (int) large)))
                .andExpect(jsonPath("$.data.housingTypes[*].decidedByAdmin").value(Matchers.contains(false, false)));

        decide(complexId, small, 0, "\"" + YOUTH + "\"").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.floorPlans[1].housingTypeIds").value(Matchers.contains((int) small)))
                .andExpect(jsonPath("$.data.housingTypes[*].decidedByAdmin").value(Matchers.contains(true, false)));
    }

    @Test
    void 관리자가_정하고_고치고_되돌린_대로_사용자에게_보인다() throws Exception {
        decide(complexId, large, 0, "\"" + YOUTH + "\"").andExpect(status().isOk());
        assertLinked(large, YOUTH);

        decide(complexId, large, 1, "\"" + YOUTH + "\",\"" + TYPE_36A + "\"").andExpect(status().isOk());
        assertLinked(large, TYPE_36A, YOUTH);

        decide(complexId, large, 2, "").andExpect(status().isOk());
        assertLinked(large);

        send(delete(housingTypePlans(complexId, large)).param("version", "3")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.housingTypes[*].decidedByAdmin").value(Matchers.contains(false, false)));
        assertLinked(large, TYPE_36A);
        assertThat(jdbc.sql("SELECT action FROM admin_data_changes WHERE resource_id = :id").param("id", complexId)
                .query(String.class).list()).hasSize(4).containsOnly("LINK_FLOOR_PLANS");
    }

    @Test
    void 다른_작업이_먼저_바꾼_단지와_지금_없는_그림과_다른_단지의_주택형은_거절한다() throws Exception {
        long otherType = housingType(complex("다른 단지"), "16", "16.94");
        long trashed = housingType(complexId, "46", "46.90");
        jdbc.sql("UPDATE housing_types SET admin_deleted = true WHERE id = :id").param("id", trashed).update();

        decide(complexId, small, 7, "\"" + YOUTH + "\"").andExpect(status().isConflict());
        decide(complexId, small, 0, "\"https://example.com/gone.jpg\"").andExpect(status().isConflict());
        decide(complexId, otherType, 0, "\"" + YOUTH + "\"").andExpect(status().isConflict());
        decide(complexId, trashed, 0, "\"" + YOUTH + "\"").andExpect(status().isConflict());
        decide(complexId, small, 0, "null").andExpect(status().isBadRequest());

        assertThat(jdbc.sql("SELECT count(*) FROM housing_type_floor_plan_choices").query(Long.class).single()).isZero();
        mockMvc.perform(put(housingTypePlans(complexId, small)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(body(0, ""))).andExpect(status().isUnauthorized());
    }

    @Test
    void 숨긴_평면도는_사용자에게_보이지_않고_되돌리면_다시_보인다() throws Exception {
        hide(0, "\"" + TYPE_36A + "\"").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.floorPlans[*].typeName").value(Matchers.contains("청년")))
                .andExpect(jsonPath("$.data.hiddenFloorPlans[0].typeName").value("36A"))
                .andExpect(jsonPath("$.data.hiddenFloorPlans[0].imageUrl").value(TYPE_36A));
        assertLinked(large);
        hide(1, "\"" + TYPE_36A + "\",\"" + YOUTH + "\"").andExpect(status().isOk());
        search().andExpect(jsonPath("$.data.items").isEmpty());

        hide(2, "\"" + YOUTH + "\"").andExpect(status().isOk());

        assertLinked(large, TYPE_36A);
        hide(3, "\"https://example.com/gone.jpg\"").andExpect(status().isConflict());
        hide(2, "").andExpect(status().isConflict());
        assertThat(jdbc.sql("SELECT action FROM admin_data_changes WHERE resource_id = :id").param("id", complexId)
                .query(String.class).list()).hasSize(3).containsOnly("HIDE_FLOOR_PLANS");
    }

    @Test
    void 주택형에_이은_그림을_숨기면_함께_고른_그림만_남고_모두_숨기면_자동_연결로_돌아간다() throws Exception {
        String extra = "https://example.com/extra.jpg";
        floorPlan(complexId, 2, "신혼부부", extra);
        decide(complexId, large, 0, "\"" + YOUTH + "\",\"" + extra + "\"").andExpect(status().isOk());

        hide(1, "\"" + YOUTH + "\"").andExpect(status().isOk());
        assertLinked(large, extra);

        hide(2, "\"" + YOUTH + "\",\"" + extra + "\"").andExpect(status().isOk());
        assertLinked(large, TYPE_36A);
    }

    private ResultActions hide(long version, String imageUrls) throws Exception {
        return send(put("/api/admin/housing-complexes/" + complexId + "/hidden-floor-plans")
                .contentType(MediaType.APPLICATION_JSON).content(body(version, imageUrls)));
    }

    @Test
    void 이어야_할_평면도가_남은_단지만_골라_본다() throws Exception {
        long nothingToLink = complex("평면도 없는 단지");
        housingType(nothingToLink, "16", "16.94");
        search().andExpect(jsonPath("$.data.items[*].id").value(Matchers.contains((int) complexId)));

        decide(complexId, small, 0, "").andExpect(status().isOk());

        search().andExpect(jsonPath("$.data.items").isEmpty()).andExpect(jsonPath("$.data.totalElements").value(0));
    }

    private ResultActions search() throws Exception {
        return send(get("/api/admin/housing-complexes").param("floorPlanReview", "true")).andExpect(status().isOk());
    }

    private void assertLinked(long typeId, String... imageUrls) throws Exception {
        mockMvc.perform(get("/api/v1/complexes/{id}/floor-plans", complexId))
                .andExpect(jsonPath("$.data.floorPlans[?(" + typeId + " in @.housingTypeIds)].imageUrl")
                        .value(Matchers.equalTo(List.of(imageUrls))));
    }

    private ResultActions decide(long complexId, long typeId, long version, String imageUrls) throws Exception {
        return send(put(housingTypePlans(complexId, typeId)).contentType(MediaType.APPLICATION_JSON)
                .content(body(version, imageUrls)));
    }

    private static String body(long version, String imageUrls) {
        return "{\"version\":" + version + ",\"imageUrls\":[" + imageUrls + "]}";
    }

    private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.with(user("admin").roles("ADMIN")).with(csrf()));
    }

    private static String plans(long complexId) {
        return "/api/admin/housing-complexes/" + complexId + "/floor-plans";
    }

    private static String housingTypePlans(long complexId, long typeId) {
        return "/api/admin/housing-complexes/" + complexId + "/housing-types/" + typeId + "/floor-plans";
    }

    private void floorPlan(long complexId, int order, String name, String imageUrl) {
        jdbc.sql("""
                INSERT INTO housing_complex_floor_plans (housing_complex_id, display_order, type_name, image_url, agency,
                    source_kind, source_key, source_name, source_url)
                VALUES (:complexId, :order, :name, :imageUrl, 'LH', 'ANNOUNCEMENT', 'P1', '공고', 'https://example.com')
                """).param("complexId", complexId).param("order", order).param("name", name)
                .param("imageUrl", imageUrl).update();
    }

    private long complex(String name) {
        return jdbc.sql("""
                INSERT INTO housing_complexes (source_complex_identifier, name, admin_deleted, supply_type, provider,
                    road_address, pnu, legal_dong_code, province_code, city_county_district_code, latitude, longitude,
                    total_household_count, parking_space_count)
                VALUES (:identifier, :name, false, 'HAPPY_HOUSING', 'LH', '경기도 화성시 동탄대로 900', 'pnu', '11110',
                    '41', '590', 37.2, 127.1, 10, 10) RETURNING id
                """).param("identifier", "FLOOR-PLAN-" + UUID.randomUUID()).param("name", name)
                .query(Long.class).single();
    }

    private long housingType(long complexId, String name, String area) {
        return jdbc.sql("""
                INSERT INTO housing_types (housing_complex_id, name, exclusive_area)
                VALUES (:complexId, :name, CAST(:area AS NUMERIC)) RETURNING id
                """).param("complexId", complexId).param("name", name).param("area", area).query(Long.class).single();
    }
}
