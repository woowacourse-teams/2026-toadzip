package com.toadzip.backend.announcement.registration.service;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.repository.AnnouncementAttachmentRepository;
import com.toadzip.backend.announcement.complex.domain.AnnouncementComplex;
import com.toadzip.backend.announcement.complex.service.AnnouncementComplexAdminLinks;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.domain.AnnouncementPublished;
import com.toadzip.backend.announcement.registration.domain.AdminAnnouncementImport;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportCreateResponse;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRegistrationRequest;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRegistrationRequest.ComplexSelectionRequest;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest.AttachmentRequest;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest.ReceptionPlaceRequest;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest.ScheduleRequest;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest.SupplyRowRequest;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest.SupplyTargetRequest;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportValidationResponse;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportValidationResponse.SupplyRowMatchResponse;
import com.toadzip.backend.announcement.registration.exception.AnnouncementImportDuplicatedException;
import com.toadzip.backend.announcement.registration.exception.InvalidAnnouncementImportException;
import com.toadzip.backend.announcement.registration.repository.AdminAnnouncementImportRepository;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementSchedule;
import com.toadzip.backend.announcement.schedule.repository.AnnouncementScheduleRepository;
import com.toadzip.backend.announcement.supply.domain.LeaseTerms;
import com.toadzip.backend.announcement.supply.domain.SourceSupplySheet;
import com.toadzip.backend.announcement.supply.domain.SupplySheetDraft;
import com.toadzip.backend.announcement.supply.repository.SupplySheetStore;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminAnnouncementImportRegistrationService {

    private final AdminAnnouncementImportValidationService validationService;
    private final AdminAnnouncementImportJson importJson;
    private final AdminAnnouncementImportRepository importRepository;
    private final ApplicationEventPublisher events;

    private final AnnouncementRepository announcementRepository;
    private final SupplySheetStore supplySheets;
    private final AnnouncementScheduleRepository scheduleRepository;
    private final AnnouncementAttachmentRepository attachmentRepository;
    private final HousingComplexRepository housingComplexRepository;
    private final AdminAnnouncementSourceIdentifierGenerator identifierGenerator;
    private final AnnouncementComplexAdminLinks announcementComplexes;
    private final Clock clock;

    public AdminAnnouncementImportRegistrationService(
            AdminAnnouncementImportValidationService validationService,
            AdminAnnouncementImportJson importJson,
            AdminAnnouncementImportRepository importRepository,
            AnnouncementRepository announcementRepository,
            SupplySheetStore supplySheets,
            AnnouncementScheduleRepository scheduleRepository,
            AnnouncementAttachmentRepository attachmentRepository,
            HousingComplexRepository housingComplexRepository,
            AdminAnnouncementSourceIdentifierGenerator identifierGenerator,
            ApplicationEventPublisher events,
            AnnouncementComplexAdminLinks announcementComplexes,
            Clock clock
    ) {
        this.validationService = validationService;
        this.importJson = importJson;
        this.importRepository = importRepository;
        this.announcementRepository = announcementRepository;
        this.supplySheets = supplySheets;
        this.scheduleRepository = scheduleRepository;
        this.attachmentRepository = attachmentRepository;
        this.housingComplexRepository = housingComplexRepository;
        this.announcementComplexes = announcementComplexes;
        this.identifierGenerator = identifierGenerator;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public AdminAnnouncementImportCreateResponse register(
            AdminAnnouncementImportRegistrationRequest registrationRequest,
            String registeredBy
    ) {
        AdminAnnouncementImportRequest request = registrationRequest.importData();
        AdminAnnouncementImportValidationResponse validation = validationService.validate(request);
        ensureRegisterable(validation);
        Map<Integer, HousingComplex> selectedComplexes = resolveSelections(registrationRequest, validation);
        String originalJson = importJson.serialize(request);
        ensureJsonSize(originalJson);

        Announcement created = createAnnouncement(request);
        // 등록은 공고 공급표(정본)를 쓴다. 저장 전에 확정해 등록 직후 버전이 0으로 남게 한다.
        created.confirmSupply(clock.instant());
        Announcement announcement = announcementRepository.save(created);
        List<SupplySheetDraft.HousingTypeRow> housingTypes = housingTypes(request, announcement, selectedComplexes,
                registeredBy);
        int supplyTargetCount = writeSupplySheet(request, announcement, housingTypes);
        scheduleRepository.saveAll(createSchedules(request, announcement));
        attachmentRepository.saveAll(createAttachments(request, announcement));
        AdminAnnouncementImport history = saveHistory(
                request,
                validation.jsonHash(),
                originalJson,
                registeredBy,
                announcement
        );
        announcementRepository.flush();
        events.publishEvent(new AnnouncementPublished(announcement));
        return new AdminAnnouncementImportCreateResponse(
                history.getId(),
                announcement.getId(),
                housingTypes.size(),
                request.schedules().size(),
                request.attachments().size(),
                supplyTargetCount
        );
    }

    private void ensureRegisterable(AdminAnnouncementImportValidationResponse validation) {
        if (validation.duplicated()) {
            throw new AnnouncementImportDuplicatedException();
        }
        if (!validation.registerable()) {
            throw new InvalidAnnouncementImportException();
        }
    }

    private Map<Integer, HousingComplex> resolveSelections(
            AdminAnnouncementImportRegistrationRequest request,
            AdminAnnouncementImportValidationResponse validation
    ) {
        Map<Integer, Long> selectedIds = selectionIds(request.complexSelections());
        if (selectedIds.size() != validation.supplyRows().size()) {
            throw new InvalidAnnouncementImportException();
        }
        Map<Integer, HousingComplex> result = new HashMap<>();
        for (SupplyRowMatchResponse match : validation.supplyRows()) {
            long selectedId = selectedIdFor(match, selectedIds);
            HousingComplex complex = housingComplexRepository.findByIdForUpdate(selectedId)
                    .filter(value -> !value.isAdminDeleted())
                    .orElseThrow(InvalidAnnouncementImportException::new);
            result.put(match.supplyRowIndex(), complex);
        }
        return Map.copyOf(result);
    }

    private Map<Integer, Long> selectionIds(List<ComplexSelectionRequest> selections) {
        Map<Integer, Long> selectedIds = new HashMap<>();
        for (ComplexSelectionRequest selection : selections) {
            if (selectedIds.put(selection.supplyRowIndex(), selection.housingComplexId()) != null) {
                throw new InvalidAnnouncementImportException();
            }
        }
        return selectedIds;
    }

    private long selectedIdFor(SupplyRowMatchResponse match, Map<Integer, Long> selectedIds) {
        Long selectedId = selectedIds.get(match.supplyRowIndex());
        if (selectedId == null) {
            throw new InvalidAnnouncementImportException();
        }
        boolean candidate = match.candidates().stream()
                .anyMatch(value -> value.housingComplexId() == selectedId);
        if (!candidate) {
            throw new InvalidAnnouncementImportException();
        }
        return selectedId;
    }

    private Announcement createAnnouncement(AdminAnnouncementImportRequest request) {
        return Announcement.create(
                identifierGenerator.generateAnnouncementIdentifier(),
                null,
                null,
                request.announcement().name(),
                AnnouncementPublicationType.ORIGINAL,
                request.announcement().rentalType(),
                request.announcement().recruitmentType(),
                request.announcement().agencyCode(),
                request.announcement().postedDate(),
                request.announcement().applicationStartDate(),
                request.announcement().applicationEndDate(),
                request.announcement().winnerAnnouncementDate(),
                request.source().originalUrl(),
                null,
                0L,
                request.receptionPlaces().stream().map(ReceptionPlaceRequest::toPlace).toList()
        );
    }

    /**
     * 공급행은 (공고, 단지명)의 공고 단지에 들고, 그 공고 단지는 고른 단지로 관리자 연결한다. 같은 단지명의 행이 서로 다른 단지를
     * 고르면 등록하지 않는다(공고 단지 하나는 단지 하나에 이어진다).
     */
    private List<SupplySheetDraft.HousingTypeRow> housingTypes(
            AdminAnnouncementImportRequest request,
            Announcement announcement,
            Map<Integer, HousingComplex> selectedComplexes,
            String registeredBy
    ) {
        ensureOneComplexPerName(request, selectedComplexes);
        List<SupplySheetDraft.HousingTypeRow> housingTypes = new ArrayList<>();
        for (int index = 0; index < request.supplyRows().size(); index++) {
            SupplyRowRequest row = request.supplyRows().get(index);
            HousingComplex housingComplex = selectedComplexes.get(index);
            AnnouncementComplex complex = announcementComplexes.declare(announcement,
                    row.complexReference().sourceComplexName(), housingComplex, registeredBy);
            housingTypes.add(new SupplySheetDraft.HousingTypeRow("row:" + index, null, complex.getId(),
                    idOf(housingComplex), null, row.complexReference().sourceComplexName(),
                    row.sourceHousingTypeName(), row.exclusiveArea(), row.supplyArea(), row.expectedMoveInMonth(),
                    row.complexReference().pnu(), row.supplyCategory(), index));
        }
        return housingTypes;
    }

    private static Long idOf(HousingComplex complex) {
        if (complex == null) {
            return null;
        }
        return complex.getId();
    }

    private static void ensureOneComplexPerName(AdminAnnouncementImportRequest request,
            Map<Integer, HousingComplex> selectedComplexes) {
        Map<String, Long> chosen = new HashMap<>();
        for (int index = 0; index < request.supplyRows().size(); index++) {
            HousingComplex complex = selectedComplexes.get(index);
            if (complex == null) { continue; }
            String name = request.supplyRows().get(index).complexReference().sourceComplexName().strip();
            Long previous = chosen.putIfAbsent(name, complex.getId());
            if (previous != null && !previous.equals(complex.getId())) {
                throw new InvalidAnnouncementImportException();
            }
        }
    }

    /** 공급행마다 JSON의 대상·모집수·금액을 공고 공급표로 쓴다. 돌려주는 수는 JSON의 대상 수다. */
    private int writeSupplySheet(AdminAnnouncementImportRequest request, Announcement announcement,
            List<SupplySheetDraft.HousingTypeRow> housingTypes) {
        List<SourceSupplySheet.Row> sheet = new ArrayList<>();
        int targetCount = 0;
        for (int rowIndex = 0; rowIndex < request.supplyRows().size(); rowIndex++) {
            SupplyRowRequest row = request.supplyRows().get(rowIndex);
            List<SourceSupplySheet.Target> targets = new ArrayList<>();
            for (int targetIndex = 0; targetIndex < row.targets().size(); targetIndex++) {
                SupplyTargetRequest target = row.targets().get(targetIndex);
                targets.add(new SourceSupplySheet.Target(target.target(), target.applicationCondition(),
                        target.supplyHouseholdCount(), target.reserveCount(), new LeaseTerms.Amounts(
                                target.rentalDeposit(), target.monthlyRent(), target.convertedDeposit()), targetIndex));
            }
            targetCount += targets.size();
            sheet.add(new SourceSupplySheet.Row(housingTypes.get(rowIndex), false, row.totalSupplyHouseholdCount(),
                    targets));
        }
        supplySheets.replace(announcement, SourceSupplySheet.draft(sheet));
        return targetCount;
    }

    private List<AnnouncementSchedule> createSchedules(
            AdminAnnouncementImportRequest request,
            Announcement announcement
    ) {
        List<AnnouncementSchedule> schedules = new ArrayList<>();
        for (int index = 0; index < request.schedules().size(); index++) {
            ScheduleRequest schedule = request.schedules().get(index);
            schedules.add(AnnouncementSchedule.create(
                    announcement,
                    schedule.scheduleType(),
                    schedule.name(),
                    schedule.startAt(),
                    schedule.endAt(),
                    index
            ));
        }
        return List.copyOf(schedules);
    }

    private List<AnnouncementAttachment> createAttachments(
            AdminAnnouncementImportRequest request,
            Announcement announcement
    ) {
        List<AnnouncementAttachment> attachments = new ArrayList<>();
        for (int index = 0; index < request.attachments().size(); index++) {
            AttachmentRequest attachment = request.attachments().get(index);
            attachments.add(AnnouncementAttachment.create(
                    announcement,
                    attachment.fileName(),
                    attachment.fileType(),
                    attachment.fileUrl(),
                    index
            ));
        }
        return List.copyOf(attachments);
    }

    private AdminAnnouncementImport saveHistory(
            AdminAnnouncementImportRequest request,
            String jsonHash,
            String originalJson,
            String registeredBy,
            Announcement announcement
    ) {
        AdminAnnouncementImport history = AdminAnnouncementImport.create(
                request.schemaVersion(),
                request.source().originalUrl(),
                request.source().sourceDocumentId(),
                jsonHash,
                originalJson,
                registeredBy,
                OffsetDateTime.now(ZoneOffset.UTC),
                announcement
        );
        try {
            return importRepository.saveAndFlush(history);
        } catch (DataIntegrityViolationException exception) {
            throw new AnnouncementImportDuplicatedException();
        }
    }

    private void ensureJsonSize(String originalJson) {
        if (!importJson.isWithinSizeLimit(originalJson)) {
            throw new InvalidAnnouncementImportException();
        }
    }
}
