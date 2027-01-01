package com.toadzip.backend.announcement.repository;

import com.toadzip.backend.announcement.complex.domain.AnnouncementHousingComplex;
import com.toadzip.backend.announcement.complex.repository.UnlinkedComplexRegions;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementLifecycle;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.query.domain.AnnouncementProcessingStage;
import com.toadzip.backend.announcement.query.domain.AnnouncementSort;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementApplicationSchedule;
import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import com.toadzip.backend.announcement.schedule.domain.ClosedAnnouncementFollowUp;
import com.toadzip.backend.announcement.schedule.repository.ApplicationScheduleSql;
import com.toadzip.backend.announcement.schedule.repository.ScheduleRegionCodes;
import com.toadzip.backend.announcement.schedule.repository.ScheduleScope;
import com.toadzip.backend.global.persistence.LegacyStoredValue;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.dto.request.AdminSearch;
import com.toadzip.backend.region.domain.RegionCode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.hibernate.query.criteria.JpaExpression;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

@Repository
public class AnnouncementSearchRepository {

    private static final String ADMIN_OVERVIEW_SQL = """
            WITH overview AS (
                SELECT a.id, COALESCE(%s, 'UNKNOWN') AS application_status,
                    %s AS schedule_missing, %s AS supply_missing,
                    a.release_status = 'UNCONFIRMED' AS unconfirmed, %s AS processing_stage
                FROM announcements a
                %s
            )
            """.formatted(ApplicationScheduleSql.status("a", ScheduleScope.wholeAnnouncement()),
                    AnnouncementAttentionSql.scheduleMissing("a"), AnnouncementAttentionSql.supplyMissing("a"),
                    AnnouncementProcessingStageSql.stage("a"), AnnouncementProcessingStageSql.joins("a"));
    /** 마감 전은 접수마감·공고취소가 아닌 공고다. 일정 미정·조건부 접수도 처리할 일에 들어간다. */
    private static final String OPEN_SQL =
            "o.application_status NOT IN (" + ApplicationScheduleSql.finishedLiterals() + ")";
    private static final String OPEN_STAGE_COUNTS_SQL = ADMIN_OVERVIEW_SQL + """
            SELECT o.processing_stage AS stage, COUNT(*) AS count
            FROM overview o JOIN announcements a ON a.id = o.id WHERE a.admin_deleted = false AND
            """ + OPEN_SQL + " GROUP BY o.processing_stage";
    private static final String OPEN_NOT_EXTRACTED_SQL = ADMIN_OVERVIEW_SQL + """
            SELECT o.id FROM overview o JOIN announcements a ON a.id = o.id
            WHERE a.admin_deleted = false AND o.processing_stage = 'NOT_EXTRACTED' AND
            """ + OPEN_SQL;
    private static final String ADMIN_COUNTS_SQL = ADMIN_OVERVIEW_SQL + """
            SELECT COUNT(*) FILTER (WHERE application_status = %s) AS upcoming,
                COUNT(*) FILTER (WHERE application_status = %s) AS applying,
                COUNT(*) FILTER (WHERE application_status = %s) AS closed,
                COUNT(*) FILTER (WHERE application_status = %s) AS conditional,
                COUNT(*) FILTER (WHERE application_status = %s) AS cancelled,
                COUNT(*) FILTER (WHERE application_status = 'UNKNOWN') AS unknown,
                COUNT(*) FILTER (WHERE schedule_missing OR supply_missing OR unconfirmed) AS attention,
                COUNT(*) FILTER (WHERE schedule_missing) AS schedule_missing,
                COUNT(*) FILTER (WHERE supply_missing) AS supply_missing,
                COUNT(*) FILTER (WHERE unconfirmed) AS unconfirmed
            FROM overview o JOIN announcements a ON a.id = o.id WHERE a.admin_deleted = false
            """.formatted(ApplicationScheduleSql.literal(ApplicationStatus.BEFORE_APPLICATION),
                    ApplicationScheduleSql.literal(ApplicationStatus.APPLYING),
                    ApplicationScheduleSql.literal(ApplicationStatus.CLOSED),
                    ApplicationScheduleSql.literal(ApplicationStatus.CONDITIONAL),
                    ApplicationScheduleSql.literal(ApplicationStatus.CANCELLED));

