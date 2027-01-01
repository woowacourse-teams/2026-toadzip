package com.toadzip.backend.ingest.myhome.homes;

import com.toadzip.backend.announcement.home.dto.KnownBuilding;
import com.toadzip.backend.announcement.home.service.KnownBuildings;
import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * 마이홈 단지 원천의 매입임대 건물. 마이홈은 한 건물의 집을 단지번호(hsmpSn) 여러 개로 나눠 주고 단지번호마다 면적별로 줄을 되풀이하므로, 건물의
 * 임대 세대수는 단지번호마다 한 번씩만 더한다. 마이홈의 주소는 도로명과 건물번호로 끝난다.
 */
@Repository
@RequiredArgsConstructor
class MyHomeKnownBuildings implements KnownBuildings {

    private final JdbcClient jdbc;

    @Override
    public List<KnownBuilding> findAllAt(Collection<String> roadNumbers) {
        if (roadNumbers.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                SELECT listed.rn_adres, listed.pnu, CAST(sum(listed.hshld_co) AS INTEGER) AS households
                FROM (
                    SELECT DISTINCT hsmp_sn, rn_adres, pnu, hshld_co
                    FROM myhome_complex_source_rows
                    WHERE suply_ty_nm = '매입임대' AND pnu ~ '^[0-9]{19}$'
                      AND split_part(rn_adres, ' ', -2) || ' ' || split_part(rn_adres, ' ', -1) = ANY (:roadNumbers)
                ) listed
                GROUP BY listed.rn_adres, listed.pnu
                ORDER BY listed.rn_adres, listed.pnu
                """).param("roadNumbers", roadNumbers.toArray(String[]::new))
                .query((row, index) -> new KnownBuilding(row.getString("rn_adres"), row.getString("pnu"),
                        row.getObject("households", Integer.class))).list();
    }
}
