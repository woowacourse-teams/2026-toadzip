package com.toadzip.backend.announcement.schedule.repository;

/**
 * 접수 상태를 정할 때 공고의 어느 접수 일정을 보는지. 공고 전체, 단지 하나, 요청한 지역 중 하나다.
 * 범위마다 {@code schedule} 별칭의 접수 일정이 이 범위에 드는지의 SQL 조건을 스스로 낸다.
 */
public sealed interface ScheduleScope permits ScheduleScope.WholeAnnouncement, ScheduleScope.Complex,
        ScheduleScope.Regions {

    /** 공고의 모든 접수 일정을 본다. */
    static ScheduleScope wholeAnnouncement() {
        return new WholeAnnouncement();
    }

    /** 단지가 없는 공통 일정과 주어진 단지 id 식의 일정만 본다. */
    static ScheduleScope complex(String complexIdExpression) {
        return new Complex(complexIdExpression);
    }

    /**
     * 단지가 없는 공통 일정과 요청한 지역에 속한 단지의 일정만 본다. 두 인자는 값이 아니라 SQL 배열 식이다.
     * 단지 법정동 코드 앞 8자리가 읍면동 배열에 있거나 시군구 코드가 시군구 배열에 있으면 그 지역 단지다.
     */
    static ScheduleScope regions(String neighborhoodPrefixesExpression, String cityCountyDistrictCodesExpression) {
        return new Regions(neighborhoodPrefixesExpression, cityCountyDistrictCodesExpression);
    }

    /** 주어진 접수 일정 조건에 이 범위의 조건을 더한다. */
    String restrict(String scheduleCondition);

    record WholeAnnouncement() implements ScheduleScope {

        @Override
        public String restrict(String scheduleCondition) {
            return scheduleCondition;
        }
    }

    record Complex(String complexIdExpression) implements ScheduleScope {

        @Override
        public String restrict(String scheduleCondition) {
            return scheduleCondition + " AND (schedule.housing_complex_id IS NULL OR schedule.housing_complex_id = "
                    + complexIdExpression + ")";
        }
    }

    record Regions(String neighborhoodPrefixesExpression, String cityCountyDistrictCodesExpression)
            implements ScheduleScope {

        @Override
        public String restrict(String scheduleCondition) {
            return scheduleCondition + """
                     AND (schedule.housing_complex_id IS NULL OR EXISTS (SELECT 1 FROM housing_complexes region_complex
                      WHERE region_complex.id = schedule.housing_complex_id
                        AND (substring(region_complex.legal_dong_code, 1, 8) = ANY(%s)
                          OR region_complex.city_county_district_code = ANY(%s))))\
                    """.formatted(neighborhoodPrefixesExpression, cityCountyDistrictCodesExpression);
        }
    }
}
