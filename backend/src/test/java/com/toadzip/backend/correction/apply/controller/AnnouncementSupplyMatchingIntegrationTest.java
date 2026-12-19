package com.toadzip.backend.correction.apply.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.HousingTypeFixtures;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.housing.repository.HousingTypeRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** PDF 보정 화면이 단지를 고른 뒤 부르는 주택형 후보 조회를 실제 DB와 공개 경계(MockMvc)에서 고정한다. */
@SpringBootTest(properties = "spring.main.web-application-type=servlet")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AnnouncementSupplyMatchingIntegrationTest {

    private static final String PATH = "/api/admin/ingest/announcement-supply-matches/complexes/{complexId}/housing-types";
    private static final String TOKEN = "[0-9a-f]{64}";

    @Autowired private MockMvc mockMvc;
    @Autowired private HousingComplexRepository complexes;
    @Autowired private HousingTypeRepository types;
    @Autowired private JdbcClient jdbc;
    @Autowired private EntityManager entities;
    @Autowired private ObjectMapper json;

    @Test
    void 단지의_주택형을_ID순으로_지금_값과_기본_임대조건과_함께_돌려준다() throws Exception {
        HousingComplex complex = complex();
        HousingType first = types.save(HousingTypeFixtures.createFromAnnouncement(complex, key(), "26A", new BigDecimal("26.4673"),
                null, null));
        HousingType second = types.save(HousingTypeFixtures.createFromAnnouncement(complex, key(), "36B", new BigDecimal("36.8500"),
                null, null));
        HousingType deleted = types.save(HousingTypeFixtures.createFromAnnouncement(complex, key(), "46C", new BigDecimal("46.0000"),
                null, null));
        entities.flush();
        jdbc.sql("""
                UPDATE housing_types SET supply_area = 50.1200, total_household_count = 120, basic_deposit = 30000000,
                    basic_monthly_rent = 150000, rental_condition_collected_at = '2026-12-01T00:00:00Z',
                    rental_condition_source = 'ANNOUNCEMENT' WHERE id = :id
                """).param("id", second.getId()).update();
        jdbc.sql("UPDATE housing_types SET admin_deleted = true WHERE id = :id").param("id", deleted.getId()).update();
        entities.clear();

        housingTypes(complex.getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(first.getId()))
                .andExpect(jsonPath("$[0].name").value("26A"))
                .andExpect(jsonPath("$[0].exclusiveArea").value(26.4673))
                .andExpect(jsonPath("$[0].supplyArea").value(nullValue()))
                .andExpect(jsonPath("$[0].householdCount").value(nullValue()))
                .andExpect(jsonPath("$[0].basicDeposit").value(nullValue()))
                .andExpect(jsonPath("$[0].basicMonthlyRent").value(nullValue()))
                .andExpect(jsonPath("$[0].rentalConditionSource").value(nullValue()))
                .andExpect(jsonPath("$[0].token").value(matchesPattern(TOKEN)))
                .andExpect(jsonPath("$[1].id").value(second.getId()))
                .andExpect(jsonPath("$[1].name").value("36B"))
                .andExpect(jsonPath("$[1].exclusiveArea").value(36.85))
                .andExpect(jsonPath("$[1].supplyArea").value(50.12))
                .andExpect(jsonPath("$[1].householdCount").value(120))
                .andExpect(jsonPath("$[1].basicDeposit").value(30000000))
                .andExpect(jsonPath("$[1].basicMonthlyRent").value(150000))
                .andExpect(jsonPath("$[1].rentalConditionSource").value("ANNOUNCEMENT"))
                .andExpect(jsonPath("$[1].token").value(matchesPattern(TOKEN)));
    }

    @Test
    void 주택형_token은_주택형의_지금_값이_바뀌면_달라진다() throws Exception {
        HousingComplex complex = complex();
        HousingType type = types.save(HousingTypeFixtures.createFromAnnouncement(complex, key(), "26A", new BigDecimal("26.4673"),
                null, null));
        entities.flush();
        String before = token(complex.getId());

        assertThat(token(complex.getId())).isEqualTo(before);
        jdbc.sql("UPDATE housing_types SET name = '26B' WHERE id = :id").param("id", type.getId()).update();
        entities.clear();

        assertThat(token(complex.getId())).isNotEqualTo(before);
    }

    @Test
    void 없는_단지는_주택형을_찾지_않고_거절한다() throws Exception {
        housingTypes(Long.MAX_VALUE)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INGEST_REQUEST"))
                .andExpect(jsonPath("$.message").value("선택한 단지가 없습니다."));
    }

    @Test
    void 휴지통에_넣은_단지는_주택형이_남아_있어도_거절한다() throws Exception {
        HousingComplex complex = complex();
        types.save(HousingTypeFixtures.createFromAnnouncement(complex, key(), "26A", new BigDecimal("26.4673"), null, null));
        complex.moveToTrash(Instant.parse("2026-12-19T00:00:00Z"));
        entities.flush();

        housingTypes(complex.getId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADMIN_DATA_TRASHED"));
    }

    private ResultActions housingTypes(long complexId) throws Exception {
        return mockMvc.perform(get(PATH, complexId).with(user("admin").roles("ADMIN")));
    }

    private String token(long complexId) throws Exception {
        String body = housingTypes(complexId).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get(0).path("token").asText();
    }

    private HousingComplex complex() {
        return complexes.save(HousingComplex.create("두꺼비 행복주택", key(), RentalType.HAPPY_HOUSING,
                Address.create("대구광역시 달성군 현풍읍 테크노대로 100", "2771025021100010000", "2771025021", "27", "27710",
                        new BigDecimal("35.69"), new BigDecimal("128.45")),
                1000, AgencyCode.LH, null, "INDIVIDUAL", "APARTMENT", "CORRIDOR", true, 80, null, null));
    }

    private String key() {
        return UUID.randomUUID().toString();
    }
}
