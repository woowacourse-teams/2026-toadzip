package com.toadzip.backend.housing.repository;

import com.toadzip.backend.announcement.schedule.repository.ApplicationScheduleSql;
import com.toadzip.backend.announcement.schedule.repository.ScheduleScope;

/**
 * 단지의 지금 금액과 지금 모집하는 면적을 읽는 SQL 조각. 현재 공고가 낸 공급조건이 하나라도 있는 단지는 그 조건들의 금액만 지금 금액이고, 이번에 모집하지
 * 않는 주택형은 지금 금액이 없다. 이전 금액이 섞이면 모집 중인 단지가 실제보다 싸거나 비싸게 보이기 때문이다. 공급조건이 없는 단지는
 * 기본 임대조건이 지금 금액이다. 보증금과 월 임대료 가운데 0보다 큰 값이 없으면 원천이 금액을 모르는 것이라 없는 금액으로 읽는다.
 * 장기전세 공고는 월 임대료를 적지 않는데, 모르는 것이 아니라 내지 않는 것이라 0원으로 읽는다.
 * 면적도 같은 기준이라, 모집 중인 단지에서는 이번에 모집하는 주택형의 면적만 보인다.
 * 매입임대 건물은 주택형 대신 현재 공고의 주택목록에 있는 집마다 면적과 금액이 있고, 이번에 모집하는 집은 현재 공급조건과 같이 다룬다.
 * {@link #OFFERS}가 둘을 한 줄로 이어 목록·지도의 금액·면적 범위와 정렬, 금액·면적 필터가 함께 쓰고, 단지 상세의 금액 범위({@code HousingComplexDetailMapper})도 같은 기준이다.
 *
 * <p>현재 공급조건의 기준은 단지 상세(현재 공고 목록과 {@code ComplexCurrentSupplies})와 같아야 한다: 공급표를 확정한 공개 공고 중
 * 후속 공고가 없고 취소공고가 아니며 그 단지에서 접수가 끝나지 않은 공고의, 제외하지 않은 공급행 가운데 이 단지 주택형에 이어진 행의
 * 임대조건 있는 칸이다. 집도 같은 기준의 공고와 공급행에 있는 것만 본다. 두 곳이 같은 답을 내는지는 {@code ComplexCurrentSuppliesIntegrationTest}가 지킨다.
 */
final class HousingTypePriceSql {

    /**
     * 현재 공급조건(칸)마다 한 행. {@code latest_leaf} CTE 뒤에 붙이고 {@code :today}가 필요하다. 조회마다 한 번만 계산하도록
     * 구체화한다(쓰지 않는 조회에서는 계산하지 않는다). 금액은 원 단위 정수다.
     */
    static final String CURRENT_SUPPLY_CTE = """
            , current_supply_price AS MATERIALIZED (
                SELECT supply_row.housing_type_id,
                       supply_link.housing_complex_id,
                       CASE WHEN GREATEST(lease.rental_deposit, lease.monthly_rent) > 0
                            THEN CAST(lease.rental_deposit AS BIGINT) END AS deposit,
                       CASE WHEN GREATEST(lease.rental_deposit, lease.monthly_rent) > 0
                            THEN CAST(COALESCE(lease.monthly_rent, CASE WHEN housing_complex.supply_type
                                IN ('LONG_TERM_JEONSE', '장기전세') THEN 0 END) AS BIGINT) END AS monthly_rent
                FROM latest_leaf announcement
                JOIN supply_rows supply_row ON supply_row.announcement_id = announcement.id
                JOIN announcement_complex_links supply_link
                  ON supply_link.announcement_complex_id = supply_row.announcement_complex_id
                JOIN housing_complexes housing_complex ON housing_complex.id = supply_link.housing_complex_id
                JOIN housing_types supply_type ON supply_type.id = supply_row.housing_type_id
                 AND supply_type.housing_complex_id = supply_link.housing_complex_id
                 AND supply_type.admin_deleted = false
                JOIN supply_row_targets supply_cell ON supply_cell.supply_row_id = supply_row.id
                JOIN lease_term_members lease_member ON lease_member.supply_row_target_id = supply_cell.id
                JOIN lease_terms lease ON lease.id = lease_member.lease_terms_id
                WHERE announcement.supply_confirmed_at IS NOT NULL
                  AND supply_row.admin_excluded = false
                  AND %s NOT IN (%s)
            )
            """.formatted(ApplicationScheduleSql.status("announcement",
                    ScheduleScope.complex("supply_link.housing_complex_id")),
                    ApplicationScheduleSql.finishedLiterals());