    // Criteria에는 이름 붙은 인자를 쓸 수 없어 ?로 받은 값을 입력 행(schedule_input)에 두고, 공고는 id로 다시 읽는다.
    // 인자는 오늘, (지역 요청이면) 쉼표로 이은 읍면동 앞 8자리와 시군구 코드, 공고 id 순이다.
    private static final String SCHEDULE_ANNOUNCEMENT = "schedule_announcement";
    private static final String SCHEDULE_TODAY = "schedule_input.today";
    private static final String WHOLE_ANNOUNCEMENT_INPUT = "(SELECT cast(? as date) AS today) schedule_input";
    private static final String REGION_INPUT = "(SELECT cast(? as date) AS today,"
            + " cast(? as text) AS neighborhood_prefixes,"
            + " cast(? as text) AS city_county_district_codes) schedule_input";
    private static final ScheduleScope REGION_SCOPE = ScheduleRegionCodes.scope(
            "schedule_input.neighborhood_prefixes", "schedule_input.city_county_district_codes");
    private static final String WHOLE_ANNOUNCEMENT_STATUS_SQL =
            statusSql(WHOLE_ANNOUNCEMENT_INPUT, ScheduleScope.wholeAnnouncement());
    private static final String REGION_STATUS_SQL = statusSql(REGION_INPUT, REGION_SCOPE);
    // 마감순 정렬 순서: 접수중 0, 조건부 1, 접수 전 2, 그 밖(마감·취소·모름) 3.
    private static final String DEADLINE_PRIORITY = "CASE deadline.application_status"
            + " WHEN " + ApplicationScheduleSql.literal(ApplicationStatus.APPLYING) + " THEN 0"
            + " WHEN " + ApplicationScheduleSql.literal(ApplicationStatus.CONDITIONAL) + " THEN 1"
            + " WHEN " + ApplicationScheduleSql.literal(ApplicationStatus.BEFORE_APPLICATION) + " THEN 2 ELSE 3 END";
    // 마감순 정렬 날짜: 접수 전은 보일 시작일, 접수중·조건부는 보일 종료일, 그 밖은 오늘.
    private static final String DEADLINE_DATE = "CASE deadline.application_status"
            + " WHEN " + ApplicationScheduleSql.literal(ApplicationStatus.BEFORE_APPLICATION)
            + " THEN deadline.application_start_date"
            + " WHEN " + ApplicationScheduleSql.literal(ApplicationStatus.APPLYING)
            + " THEN deadline.application_end_date"
            + " WHEN " + ApplicationScheduleSql.literal(ApplicationStatus.CONDITIONAL)
            + " THEN deadline.application_end_date ELSE deadline.today END";
    private static final String WHOLE_ANNOUNCEMENT_DEADLINE_PRIORITY_SQL =
            deadlineSql(DEADLINE_PRIORITY, WHOLE_ANNOUNCEMENT_INPUT, ScheduleScope.wholeAnnouncement());
    private static final String REGION_DEADLINE_PRIORITY_SQL =
            deadlineSql(DEADLINE_PRIORITY, REGION_INPUT, REGION_SCOPE);
    private static final String WHOLE_ANNOUNCEMENT_DEADLINE_DATE_SQL =
            deadlineSql(DEADLINE_DATE, WHOLE_ANNOUNCEMENT_INPUT, ScheduleScope.wholeAnnouncement());
    private static final String REGION_DEADLINE_DATE_SQL = deadlineSql(DEADLINE_DATE, REGION_INPUT, REGION_SCOPE);
    private static final String FOLLOW_UP_OPEN_SQL = "(SELECT "
            + ApplicationScheduleSql.followUpOpen("follow_up_announcement", "follow_up_input.cutoff")
            + " FROM announcements follow_up_announcement, (SELECT cast(? as date) AS cutoff) follow_up_input"
            + " WHERE follow_up_announcement.id = ?)";

    private final EntityManager entityManager;
    private final UnlinkedComplexRegions unlinkedRegions;

    public AnnouncementSearchRepository(EntityManager entityManager, UnlinkedComplexRegions unlinkedRegions) {
        this.entityManager = entityManager;
        this.unlinkedRegions = unlinkedRegions;
    }

    /**
     * applicationStatus는 접수 상태 하나이거나 OPEN(마감 전)이다. stage는 처리 단계 코드이며 빈 값이면 거르지 않는다.
     */
    public Page<Announcement> searchAdmin(AdminSearch search, long complexId, String status, String attention,
            String stage, LocalDate today) {
        String where = AnnouncementRepository.ADMIN_SEARCH_FROM.replace(" FROM announcements c ",
                " FROM announcements c JOIN overview o ON o.id = c.id ")
                + " AND (:applicationStatus = '' OR o.application_status = :applicationStatus"
                + " OR (:applicationStatus = 'OPEN' AND " + OPEN_SQL + "))"
                + " AND (:stage = '' OR o.processing_stage = :stage)"
                + " AND (:attention = '' OR (:attention = 'ANY' AND (o.schedule_missing OR o.supply_missing"
                + " OR o.unconfirmed)) OR (:attention = 'SCHEDULE_MISSING' AND o.schedule_missing)"
                + " OR (:attention = 'SUPPLY_MISSING' AND o.supply_missing)"
                + " OR (:attention = 'UNCONFIRMED' AND o.unconfirmed))";
        Query count = bindAdmin(entityManager.createNativeQuery(ADMIN_OVERVIEW_SQL + "SELECT count(*)" + where),
                search, complexId, status, attention, today).setParameter("stage", stage);
        Query query = bindAdmin(entityManager.createNativeQuery(ADMIN_OVERVIEW_SQL + "SELECT c.*" + where
                + " ORDER BY c.created_at DESC NULLS LAST, c.id DESC", Announcement.class),
                search, complexId, status, attention, today).setParameter("stage", stage);
        query.setFirstResult(search.page() * search.pageSize()).setMaxResults(search.pageSize());
        @SuppressWarnings("unchecked")
        List<Announcement> items = query.getResultList();
        return new PageImpl<>(items, PageRequest.of(search.page(), search.pageSize()),
                ((Number) count.getSingleResult()).longValue());
    }

