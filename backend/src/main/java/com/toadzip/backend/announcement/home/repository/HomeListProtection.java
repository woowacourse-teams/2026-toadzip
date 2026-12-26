package com.toadzip.backend.announcement.home.repository;

import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import java.util.Collection;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 주택목록이 있는 공고에서 지켜야 하는 규칙. 집의 면적과 금액, 건물은 주택목록이 원본이라 공급표나 단지 연결을 쓰는 쪽은 그것을 지우거나 어긋나게
 * 하지 못하고, 주택목록을 지우거나 다시 저장해서 바꾼다. 부르는 쪽의 트랜잭션에서, 쓴 값이 DB에 보내진 뒤에 부른다.
 *
 * <p>{@code @Repository}의 예외 변환을 받지 않게 {@code @Component}로 둔다.
 */
@Component
@RequiredArgsConstructor
public class HomeListProtection {

    private final JdbcClient jdbc;

    /** 지우려는 공급행에 집이 있으면 거절한다. */
    public void requireNoHomesIn(Collection<Long> supplyRowIds) {
        requireNone("SELECT count(*) FROM recruited_homes WHERE supply_row_id = ANY (:ids)", supplyRowIds);
    }

    /** 지우려는 공급표 칸에 집의 금액이 있으면 거절한다. */
    public void requireNoLeasesIn(Collection<Long> cellIds) {
        requireNone("SELECT count(*) FROM recruited_home_leases WHERE supply_row_target_id = ANY (:ids)", cellIds);
    }

    private void requireNone(String count, Collection<Long> removedIds) {
        if (!removedIds.isEmpty()
                && jdbc.sql(count).param("ids", removedIds.toArray(Long[]::new)).query(Long.class).single() > 0) {
            throw new AdminDataInvalidException(
                    "주택목록의 집이 있는 주택형과 공급대상은 지울 수 없습니다. 주택목록을 먼저 지우거나 다시 저장해 주세요.");
        }
    }

    /** 공급표를 쓴 뒤, 집이 있는 주택형이 주택타입·임대조건을 갖지 않고 그 공고 단지가 집이 있는 건물을 가리키는지 확인한다. */
    public void requireHomesOwnValues(long announcementId) {
        jdbc.sql("""
                SELECT supply_row.housing_type_name
                FROM recruited_homes home
                JOIN supply_rows supply_row ON supply_row.id = home.supply_row_id
                WHERE home.announcement_id = :announcement
                  AND (supply_row.housing_type_id IS NOT NULL
                      OR EXISTS (SELECT 1 FROM supply_row_targets cell
                          JOIN lease_term_members member ON member.supply_row_target_id = cell.id
                          WHERE cell.supply_row_id = supply_row.id)
                      OR NOT EXISTS (SELECT 1 FROM announcement_complex_links link
                          WHERE link.announcement_complex_id = supply_row.announcement_complex_id
                            AND link.housing_complex_id = home.housing_complex_id))
                LIMIT 1
                """).param("announcement", announcementId).query(String.class).optional().ifPresent(name -> {
                    throw new AdminDataInvalidException(name
                            + ": 주택목록이 있는 주택형은 집마다 면적과 금액이 있습니다. 주택타입·금액·단지를 바꾸려면 주택목록을 다시 저장해 주세요.");
                });
    }

    /** 공고 단지를 이으려는 단지가 그 공고 단지의 집이 있는 건물과 다르면 거절한다. 집이 없는 공고 단지는 어디에나 이을 수 있다. */
    public void requireLinksHomeBuildings(long announcementComplexId, Set<Long> housingComplexIds) {
        Set<Long> buildings = jdbc.sql("""
                SELECT DISTINCT home.housing_complex_id
                FROM recruited_homes home
                JOIN supply_rows supply_row ON supply_row.id = home.supply_row_id
                WHERE supply_row.announcement_complex_id = :announcementComplexId
                """).param("announcementComplexId", announcementComplexId).query(Long.class).set();
        if (!buildings.isEmpty() && !buildings.equals(housingComplexIds)) {
            throw new AdminDataConflictException(
                    "주택목록의 건물로 이어진 단지입니다. 주택목록을 지우거나 다시 저장해서 바꿔 주세요.");
        }
    }
}
