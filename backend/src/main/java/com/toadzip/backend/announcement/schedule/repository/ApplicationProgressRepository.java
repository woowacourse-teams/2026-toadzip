package com.toadzip.backend.announcement.schedule.repository;

import com.toadzip.backend.announcement.schedule.domain.ApplicationProgress;
import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import com.toadzip.backend.region.domain.RegionCode;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 공고들의 오늘 접수 상태, 보일 접수 기간과 D-Day를 조회 SQL({@link ApplicationScheduleSql})로 한 번에 읽는다. */
@Repository
public class ApplicationProgressRepository {

    private static final String SELECT_SQL = """
            SELECT a.id, %s AS application_status,
            %s
            FROM announcements a
            %s
            WHERE a.id IN (:ids)
            """;
    private static final String WHOLE_ANNOUNCEMENT_SQL = progressSql(ScheduleScope.wholeAnnouncement());
    private static final String REGIONS_SQL = progressSql(ScheduleScope.regions(
            "string_to_array(:neighborhoodPrefixes, ',')", "string_to_array(:cityCountyDistrictCodes, ',')"));

    private final JdbcClient jdbc;

    public ApplicationProgressRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 공고의 모든 접수 일정으로 정한 진행 상황. */
    public Map<Long, ApplicationProgress> findAll(Collection<Long> announcementIds, LocalDate today) {
        if (announcementIds.isEmpty()) {
            return Map.of();
        }
        return read(jdbc.sql(WHOLE_ANNOUNCEMENT_SQL), announcementIds, today);
    }

    /** 단지가 없는 공통 일정과 요청한 지역 단지의 일정으로 정한 진행 상황. 지역이 없으면 공고의 모든 일정으로 정한다. */
    public Map<Long, ApplicationProgress> findAllInRegions(Collection<Long> announcementIds, Set<RegionCode> regionCodes,
            LocalDate today) {
        if (regionCodes.isEmpty()) {
            return findAll(announcementIds, today);
        }
        if (announcementIds.isEmpty()) {
            return Map.of();
        }
        ScheduleRegionCodes regions = ScheduleRegionCodes.of(regionCodes);
        return read(jdbc.sql(REGIONS_SQL).param("neighborhoodPrefixes", regions.neighborhoodPrefixes())
                .param("cityCountyDistrictCodes", regions.cityCountyDistrictCodes()), announcementIds, today);
    }

    private Map<Long, ApplicationProgress> read(JdbcClient.StatementSpec statement, Collection<Long> announcementIds,
            LocalDate today) {
        return statement.param("ids", announcementIds).param("today", today)
                .query((row, number) -> Map.entry(row.getLong("id"), ApplicationProgress.of(
                        ApplicationStatus.find(row.getString("application_status")).orElse(null),
                        row.getObject("application_start_date", LocalDate.class),
                        row.getObject("application_end_date", LocalDate.class),
                        row.getObject("confirmed_application_end_date", LocalDate.class), today)))
                .list().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private static String progressSql(ScheduleScope scope) {
        return SELECT_SQL.formatted(ApplicationScheduleSql.status("a", scope),
                ApplicationScheduleSql.displayPeriodColumns("a"), ApplicationScheduleSql.displayPeriodJoin("a", scope));
    }
}