    private Query bindAdmin(Query query, AdminSearch search, long complexId, String status, String attention,
            LocalDate today) {
        return query.setParameter("keyword", search.pattern()).setParameter("identifier", search.identifier())
                .setParameter("provider", search.providerCode()).setParameter("providerLegacy", search.providerLegacy())
                .setParameter("rental", search.rentalCode()).setParameter("rentalLegacy", search.rentalLegacy())
                .setParameter("region", search.regionCode()).setParameter("deleted", search.deleted())
                .setParameter("review", search.review()).setParameter("unconfirmed", search.unconfirmed())
                .setParameter("complexId", complexId).setParameter("applicationStatus", status)
                .setParameter("attention", attention).setParameter("today", today);
    }

    public record AdminStatus(long id, String applicationStatus, List<String> attentionReasons,
            String processingStage, LocalDate startDate, LocalDate endDate) { }

    public List<AdminStatus> adminStatuses(List<Long> ids, LocalDate today) {
        if (ids.isEmpty()) { return List.of(); }
        String sql = ADMIN_OVERVIEW_SQL + "SELECT o.*, application_period.start_date, application_period.end_date, "
                + "a.application_schedule_reviewed, a.application_start_date, a.application_end_date"
                + " FROM overview o JOIN announcements a ON a.id = o.id "
                + ApplicationScheduleSql.displayPeriodJoin("a", ScheduleScope.wholeAnnouncement())
                + " WHERE o.id IN (:ids)";
        @SuppressWarnings("unchecked")
        List<Tuple> rows = entityManager.createNativeQuery(sql, Tuple.class)
                .setParameter("today", today).setParameter("ids", ids).getResultList();
        return rows.stream().map(row -> {
            var reasons = new ArrayList<String>();
            if (Boolean.TRUE.equals(row.get("schedule_missing"))) { reasons.add("SCHEDULE_MISSING"); }
            if (Boolean.TRUE.equals(row.get("supply_missing"))) { reasons.add("SUPPLY_MISSING"); }
            if (Boolean.TRUE.equals(row.get("unconfirmed"))) { reasons.add("UNCONFIRMED"); }
            String start = "application_start_date";
            String end = "application_end_date";
            if (Boolean.TRUE.equals(row.get("application_schedule_reviewed"))) {
                start = "start_date";
                end = "end_date";
            }
            return new AdminStatus(((Number) row.get("id")).longValue(), row.get("application_status", String.class),
                    List.copyOf(reasons), row.get("processing_stage", String.class), date(row.get(start)),
                    date(row.get(end)));
        }).toList();
    }

    private LocalDate date(Object value) {
        if (value == null) { return null; }
        if (value instanceof LocalDate date) { return date; }
        return ((Date) value).toLocalDate();
    }

    public AdminCounts countForAdmin(LocalDate today) {
        Tuple row = (Tuple) entityManager.createNativeQuery(ADMIN_COUNTS_SQL, Tuple.class)
                .setParameter("today", today).getSingleResult();
        return new AdminCounts(aggregateCount(row, "upcoming"), aggregateCount(row, "applying"),
                aggregateCount(row, "closed"), aggregateCount(row, "conditional"), aggregateCount(row, "cancelled"),
                aggregateCount(row, "unknown"), aggregateCount(row, "attention"),
                aggregateCount(row, "schedule_missing"),
                aggregateCount(row, "supply_missing"), aggregateCount(row, "unconfirmed"));
    }

    /** 휴지통을 뺀 마감 전 공고를 처리 단계별로 센다. 없는 단계도 0으로 넣는다. */
    public Map<String, Long> countOpenStages(LocalDate today) {
        @SuppressWarnings("unchecked")
        List<Tuple> rows = entityManager.createNativeQuery(OPEN_STAGE_COUNTS_SQL, Tuple.class)
                .setParameter("today", today).getResultList();
        Map<String, Long> counts = new LinkedHashMap<>();
        AnnouncementProcessingStage.VALUES.forEach(stage -> counts.put(stage, 0L));
        rows.forEach(row -> counts.put(row.get("stage", String.class), aggregateCount(row, "count")));
        return counts;
    }

