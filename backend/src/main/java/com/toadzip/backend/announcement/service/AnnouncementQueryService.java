package com.toadzip.backend.announcement.service;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.repository.AnnouncementAttachmentRepository;
import com.toadzip.backend.announcement.complex.domain.AnnouncementHousingComplex;
import com.toadzip.backend.announcement.complex.repository.AnnouncementHousingComplexRepository;
import com.toadzip.backend.announcement.complex.repository.UnlinkedComplexRegions;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.dto.request.AnnouncementSearchRequest;
import com.toadzip.backend.announcement.dto.response.AnnouncementDetailResponse;
import com.toadzip.backend.announcement.dto.response.AnnouncementListItemResponse;
import com.toadzip.backend.announcement.dto.response.AnnouncementListResponse;
import com.toadzip.backend.announcement.exception.AnnouncementNotFoundException;
import com.toadzip.backend.announcement.exception.InvalidAnnouncementRequestException;
import com.toadzip.backend.announcement.home.service.RecruitedHomes;
import com.toadzip.backend.announcement.query.domain.AnnouncementListPhase;
import com.toadzip.backend.announcement.query.domain.AnnouncementSort;
import com.toadzip.backend.announcement.repository.AnnouncementDeadlineRow;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.repository.AnnouncementSearchCondition;
import com.toadzip.backend.announcement.repository.AnnouncementSearchRepository;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementSchedule;
import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import com.toadzip.backend.announcement.schedule.repository.AnnouncementApplicationScheduleRepository;
import com.toadzip.backend.announcement.schedule.repository.AnnouncementScheduleRepository;
import com.toadzip.backend.announcement.schedule.repository.ApplicationProgressRepository;
import com.toadzip.backend.announcement.supply.service.AnnouncementSupplies;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.maintenance.service.MaintenanceFeeReader;
import com.toadzip.backend.region.domain.RegionCode;
import com.toadzip.backend.region.exception.InvalidRegionCodeException;
import com.toadzip.backend.region.repository.RegionCodeResolver;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
// 접수 일정 목록과 접수 상태·보일 기간을 서로 다른 조회로 읽는다.
// 그 사이에 일정이 바뀌어도 한 응답이 같은 시점의 값을 내도록 한 시점의 데이터만 읽는다.
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class AnnouncementQueryService {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final AnnouncementRepository announcementRepository;
    private final AnnouncementApplicationScheduleRepository applicationScheduleRepository;
    private final ApplicationProgressRepository progressRepository;
    private final AnnouncementSearchRepository announcementSearchRepository;
    private final AnnouncementScheduleRepository announcementScheduleRepository;
    private final AnnouncementAttachmentRepository announcementAttachmentRepository;
    private final AnnouncementHousingComplexRepository links;
    private final UnlinkedComplexRegions unlinkedRegions;
    private final AnnouncementSupplies supplies;
    private final RecruitedHomes homes;
    private final MaintenanceFeeReader maintenanceFees;
    private final AnnouncementResponseMapper announcementResponseMapper;
    private final AnnouncementCursorCodec announcementCursorCodec;
    private final Clock clock;
    private final RegionCodeResolver regionCodeResolver;

    public AnnouncementQueryService(
            AnnouncementRepository announcementRepository,
            AnnouncementApplicationScheduleRepository applicationScheduleRepository,
            ApplicationProgressRepository progressRepository,
            AnnouncementSearchRepository announcementSearchRepository,
            AnnouncementScheduleRepository announcementScheduleRepository,
            AnnouncementAttachmentRepository announcementAttachmentRepository,
            AnnouncementHousingComplexRepository links,
            UnlinkedComplexRegions unlinkedRegions,
            AnnouncementSupplies supplies,
            RecruitedHomes homes,
            MaintenanceFeeReader maintenanceFees,
            AnnouncementResponseMapper announcementResponseMapper,
            AnnouncementCursorCodec announcementCursorCodec,
            Clock clock,
            RegionCodeResolver regionCodeResolver
    ) {
        this.announcementRepository = announcementRepository;
        this.applicationScheduleRepository = applicationScheduleRepository;
        this.progressRepository = progressRepository;
        this.announcementSearchRepository = announcementSearchRepository;
        this.announcementScheduleRepository = announcementScheduleRepository;
        this.announcementAttachmentRepository = announcementAttachmentRepository;
        this.links = links;
        this.unlinkedRegions = unlinkedRegions;
        this.supplies = supplies;
        this.homes = homes;
        this.maintenanceFees = maintenanceFees;
        this.announcementResponseMapper = announcementResponseMapper;
        this.announcementCursorCodec = announcementCursorCodec;
        this.clock = clock;
        this.regionCodeResolver = regionCodeResolver;
    }

    public AnnouncementListResponse getAnnouncements(AnnouncementSearchRequest request, String cursor, int size,
            AnnouncementSort sort) {
        // In-flight requests using the old cursor finish with their original ID tie order.
        if (sort.acceptsLegacyCursor() && cursor != null
                && announcementCursorCodec.isLegacyLatestCursor(cursor, sort)) {
            return getLegacyAnnouncements(request, cursor, size, sort);
        }
        return getSortedAnnouncements(request, cursor, size, sort);
    }

    private AnnouncementListResponse getLegacyAnnouncements(AnnouncementSearchRequest request, String cursor, int size,
            AnnouncementSort sort) {
        LocalDate today = currentSeoulDate();
        AnnouncementSearchCondition condition = searchCondition(request, today);
        AnnouncementCursorCodec.AnnouncementCursor decodedCursor = decodeCursor(cursor, sort);
        List<Announcement> fetchedAnnouncements = announcementSearchRepository.findLatestLeaves(
                condition, cursorPostedDate(decodedCursor), cursorId(decodedCursor), size + 1, sort
        );
        boolean hasNext = fetchedAnnouncements.size() > size;
        List<Announcement> announcements = fetchedAnnouncements.stream().limit(size).toList();
        long totalCount = announcementSearchRepository.countLatestLeaves(condition);
        return new AnnouncementListResponse(listItems(announcements, condition, today),
                nextCursor(announcements, hasNext, sort), hasNext, totalCount);
    }

    private AnnouncementListResponse getSortedAnnouncements(AnnouncementSearchRequest request, String cursor,
            int size, AnnouncementSort sort) {
        LocalDate today = currentSeoulDate();
        Integer priority = null;
        LocalDate sortDate = null;
        LocalDate postedDate = null;
        Long id = null;
        if (cursor != null) {
            AnnouncementCursorCodec.DeadlineCursor position = announcementCursorCodec.decodeDeadline(cursor, sort);
            today = position.asOf();
            priority = position.priority();
            sortDate = position.sortDate();
            postedDate = position.postedDate();
            id = position.id();
        }
        AnnouncementSearchCondition condition = searchCondition(request, today);
        List<AnnouncementDeadlineRow> rows = announcementSearchRepository.findSortedLeaves(
                condition, priority, sortDate, postedDate, id, size + 1, sort);
        boolean hasNext = rows.size() > size;
        List<AnnouncementDeadlineRow> page = rows.stream().limit(size).toList();
        String nextCursor = null;
        if (hasNext) {
            AnnouncementDeadlineRow last = page.getLast();
            nextCursor = announcementCursorCodec.encodeDeadline(today, last.priority(), last.sortDate(),
                    last.announcement().getPostedDate(), last.announcement().getId(), sort);
        }
        long totalCount = announcementSearchRepository.countLatestLeaves(condition);
        return new AnnouncementListResponse(listItems(page.stream().map(AnnouncementDeadlineRow::announcement).toList(),
                condition, today), nextCursor, hasNext, totalCount);
    }

    private List<AnnouncementListItemResponse> listItems(List<Announcement> announcements,
            AnnouncementSearchCondition condition, LocalDate today) {
        List<Long> announcementIds = announcementIds(announcements);
        return announcementResponseMapper.toListItemResponses(
                announcements,
                supplies.read(announcements),
                linkedComplexes(announcementIds),
                unlinkedRegions.findAll(announcementIds),
                applicationScheduleRepository.findAllByAnnouncementIdIn(announcementIds).stream()
                        .filter(schedule -> condition.regionCodes().isEmpty() || schedule.getHousingComplex() == null
                                || matchesRegion(condition.regionCodes(), schedule.getHousingComplex().getAddress()))
                        .toList(),
                findSchedules(announcementIds),
                progressRepository.findAllInRegions(announcementIds, condition.regionCodes(), today)
        );
    }

    public AnnouncementDetailResponse getAnnouncement(long announcementId) {
        LocalDate today = currentSeoulDate();
        Announcement announcement = announcementRepository.findDetailById(announcementId)
                .filter(value -> !value.isAdminDeleted() && value.isPublished())
                .orElseThrow(AnnouncementNotFoundException::new);
        List<Long> announcementIds = List.of(announcement.getId());
        List<AnnouncementSchedule> schedules = announcementScheduleRepository.findAllByAnnouncementIdIn(
                announcementIds
        );
        List<AnnouncementAttachment> attachments = announcementAttachmentRepository.findAllByAnnouncementIdIn(
                announcementIds
        );
        List<HousingComplex> complexes = linkedComplexes(announcementIds).getOrDefault(announcement.getId(), List.of());
        return announcementResponseMapper.toDetailResponse(
                announcement,
                schedules,
                attachments,
                supplies.read(announcement),
                homes.ofAnnouncement(announcementId),
                complexes,
                maintenanceFees.findAll(complexes.stream().map(HousingComplex::getId).toList()),
                unlinkedRegions.findAll(announcementIds).getOrDefault(announcement.getId(), List.of()),
                applicationScheduleRepository.findAllByAnnouncementIdIn(announcementIds),
                progressRepository.findAll(announcementIds, today).get(announcement.getId())
        ).withListPhase(listPhase(announcement.getId(), today));
    }

    // 공고 목록 탭과 같은 조건(모집 중: 공고중·접수중, 접수마감: 마지막 일정 후 7일까지)으로 판정한다.
    private AnnouncementListPhase listPhase(long announcementId, LocalDate today) {
        return AnnouncementListPhase.firstListed(statuses ->
                announcementSearchRepository.isListed(announcementId, statusCondition(statuses, today)));
    }

    private static AnnouncementSearchCondition statusCondition(Set<ApplicationStatus> statuses, LocalDate today) {
        return new AnnouncementSearchCondition(null, Set.of(), Set.of(), statuses, Set.of(), Set.of(), Set.of(),
                null, null, today);
    }

    private LocalDate currentSeoulDate() {
        return LocalDate.now(clock.withZone(SEOUL));
    }

    private AnnouncementSearchCondition searchCondition(AnnouncementSearchRequest request, LocalDate today) {
        if (request == null) {
            throw new InvalidAnnouncementRequestException();
        }
        String keyword = normalizedKeyword(request.keyword());
        validateApplicationPeriod(request.applicationFrom(), request.applicationTo());
        validatePublicationTypes(request.publicationTypes());
        validateApplicationStatuses(request.applicationStatuses());
        return new AnnouncementSearchCondition(
                keyword, regionCodes(request.regionCode()), normalizedValues(request.rentalTypes()),
                normalizedValues(request.applicationStatuses()), normalizedValues(request.publicationTypes()),
                normalizedValues(request.agencyCodes()), normalizedValues(request.recruitmentTypes()),
                request.applicationFrom(), request.applicationTo(), today
        );
    }

    private String normalizedKeyword(String keyword) {
        if (keyword == null) {
            return null;
        }
        String normalizedKeyword = keyword.trim();
        if (normalizedKeyword.isEmpty()) {
            throw new InvalidAnnouncementRequestException();
        }
        return normalizedKeyword;
    }

    private void validateApplicationPeriod(LocalDate applicationFrom, LocalDate applicationTo) {
        if (applicationFrom != null && applicationTo != null && applicationFrom.isAfter(applicationTo)) {
            throw new InvalidAnnouncementRequestException();
        }
    }

    private void validatePublicationTypes(List<AnnouncementPublicationType> publicationTypes) {
        if (publicationTypes != null && publicationTypes.contains(AnnouncementPublicationType.CANCELLATION)) {
            throw new InvalidAnnouncementRequestException();
        }
    }

    private void validateApplicationStatuses(List<ApplicationStatus> applicationStatuses) {
        if (applicationStatuses != null && applicationStatuses.contains(ApplicationStatus.CANCELLED)) {
            throw new InvalidAnnouncementRequestException();
        }
    }

    private boolean matchesRegion(Set<RegionCode> codes, Address address) {
        return codes.stream().anyMatch(code ->
                code.contains(address.getLegalDongCode(), address.getCityCountyDistrictCode()));
    }

    private Set<RegionCode> regionCodes(String regionCode) {
        if (regionCode == null) {
            return Set.of();
        }
        String normalizedRegionCode = regionCode.trim();
        if (normalizedRegionCode.isEmpty()) {
            throw new InvalidRegionCodeException();
        }
        return regionCodeResolver.filterCodes(normalizedRegionCode).map(RegionCode::setOf)
                .orElseThrow(InvalidRegionCodeException::new);
    }

    private <T> Set<T> normalizedValues(List<T> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        if (values.stream().anyMatch(value -> value == null)) {
            throw new InvalidAnnouncementRequestException();
        }
        return Set.copyOf(values);
    }

    private AnnouncementCursorCodec.AnnouncementCursor decodeCursor(String cursor, AnnouncementSort sort) {
        if (cursor == null) {
            return null;
        }
        return announcementCursorCodec.decode(cursor, sort);
    }

    private LocalDate cursorPostedDate(AnnouncementCursorCodec.AnnouncementCursor cursor) {
        if (cursor == null) {
            return null;
        }
        return cursor.postedDate();
    }

    private Long cursorId(AnnouncementCursorCodec.AnnouncementCursor cursor) {
        if (cursor == null) {
            return null;
        }
        return cursor.id();
    }

    private String nextCursor(List<Announcement> announcements, boolean hasNext, AnnouncementSort sort) {
        if (!hasNext) {
            return null;
        }
        Announcement lastAnnouncement = announcements.getLast();
        return announcementCursorCodec.encode(lastAnnouncement.getPostedDate(), lastAnnouncement.getId(), sort);
    }

    private List<Long> announcementIds(List<Announcement> announcements) {
        return announcements.stream().map(Announcement::getId).toList();
    }

    private Map<Long, List<HousingComplex>> linkedComplexes(Collection<Long> announcementIds) {
        if (announcementIds.isEmpty()) {
            return Map.of();
        }
        // 휴지통 단지는 공고의 지역·단지 수·대표 이미지에 넣지 않는다(전에는 휴지통 단지를 가리키는 행이 없었다).
        return links.findAllByAnnouncementIdInOrderByAnnouncementIdAscHousingComplexIdAsc(announcementIds).stream()
                .filter(link -> !link.getHousingComplex().isAdminDeleted())
                .collect(Collectors.groupingBy(AnnouncementHousingComplex::getAnnouncementId,
                        Collectors.mapping(AnnouncementHousingComplex::getHousingComplex, Collectors.toList())));
    }

    private List<AnnouncementSchedule> findSchedules(Collection<Long> announcementIds) {
        if (announcementIds.isEmpty()) {
            return List.of();
        }
        return announcementScheduleRepository.findAllByAnnouncementIdIn(announcementIds);
    }

}
