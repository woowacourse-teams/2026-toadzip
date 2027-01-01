package com.toadzip.backend.announcement.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementApplicationSchedule;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementSchedule;
import com.toadzip.backend.announcement.schedule.domain.ApplicationScheduleState;
import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import com.toadzip.backend.announcement.schedule.domain.ScheduleType;
import com.toadzip.backend.announcement.schedule.dto.VerifiedApplicationSchedulesRequest;
import com.toadzip.backend.announcement.schedule.dto.VerifiedApplicationSchedulesRequest.Schedule;
import com.toadzip.backend.announcement.schedule.service.VerifiedApplicationScheduleService;
import com.toadzip.backend.announcement.supply.domain.SupplyCategory;
import com.toadzip.backend.announcement.supply.domain.SupplyRowSeed;
import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.global.config.TestClock;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * 접수 상태를 보이는 화면들이 같은 공고에 같은 답을 내는지 본다. 접수 상태는 저장하지 않고 조회 때 조회 SQL로 계산하며, 관리자 공고
 * 목록, 단지 목록·상세, 사용자 공고 목록의 상태 필터, 사용자 공고 목록·상세 응답이 모두 그 SQL을 범위만 바꿔 쓴다. 범위나 끼우는 방식이
 * 어긋나면 필터로 찾은 공고가 다른 상태로 보이므로, 같은 상황을 모든 화면의 API로 조회해 답을 맞춘다. 오늘은 2026-09-15다.
 * 마감 시각은 DB의 현재 시각과 견주므로 그 사례만 실제 오늘로 본다.
 */
@IntegrationTest
@Transactional
class ApplicationStatusParityIntegrationTest {

    private static final Set<ApplicationStatus> LIST_FILTERS = EnumSet.of(ApplicationStatus.BEFORE_APPLICATION,
            ApplicationStatus.APPLYING, ApplicationStatus.CONDITIONAL, ApplicationStatus.CLOSED);

    @Autowired private TestClock clock;
    @Autowired private WebApplicationContext context;
    @Autowired private AnnouncementRepository announcements;
    @Autowired private VerifiedApplicationScheduleService scheduleService;
    @Autowired private EntityManager entityManager;
    private MockMvc mvc;
    private int sequence;

    @BeforeEach
    void setUp() {
        // 공용 컨텍스트에서는 다른 테스트가 커밋한 행이 남아 결과에 섞이므로, 테스트 트랜잭션 안에서 비우고 끝나면 롤백한다.
        entityManager.createNativeQuery("TRUNCATE announcements, housing_complexes CASCADE").executeUpdate();
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        clock.fixAt(Instant.parse("2026-09-15T02:00:00Z"), ZoneId.of("Asia/Seoul"));
    }

    @Test
    void 접수_일정을_확인하지_않은_공고는_공고의_접수_기간으로_같은_상태를_낸다() throws Exception {
        assertSameAnswer(announcement(16, 30), ApplicationStatus.BEFORE_APPLICATION, 16, 30, 1);
        assertSameAnswer(announcement(15, 30), ApplicationStatus.APPLYING, 15, 30, 15);
        assertSameAnswer(announcement(1, 15), ApplicationStatus.APPLYING, 1, 15, 0);
        assertSameAnswer(announcement(1, 14), ApplicationStatus.CLOSED, 1, 14, null);
    }