    /**
     * 휴지통을 뺀 마감 전 공고 중 PDF 첨부가 있는데 추출한 적이 없는(추출 전) 공고를 최근 공고부터 고른다. excluded는 SQL에서 빼서,
     * 건너뛸 공고가 limit을 다 차지해 그보다 오래된 공고가 영영 뽑히지 않는 일이 없게 한다.
     */
    public List<Long> findOpenNotExtracted(LocalDate today, Collection<Long> excluded, int limit) {
        String exclusion = "";
        if (!excluded.isEmpty()) {
            exclusion = " AND a.id NOT IN (:excluded)";
        }
        String sql = OPEN_NOT_EXTRACTED_SQL + exclusion + " ORDER BY a.id DESC LIMIT :limit";
        Query query = entityManager.createNativeQuery(sql)
                .setParameter("today", today).setParameter("limit", limit);
        if (!excluded.isEmpty()) {
            query.setParameter("excluded", excluded);
        }
        @SuppressWarnings("unchecked")
        List<Number> ids = query.getResultList();
        return ids.stream().map(Number::longValue).toList();
    }

    private long aggregateCount(Tuple row, String column) {
        return row.get(column, Number.class).longValue();
    }

    public List<Announcement> findLatestLeaves(
            AnnouncementSearchCondition condition,
            LocalDate cursorPostedDate,
            Long cursorId,
            int limit
    ) {
        return findLatestLeaves(condition, cursorPostedDate, cursorId, limit, AnnouncementSort.LATEST);
    }

    public List<Announcement> findLatestLeaves(AnnouncementSearchCondition condition, LocalDate cursorPostedDate,
            Long cursorId, int limit, AnnouncementSort sort) {
        boolean ascending = sort.publicationAscending();
        HibernateCriteriaBuilder criteriaBuilder = (HibernateCriteriaBuilder) entityManager.getCriteriaBuilder();
        CriteriaQuery<Announcement> query = criteriaBuilder.createQuery(Announcement.class);
        Root<Announcement> announcement = query.from(Announcement.class);
        List<Predicate> predicates = searchPredicates(criteriaBuilder, query, announcement, condition);
        addCursorPredicate(criteriaBuilder, announcement, cursorPostedDate, cursorId, predicates, ascending);

        query.select(announcement)
                .where(predicates.toArray(Predicate[]::new))
                .orderBy(
                        sortOrder(criteriaBuilder, announcement.get("postedDate"), ascending),
                        sortOrder(criteriaBuilder, announcement.get("id"), ascending)
                );

        return entityManager.createQuery(query)
                .setMaxResults(limit)
                .getResultList();
    }

    public List<AnnouncementDeadlineRow> findSortedLeaves(
            AnnouncementSearchCondition condition, Integer cursorPriority, LocalDate cursorSortDate,
            LocalDate cursorPostedDate, Long cursorId, int limit, AnnouncementSort sort
    ) {
        boolean byPublication = sort.ordersByPublicationFirst();
        boolean ascending = sort.deadlineAscending();
        boolean publicationAscending = sort.publicationAscending();
        HibernateCriteriaBuilder builder = (HibernateCriteriaBuilder) entityManager.getCriteriaBuilder();
        CriteriaQuery<Tuple> query = builder.createTupleQuery();
        Root<Announcement> announcement = query.from(Announcement.class);
        List<Predicate> predicates = searchPredicates(builder, query, announcement, condition);
        DeadlineExpressions order = deadlineExpressions(builder, announcement, condition);
        if (sort.ordersByLastSchedule()) {
            // 확인된 접수 일정이 있어도 공고의 접수 종료일은 가장 늦은 일정 종료일로 맞춰져 있다.
            order = new DeadlineExpressions(order.priority(), scheduleDate(announcement, "applicationEndDate"));
        }
        if (cursorPriority != null && byPublication) {
            Predicate laterDeadline = builder.or(builder.greaterThan(order.priority(), cursorPriority),
                    builder.and(builder.equal(order.priority(), cursorPriority),
                            builder.greaterThan(order.date(), cursorSortDate)),
                    builder.and(builder.equal(order.priority(), cursorPriority),
                            builder.equal(order.date(), cursorSortDate),
                            afterCursor(builder, announcement.get("id"), cursorId, publicationAscending)));
            predicates.add(builder.or(afterCursor(builder, announcement.get("postedDate"),
                            cursorPostedDate, publicationAscending),
                    builder.and(builder.equal(announcement.get("postedDate"), cursorPostedDate), laterDeadline)));
        }
        if (cursorPriority != null && !byPublication) {
            Predicate laterPublication = builder.or(afterCursor(builder,
                    announcement.get("postedDate"), cursorPostedDate, publicationAscending),
                    builder.and(builder.equal(announcement.get("postedDate"), cursorPostedDate),
                            afterCursor(builder, announcement.get("id"), cursorId, publicationAscending)));
            predicates.add(builder.or(builder.greaterThan(order.priority(), cursorPriority),
                    builder.and(builder.equal(order.priority(), cursorPriority),
                            afterCursor(builder, order.date(), cursorSortDate, ascending)),
                    builder.and(builder.equal(order.priority(), cursorPriority),
                            builder.equal(order.date(), cursorSortDate), laterPublication)));
        }
        List<Order> orders = new ArrayList<>();
        if (byPublication) {
            orders.add(sortOrder(builder, announcement.get("postedDate"), publicationAscending));
        }
        orders.add(builder.asc(order.priority()));
        orders.add(sortOrder(builder, order.date(), ascending));
        if (!byPublication) {
            orders.add(sortOrder(builder, announcement.get("postedDate"), publicationAscending));
        }
        orders.add(sortOrder(builder, announcement.get("id"), publicationAscending));
        query.multiselect(announcement, order.priority(), order.date())
                .where(predicates.toArray(Predicate[]::new))
                .orderBy(orders);
        return entityManager.createQuery(query).setMaxResults(limit).getResultList().stream()
                .map(row -> new AnnouncementDeadlineRow(row.get(0, Announcement.class),
                        row.get(1, Integer.class), row.get(2, LocalDate.class)))
                .toList();
    }