    /**
     * 현재 공고가 주택목록으로 집을 모집하는 건물마다 한 행(announcement_id, housing_complex_id). 집을 모두 담으면 조회마다 모든 집을 훑으므로
     * 건물만 담고, {@link #OFFERS}가 단지의 집을 색인으로 찾아 이 표로 거른다.
     */
    static final String CURRENT_HOME_CTE = """
            , current_home_building AS MATERIALIZED (
                SELECT home.announcement_id, home.housing_complex_id
                FROM latest_leaf announcement
                JOIN (SELECT DISTINCT recruited.announcement_id, recruited.housing_complex_id
                      FROM recruited_homes recruited
                      JOIN supply_rows supply_row ON supply_row.id = recruited.supply_row_id
                      WHERE supply_row.admin_excluded = false) home ON home.announcement_id = announcement.id
                WHERE announcement.supply_confirmed_at IS NOT NULL
                  AND %s NOT IN (%s)
            )
            """.formatted(ApplicationScheduleSql.status("announcement", ScheduleScope.complex("home.housing_complex_id")),
                    ApplicationScheduleSql.finishedLiterals());

    private static final String RECRUITING_COMPLEXES = """
            (SELECT housing_complex_id FROM current_supply_price
             UNION ALL SELECT housing_complex_id FROM current_home_building)""";

    /**
     * 단지에서 지금 볼 수 있는 면적과 금액 한 벌마다 한 행(housing_complex_id, exclusive_area, deposit, monthly_rent). 주택형은 지금 금액마다,
     * 집은 공급대상의 금액마다 한 행이고 금액이 정해지지 않은 집은 면적만 있는 한 행이다. 한 행에 건 조건은 서로 다른 조건의 금액을 섞지 않는다.
     */
    static final String OFFERS = """
            (SELECT housing_type.housing_complex_id,
                    CASE WHEN type_price.housing_type_id IS NOT NULL
                           OR housing_type.housing_complex_id NOT IN %1$s
                         THEN housing_type.exclusive_area END AS exclusive_area,
                    %2$s AS deposit,
                    %3$s AS monthly_rent
             FROM housing_types housing_type
             LEFT JOIN current_supply_price type_price ON type_price.housing_type_id = housing_type.id
             WHERE housing_type.admin_deleted = false
             UNION ALL
             SELECT home.housing_complex_id, home.exclusive_area,
                    CASE WHEN GREATEST(home_lease.rental_deposit, home_lease.monthly_rent) > 0
                         THEN CAST(home_lease.rental_deposit AS BIGINT) END,
                    CASE WHEN GREATEST(home_lease.rental_deposit, home_lease.monthly_rent) > 0
                         THEN CAST(home_lease.monthly_rent AS BIGINT) END
             FROM recruited_homes home
             JOIN current_home_building building ON building.announcement_id = home.announcement_id
              AND building.housing_complex_id = home.housing_complex_id
             JOIN supply_rows home_row ON home_row.id = home.supply_row_id AND home_row.admin_excluded = false
             LEFT JOIN recruited_home_leases home_lease ON home_lease.recruited_home_id = home.id)
            """.strip().formatted(RECRUITING_COMPLEXES, amount("basic_deposit", "deposit"),
                    amount("basic_monthly_rent", "monthly_rent"));

    private HousingTypePriceSql() {
    }

    // 공급조건에 없는 금액은 없는 금액이다. 기본 임대조건으로 채우면 서로 다른 조건의 보증금과 월 임대료가 섞인다.
    // GREATEST는 null을 건너뛰므로 한쪽만 아는 금액은 그대로 남는다.
    private static String amount(String basicColumn, String supplyColumn) {
        return ("CASE WHEN housing_type.housing_complex_id IN %s THEN type_price.%s"
                + " WHEN GREATEST(housing_type.basic_deposit, housing_type.basic_monthly_rent) > 0"
                + " THEN housing_type.%s END").formatted(RECRUITING_COMPLEXES, supplyColumn, basicColumn);
    }
}