    @Test
    void 오늘_걸린_확정_일정이_있으면_조건부_일정이_함께_걸려도_접수중이다() throws Exception {
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONFIRMED, 15, 16)),
                ApplicationStatus.APPLYING, 15, 16, 1);
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONDITIONAL, 14, 15),
                        schedule(ApplicationScheduleState.CONFIRMED, 15, 17)),
                ApplicationStatus.APPLYING, 15, 17, 2);
    }

    @Test
    void 오늘_걸린_일정이_조건부뿐이면_확정_일정이_뒤에_있어도_조건부다() throws Exception {
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONDITIONAL, 15, 15)),
                ApplicationStatus.CONDITIONAL, 15, 15, null);
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONDITIONAL, 14, 15),
                        schedule(ApplicationScheduleState.CONFIRMED, 20, 21)),
                ApplicationStatus.CONDITIONAL, 14, 15, null);
    }

    @Test
    void 오늘_걸린_일정이_없고_다음_일정이_있으면_공고중이다() throws Exception {
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONFIRMED, 13, 14),
                        schedule(ApplicationScheduleState.CONFIRMED, 17, 18)),
                ApplicationStatus.BEFORE_APPLICATION, 17, 18, 2);
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONFIRMED, 13, 14),
                        schedule(ApplicationScheduleState.CONDITIONAL, 17, 18)),
                ApplicationStatus.BEFORE_APPLICATION, 17, 18, null);
    }

    @Test
    void 모든_일정이_끝났으면_마감이고_가장_늦게_끝난_일정을_보인다() throws Exception {
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONFIRMED, 10, 11),
                        schedule(ApplicationScheduleState.CONDITIONAL, 12, 14)),
                ApplicationStatus.CLOSED, 12, 14, null);
    }

    @Test
    void 끝난_일정의_종료일이_같으면_더_일찍_시작한_일정을_보인다() throws Exception {
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONFIRMED, 10, 14),
                        schedule(ApplicationScheduleState.CONFIRMED, 12, 14)),
                ApplicationStatus.CLOSED, 10, 14, null);
    }

    @Test
    void 오늘_걸린_확정_일정이_여럿이면_가장_먼저_끝나는_일정을_보인다() throws Exception {
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONFIRMED, 6, 25),
                        schedule(ApplicationScheduleState.CONFIRMED, 14, 17),
                        schedule(ApplicationScheduleState.CONFIRMED, 16, 16)),
                ApplicationStatus.APPLYING, 14, 17, 2);
    }

    @Test
    void 오늘_걸린_일정의_종료일이_같으면_먼저_시작한_일정을_보인다() throws Exception {
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONFIRMED, 14, 17),
                        schedule(ApplicationScheduleState.CONFIRMED, 12, 17)),
                ApplicationStatus.APPLYING, 12, 17, 2);
    }

    @Test
    void 오늘_걸린_조건부_일정이_여럿이면_가장_먼저_끝나는_일정을_보인다() throws Exception {
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONDITIONAL, 13, 20),
                        schedule(ApplicationScheduleState.CONDITIONAL, 15, 17),
                        schedule(ApplicationScheduleState.CONFIRMED, 25, 30)),
                ApplicationStatus.CONDITIONAL, 15, 17, null);
    }

    @Test
    void 다음_일정이_여럿이면_가장_먼저_시작하는_일정을_보인다() throws Exception {
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONFIRMED, 6, 7),
                        schedule(ApplicationScheduleState.CONFIRMED, 20, 25),
                        schedule(ApplicationScheduleState.CONFIRMED, 17, 19)),
                ApplicationStatus.BEFORE_APPLICATION, 17, 19, 2);
    }

    @Test
    void 다음_일정이_조건부이면_뒤의_확정_일정으로_D_Day를_만들지_않는다() throws Exception {
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONDITIONAL, 16, 17),
                        schedule(ApplicationScheduleState.CONFIRMED, 20, 25)),
                ApplicationStatus.BEFORE_APPLICATION, 16, 17, null);
    }

    @Test
    void 다음_일정의_시작일이_같으면_길이나_입력_순서와_관계없이_확정_일정을_보인다() throws Exception {
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONDITIONAL, 16, 16),
                        schedule(ApplicationScheduleState.CONFIRMED, 16, 18)),
                ApplicationStatus.BEFORE_APPLICATION, 16, 18, 1);
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONFIRMED, 16, 18),
                        schedule(ApplicationScheduleState.CONDITIONAL, 16, 16)),
                ApplicationStatus.BEFORE_APPLICATION, 16, 18, 1);
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONDITIONAL, 16, 16),
                        schedule(ApplicationScheduleState.CONFIRMED, 16, 16)),
                ApplicationStatus.BEFORE_APPLICATION, 16, 16, 1);
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONFIRMED, 16, 16),
                        schedule(ApplicationScheduleState.CONDITIONAL, 16, 16)),
                ApplicationStatus.BEFORE_APPLICATION, 16, 16, 1);
    }

    @Test
    void 다음_확정_일정의_시작일이_같으면_먼저_끝나는_일정을_보인다() throws Exception {
        assertSameAnswer(reviewed(schedule(ApplicationScheduleState.CONFIRMED, 17, 25),
                        schedule(ApplicationScheduleState.CONFIRMED, 17, 19)),
                ApplicationStatus.BEFORE_APPLICATION, 17, 19, 2);
    }

    @Test
    void 접수_일정을_확인했는데_일정이_없으면_마감이고_보일_기간이_없다() throws Exception {
        Announcement announcement = announcements.saveAndFlush(fixture(21, 30).applicationPeriodConfirmed().build());

        assertSameAnswer(announcement, ApplicationStatus.CLOSED, null, null, null);
    }

    @Test
    void 접수_일정을_확인하지_않은_공고는_접수_일정이_있어도_공고의_접수_기간으로_정한다() throws Exception {
        Announcement announcement = announcement(16, 30);
        persistSchedule(announcement, ApplicationScheduleState.CONFIRMED, 6, 25);

        assertSameAnswer(announcement, ApplicationStatus.BEFORE_APPLICATION, 16, 30, 1);
    }

    @Test
    void 접수_일정을_확인한_취소공고는_일정이_있든_없든_취소이고_D_Day가_없다() throws Exception {
        Announcement withSchedule = reviewedCancellation();
        persistSchedule(withSchedule, ApplicationScheduleState.CONFIRMED, 14, 17);
        Announcement withoutSchedule = reviewedCancellation();

        for (Announcement cancellation : List.of(withSchedule, withoutSchedule)) {
            assertThat(sqlAnswer(cancellation).get("applicationStatus")).isEqualTo("CANCELLED");
            assertThat(detail(cancellation).get("applicationStatus")).isEqualTo("CANCELLED");
            assertThat(detail(cancellation).get("dDay")).isNull();
        }
    }

    @Test
    void 취소공고는_일정과_관계없이_취소다() throws Exception {
        Announcement original = announcement(15, 30);
        Announcement cancellation = announcements.saveAndFlush(fixture(15, 30)
                .revisionOf(original, original.getSourceAnnouncementIdentifier(),
                        AnnouncementPublicationType.CANCELLATION)
                .build());

        assertThat(sqlAnswer(cancellation).get("applicationStatus")).isEqualTo("CANCELLED");
        assertThat(detail(cancellation).get("applicationStatus")).isEqualTo("CANCELLED");
        assertThat(detail(cancellation).get("dDay")).isNull();
    }

    @Test
    void 단지마다_일정이_다르면_그_단지와_그_지역의_일정으로_같은_상태를_낸다() throws Exception {
        Announcement announcement = announcement(21, 30);
        HousingComplex applying = complex(announcement, "11140");
        HousingComplex conditional = complex(announcement, "11680");
        HousingComplex upcoming = complex(announcement, "11710");
        scheduleService.replace(announcement.getId(), new VerifiedApplicationSchedulesRequest(List.of(
                schedule(applying.getId(), ApplicationScheduleState.CONFIRMED, 15, 16),
                schedule(conditional.getId(), ApplicationScheduleState.CONDITIONAL, 15, 15),
                schedule(upcoming.getId(), ApplicationScheduleState.CONFIRMED, 18, 19))));
        entityManager.flush();

        assertSameAnswerIn(announcement, applying, ApplicationStatus.APPLYING, 15, 16, 1);
        assertSameAnswerIn(announcement, conditional, ApplicationStatus.CONDITIONAL, 15, 15, null);
        assertSameAnswerIn(announcement, upcoming, ApplicationStatus.BEFORE_APPLICATION, 18, 19, 3);
    }

    @Test
    void 오늘_마감_시각이_지난_공고는_목록_필터와_응답과_상세와_단지가_모두_마감이다() throws Exception {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
        clock.fixAt(Instant.now(), ZoneId.of("Asia/Seoul"));
        Announcement passed = lastDayAnnouncement(today, LocalTime.of(0, 1));
        Announcement remaining = lastDayAnnouncement(today, LocalTime.of(23, 59));

        assertLastDayStatus(passed, complex(passed, "11140"), ApplicationStatus.CLOSED);
        assertLastDayStatus(remaining, complex(remaining, "11680"), ApplicationStatus.APPLYING);
    }

    private void assertLastDayStatus(Announcement announcement, HousingComplex complex, ApplicationStatus expected)
            throws Exception {
        String regionCode = complex.getAddress().getCityCountyDistrictCode();
        List<String> complexStatuses = JsonPath.read(body(get("/api/v1/complexes").param("regionCode", regionCode)),
                "$.data.items[?(@.complexId == " + complex.getId()
                        + ")].representativeAnnouncement.applicationStatus");

        assertThat(sqlAnswer(announcement).get("applicationStatus")).as("조회 SQL 상태").isEqualTo(expected.name());
        assertThat(listedBy(announcement, null)).as("공고 목록 상태 필터").containsExactly(expected);
        assertThat(listItem(announcement, null).get("applicationStatus")).as("공고 목록").isEqualTo(expected.name());
        assertThat(detail(announcement).get("applicationStatus")).as("공고 상세").isEqualTo(expected.name());
        assertThat(complexStatuses).as("단지 목록").containsExactly(expected.name());
    }

    private Announcement lastDayAnnouncement(LocalDate today, LocalTime endTime) {
        Announcement announcement = announcements.saveAndFlush(fixture(1, 2)
                .applicationPeriod(today.minusDays(1), today).build());
        entityManager.persist(AnnouncementSchedule.create(announcement, ScheduleType.APPLICATION, "접수",
                today.minusDays(1).atTime(10, 0), today.atTime(endTime), 0));
        return announcement;
    }

    /** 공고 전체 일정으로 보는 곳들: 조회 SQL(관리자 공고 목록), 사용자 공고 목록의 상태 필터와 응답, 사용자 공고 상세. */
    private void assertSameAnswer(Announcement announcement, ApplicationStatus expected, Integer startDay,
            Integer endDay, Integer dDay) throws Exception {
        Map<String, Object> sql = sqlAnswer(announcement);
        Map<String, Object> listItem = listItem(announcement, null);
        Map<String, Object> detail = detail(announcement);

        assertThat(sql.get("applicationStatus")).as("조회 SQL 상태").isEqualTo(expected.name());
        assertThat(listedBy(announcement, null)).as("공고 목록 상태 필터").containsExactly(expected);
        assertThat(listItem.get("applicationStatus")).as("공고 목록 응답 상태").isEqualTo(expected.name());
        assertThat(detail.get("applicationStatus")).as("공고 상세 응답 상태").isEqualTo(expected.name());

        assertThat(sql.get("applicationStartDate")).as("조회 SQL 시작일").isEqualTo(dayText(startDay));
        assertThat(sql.get("applicationEndDate")).as("조회 SQL 종료일").isEqualTo(dayText(endDay));
        assertThat(listItem.get("applicationStartAt")).as("공고 목록 응답 시작일").isEqualTo(dayText(startDay));
        assertThat(listItem.get("applicationEndAt")).as("공고 목록 응답 종료일").isEqualTo(dayText(endDay));
        assertThat(listItem.get("dDay")).as("공고 목록 응답 D-Day").isEqualTo(dDay);
        assertThat(detail.get("dDay")).as("공고 상세 응답 D-Day").isEqualTo(dDay);
    }

    /** 한 단지나 그 단지의 지역 일정으로 보는 곳들: 조회 SQL(단지 목록·상세), 지역을 고른 사용자 공고 목록의 상태 필터와 응답. */
    private void assertSameAnswerIn(Announcement announcement, HousingComplex complex, ApplicationStatus expected,
            int startDay, int endDay, Integer dDay) throws Exception {
        String regionCode = complex.getAddress().getCityCountyDistrictCode();
        Map<String, Object> listItem = listItem(announcement, regionCode);
        List<Map<String, Object>> complexCards = JsonPath.read(
                body(get("/api/v1/complexes").param("regionCode", regionCode)
                        .param("southWestLat", "37").param("southWestLng", "126")
                        .param("northEastLat", "38").param("northEastLng", "128")),
                "$.data.items[?(@.complexId == " + complex.getId() + ")].representativeAnnouncement");
        assertThat(complexCards).as("단지 목록에 보이는 단지").hasSize(1);
        Map<String, Object> complexCard = complexCards.getFirst();
        Map<String, Object> complexDetail = JsonPath.read(body(get("/api/v1/complexes/{id}", complex.getId())),
                "$.data.currentAnnouncements[0]");

        assertThat(complexCard.get("applicationStatus")).as("단지 목록 상태").isEqualTo(expected.name());
        assertThat(complexDetail.get("applicationStatus")).as("단지 상세 상태").isEqualTo(expected.name());
        assertThat(listedBy(announcement, regionCode)).as("공고 목록 상태 필터").containsExactly(expected);
        assertThat(listItem.get("applicationStatus")).as("공고 목록 응답 상태").isEqualTo(expected.name());

        assertThat(complexDetail.get("applicationStartAt")).as("단지 상세 시작일").isEqualTo(day(startDay).toString());
        assertThat(complexDetail.get("applicationEndAt")).as("단지 상세 종료일").isEqualTo(day(endDay).toString());
        assertThat(listItem.get("applicationStartAt")).as("공고 목록 응답 시작일").isEqualTo(day(startDay).toString());
        assertThat(listItem.get("applicationEndAt")).as("공고 목록 응답 종료일").isEqualTo(day(endDay).toString());
        assertThat(complexCard.get("dDay")).as("단지 목록 D-Day").isEqualTo(dDay);
        assertThat(complexDetail.get("dDay")).as("단지 상세 D-Day").isEqualTo(dDay);
        assertThat(listItem.get("dDay")).as("공고 목록 응답 D-Day").isEqualTo(dDay);
    }

    /** 관리자 공고 목록은 조회 SQL이 계산한 상태와 표시 기간을 그대로 보인다. */
    private Map<String, Object> sqlAnswer(Announcement announcement) throws Exception {
        List<Map<String, Object>> items = JsonPath.read(body(get("/api/admin/announcements")),
                "$.data.items[?(@.id == " + announcement.getId() + ")].announcement");
        assertThat(items).as("관리자 공고 목록에 보이는 공고").hasSize(1);
        return items.getFirst();
    }

    /** 상태 필터를 하나씩 걸어 이 공고가 목록에 나오는 필터를 모은다. */
    private Set<ApplicationStatus> listedBy(Announcement announcement, String regionCode) throws Exception {
        Set<ApplicationStatus> listed = EnumSet.noneOf(ApplicationStatus.class);
        for (ApplicationStatus filter : LIST_FILTERS) {
            List<Integer> ids = JsonPath.read(
                    body(list(regionCode).param("applicationStatuses", filter.name())),
                    "$.data.items[*].announcementId");
            if (ids.contains(Math.toIntExact(announcement.getId()))) {
                listed.add(filter);
            }
        }
        return listed;
    }

    private Map<String, Object> listItem(Announcement announcement, String regionCode) throws Exception {
        List<Map<String, Object>> items = JsonPath.read(body(list(regionCode)),
                "$.data.items[?(@.announcementId == " + announcement.getId() + ")]");
        assertThat(items).as("공고 목록에 보이는 공고").hasSize(1);
        return items.getFirst();
    }

    private Map<String, Object> detail(Announcement announcement) throws Exception {
        return JsonPath.read(body(get("/api/v1/announcements/{id}", announcement.getId())), "$.data");
    }

    private MockHttpServletRequestBuilder list(String regionCode) {
        MockHttpServletRequestBuilder request = get("/api/v1/announcements");
        if (regionCode != null) {
            request.param("regionCode", regionCode);
        }
        return request;
    }

    private String body(MockHttpServletRequestBuilder request) throws Exception {
        entityManager.flush();
        return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private Announcement reviewed(Schedule... schedules) {
        Announcement announcement = announcement(21, 30);
        scheduleService.replace(announcement.getId(), new VerifiedApplicationSchedulesRequest(List.of(schedules)));
        return announcement;
    }

    private Schedule schedule(ApplicationScheduleState state, int startDay, int endDay) {
        return schedule(null, state, startDay, endDay);
    }

    private Schedule schedule(Long complexId, ApplicationScheduleState state, int startDay, int endDay) {
        return new Schedule(complexId, "순위 확인", state, "선순위 접수 결과에 따라 진행", day(startDay), day(endDay),
                null, null, "https://apply.lh.or.kr/notice.pdf", 6);
    }

    private Announcement reviewedCancellation() {
        Announcement original = announcement(15, 30);
        return announcements.saveAndFlush(fixture(1, 30)
                .revisionOf(original, original.getSourceAnnouncementIdentifier(),
                        AnnouncementPublicationType.CANCELLATION)
                .applicationPeriodConfirmed()
                .build());
    }

    // 관리 화면의 일정 확정을 거치지 않고 접수 일정 행만 넣는다(일정을 확인하지 않은 공고, 취소공고).
    private void persistSchedule(Announcement announcement, ApplicationScheduleState state, int startDay, int endDay) {
        entityManager.persist(AnnouncementApplicationSchedule.verified(announcement, null, "순위 확인", state,
                "선순위 접수 결과에 따라 진행", day(startDay), day(endDay), null, null,
                "https://apply.lh.or.kr/notice.pdf", 6));
        entityManager.flush();
    }

    private Announcement announcement(int startDay, int endDay) {
        return announcements.saveAndFlush(fixture(startDay, endDay).build());
    }

    private AnnouncementFixture fixture(int startDay, int endDay) {
        String panId = "20151223000%05d".formatted(++sequence);
        return AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("LH:" + panId)
                .name("접수 상태 대조 " + sequence)
                .recruitmentType(RecruitmentType.WAITLIST)
                .postedDate(LocalDate.of(2026, 9, 1))
                .applicationPeriod(day(startDay), day(endDay))
                .winnerAnnouncementDate(LocalDate.of(2026, 12, 31))
                .originalUrl("https://apply.lh.or.kr/lhapply/apply/wt/wrtanc/selectWrtancInfo.do?panId=" + panId);
    }

    private HousingComplex complex(Announcement announcement, String regionCode) {
        HousingComplex complex = HousingComplex.create("대조 단지 " + regionCode, "parity:" + regionCode,
                RentalType.NATIONAL_RENTAL, Address.create("주소", "1114010100100010000", "1114010100", "11", regionCode,
                        new BigDecimal("37.5"), new BigDecimal("127.0")),
                100, AgencyCode.LH, LocalDate.of(2020, 1, 1), "개별난방", "아파트", "계단식", true, 80, null, null);
        entityManager.persist(complex);
        entityManager.persist(SupplyRowSeed.create(entityManager, announcement, complex,
                null, 0, complex.getName(), "주택형", "1114010100100010000", null,
                SupplyCategory.NEW_SUPPLY));
        entityManager.flush();
        return complex;
    }

    private static LocalDate day(int dayOfMonth) {
        return LocalDate.of(2026, 9, dayOfMonth);
    }

    private static String dayText(Integer dayOfMonth) {
        if (dayOfMonth == null) {
            return null;
        }
        return day(dayOfMonth).toString();
    }
}
