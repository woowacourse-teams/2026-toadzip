package com.toadzip.backend.housing.repository;

import com.toadzip.backend.announcement.schedule.repository.ApplicationScheduleSql;
import com.toadzip.backend.announcement.schedule.repository.ScheduleScope;

/**
 * 주택형의 지금 금액과 지금 모집하는 면적을 읽는 SQL 조각. 현재 공고가 낸 공급조건이 하나라도 있는 단지는 그 조건들의 금액만 지금 금액이고, 이번에 모집하지
 * 않는 주택형은 지금 금액이 없다. 이전 금액이 섞이면 모집 중인 단지가 실제보다 싸거나 비싸게 보이기 때문이다. 공급조건이 없는 단지는
 * 기본 임대조건이 지금 금액이다. 보증금과 월 임대료 가운데 0보다 큰 값이 없으면 원천이 금액을 모르는 것이라 없는 금액으로 읽는다.
 * 장기전세 공고는 월 임대료를 적지 않는데, 모르는 것이 아니라 내지 않는 것이라 0원으로 읽는다.
 * 면적도 같은 기준이라, 모집 중인 단지에서는 이번에 모집하는 주택형의 면적만 보인다.
 * 목록·지도의 금액·면적 범위와 정렬, 금액·면적 필터가 함께 쓰고, 단지 상세의 금액 범위({@code HousingComplexDetailMapper})도 같은 기준이다.
 *
 * <p>현재 공급조건의 기준은 단지 상세(현재 공고 목록과 {@code ComplexCurrentSupplies})와 같아야 한다: 공급표를 확정한 공개 공고 중
 * 후속 공고가 없고 취소공고가 아니며 그 단지에서 접수가 끝나지 않은 공고의, 제외하지 않은 공급행 가운데 이 단지 주택형에 이어진 행의
 * 임대조건 있는 칸이다. 두 곳이 같은 답을 내는지는 {@code ComplexCurrentSuppliesIntegrationTest}가 지킨다.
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

    private HousingTypePriceSql() {
    }

    /** 주택형(typeAlias)에 지금 금액 행(priceAlias)을 붙인다. 현재 공급조건이 여럿이면 주택형 행이 그만큼 늘어난다. */
    static String join(String typeAlias, String priceAlias) {
        return "LEFT JOIN current_supply_price %2$s ON %2$s.housing_type_id = %1$s.id\n"
                .formatted(typeAlias, priceAlias);
    }

    static String deposit(String typeAlias, String priceAlias) {
        return amount(typeAlias, priceAlias, "basic_deposit", "deposit");
    }

    static String monthlyRent(String typeAlias, String priceAlias) {
        return amount(typeAlias, priceAlias, "basic_monthly_rent", "monthly_rent");
    }

    static String exclusiveArea(String typeAlias, String priceAlias) {
        return ("(CASE WHEN %2$s.housing_type_id IS NOT NULL"
                + " OR %1$s.housing_complex_id NOT IN (SELECT housing_complex_id FROM current_supply_price)"
                + " THEN %1$s.exclusive_area END)").formatted(typeAlias, priceAlias);
    }

    // 공급조건에 없는 금액은 없는 금액이다. 기본 임대조건으로 채우면 서로 다른 조건의 보증금과 월 임대료가 섞인다.
    // GREATEST는 null을 건너뛰므로 한쪽만 아는 금액은 그대로 남는다.
    private static String amount(String typeAlias, String priceAlias, String basicColumn, String supplyColumn) {
        return ("(CASE WHEN %1$s.housing_complex_id IN (SELECT housing_complex_id FROM current_supply_price)"
                + " THEN %2$s.%4$s"
                + " WHEN GREATEST(%1$s.basic_deposit, %1$s.basic_monthly_rent) > 0 THEN %1$s.%3$s END)")
                .formatted(typeAlias, priceAlias, basicColumn, supplyColumn);
    }
}