    // 접수 상태와 보일 기간은 조회 SQL(ApplicationScheduleSql)이 정하고, 여기서는 정렬 순서와 정렬 날짜만 고른다.
    private DeadlineExpressions deadlineExpressions(HibernateCriteriaBuilder builder, Root<Announcement> announcement,
            AnnouncementSearchCondition condition) {
        return new DeadlineExpressions(
                scheduleExpression(builder, announcement, condition, Integer.class,
                        WHOLE_ANNOUNCEMENT_DEADLINE_PRIORITY_SQL, REGION_DEADLINE_PRIORITY_SQL),
                scheduleExpression(builder, announcement, condition, LocalDate.class,
                        WHOLE_ANNOUNCEMENT_DEADLINE_DATE_SQL, REGION_DEADLINE_DATE_SQL));
    }

    private record DeadlineExpressions(Expression<Integer> priority, Expression<LocalDate> date) {
    }

    /** 공고 한 건이 같은 조건의 공개 목록에 들어가는지. 목록 조회와 같은 조건식을 쓴다. */
    public boolean isListed(long announcementId, AnnouncementSearchCondition condition) {
        HibernateCriteriaBuilder criteriaBuilder = (HibernateCriteriaBuilder) entityManager.getCriteriaBuilder();
        CriteriaQuery<Long> query = criteriaBuilder.createQuery(Long.class);
        Root<Announcement> announcement = query.from(Announcement.class);
        List<Predicate> predicates = searchPredicates(criteriaBuilder, query, announcement, condition);
        predicates.add(criteriaBuilder.equal(announcement.get("id"), announcementId));
        query.select(criteriaBuilder.count(announcement)).where(predicates.toArray(Predicate[]::new));
        return entityManager.createQuery(query).getSingleResult() > 0;
    }

    public long countLatestLeaves(AnnouncementSearchCondition condition) {
        HibernateCriteriaBuilder criteriaBuilder = (HibernateCriteriaBuilder) entityManager.getCriteriaBuilder();
        CriteriaQuery<Long> query = criteriaBuilder.createQuery(Long.class);
        Root<Announcement> announcement = query.from(Announcement.class);
        List<Predicate> predicates = searchPredicates(criteriaBuilder, query, announcement, condition);
        query.select(criteriaBuilder.count(announcement)).where(predicates.toArray(Predicate[]::new));
        return entityManager.createQuery(query).getSingleResult();
    }

    private List<Predicate> searchPredicates(
            HibernateCriteriaBuilder criteriaBuilder,
            CriteriaQuery<?> query,
            Root<Announcement> announcement,
            AnnouncementSearchCondition condition
    ) {
        List<Predicate> predicates = new ArrayList<>();
        addVisibilityPredicates(criteriaBuilder, query, announcement, predicates);
        addDirectFilterPredicates(criteriaBuilder, announcement, condition, predicates);
        addDerivedFilterPredicates(criteriaBuilder, query, announcement, condition, predicates);
        return predicates;
    }

