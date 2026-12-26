package com.toadzip.backend.ingest.myhome.homes;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.home.dto.KnownBuilding;
import com.toadzip.backend.announcement.home.service.KnownBuildings;
import com.toadzip.backend.global.config.IntegrationTest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@IntegrationTest
@Transactional
class MyHomeKnownBuildingsIntegrationTest {

    private static final String PNU = "1114010300101100000";

    @Autowired private KnownBuildings buildings;
    @Autowired private JdbcTemplate jdbc;

    private long region;

    @BeforeEach
    void setUp() {
        UUID record = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO source_collection_records (id, version, source, started_at, finished_at, status, stored_row_count)
                VALUES (?, 0, 'MYHOME_COMPLEX', now(), now(), 'SUCCESS', 1)""", record);
        region = jdbc.queryForObject("""
                INSERT INTO myhome_complex_source_regions (version, province_code, district_code, collected_at, last_collection_record_id)
                VALUES (0, '11', '140', now(), ?) RETURNING id""", Long.class, record);
    }

    @Test
    void 한_건물을_나눈_단지번호의_세대수를_면적별_줄이_되풀이돼도_한_번씩만_더한다() {
        rows(1, "매입임대", "서울특별시 중구 세종대로 110", PNU, 4, 3);
        rows(2, "매입임대", "서울특별시 중구 세종대로 110", PNU, 2, 1);

        assertThat(buildings.findAllAt(List.of("세종대로 110")))
                .containsExactly(new KnownBuilding("서울특별시 중구 세종대로 110", PNU, 6));
    }

    @Test
    void 매입임대가_아니거나_필지를_모르거나_건물번호가_다른_줄은_빼고_찾는다() {
        rows(1, "국민임대", "서울특별시 중구 세종대로 110", PNU, 4, 1);
        rows(2, "매입임대", "서울특별시 중구 세종대로 110", "", 4, 1);
        rows(3, "매입임대", "서울특별시 중구 세종대로 110-1", PNU, 4, 1);

        assertThat(buildings.findAllAt(List.of("세종대로 110"))).isEmpty();
        assertThat(buildings.findAllAt(List.of())).isEmpty();
    }

    private void rows(long hsmpSn, String supplyType, String address, String pnu, int households, int areas) {
        long bundle = jdbc.queryForObject("""
                INSERT INTO myhome_complex_source_bundles (version, hsmp_sn, region_id) VALUES (0, ?, ?) RETURNING id""",
                Long.class, hsmpSn, region);
        for (int order = 0; order < areas; order++) {
            jdbc.update("""
                    INSERT INTO myhome_complex_source_rows
                        (source_id, source_order, hsmp_sn, suply_ty_nm, rn_adres, pnu, hshld_co, suply_prvuse_ar)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)""", bundle, order, hsmpSn, supplyType, address, pnu, households, 20 + order);
        }
    }
}
