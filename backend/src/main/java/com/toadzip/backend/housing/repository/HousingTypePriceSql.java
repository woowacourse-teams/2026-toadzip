package com.toadzip.backend.housing.repository;

import com.toadzip.backend.announcement.schedule.repository.ApplicationScheduleSql;
import com.toadzip.backend.announcement.schedule.repository.ScheduleScope;

/**
 * 주택형의 지금 금액을 읽는 SQL 조각. 현재 공고가 낸 공급조건이 있는 주택형은 그 조건들의 금액이 지금 금액이고, 없는 주택형은 기본
 * 임대조건이 지금 금액이다. 공급조건이 있는 주택형의 기본 임대조건은 그 공고에서 온 같은 값이거나 그 전의 기준값이라 쓰지 않는다.
 * 매입임대 건물은 주택형이 없고 현재 공고의 주택목록에 있는 집마다 면적과 금액이 있다. {@link #OFFERS}가 둘을 한 줄로 잇고, 목록·지도의
 * 면적·금액 범위와 정렬, 면적·금액 필터가 함께 쓴다.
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
                       CAST(lease.rental_deposit AS BIGINT) AS deposit,
                       CAST(lease.monthly_rent AS BIGINT) AS monthly_rent
                FROM latest_leaf announcement
                JOIN supply_rows supply_row ON supply_row.announcement_id = announcement.id
                JOIN housing_types supply_type ON supply_type.id = supply_row.housing_type_id
                JOIN announcement_complex_links supply_link
                  ON supply_link.announcement_complex_id = supply_row.announcement_complex_id
                 AND supply_link.housing_complex_id = supply_type.housing_complex_id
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
     * 현재 공고의 주택목록에 집이 있는 건물마다 한 행(announcement_id, housing_complex_id). 집은 여기에 담지 않는다. 담으면 단지마다 모든 집을
     * 훑어 집이 늘수록 지도가 느려진다. {@link #HOMES}가 단지의 집을 색인으로 찾은 뒤 이 표로 거른다.
     */
    static final String CURRENT_HOME_CTE = """
            , current_home_building AS MATERIALIZED (
                SELECT home.announcement_id, home.housing_complex_id
                FROM latest_leaf announcement
                JOIN (SELECT DISTINCT announcement_id, housing_complex_id FROM recruited_homes) home
                  ON home.announcement_id = announcement.id
                WHERE announcement.supply_confirmed_at IS NOT NULL
                  AND %s NOT IN (%s)
            )
            """.formatted(ApplicationScheduleSql.status("announcement", ScheduleScope.complex("home.housing_complex_id")),
                    ApplicationScheduleSql.finishedLiterals());

    private static final String HOMES = """
            FROM recruited_homes home
             JOIN current_home_building building ON building.announcement_id = home.announcement_id
              AND building.housing_complex_id = home.housing_complex_id
             JOIN supply_rows home_row ON home_row.id = home.supply_row_id AND home_row.admin_excluded = false""";

    /**
     * 단지에서 지금 볼 수 있는 면적과 금액 한 벌마다 한 행(housing_complex_id, exclusive_area, deposit, monthly_rent). 주택형은 지금 금액마다,
     * 집은 공급대상의 금액마다 한 행(금액이 정해지지 않은 집은 면적만 있는 한 행)이라, 보증금과 월 임대료를 함께 거를 때 서로 다른 조건의
     * 금액이 섞이지 않는다.
     */
    static final String OFFERS = """
            (SELECT housing_type.housing_complex_id, housing_type.exclusive_area, %s AS deposit, %s AS monthly_rent
             FROM housing_types housing_type
             LEFT JOIN current_supply_price type_price ON type_price.housing_type_id = housing_type.id
             WHERE housing_type.admin_deleted = false
             UNION ALL
             SELECT home.housing_complex_id, home.exclusive_area, CAST(home_lease.rental_deposit AS BIGINT),
                    CAST(home_lease.monthly_rent AS BIGINT)
             %s
             LEFT JOIN recruited_home_leases home_lease ON home_lease.recruited_home_id = home.id)"""
            .formatted(amount("basic_deposit", "deposit"), amount("basic_monthly_rent", "monthly_rent"), HOMES);

    /** 금액을 보지 않는 조회가 쓰는 {@link #OFFERS}. 주택형의 지금 금액을 계산하지 않는다. */
    static final String OFFERED_AREAS = """
            (SELECT housing_complex_id, exclusive_area FROM housing_types WHERE admin_deleted = false
             UNION ALL
             SELECT home.housing_complex_id, home.exclusive_area
             %s)""".formatted(HOMES);

    private HousingTypePriceSql() {
    }

    // 공급조건에 없는 금액은 없는 금액이다. 기본 임대조건으로 채우면 서로 다른 조건의 보증금과 월 임대료가 섞인다.
    private static String amount(String basicColumn, String supplyColumn) {
        return "(CASE WHEN type_price.housing_type_id IS NULL THEN housing_type.%s ELSE type_price.%s END)"
                .formatted(basicColumn, supplyColumn);
    }
}
