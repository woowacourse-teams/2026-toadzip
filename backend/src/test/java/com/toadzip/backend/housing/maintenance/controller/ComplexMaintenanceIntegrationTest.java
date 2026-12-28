package com.toadzip.backend.housing.maintenance.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.global.config.IntegrationTest;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class ComplexMaintenanceIntegrationTest {

    @Autowired private JdbcClient jdbc;
    @Autowired private MockMvc mockMvc;
    private long complexId;

    @BeforeEach
    void prepare() {
        cleanUp();
        complexId = jdbc.sql("""
                INSERT INTO housing_complexes (name, source_complex_identifier, supply_type, road_address,
                    legal_dong_code, province_code, city_county_district_code, latitude, longitude, provider)
                VALUES ('경주건천 휴먼시아', :key, 'NATIONAL_RENTAL', '경상북도 경주시 건천읍 대곡용명길 27', '4713025631',
                    '47', '47130', 35.84, 129.1, 'LH') RETURNING id""")
                .param("key", UUID.randomUUID().toString()).query(Long.class).single();
        housingType("39", "39.72");
        housingType("46", "46.90");
    }

    @AfterEach
    void cleanUp() {
        jdbc.sql("TRUNCATE housing_complexes CASCADE").update();
    }

    @Test
    void 관리비가_공개된_단지는_주택형마다_공용관리비를_기준_월과_함께_보인다() throws Exception {
        jdbc.sql("""
                INSERT INTO housing_complex_maintenance_fees (housing_complex_id, fee_month, common_total,
                    electricity_total, water_total, heating_total, other_usage_total, exclusive_area_total,
                    household_count, source_key)
                VALUES (:id, '2026-10-01', 40863900, 8804560, 4367980, 0, 240000, 18209.93, 443, 'A78090101')""")
                .param("id", complexId).update();

        mockMvc.perform(get("/api/v1/complexes/" + complexId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.maintenance.month").value("2026-10"))
                .andExpect(jsonPath("$.data.maintenance.averageUsageFee.total").value(30_300))
                .andExpect(jsonPath("$.data.maintenance.averageUsageFee.heating").isEmpty())
                .andExpect(jsonPath("$.data.housingTypes[0].maintenanceFee").value(89_100))
                .andExpect(jsonPath("$.data.housingTypes[1].maintenanceFee").value(105_200));
    }

    @Test
    void 관리비가_공개되지_않은_단지는_관리비를_내지_않는다() throws Exception {
        mockMvc.perform(get("/api/v1/complexes/" + complexId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.maintenance").doesNotExist())
                .andExpect(jsonPath("$.data.housingTypes[0].maintenanceFee").isEmpty());
    }

    private void housingType(String name, String area) {
        jdbc.sql("INSERT INTO housing_types (housing_complex_id, name, exclusive_area) VALUES (:id, :name, :area)")
                .param("id", complexId).param("name", name).param("area", new BigDecimal(area)).update();
    }
}