    private void addVisibilityPredicates(
            HibernateCriteriaBuilder criteriaBuilder,
            CriteriaQuery<?> query,
            Root<Announcement> announcement,
            List<Predicate> predicates
    ) {
        predicates.add(criteriaBuilder.isFalse(announcement.get("adminDeleted")));
        predicates.add(criteriaBuilder.equal(announcement.get("lifecycle"), AnnouncementLifecycle.CONFIRMED));
        predicates.add(storedValueIn(
                criteriaBuilder,
                announcement.get("status"),
                Set.of(AnnouncementPublicationType.ORIGINAL, AnnouncementPublicationType.CORRECTION)
        ));
        predicates.add(criteriaBuilder.or(
                storedValueIn(
                        criteriaBuilder,
                        announcement.get("status"),
                        Set.of(AnnouncementPublicationType.ORIGINAL)
                ),
                criteriaBuilder.isNotNull(announcement.get("previousAnnouncement"))
        ));

        Subquery<Long> successorQuery = query.subquery(Long.class);
        Root<Announcement> successor = successorQuery.from(Announcement.class);
        successorQuery.select(successor.get("id"))
                .where(criteriaBuilder.equal(successor.get("previousAnnouncement"), announcement),
                        criteriaBuilder.isFalse(successor.get("adminDeleted")),
                        criteriaBuilder.equal(successor.get("lifecycle"), AnnouncementLifecycle.CONFIRMED));
        predicates.add(criteriaBuilder.not(criteriaBuilder.exists(successorQuery)));
    }

    private void addDirectFilterPredicates(
            HibernateCriteriaBuilder criteriaBuilder,
            Root<Announcement> announcement,
            AnnouncementSearchCondition condition,
            List<Predicate> predicates
    ) {
        if (condition.keyword() != null) {
            predicates.add(criteriaBuilder.like(
                    criteriaBuilder.lower(announcement.get("name")),
                    escapedLikePattern(condition.keyword()),
                    '\\'
            ));
        }
        if (hasValues(condition.rentalTypes())) {
            predicates.add(storedValueIn(criteriaBuilder, announcement.get("supplyType"), condition.rentalTypes()));
        }
        if (hasValues(condition.publicationTypes())) {
            predicates.add(storedValueIn(criteriaBuilder, announcement.get("status"), condition.publicationTypes()));
        }
        if (hasValues(condition.agencyCodes())) {
            predicates.add(storedValueIn(criteriaBuilder, announcement.get("provider"), condition.agencyCodes()));
        }
        if (hasValues(condition.recruitmentTypes())) {
            predicates.add(storedValueIn(
                    criteriaBuilder,
                    announcement.get("recruitmentType"),
                    condition.recruitmentTypes()
            ));
        }
    }

    private void addCursorPredicate(
            HibernateCriteriaBuilder criteriaBuilder,
            Root<Announcement> announcement,
            LocalDate cursorPostedDate,
            Long cursorId,
            List<Predicate> predicates,
            boolean ascending
    ) {
        if (cursorPostedDate != null && cursorId != null) {
            predicates.add(criteriaBuilder.or(
                    afterCursor(criteriaBuilder, announcement.get("postedDate"), cursorPostedDate, ascending),
                    criteriaBuilder.and(
                            criteriaBuilder.equal(announcement.get("postedDate"), cursorPostedDate),
                            afterCursor(criteriaBuilder, announcement.get("id"), cursorId, ascending)
                    )
            ));
        }
    }

    private Order sortOrder(HibernateCriteriaBuilder builder, Expression<?> expression, boolean ascending) {
        if (ascending) {
            return builder.asc(expression);
        }
        return builder.desc(expression);
    }

    private <T extends Comparable<? super T>> Predicate afterCursor(HibernateCriteriaBuilder builder,
            Expression<T> expression, T value, boolean ascending) {
        if (ascending) {
            return builder.greaterThan(expression, value);
        }
        return builder.lessThan(expression, value);
    }

    private void addDerivedFilterPredicates(
            HibernateCriteriaBuilder criteriaBuilder,
            CriteriaQuery<?> query,
            Root<Announcement> announcement,
            AnnouncementSearchCondition condition,
            List<Predicate> predicates
    ) {
        addApplicationStatusPredicate(criteriaBuilder, announcement, condition, predicates);
        addApplicationPeriodPredicates(criteriaBuilder, query, announcement, condition, predicates);
        addRegionPredicate(criteriaBuilder, query, announcement, condition, predicates);
    }

