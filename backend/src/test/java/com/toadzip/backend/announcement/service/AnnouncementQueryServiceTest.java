package com.toadzip.backend.announcement.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.domain.AttachmentType;
import com.toadzip.backend.announcement.attachment.repository.AnnouncementAttachmentRepository;
import com.toadzip.backend.announcement.complex.domain.AnnouncementComplex;
import com.toadzip.backend.announcement.complex.domain.AnnouncementHousingComplex;
import com.toadzip.backend.announcement.complex.repository.AnnouncementHousingComplexRepository;
import com.toadzip.backend.announcement.complex.repository.UnlinkedComplexRegions;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.domain.ReceptionMethod;
import com.toadzip.backend.announcement.domain.ReceptionPlace;
import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.announcement.dto.request.AnnouncementSearchRequest;
import com.toadzip.backend.announcement.dto.response.AnnouncementDetailResponse;
import com.toadzip.backend.announcement.dto.response.AnnouncementListItemResponse;
import com.toadzip.backend.announcement.dto.response.AnnouncementListResponse;
import com.toadzip.backend.announcement.dto.response.CalendarEventResponse;
import com.toadzip.backend.announcement.dto.response.SupplyRowResponse;
import com.toadzip.backend.announcement.dto.response.SupplyTargetResponse;
import com.toadzip.backend.announcement.exception.AnnouncementNotFoundException;
import com.toadzip.backend.announcement.exception.InvalidAnnouncementRequestException;
import com.toadzip.backend.announcement.query.domain.AnnouncementSort;
import com.toadzip.backend.announcement.repository.AnnouncementDeadlineRow;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.repository.AnnouncementSearchCondition;
import com.toadzip.backend.announcement.repository.AnnouncementSearchRepository;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementApplicationSchedule;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementSchedule;
import com.toadzip.backend.announcement.schedule.domain.ApplicationProgress;
import com.toadzip.backend.announcement.schedule.domain.ApplicationScheduleState;
import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import com.toadzip.backend.announcement.schedule.domain.ScheduleType;
import com.toadzip.backend.announcement.schedule.repository.AnnouncementApplicationScheduleRepository;
import com.toadzip.backend.announcement.schedule.repository.AnnouncementScheduleRepository;
import com.toadzip.backend.announcement.schedule.repository.ApplicationProgressRepository;
import com.toadzip.backend.announcement.supply.domain.SupplyCategory;
import com.toadzip.backend.announcement.supply.domain.SupplyQuota;
import com.toadzip.backend.announcement.supply.domain.SupplyRow;
import com.toadzip.backend.announcement.supply.domain.SupplyRowSeed;
import com.toadzip.backend.announcement.supply.domain.SupplyRowTarget;
import com.toadzip.backend.announcement.supply.domain.SupplySheet;
import com.toadzip.backend.announcement.supply.domain.SupplySheetFixture;
import com.toadzip.backend.announcement.supply.domain.SupplyType;
import com.toadzip.backend.announcement.home.service.RecruitedHomes;
import com.toadzip.backend.announcement.supply.service.AnnouncementSupplies;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.HousingTypeFixtures;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.maintenance.domain.MaintenanceFee;
import com.toadzip.backend.housing.maintenance.service.MaintenanceFeeReader;
import com.toadzip.backend.region.domain.RegionCode;
import com.toadzip.backend.region.exception.InvalidRegionCodeException;
import com.toadzip.backend.region.repository.RegionCodeResolver;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class AnnouncementQueryServiceTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    @Mock
    private AnnouncementRepository announcementRepository;

    @Mock
    private AnnouncementSearchRepository announcementSearchRepository;

    @Mock
    private AnnouncementApplicationScheduleRepository applicationScheduleRepository;

    @Mock
    private ApplicationProgressRepository progressRepository;

    @Mock
    private AnnouncementScheduleRepository announcementScheduleRepository;

    @Mock
    private AnnouncementAttachmentRepository announcementAttachmentRepository;

    @Mock
    private AnnouncementHousingComplexRepository links;

    @Mock
    private UnlinkedComplexRegions unlinkedRegions;

    @Mock
    private AnnouncementSupplies supplies;

    @Mock
    private RegionCodeResolver regionCodeResolver;

    private final AnnouncementCursorCodec announcementCursorCodec = new AnnouncementCursorCodec();
    private AnnouncementQueryService announcementQueryService;
    private final SupplySheetFixture sheet = new SupplySheetFixture();
    private final MaintenanceFeeReader maintenanceFees = mock(MaintenanceFeeReader.class);
    // 진행 상황 조회(조회 SQL)가 공고별로 돌려줄 값. 넣지 않은 공고는 상태를 모르는 값으로 돌려준다.
    private final Map<Long, ApplicationProgress> progresses = new LinkedHashMap<>();
    private long nextId;

    @BeforeEach
    void setUp() {
        lenient().when(supplies.read(anyCollection())).thenAnswer(invocation -> {
            Collection<Announcement> announcements = invocation.getArgument(0);
            Map<Long, AnnouncementSupplies.AnnouncementSupply> result = new LinkedHashMap<>();
            announcements.forEach(announcement -> result.put(announcement.getId(),
                    new AnnouncementSupplies.AnnouncementSupply(true, sheet.sheet(announcement.getId()))));
            return result;
        });
        lenient().when(supplies.read(any(Announcement.class))).thenAnswer(invocation -> {
            Announcement announcement = invocation.getArgument(0);
            return new AnnouncementSupplies.AnnouncementSupply(true, sheet.sheet(announcement.getId()));
        });
        lenient().when(progressRepository.findAllInRegions(anyCollection(), anySet(), any(LocalDate.class)))
                .thenAnswer(invocation -> progressesOf(invocation.getArgument(0)));
        lenient().when(progressRepository.findAll(anyCollection(), any(LocalDate.class)))
                .thenAnswer(invocation -> progressesOf(invocation.getArgument(0)));
        announcementQueryService = new AnnouncementQueryService(
                announcementRepository,
                applicationScheduleRepository,
                progressRepository,
                announcementSearchRepository,
                announcementScheduleRepository,
                announcementAttachmentRepository,
                links,
                unlinkedRegions,
                supplies,
                mock(RecruitedHomes.class),
                maintenanceFees,
                new AnnouncementResponseMapper(regionCodeResolver),
                announcementCursorCodec,
                fixedClock(),
                regionCodeResolver
        );
    }

    @Test
    void 목록은_저장소의_순서를_유지하며_공고_정보와_집계를_반환한다() {
        Announcement original = withId(createAnnouncement(
                "original",
                null,
                null,
                AnnouncementPublicationType.ORIGINAL,
                LocalDate.of(2026, 8, 1),
                LocalDate.of(2026, 8, 1),
                LocalDate.of(2026, 8, 9),
                null,
                null,
                1L
        ));
        Announcement correction = withId(createAnnouncement(
                "correction",
                original,
                "original",
                AnnouncementPublicationType.CORRECTION,
                LocalDate.of(2026, 8, 5),
                LocalDate.of(2026, 8, 1),
                LocalDate.of(2026, 8, 10),
                new BigDecimal("2.5000"),
                new BigDecimal("3.7500"),
                37L
        ));
        Announcement applying = withId(createAnnouncement(
                "applying",
                null,
                null,
                AnnouncementPublicationType.ORIGINAL,
                LocalDate.of(2026, 8, 4),
                LocalDate.of(2026, 8, 9),
                LocalDate.of(2026, 8, 11),
                null,
                null,
                3L
        ));
        Announcement beforeApplication = withId(createAnnouncement(
                "before",
                null,
                null,
                AnnouncementPublicationType.ORIGINAL,
                LocalDate.of(2026, 8, 3),
                LocalDate.of(2026, 8, 11),
                LocalDate.of(2026, 8, 12),
                null,
                null,
                4L
        ));
        Announcement closed = withId(createAnnouncement(
                "closed",
                null,
                null,
                AnnouncementPublicationType.ORIGINAL,
                LocalDate.of(2026, 8, 2),
                LocalDate.of(2026, 8, 1),
                LocalDate.of(2026, 8, 9),
                null,
                null,
                5L
        ));

        HousingComplex seoulComplex = withId(createComplex(
                "서울 단지",
                "seoul-complex",
                "11",
                "11140",
                null
        ));
        HousingComplex busanComplex = withId(createComplex(
                "부산 단지",
                "busan-complex",
                "26",
                "26110",
                "https://example.com/busan.png"
        ));
        HousingComplex unresolvedComplex = withId(createComplex(
                "미해결 단지",
                "unresolved-complex",
                "99",
                "99999",
                null
        ));
        List<SupplyRow> supplyRows = List.of(
                withId(createSupplyRow(correction, seoulComplex, null, "row-1", 0)),
                withId(createSupplyRow(correction, seoulComplex, null, "row-2", 1)),
                withId(createSupplyRow(correction, busanComplex, null, "row-3", 2)),
                withId(createSupplyRow(correction, null, null, "row-4", 3)),
                withId(createSupplyRow(correction, unresolvedComplex, null, "row-5", 4)),
                withId(createSupplyRow(correction, unresolvedComplex, null, "row-6", 5)),
                withId(createSupplyRow(applying, null, null, "all-null", 0)),
                withId(createSupplyRow(beforeApplication, null, null, "known-zero", 0))
        );
        List<Integer> counts = Arrays.asList(0, 0, 7, 3, 0, 0, null, 0);
        for (int index = 0; index < supplyRows.size(); index++) {
            sheet.row(supplyRows.get(index), counts.get(index));
        }
        when(announcementSearchRepository.findSortedLeaves(
                any(AnnouncementSearchCondition.class), isNull(), isNull(), isNull(), isNull(),
                eq(21), eq(AnnouncementSort.LATEST)
        )).thenReturn(sortedRows(List.of(correction, applying, beforeApplication, closed)));
        supplyRows.forEach(sheet::add);
        // 지역·단지 수·대표 이미지는 공고↔단지 연결(공고 단지)로 정한다. 공급행이 가리키는 단지가 아니다.
        List<AnnouncementHousingComplex> correctionLinks = List.of(link(correction, seoulComplex),
                link(correction, busanComplex), link(correction, unresolvedComplex));
        when(links.findAllByAnnouncementIdInOrderByAnnouncementIdAscHousingComplexIdAsc(List.of(
                correction.getId(), applying.getId(), beforeApplication.getId(), closed.getId()
        ))).thenReturn(correctionLinks);
        when(regionCodeResolver.resolve("11", "11140")).thenReturn(Optional.of("서울특별시 중구"));
        when(regionCodeResolver.resolve("26", "26110")).thenReturn(Optional.of("부산광역시 중구"));

        AnnouncementListResponse response = announcementQueryService.getAnnouncements(noFilters(), null, 20, AnnouncementSort.LATEST);

        assertFalse(response.hasNext());
        assertNull(response.nextCursor());
        assertEquals(
                List.of(
                        correction.getId(),
                        applying.getId(),
                        beforeApplication.getId(),
                        closed.getId()
                ),
                response.items().stream().map(AnnouncementListItemResponse::announcementId).toList()
        );
        AnnouncementListItemResponse correctionItem = response.items().getFirst();
        assertEquals(AnnouncementPublicationType.CORRECTION, correctionItem.publicationType());
        assertEquals(RentalType.HAPPY_HOUSING, correctionItem.rentalType());
        assertEquals(RecruitmentType.NEW, correctionItem.recruitmentType());
        assertEquals("correction 공고", correctionItem.title());
        assertEquals(List.of("서울특별시 중구", "부산광역시 중구"), correctionItem.regionNames());
        assertEquals(LocalDate.of(2026, 8, 5), correctionItem.publishedAt());
        assertEquals(37L, correctionItem.viewCount());
        assertEquals(3, correctionItem.supplyComplexCount());
        assertEquals(10, correctionItem.supplyHouseholdCount());
        assertEquals(AgencyCode.LH, correctionItem.agency().code());
        assertEquals("한국토지주택공사", correctionItem.agency().name());
        assertEquals(new BigDecimal("2.5000"), correctionItem.actualCompetitionRate());
        assertEquals(new BigDecimal("3.7500"), correctionItem.predictedCompetitionRate());
        assertEquals("https://example.com/busan.png", correctionItem.thumbnailImageUrl());

        assertNull(response.items().get(1).supplyHouseholdCount());
        assertEquals(0, response.items().get(2).supplyHouseholdCount());
        assertEquals(37L, correction.getViewCount());
    }

    @Test
    void 목록은_공고의_접수_일정을_모두_보인다() {
        Announcement announcement = withId(AnnouncementFixture.announcement()
                .applicationPeriod(LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 31))
                .applicationPeriodConfirmed()
                .build());
        when(announcementSearchRepository.findSortedLeaves(
                any(AnnouncementSearchCondition.class), isNull(), isNull(), isNull(), isNull(),
                eq(21), eq(AnnouncementSort.LATEST)
        )).thenReturn(sortedRows(List.of(announcement)));
        when(applicationScheduleRepository.findAllByAnnouncementIdIn(List.of(announcement.getId()))).thenReturn(List.of(
                applicationSchedule(announcement, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 5)),
                applicationSchedule(announcement, LocalDate.of(2026, 8, 12), LocalDate.of(2026, 8, 14))));

        AnnouncementListItemResponse item = announcementQueryService.getAnnouncements(noFilters(), null, 20,
                AnnouncementSort.LATEST).items().getFirst();

        assertEquals(2, item.applicationSchedules().size());
    }

    @Test
    void 목록은_단지마다_다른_접수일을_달력에_놓을_일정으로_공고마다_나눠_준다() {
        Announcement first = withId(AnnouncementFixture.announcement()
                .applicationPeriod(LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 2)).build());
        Announcement second = withId(AnnouncementFixture.announcement()
                .applicationPeriod(LocalDate.of(2026, 8, 5), LocalDate.of(2026, 8, 6)).build());
        when(announcementSearchRepository.findSortedLeaves(
                any(AnnouncementSearchCondition.class), isNull(), isNull(), isNull(), isNull(),
                eq(21), eq(AnnouncementSort.LATEST)
        )).thenReturn(sortedRows(List.of(first, second)));
        when(announcementScheduleRepository.findAllByAnnouncementIdIn(List.of(first.getId(), second.getId())))
                .thenReturn(List.of(complexSchedule(first, "봉동", LocalDate.of(2026, 8, 1)),
                        complexSchedule(first, "삼봉", LocalDate.of(2026, 8, 2))));

        List<AnnouncementListItemResponse> items = announcementQueryService.getAnnouncements(noFilters(), null, 20,
                AnnouncementSort.LATEST).items();

        assertEquals(List.of("봉동 접수", "삼봉 접수", "당첨 발표"),
                items.getFirst().calendarEvents().stream().map(CalendarEventResponse::name).toList());
        assertEquals(LocalDate.of(2026, 8, 5).atStartOfDay(), items.getLast().calendarEvents().getFirst().startAt());
    }

    private AnnouncementSchedule complexSchedule(Announcement announcement, String complexName, LocalDate day) {
        return withId(AnnouncementSchedule.createFromSource(announcement, null, ScheduleType.APPLICATION, "접수",
                day.atStartOfDay(), day.atStartOfDay(), 0, complexName));
    }

    private AnnouncementApplicationSchedule applicationSchedule(Announcement announcement, LocalDate start,
            LocalDate end) {
        return withId(AnnouncementApplicationSchedule.verified(announcement, null, "1순위",
                ApplicationScheduleState.CONFIRMED, null, start, end, null, null, "https://example.com/notice", 1));
    }

    @Test
    void 상세는_취소공고의_사유를_반환한다() {
        Announcement original = withId(createAnnouncement(
                "cancelled-detail-original",
                null,
                null,
                AnnouncementPublicationType.ORIGINAL,
                LocalDate.of(2026, 8, 1),
                LocalDate.of(2026, 8, 10),
                LocalDate.of(2026, 8, 12),
                null,
                null,
                0L
        ));
        Announcement cancellation = withId(createAnnouncement(
                "cancelled-detail",
                original,
                "cancelled-detail-original",
                AnnouncementPublicationType.CANCELLATION,
                LocalDate.of(2026, 8, 2),
                LocalDate.of(2026, 8, 10),
                LocalDate.of(2026, 8, 12),
                null,
                null,
                0L,
                "사업 취소"
        ));
        when(announcementRepository.findDetailById(cancellation.getId())).thenReturn(Optional.of(cancellation));

        AnnouncementDetailResponse response = announcementQueryService.getAnnouncement(cancellation.getId());

        assertEquals(cancellation.getId(), response.announcementId());
        assertEquals(AnnouncementPublicationType.CANCELLATION, response.publicationType());
        assertEquals("사업 취소", response.correctionOrCancellationReason());
    }

    @Test
    void 상세의_접수기간은_진행_상황_조회의_보일_기간이_아니라_공고_값이다() {
        Announcement announcement = withId(AnnouncementFixture.announcement()
                .applicationPeriod(LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 31))
                .applicationPeriodConfirmed()
                .build());
        when(announcementRepository.findDetailById(announcement.getId())).thenReturn(Optional.of(announcement));
        when(applicationScheduleRepository.findAllByAnnouncementIdIn(List.of(announcement.getId()))).thenReturn(List.of(
                applicationSchedule(announcement, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 5)),
                applicationSchedule(announcement, LocalDate.of(2026, 8, 12), LocalDate.of(2026, 8, 14))));
        progress(announcement, ApplicationStatus.BEFORE_APPLICATION, 2, LocalDate.of(2026, 8, 12),
                LocalDate.of(2026, 8, 14));

        AnnouncementDetailResponse response = announcementQueryService.getAnnouncement(announcement.getId());

        assertEquals(LocalDate.of(2026, 8, 1), response.applicationStartAt());
        assertEquals(LocalDate.of(2026, 8, 31), response.applicationEndAt());
    }

    @Test
    void 목록은_추가_한_건으로_다음_페이지를_판단하고_마지막_반환항목을_커서로_쓴다() {
        Announcement first = withId(createAnnouncement(
                "first",
                null,
                null,
                AnnouncementPublicationType.ORIGINAL,
                LocalDate.of(2026, 8, 5),
                LocalDate.of(2026, 8, 10),
                LocalDate.of(2026, 8, 11),
                null,
                null,
                0L
        ));
        Announcement second = withId(createAnnouncement(
                "second",
                null,
                null,
                AnnouncementPublicationType.ORIGINAL,
                LocalDate.of(2026, 8, 5),
                LocalDate.of(2026, 8, 10),
                LocalDate.of(2026, 8, 11),
                null,
                null,
                0L
        ));
        when(announcementSearchRepository.findSortedLeaves(
                any(AnnouncementSearchCondition.class), isNull(), isNull(), isNull(), isNull(),
                eq(2), eq(AnnouncementSort.LATEST)
        )).thenReturn(sortedRows(List.of(second, first)));
        when(announcementSearchRepository.findSortedLeaves(
                any(AnnouncementSearchCondition.class), eq(0), eq(second.getApplicationEndDate()),
                eq(second.getPostedDate()), eq(second.getId()), eq(2), eq(AnnouncementSort.LATEST)
        )).thenReturn(sortedRows(List.of(first)));

        AnnouncementListResponse firstPage = announcementQueryService.getAnnouncements(noFilters(), null, 1, AnnouncementSort.LATEST);
        AnnouncementListResponse secondPage = announcementQueryService.getAnnouncements(
                noFilters(), firstPage.nextCursor(), 1, AnnouncementSort.LATEST
        );

        assertTrue(firstPage.hasNext());
        assertEquals(second.getId(), firstPage.items().getFirst().announcementId());
        assertEquals(
                announcementCursorCodec.encodeDeadline(LocalDate.of(2026, 8, 10), 0, second.getApplicationEndDate(),
                        second.getPostedDate(), second.getId(), AnnouncementSort.LATEST),
                firstPage.nextCursor()
        );
        assertFalse(secondPage.hasNext());
        assertNull(secondPage.nextCursor());
        assertEquals(first.getId(), secondPage.items().getFirst().announcementId());
        verify(supplies).read(List.of(second));
        verify(supplies).read(List.of(first));
    }

    @Test
    void 검색_요청의_교차_검증은_저장소_검색_전에_수행한다() {
        AnnouncementSearchRepository announcementSearchRepository = mock(AnnouncementSearchRepository.class);
        RegionCodeResolver regionCodeResolver = mock(RegionCodeResolver.class);
        AnnouncementQueryService service = searchService(announcementSearchRepository, regionCodeResolver);

        assertThrows(InvalidAnnouncementRequestException.class, () -> service.getAnnouncements(
                requestWithPeriod(LocalDate.of(2026, 8, 31), LocalDate.of(2026, 8, 1)), null, 20, AnnouncementSort.LATEST
        ));
        assertThrows(InvalidAnnouncementRequestException.class, () -> service.getAnnouncements(
                requestWithPublicationTypes(List.of(AnnouncementPublicationType.CANCELLATION)), null, 20, AnnouncementSort.LATEST
        ));
        assertThrows(InvalidAnnouncementRequestException.class, () -> service.getAnnouncements(
                requestWithApplicationStatuses(List.of(ApplicationStatus.CANCELLED)), null, 20, AnnouncementSort.LATEST
        ));
        assertThrows(InvalidAnnouncementRequestException.class, () -> service.getAnnouncements(
                new AnnouncementSearchRequest("   ", null, null, null, null, null, null, null, null), null, 20, AnnouncementSort.LATEST
        ));
        when(regionCodeResolver.filterCodes("99999")).thenReturn(Optional.empty());
        assertThrows(InvalidRegionCodeException.class, () -> service.getAnnouncements(
                requestWithRegion("99999"), null, 20, AnnouncementSort.LATEST
        ));

        verifyNoInteractions(announcementSearchRepository);
    }

    @Test
    void 직접_호출의_빈_enum_목록값은_저장소_검색_전에_거부한다() {
        AnnouncementSearchRepository announcementSearchRepository = mock(AnnouncementSearchRepository.class);
        AnnouncementQueryService service = searchService(announcementSearchRepository, mock(RegionCodeResolver.class));
        List<AgencyCode> agencyCodes = new ArrayList<>();
        agencyCodes.add(AgencyCode.LH);
        agencyCodes.add(null);

        assertThrows(InvalidAnnouncementRequestException.class, () -> service.getAnnouncements(
                new AnnouncementSearchRequest(null, null, null, null, null, agencyCodes, null, null, null),
                null,
                20,
                AnnouncementSort.LATEST
        ));

        verifyNoInteractions(announcementSearchRepository);
    }

    @Test
    void 유효한_지역과_검색조건과_서울_오늘을_검색과_응답변환에_같이_전달한다() {
        Announcement first = withId(createAnnouncement(
                "first", null, null, AnnouncementPublicationType.ORIGINAL, LocalDate.of(2026, 8, 5),
                LocalDate.of(2026, 8, 10), LocalDate.of(2026, 8, 11), null, null, 0L
        ));
        Announcement second = withId(createAnnouncement(
                "second", null, null, AnnouncementPublicationType.ORIGINAL, LocalDate.of(2026, 8, 4),
                LocalDate.of(2026, 8, 10), LocalDate.of(2026, 8, 11), null, null, 0L
        ));
        AnnouncementSearchRepository announcementSearchRepository = mock(AnnouncementSearchRepository.class);
        RegionCodeResolver regionCodeResolver = mock(RegionCodeResolver.class);
        AnnouncementResponseMapper announcementResponseMapper = mock(AnnouncementResponseMapper.class);
        ApplicationProgressRepository progressRepository = mock(ApplicationProgressRepository.class);
        Map<Long, ApplicationProgress> regionProgresses = Map.of(first.getId(),
                new ApplicationProgress(ApplicationStatus.APPLYING, 1, LocalDate.of(2026, 8, 10),
                        LocalDate.of(2026, 8, 11)));
        when(progressRepository.findAllInRegions(anyCollection(), anySet(), any(LocalDate.class)))
                .thenReturn(regionProgresses);
        when(regionCodeResolver.filterCodes("11140")).thenReturn(Optional.of(Set.of("11140", "11000")));
        when(announcementSearchRepository.findSortedLeaves(
                any(AnnouncementSearchCondition.class),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                eq(2), eq(AnnouncementSort.LATEST)
        )).thenReturn(sortedRows(List.of(first, second)));
        when(announcementResponseMapper.toListItemResponses(
                anyList(),
                anyMap(),
                anyMap(),
                anyMap(),
                anyList(),
                anyList(),
                anyMap()
        )).thenReturn(List.of());
        AnnouncementQueryService service = searchService(
                announcementSearchRepository, regionCodeResolver, announcementResponseMapper, progressRepository
        );

        AnnouncementListResponse response = service.getAnnouncements(
                new AnnouncementSearchRequest(
                        "  행복  ", "11140", List.of(RentalType.HAPPY_HOUSING),
                        List.of(ApplicationStatus.APPLYING), List.of(AnnouncementPublicationType.ORIGINAL),
                        List.of(AgencyCode.LH), List.of(RecruitmentType.NEW),
                        LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 31)
                ), null, 1, AnnouncementSort.LATEST
        );

        ArgumentCaptor<AnnouncementSearchCondition> conditionCaptor = ArgumentCaptor.forClass(
                AnnouncementSearchCondition.class
        );
        verify(announcementSearchRepository).findSortedLeaves(
                conditionCaptor.capture(),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                eq(2), eq(AnnouncementSort.LATEST)
        );
        verify(announcementResponseMapper).toListItemResponses(
                eq(List.of(first)),
                eq(Map.of()),
                eq(Map.of()),
                eq(Map.of()),
                eq(List.of()),
                eq(List.of()),
                eq(regionProgresses)
        );
        AnnouncementSearchCondition condition = conditionCaptor.getValue();
        assertEquals("행복", condition.keyword());
        assertEquals(RegionCode.setOf(Set.of("11140", "11000")), condition.regionCodes());
        assertEquals(Set.of(RentalType.HAPPY_HOUSING), condition.rentalTypes());
        assertEquals(LocalDate.of(2026, 8, 10), condition.today());
        // 접수 상태는 같은 요청 지역과 오늘로 조회한다.
        verify(progressRepository).findAllInRegions(List.of(first.getId()), condition.regionCodes(),
                condition.today());
        assertTrue(response.hasNext());
        assertEquals(announcementCursorCodec.encodeDeadline(LocalDate.of(2026, 8, 10), 0, first.getApplicationEndDate(),
                first.getPostedDate(), first.getId(), AnnouncementSort.LATEST), response.nextCursor());
    }

    private List<AnnouncementDeadlineRow> sortedRows(List<Announcement> announcements) {
        return announcements.stream().map(announcement ->
                new AnnouncementDeadlineRow(announcement, 0, announcement.getApplicationEndDate())).toList();
    }

    @Test
    void 최신순_다음_페이지는_날짜가_바뀌어도_첫_페이지의_기준일로_마감과_총건수를_계산한다() {
        LocalDate asOf = LocalDate.of(2026, 8, 9);
        LocalDate deadline = LocalDate.of(2026, 8, 11);
        LocalDate posted = LocalDate.of(2026, 8, 5);
        Announcement first = withId(createAnnouncement("first", null, null, AnnouncementPublicationType.ORIGINAL,
                posted, asOf, deadline, null, null, 0L));
        Announcement second = withId(createAnnouncement("second", null, null, AnnouncementPublicationType.ORIGINAL,
                posted, asOf, deadline, null, null, 0L));
        String cursor = announcementCursorCodec.encodeDeadline(asOf, 0, deadline, posted,
                999L, AnnouncementSort.LATEST);
        when(announcementSearchRepository.findSortedLeaves(any(AnnouncementSearchCondition.class), eq(0), eq(deadline),
                eq(posted), eq(999L), eq(2), eq(AnnouncementSort.LATEST)))
                .thenReturn(sortedRows(List.of(first, second)));
        when(announcementSearchRepository.countLatestLeaves(any(AnnouncementSearchCondition.class))).thenReturn(3L);

        AnnouncementListResponse response = announcementQueryService.getAnnouncements(noFilters(), cursor, 1, AnnouncementSort.LATEST);

        ArgumentCaptor<AnnouncementSearchCondition> condition = ArgumentCaptor.forClass(
                AnnouncementSearchCondition.class);
        verify(announcementSearchRepository).countLatestLeaves(condition.capture());
        assertEquals(asOf, condition.getValue().today());
        assertEquals(3L, response.totalCount());
        verify(progressRepository).findAllInRegions(List.of(first.getId()), Set.of(), asOf);
        assertEquals(asOf, announcementCursorCodec.decodeDeadline(response.nextCursor(),
                AnnouncementSort.LATEST).asOf());
    }

    @Test
    void 마감순은_옛_커서와_버전_문자열이_같아도_마감순_커서로_읽는다() {
        LocalDate deadline = LocalDate.of(2026, 8, 11);
        LocalDate posted = LocalDate.of(2026, 8, 5);
        String cursor = announcementCursorCodec.encodeDeadline(LocalDate.of(2026, 8, 9), 0, deadline, posted,
                999L, AnnouncementSort.DEADLINE);

        announcementQueryService.getAnnouncements(noFilters(), cursor, 1, AnnouncementSort.DEADLINE);

        verify(announcementSearchRepository).findSortedLeaves(any(AnnouncementSearchCondition.class), eq(0),
                eq(deadline), eq(posted), eq(999L), eq(2), eq(AnnouncementSort.DEADLINE));
        verify(announcementSearchRepository, never()).findLatestLeaves(any(), any(), any(), anyInt(), any());
    }

    @Test
    void 게시일_오름차순의_옛_커서는_옛_게시일_순서로_이어서_읽는다() {
        LocalDate posted = LocalDate.of(2026, 8, 5);
        String cursor = announcementCursorCodec.encode(posted, 42L, AnnouncementSort.LATEST_ASC);

        announcementQueryService.getAnnouncements(noFilters(), cursor, 1, AnnouncementSort.LATEST_ASC);

        verify(announcementSearchRepository).findLatestLeaves(any(AnnouncementSearchCondition.class), eq(posted),
                eq(42L), eq(2), eq(AnnouncementSort.LATEST_ASC));
        verify(announcementSearchRepository, never()).findSortedLeaves(any(), any(), any(), any(), any(), anyInt(),
                any());
    }

    @Test
    void 상세는_정정사유와_조회된_자식_순서와_매칭_요약과_공급조건을_조합한다() {
        Announcement previous = withId(createAnnouncement(
                "previous",
                null,
                null,
                AnnouncementPublicationType.ORIGINAL,
                LocalDate.of(2026, 8, 1),
                LocalDate.of(2026, 8, 10),
                LocalDate.of(2026, 8, 12),
                null,
                null,
                1L
        ));
        Announcement detail = withId(createAnnouncement(
                "detail",
                previous,
                "previous",
                AnnouncementPublicationType.CORRECTION,
                LocalDate.of(2026, 8, 5),
                LocalDate.of(2026, 8, 10),
                LocalDate.of(2026, 8, 12),
                new BigDecimal("1.2500"),
                new BigDecimal("1.5000"),
                12L,
                "접수 일정 정정"
        ));
        AnnouncementSchedule laterSchedule = withId(createSchedule(detail, "서류 제출", 2));
        AnnouncementSchedule earlierSchedule = withId(createSchedule(detail, "인터넷 접수", 1));
        AnnouncementAttachment laterAttachment = withId(createAttachment(detail, "참고.pdf", 2));
        AnnouncementAttachment earlierAttachment = withId(createAttachment(detail, "공고문.pdf", 1));

        HousingComplex complex = withId(createComplex(
                "상세 단지",
                "detail-complex",
                "11",
                "11140",
                "https://example.com/detail-complex.png"
        ));
        HousingType housingType = withId(createHousingType(complex));
        SupplyRow unmatchedRow = withId(createSupplyRow(detail, null, null, "unmatched", 3));
        SupplyRow matchedRow = withId(createSupplyRow(detail, complex, housingType, "matched", 1));
        SupplyRow complexOnlyRow = withId(createSupplyRow(detail, complex, null, "complex-only", 2));
        SupplyRow housingTypeOnlyRow = withId(createSupplyRow(
                detail,
                null,
                housingType,
                "housing-type-only",
                3
        ));

        // 단지 매칭 행의 모집 5 = 청년만의 3 + 대상별로 나뉘지 않은 나머지 2(행의 모든 칸이 함께 쓴다).
        SupplyRowTarget duplicateTarget = sheet.cell(unmatchedRow, "청년", "", 0);
        SupplyRowTarget newlywedTarget = sheet.cell(matchedRow, "신혼부부", "", 0);
        SupplyRowTarget youthTarget = sheet.cell(matchedRow, "청년", "만 19세 이상", 1);
        sheet.quota(SupplyQuota.Kind.WINNER, 3, youthTarget);
        sheet.quota(SupplyQuota.Kind.RESERVE, 6, youthTarget);
        sheet.quota(SupplyQuota.Kind.WINNER, 2, newlywedTarget, youthTarget);
        sheet.lease(new BigDecimal("12000000"), new BigDecimal("185000"), new BigDecimal("6000000"), youthTarget);
        sheet.row(complexOnlyRow, 0);
        sheet.row(housingTypeOnlyRow, null);
        when(announcementRepository.findDetailById(detail.getId())).thenReturn(Optional.of(detail));
        when(announcementScheduleRepository.findAllByAnnouncementIdIn(List.of(detail.getId())))
                .thenReturn(List.of(earlierSchedule, laterSchedule));
        when(announcementAttachmentRepository.findAllByAnnouncementIdIn(List.of(detail.getId())))
                .thenReturn(List.of(earlierAttachment, laterAttachment));
        List.of(matchedRow, complexOnlyRow, unmatchedRow, housingTypeOnlyRow).forEach(sheet::add);
        List<AnnouncementHousingComplex> detailLinks = List.of(link(detail, complex));
        when(links.findAllByAnnouncementIdInOrderByAnnouncementIdAscHousingComplexIdAsc(List.of(detail.getId())))
                .thenReturn(detailLinks);
        when(regionCodeResolver.resolve("11", "11140")).thenReturn(Optional.of("서울특별시 중구"));

        when(maintenanceFees.findAll(List.of(complex.getId()))).thenReturn(Map.of(complex.getId(),
                new MaintenanceFee(YearMonth.of(2026, 6), 10_000_000, new BigDecimal("4000"), "A10000001")));

        AnnouncementDetailResponse response = announcementQueryService.getAnnouncement(detail.getId());

        assertEquals(detail.getId(), response.announcementId());
        assertEquals(AnnouncementPublicationType.CORRECTION, response.publicationType());
        assertEquals("접수 일정 정정", response.correctionOrCancellationReason());
        assertEquals(RentalType.HAPPY_HOUSING, response.rentalType());
        assertEquals(RecruitmentType.NEW, response.recruitmentType());
        assertEquals("detail 공고", response.title());
        assertEquals(List.of("서울특별시 중구"), response.regionNames());
        assertEquals(AgencyCode.LH, response.agency().code());
        assertEquals("한국토지주택공사", response.agency().name());
        assertEquals(LocalDate.of(2026, 8, 5), response.publishedAt());
        assertEquals(LocalDate.of(2026, 8, 10), response.applicationStartAt());
        assertEquals(LocalDate.of(2026, 8, 12), response.applicationEndAt());
        assertEquals(LocalDate.of(2026, 9, 1), response.winnerAnnouncementAt());
        assertEquals(12L, response.viewCount());
        assertEquals(List.of("신혼부부", "청년"), response.targets());
        assertEquals(1, response.supplyComplexCount());
        // 모집수를 모르는 공급행이 있어, 아는 5세대만 더해 전체처럼 보이지 않게 비운다.
        assertNull(response.supplyHouseholdCount());
        assertEquals("https://example.com/announcements/detail", response.documentLinkUrl());

        assertEquals(1, response.receptionPlaces().size());
        assertEquals("LH 청약센터", response.receptionPlaces().getFirst().name());
        assertEquals(ReceptionMethod.ONLINE, response.receptionPlaces().getFirst().method());
        assertNull(response.receptionPlaces().getFirst().address());
        assertEquals("1600-1004", response.receptionPlaces().getFirst().phoneNumber());
        assertEquals("https://apply.lh.or.kr", response.receptionPlaces().getFirst().url());

        assertEquals(
                List.of(earlierSchedule.getId(), laterSchedule.getId()),
                response.schedules().stream().map(schedule -> schedule.scheduleId()).toList()
        );
        assertEquals(ScheduleType.APPLICATION, response.schedules().getFirst().type());
        assertEquals("인터넷 접수", response.schedules().getFirst().name());
        assertEquals(LocalDateTime.of(2026, 8, 10, 9, 0), response.schedules().getFirst().startAt());
        assertEquals(LocalDateTime.of(2026, 8, 10, 18, 0), response.schedules().getFirst().endAt());

        assertEquals(
                List.of(earlierAttachment.getId(), laterAttachment.getId()),
                response.attachments().stream().map(attachment -> attachment.attachmentId()).toList()
        );
        assertEquals("공고문.pdf", response.attachments().getFirst().fileName());
        assertEquals(AttachmentType.ANNOUNCEMENT, response.attachments().getFirst().fileType());
        assertEquals(
                "https://example.com/files/공고문.pdf",
                response.attachments().getFirst().fileUrl()
        );

        assertEquals(
                List.of(
                        matchedRow.getId(),
                        complexOnlyRow.getId(),
                        unmatchedRow.getId(),
                        housingTypeOnlyRow.getId()
                ),
                response.supplyRows().stream().map(SupplyRowResponse::supplyRowId).toList()
        );
        SupplyRowResponse matchedResponse = response.supplyRows().getFirst();
        assertEquals("원문 단지 matched", matchedResponse.sourceComplexName());
        assertEquals("원문 주택형 matched", matchedResponse.sourceHousingTypeName());
        assertEquals(complex.getId(), matchedResponse.complex().complexId());
        assertEquals("상세 단지", matchedResponse.complex().name());
        assertEquals("서울특별시 중구 세종대로 110", matchedResponse.complex().address());
        assertEquals(100, matchedResponse.complex().totalHouseholdCount());
        assertEquals("https://example.com/detail-complex.png", matchedResponse.complex().overviewImageUrl());
        assertEquals(90_000L, matchedResponse.maintenanceFee());
        assertNull(response.supplyRows().getLast().maintenanceFee());
        assertEquals(housingType.getId(), matchedResponse.housingType().housingTypeId());
        assertEquals("36A", matchedResponse.housingType().name());
        // 주택형 면적은 DB 열과 같은 소수 넷째 자리로 맞춘 값이 응답에 나간다.
        assertEquals(new BigDecimal("36.0000"), matchedResponse.housingType().exclusiveArea());
        assertEquals(new BigDecimal("48.0000"), matchedResponse.housingType().supplyArea());
        assertEquals("https://example.com/floor-plan.png", matchedResponse.housingType().floorPlanImageUrl());
        assertNull(matchedResponse.housingType().floorPlan3dImageUrl());
        assertEquals(YearMonth.of(2027, 3), matchedResponse.occupancyExpectedYearMonth());
        assertEquals(SupplyType.NEW, matchedResponse.supplyType());
        assertEquals(5, matchedResponse.totalSupplyHouseholdCount());

        assertEquals(2, matchedResponse.targets().size());
        SupplyTargetResponse nullableTargetResponse = matchedResponse.targets().getFirst();
        assertEquals(newlywedTarget.getId(), nullableTargetResponse.supplyTargetId());
        assertEquals("신혼부부", nullableTargetResponse.target());
        assertNull(nullableTargetResponse.priority());
        assertNull(nullableTargetResponse.supplyHouseholdCount());
        assertNull(nullableTargetResponse.waitlistCount());
        assertNull(nullableTargetResponse.deposit());
        assertNull(nullableTargetResponse.monthlyRent());
        assertNull(nullableTargetResponse.convertibleDeposit());
        assertNull(nullableTargetResponse.applicationCondition());

        SupplyTargetResponse exactMoneyResponse = matchedResponse.targets().get(1);
        assertEquals(youthTarget.getId(), exactMoneyResponse.supplyTargetId());
        assertNull(exactMoneyResponse.priority());
        assertEquals(3, exactMoneyResponse.supplyHouseholdCount());
        assertEquals(6, exactMoneyResponse.waitlistCount());
        assertEquals(12_000_000L, exactMoneyResponse.deposit());
        assertEquals(185_000L, exactMoneyResponse.monthlyRent());
        assertEquals(6_000_000L, exactMoneyResponse.convertibleDeposit());
        assertEquals("만 19세 이상", exactMoneyResponse.applicationCondition());

        assertEquals(complex.getId(), response.supplyRows().get(1).complex().complexId());
        assertNull(response.supplyRows().get(1).housingType());
        assertNull(response.supplyRows().get(2).complex());
        assertNull(response.supplyRows().get(2).housingType());
        assertEquals(duplicateTarget.getId(), response.supplyRows().get(2).targets().getFirst().supplyTargetId());
        assertNull(response.supplyRows().get(3).complex());
        assertEquals(housingType.getId(), response.supplyRows().get(3).housingType().housingTypeId());
        assertEquals(new BigDecimal("1.2500"), response.competition().actualRate());
        assertEquals(new BigDecimal("1.5000"), response.competition().predictedRate());
        assertEquals(12L, detail.getViewCount());
    }

    @Test
    void 자식과_경쟁률이_없는_상세도_빈_배열과_존재하는_경쟁률_객체를_반환한다() {
        Announcement announcement = withId(createAnnouncement(
                "empty-detail",
                null,
                null,
                AnnouncementPublicationType.ORIGINAL,
                LocalDate.of(2026, 8, 1),
                LocalDate.of(2026, 8, 10),
                LocalDate.of(2026, 8, 10),
                null,
                null,
                0L
        ));
        when(announcementRepository.findDetailById(announcement.getId())).thenReturn(Optional.of(announcement));

        AnnouncementDetailResponse response = announcementQueryService.getAnnouncement(announcement.getId());

        assertEquals(List.of(), response.regionNames());
        assertEquals(List.of(), response.targets());
        assertEquals(List.of(), response.schedules());
        assertEquals(List.of(), response.attachments());
        assertEquals(List.of(), response.supplyRows());
        assertEquals(0, response.supplyComplexCount());
        assertNull(response.supplyHouseholdCount());
        assertNull(response.competition().actualRate());
        assertNull(response.competition().predictedRate());
    }

    static Stream<Arguments> 형명_표기와_신청_대상() {
        return Stream.of(
                // 37은 표기 있는 짝이 없는 국민임대 일반공급이다.
                Arguments.of(RentalType.NATIONAL_RENTAL, List.of("29", "29 (주거약자)", "37", "46", "46 (주거약자)"),
                        List.of("일반", "주거약자")),
                // 형명 정규화가 달라도('29형') 같은 형이다.
                Arguments.of(RentalType.NATIONAL_RENTAL, List.of("29형", "29 (주거약자)"), List.of("일반", "주거약자")),
                Arguments.of(RentalType.NATIONAL_RENTAL, List.of("29 (주거약자)", "37"), List.of("주거약자", "일반")),
                Arguments.of(RentalType.HAPPY_HOUSING, List.of("55", "55(주거약자)"), List.of("주거약자 외", "주거약자")),
                // 표기 없는 줄의 대상을 모르면 일부 대상만 보이지 않는다.
                Arguments.of(RentalType.HAPPY_HOUSING, List.of("55(주거약자)", "37"), List.of()),
                Arguments.of(RentalType.NATIONAL_RENTAL, List.of("29", "37"), List.of()));
    }

    @ParameterizedTest
    @MethodSource("형명_표기와_신청_대상")
    void 공급대상이_전체뿐이면_형명_끝의_신청자_표기로_신청_대상을_읽는다(RentalType supplyType, List<String> typeNames,
            List<String> expected) {
        Announcement announcement = typeNameAnnouncement(supplyType);
        for (String typeName : typeNames) {
            sheet.row(withId(SupplyRowSeed.create(announcement, null, null, 0, "송산5단지", typeName, null, null,
                    SupplyCategory.RESUPPLY)), 10);
        }
        when(announcementRepository.findDetailById(announcement.getId())).thenReturn(Optional.of(announcement));

        assertEquals(expected, announcementQueryService.getAnnouncement(announcement.getId()).targets());
    }

    @Test
    void 공급대상_칸에_대상이_있으면_형명_표기로_신청_대상을_읽지_않는다() {
        Announcement announcement = typeNameAnnouncement(RentalType.NATIONAL_RENTAL);
        SupplyRow marked = withId(SupplyRowSeed.create(announcement, null, null, 0, "송산5단지", "29 (주거약자)", null,
                null, SupplyCategory.RESUPPLY));
        SupplyRow plain = withId(SupplyRowSeed.create(announcement, null, null, 1, "송산5단지", "29", null, null,
                SupplyCategory.RESUPPLY));
        sheet.row(marked, 10);
        sheet.cell(plain, "우선공급", "", 0);
        when(announcementRepository.findDetailById(announcement.getId())).thenReturn(Optional.of(announcement));

        assertEquals(List.of("우선공급"), announcementQueryService.getAnnouncement(announcement.getId()).targets());
    }

    private Announcement typeNameAnnouncement(RentalType supplyType) {
        return withId(AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("ADMIN_ENTRY-type-name-applicants")
                .name("형명 표기 공고")
                .supplyType(supplyType)
                .recruitmentType(RecruitmentType.WAITLIST)
                .postedDate(LocalDate.of(2026, 8, 1))
                .applicationPeriod(LocalDate.of(2026, 8, 10), LocalDate.of(2026, 8, 10))
                .winnerAnnouncementDate(LocalDate.of(2026, 9, 1))
                .originalUrl("https://example.com/announcements/type-name-applicants")
                .build());
    }

    @Test
    void 접수처가_없는_공고_상세는_빈_접수처_목록을_반환한다() {
        Announcement announcement = withId(AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("ADMIN_ENTRY-without-reception-place")
                .name("접수처 없는 공고")
                .supplyType(RentalType.HAPPY_HOUSING)
                .postedDate(LocalDate.of(2026, 8, 1))
                .applicationPeriod(LocalDate.of(2026, 8, 10), LocalDate.of(2026, 8, 10))
                .winnerAnnouncementDate(LocalDate.of(2026, 9, 1))
                .originalUrl("https://example.com/announcements/without-reception-place")
                .build());
        when(announcementRepository.findDetailById(announcement.getId())).thenReturn(Optional.of(announcement));

        AnnouncementDetailResponse response = announcementQueryService.getAnnouncement(announcement.getId());

        assertEquals(List.of(), response.receptionPlaces());
    }

    @Test
    void 없는_공고_상세는_기능_예외로_실패한다() {
        AnnouncementNotFoundException exception = assertThrows(
                AnnouncementNotFoundException.class,
                () -> announcementQueryService.getAnnouncement(Long.MAX_VALUE)
        );

        assertEquals("모집 공고를 찾을 수 없습니다.", exception.getMessage());
    }

    private Announcement createAnnouncement(
            String sourceIdentifier,
            Announcement previousAnnouncement,
            String previousSourceIdentifier,
            AnnouncementPublicationType publicationType,
            LocalDate postedDate,
            LocalDate applicationStartDate,
            LocalDate applicationEndDate,
            BigDecimal actualCompetitionRate,
            BigDecimal predictedCompetitionRate,
            long viewCount
    ) {
        return createAnnouncement(
                sourceIdentifier,
                previousAnnouncement,
                previousSourceIdentifier,
                publicationType,
                postedDate,
                applicationStartDate,
                applicationEndDate,
                actualCompetitionRate,
                predictedCompetitionRate,
                viewCount,
                null
        );
    }

    private Announcement createAnnouncement(
            String sourceIdentifier,
            Announcement previousAnnouncement,
            String previousSourceIdentifier,
            AnnouncementPublicationType publicationType,
            LocalDate postedDate,
            LocalDate applicationStartDate,
            LocalDate applicationEndDate,
            BigDecimal actualCompetitionRate,
            BigDecimal predictedCompetitionRate,
            long viewCount,
            String reason
    ) {
        return AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("ADMIN_ENTRY-" + sourceIdentifier)
                .revisionOf(previousAnnouncement, previousSourceIdentifier, publicationType)
                .name(sourceIdentifier + " 공고")
                .supplyType(RentalType.HAPPY_HOUSING)
                .postedDate(postedDate)
                .applicationPeriod(applicationStartDate, applicationEndDate)
                .winnerAnnouncementDate(LocalDate.of(2026, 9, 1))
                .originalUrl("https://example.com/announcements/" + sourceIdentifier)
                .correctionCancellationReason(reason)
                .viewCount(viewCount)
                .actualCompetitionRate(actualCompetitionRate)
                .predictedCompetitionRate(predictedCompetitionRate)
                .receptionPlaces(List.of(ReceptionPlace.create("LH 청약센터", ReceptionMethod.ONLINE, null, "1600-1004",
                        "https://apply.lh.or.kr")))
                .build();
    }

    private HousingComplex createComplex(
            String name,
            String sourceIdentifier,
            String provinceCode,
            String districtCode,
            String imageUrl
    ) {
        return HousingComplex.create(
                name,
                sourceIdentifier,
                RentalType.HAPPY_HOUSING,
                Address.create(
                        roadAddress(provinceCode),
                        districtCode + "10100100010000",
                        districtCode + "10100",
                        provinceCode,
                        districtCode,
                        new BigDecimal("37.566500"),
                        new BigDecimal("126.978000")
                ),
                100,
                AgencyCode.LH,
                LocalDate.of(2020, 6, 30),
                "개별난방",
                "아파트",
                "계단식",
                true,
                80,
                imageUrl,
                null
        );
    }

    private HousingType createHousingType(HousingComplex housingComplex) {
        return HousingTypeFixtures.create(
                housingComplex,
                "36A",
                new BigDecimal("36.00"),
                new BigDecimal("48.00"),
                20,
                "https://example.com/floor-plan.png",
                false,
                null
        );
    }

    private SupplyRow createSupplyRow(
            Announcement announcement,
            HousingComplex housingComplex,
            HousingType housingType,
            String sourceIdentifier,
            int displayOrder
    ) {
        SupplyRow row = SupplyRowSeed.create(
                announcement,
                housingComplex,
                housingType,
                displayOrder,
                "원문 단지 " + sourceIdentifier,
                "원문 주택형 " + sourceIdentifier,
                "1114010100100010000",
                YearMonth.of(2027, 3),
                SupplyCategory.NEW_SUPPLY);
        return row;
    }

    private String roadAddress(String provinceCode) {
        if (provinceCode.equals("11")) {
            return "서울특별시 중구 세종대로 110";
        }
        if (provinceCode.equals("26")) {
            return "부산광역시 중구 중앙대로 100";
        }
        return "알 수 없는 주소";
    }

    private String matchingFailureReason(HousingComplex housingComplex) {
        if (housingComplex == null) {
            return "단지 매칭 실패";
        }
        return null;
    }

    private AnnouncementSchedule createSchedule(Announcement announcement, String name, int displayOrder) {
        return AnnouncementSchedule.create(
                announcement,
                ScheduleType.APPLICATION,
                name,
                LocalDateTime.of(2026, 8, 10, 9, 0),
                LocalDateTime.of(2026, 8, 10, 18, 0),
                displayOrder
        );
    }

    private AnnouncementAttachment createAttachment(
            Announcement announcement,
            String fileName,
            int displayOrder
    ) {
        return AnnouncementAttachment.create(
                announcement,
                fileName,
                AttachmentType.ANNOUNCEMENT,
                "https://example.com/files/" + fileName,
                displayOrder
        );
    }

    private Clock fixedClock() {
        return Clock.fixed(Instant.parse("2026-08-09T15:00:00Z"), SEOUL);
    }

    private AnnouncementSearchRequest noFilters() {
        return new AnnouncementSearchRequest(null, null, null, null, null, null, null, null, null);
    }

    private AnnouncementSearchRequest requestWithPeriod(LocalDate applicationFrom, LocalDate applicationTo) {
        return new AnnouncementSearchRequest(
                null, null, null, null, null, null, null, applicationFrom, applicationTo
        );
    }

    private AnnouncementSearchRequest requestWithPublicationTypes(
            List<AnnouncementPublicationType> publicationTypes
    ) {
        return new AnnouncementSearchRequest(null, null, null, null, publicationTypes, null, null, null, null);
    }

    private AnnouncementSearchRequest requestWithApplicationStatuses(List<ApplicationStatus> applicationStatuses) {
        return new AnnouncementSearchRequest(null, null, null, applicationStatuses, null, null, null, null, null);
    }

    private AnnouncementSearchRequest requestWithRegion(String regionCode) {
        return new AnnouncementSearchRequest(null, regionCode, null, null, null, null, null, null, null);
    }

    private AnnouncementQueryService searchService(
            AnnouncementSearchRepository announcementSearchRepository,
            RegionCodeResolver regionCodeResolver
    ) {
        return searchService(announcementSearchRepository, regionCodeResolver, mock(AnnouncementResponseMapper.class),
                mock(ApplicationProgressRepository.class));
    }

    private AnnouncementQueryService searchService(
            AnnouncementSearchRepository announcementSearchRepository,
            RegionCodeResolver regionCodeResolver,
            AnnouncementResponseMapper announcementResponseMapper,
            ApplicationProgressRepository progressRepository
    ) {
        return new AnnouncementQueryService(
                mock(AnnouncementRepository.class),
                mock(AnnouncementApplicationScheduleRepository.class),
                progressRepository,
                announcementSearchRepository,
                mock(AnnouncementScheduleRepository.class),
                mock(AnnouncementAttachmentRepository.class),
                mock(AnnouncementHousingComplexRepository.class),
                mock(UnlinkedComplexRegions.class),
                mock(AnnouncementSupplies.class),
                mock(RecruitedHomes.class),
                mock(MaintenanceFeeReader.class),
                announcementResponseMapper,
                new AnnouncementCursorCodec(),
                fixedClock(),
                regionCodeResolver
        );
    }

    private void progress(Announcement announcement, ApplicationStatus status, Integer dDay, LocalDate start,
            LocalDate end) {
        progresses.put(announcement.getId(), new ApplicationProgress(status, dDay, start, end));
    }

    private Map<Long, ApplicationProgress> progressesOf(Collection<Long> announcementIds) {
        Map<Long, ApplicationProgress> result = new LinkedHashMap<>();
        announcementIds.forEach(id -> result.put(id,
                progresses.getOrDefault(id, new ApplicationProgress(null, null, null, null))));
        return result;
    }

    private static AnnouncementHousingComplex link(Announcement announcement, HousingComplex complex) {
        AnnouncementHousingComplex link = mock(AnnouncementHousingComplex.class);
        lenient().when(link.getAnnouncementId()).thenReturn(announcement.getId());
        lenient().when(link.getHousingComplex()).thenReturn(complex);
        return link;
    }

    private <T> T withId(T entity) {
        ReflectionTestUtils.setField(entity, "id", ++nextId);
        return entity;
    }
}