    private void addApplicationStatusPredicate(
            HibernateCriteriaBuilder criteriaBuilder,
            Root<Announcement> announcement,
            AnnouncementSearchCondition condition,
            List<Predicate> predicates
    ) {
        if (!hasValues(condition.applicationStatuses()) || condition.today() == null) {
            return;
        }
        Set<ApplicationStatus> requested = condition.applicationStatuses().stream()
                .filter(applicationStatus -> applicationStatus != ApplicationStatus.CANCELLED)
                .collect(Collectors.toUnmodifiableSet());
        if (requested.isEmpty()) {
            return;
        }

        Expression<String> status = applicationStatus(criteriaBuilder, announcement, condition);
        List<Predicate> statusPredicates = new ArrayList<>();
        List<String> openStatuses = requested.stream()
                .filter(applicationStatus -> applicationStatus != ApplicationStatus.CLOSED)
                .map(ApplicationStatus::name)
                .toList();
        if (!openStatuses.isEmpty()) {
            statusPredicates.add(status.in(openStatuses));
        }
        if (requested.contains(ApplicationStatus.CLOSED)) {
            // 마감 공고는 마지막 일정이 아직 남아 있을 때만 목록에 남는다.
            statusPredicates.add(criteriaBuilder.and(
                    criteriaBuilder.equal(status, ApplicationStatus.CLOSED.name()),
                    criteriaBuilder.isTrue(followUpOpen(criteriaBuilder, announcement, condition.today()))));
        }
        predicates.add(criteriaBuilder.or(statusPredicates.toArray(Predicate[]::new)));
    }

    private Expression<String> applicationStatus(HibernateCriteriaBuilder builder, Root<Announcement> announcement,
            AnnouncementSearchCondition condition) {
        return scheduleExpression(builder, announcement, condition, String.class, WHOLE_ANNOUNCEMENT_STATUS_SQL,
                REGION_STATUS_SQL);
    }

    // 조회 SQL을 그대로 끼운다. 요청 지역이 있으면 그 지역 단지의 일정으로, 없으면 공고의 모든 일정으로 정한다.
    private <T> Expression<T> scheduleExpression(HibernateCriteriaBuilder builder, Root<Announcement> announcement,
            AnnouncementSearchCondition condition, Class<T> type, String wholeAnnouncementSql, String regionSql) {
        Expression<LocalDate> today = builder.literal(condition.today());
        if (!hasValues(condition.regionCodes())) {
            return builder.sql(wholeAnnouncementSql, type, today, announcement.get("id"));
        }
        ScheduleRegionCodes regions = ScheduleRegionCodes.of(condition.regionCodes());
        return builder.sql(regionSql, type, today, builder.literal(regions.neighborhoodPrefixes()),
                builder.literal(regions.cityCountyDistrictCodes()), announcement.get("id"));
    }

    private static String statusSql(String input, ScheduleScope scope) {
        return "(" + scheduleRow(ApplicationScheduleSql.status(SCHEDULE_ANNOUNCEMENT, scope, SCHEDULE_TODAY), input, "")
                + ")";
    }

    // 접수 상태와 보일 기간을 한 행(deadline)으로 낸 뒤 그 행에서 정렬 값을 고른다.
    private static String deadlineSql(String orderExpression, String input, ScheduleScope scope) {
        String progress = scheduleRow(ApplicationScheduleSql.status(SCHEDULE_ANNOUNCEMENT, scope, SCHEDULE_TODAY)
                        + " AS application_status, "
                        + ApplicationScheduleSql.displayPeriodColumns(SCHEDULE_ANNOUNCEMENT, SCHEDULE_TODAY)
                        + ", " + SCHEDULE_TODAY + " AS today",
                input, ApplicationScheduleSql.displayPeriodJoin(SCHEDULE_ANNOUNCEMENT, scope, SCHEDULE_TODAY));
        return "(SELECT " + orderExpression + " FROM (" + progress + ") deadline)";
    }

    // 표시 기간 조인(LATERAL)이 공고와 입력 행을 함께 보도록 쉼표 대신 CROSS JOIN으로 잇는다.
    private static String scheduleRow(String select, String input, String joins) {
        return "SELECT " + select + " FROM announcements " + SCHEDULE_ANNOUNCEMENT + " CROSS JOIN " + input + " "
                + joins + " WHERE " + SCHEDULE_ANNOUNCEMENT + ".id = ?";
    }

    private Expression<Boolean> followUpOpen(HibernateCriteriaBuilder builder, Root<Announcement> announcement,
            LocalDate today) {
        return builder.sql(FOLLOW_UP_OPEN_SQL, Boolean.class,
                builder.literal(ClosedAnnouncementFollowUp.cutoff(today)), announcement.get("id"));
    }

    private void addApplicationPeriodPredicates(
            HibernateCriteriaBuilder criteriaBuilder,
            CriteriaQuery<?> query,
            Root<Announcement> announcement,
            AnnouncementSearchCondition condition,
            List<Predicate> predicates
    ) {
        if (condition.applicationFrom() == null && condition.applicationTo() == null) {
            return;
        }
        List<Predicate> legacy = new ArrayList<>();
        if (condition.applicationFrom() != null) {
            legacy.add(criteriaBuilder.greaterThanOrEqualTo(
                    scheduleDate(announcement, "applicationEndDate"), condition.applicationFrom()));
        }
        if (condition.applicationTo() != null) {
            legacy.add(criteriaBuilder.lessThanOrEqualTo(
                    scheduleDate(announcement, "applicationStartDate"), condition.applicationTo()));
        }
        predicates.add(criteriaBuilder.or(
                criteriaBuilder.and(criteriaBuilder.isFalse(scheduleReviewed(announcement)),
                        criteriaBuilder.and(legacy.toArray(Predicate[]::new))),
                criteriaBuilder.and(criteriaBuilder.isTrue(scheduleReviewed(announcement)),
                        scheduleExists(criteriaBuilder, query, announcement, condition,
                                condition.applicationFrom(), condition.applicationTo()))
        ));
    }

    private static Path<Boolean> scheduleReviewed(Root<Announcement> announcement) {
        return announcement.get("adminCorrection").get("applicationScheduleReviewed");
    }

    private Predicate scheduleExists(
            HibernateCriteriaBuilder builder, CriteriaQuery<?> query,
            Root<Announcement> announcement, AnnouncementSearchCondition condition, LocalDate from, LocalDate to
    ) {
        Subquery<Long> scheduleQuery = query.subquery(Long.class);
        Root<AnnouncementApplicationSchedule> schedule = scheduleQuery.from(AnnouncementApplicationSchedule.class);
        List<Predicate> predicates = new ArrayList<>();
        predicates.add(builder.equal(schedule.get("announcement"), announcement));
        if (from != null) {
            predicates.add(builder.greaterThanOrEqualTo(schedule.get("endDate"), from));
        }
        if (to != null) {
            predicates.add(builder.lessThanOrEqualTo(schedule.get("startDate"), to));
        }
        if (hasValues(condition.regionCodes())) {
            Join<AnnouncementApplicationSchedule, HousingComplex> complex = schedule.join(
                    "housingComplex", JoinType.LEFT);
            predicates.add(builder.or(builder.isNull(schedule.get("housingComplex")),
                    regionPredicate(builder, complex, condition.regionCodes())));
        }
        scheduleQuery.select(schedule.get("id")).where(predicates.toArray(Predicate[]::new));
        return builder.exists(scheduleQuery);
    }

    private void addRegionPredicate(
            HibernateCriteriaBuilder criteriaBuilder,
            CriteriaQuery<?> query,
            Root<Announcement> announcement,
            AnnouncementSearchCondition condition,
            List<Predicate> predicates
    ) {
        if (!hasValues(condition.regionCodes())) {
            return;
        }

        Subquery<Long> linkQuery = query.subquery(Long.class);
        Root<AnnouncementHousingComplex> link = linkQuery.from(AnnouncementHousingComplex.class);
        Join<AnnouncementHousingComplex, HousingComplex> housingComplex = link.join("housingComplex");
        linkQuery.select(link.get("housingComplexId"))
                .where(
                        criteriaBuilder.equal(link.get("announcement"), announcement),
                        regionPredicate(criteriaBuilder, housingComplex, condition.regionCodes())
                );
        Set<Long> unlinkedIds = unlinkedRegions.announcementIdsIn(condition.regionCodes());
        predicates.add(criteriaBuilder.or(criteriaBuilder.exists(linkQuery), announcement.get("id").in(unlinkedIds)));
    }

    private Predicate regionPredicate(HibernateCriteriaBuilder builder, Path<HousingComplex> complex,
            Set<RegionCode> codes) {
        Optional<Set<String>> prefixes = RegionCode.neighborhoodPrefixes(codes);
        if (prefixes.isPresent()) {
            return builder.substring(complex.get("address").get("legalDongCode"), 1, 8).in(prefixes.get());
        }
        return complex.get("address").get("cityCountyDistrictCode").in(RegionCode.values(codes));
    }

    private boolean hasValues(Collection<?> values) {
        return values != null && !values.isEmpty();
    }

    private String escapedLikePattern(String keyword) {
        String escapedKeyword = keyword
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escapedKeyword.toLowerCase(Locale.ROOT) + "%";
    }

    @SuppressWarnings("unchecked")
    private <T extends Enum<T> & LegacyStoredValue> Predicate storedValueIn(
            HibernateCriteriaBuilder criteriaBuilder,
            Path<T> path,
            Set<T> values
    ) {
        Set<String> storedValues = values.stream()
                .flatMap(value -> value.storedValues().stream())
                .collect(Collectors.toUnmodifiableSet());
        JpaExpression<T> expression = (JpaExpression<T>) path;
        return criteriaBuilder.cast(expression, String.class).in(storedValues);
    }

    public record AdminCounts(long upcoming, long applying, long closed, long conditional, long cancelled,
            long unknown, long attention, long scheduleMissing, long supplyMissing, long unconfirmed) {
    }

    /** 공고의 대표 접수 일정 날짜(applicationStartDate·applicationEndDate·winnerAnnouncementDate). */
    private static Path<LocalDate> scheduleDate(Path<?> announcement, String field) {
        return announcement.get("applicationSchedule").get(field);
    }
}
