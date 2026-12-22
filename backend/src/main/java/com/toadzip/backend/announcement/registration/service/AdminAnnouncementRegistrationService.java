package com.toadzip.backend.announcement.registration.service;

import com.toadzip.backend.announcement.complex.domain.AnnouncementComplex;
import com.toadzip.backend.announcement.complex.service.AnnouncementComplexAdminLinks;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementBasics;
import com.toadzip.backend.announcement.domain.AnnouncementPublished;
import com.toadzip.backend.announcement.dto.request.AdminAnnouncementCreateRequest;
import com.toadzip.backend.announcement.dto.request.AdminAnnouncementCreateRequest.ReceptionPlaceRequest;
import com.toadzip.backend.announcement.dto.request.AdminAnnouncementCreateRequest.SupplyRowRequest;
import com.toadzip.backend.announcement.dto.response.AdminAnnouncementCreateResponse;
import com.toadzip.backend.announcement.exception.InvalidAnnouncementRequestException;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.supply.domain.SourceSupplySheet;
import com.toadzip.backend.announcement.supply.domain.SupplySheetDraft;
import com.toadzip.backend.announcement.supply.repository.SupplySheetStore;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.exception.AdminHousingComplexNotFoundException;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import java.time.Clock;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminAnnouncementRegistrationService {

    private static final String SUPPLY_ROW_KEY = "supply-row";

    private final ApplicationEventPublisher events;

    private final AnnouncementRepository announcementRepository;

    private final HousingComplexRepository housingComplexRepository;

    private final AdminAnnouncementSourceIdentifierGenerator identifierGenerator;

    private final SupplySheetStore supplySheets;

    private final AnnouncementComplexAdminLinks announcementComplexes;

    private final Clock clock;

    public AdminAnnouncementRegistrationService(
            AnnouncementRepository announcementRepository,
            HousingComplexRepository housingComplexRepository,
            AdminAnnouncementSourceIdentifierGenerator identifierGenerator,
            ApplicationEventPublisher events,
            SupplySheetStore supplySheets,
            AnnouncementComplexAdminLinks announcementComplexes,
            Clock clock
    ) {
        this.announcementRepository = announcementRepository;
        this.housingComplexRepository = housingComplexRepository;
        this.identifierGenerator = identifierGenerator;
        this.events = events;
        this.supplySheets = supplySheets;
        this.announcementComplexes = announcementComplexes;
        this.clock = clock;
    }

    /**
     * 공급행은 (공고, 단지명)의 공고 단지에 들고, 그 공고 단지는 고른 단지로 관리자 연결한다. 공급정보가 없는 요청은 기본정보만 저장하고 공개하지
     * 않는다.
     */
    @Transactional
    public AdminAnnouncementCreateResponse register(AdminAnnouncementCreateRequest request, String actor) {
        validateApplicationPeriod(request);
        if (request.supplyRow() == null) {
            Announcement basics = announcementRepository.save(Announcement.registerBasics(
                    identifierGenerator.generateAnnouncementIdentifier(), basics(request), clock.instant()));
            return new AdminAnnouncementCreateResponse(basics.getId(), null, null, basics.getName());
        }
        HousingComplex housingComplex = findHousingComplex(request.housingComplexId());
        Announcement announcement = announcementRepository.save(createAnnouncement(request));
        AnnouncementComplex complex = announcementComplexes.declare(announcement,
                request.supplyRow().sourceComplexName(), housingComplex, actor);
        // 대상 구분 없이 모집수만 받으므로 공급표는 '전체' 칸 하나가 그 모집수를 갖는다.
        long supplyRowId = supplySheets.replace(announcement, SourceSupplySheet.draft(List.of(new SourceSupplySheet.Row(
                housingType(request.supplyRow(), complex, housingComplex), false,
                request.supplyRow().totalSupplyHouseholdCount(), List.of())))).housingTypes().get(SUPPLY_ROW_KEY);
        announcementRepository.flush();
        events.publishEvent(new AnnouncementPublished(announcement));
        return new AdminAnnouncementCreateResponse(
                announcement.getId(),
                supplyRowId,
                housingComplex.getId(),
                announcement.getName()
        );
    }

    private HousingComplex findHousingComplex(long housingComplexId) {
        var complex = housingComplexRepository.findByIdForUpdate(housingComplexId)
                .orElseThrow(AdminHousingComplexNotFoundException::new);
        complex.requireOutOfTrash();
        return complex;
    }

    private Announcement createAnnouncement(AdminAnnouncementCreateRequest request) {
        return Announcement.register(identifierGenerator.generateAnnouncementIdentifier(), basics(request), clock.instant());
    }

    private static AnnouncementBasics basics(AdminAnnouncementCreateRequest request) {
        return new AnnouncementBasics(
                request.name(),
                request.rentalType(),
                request.recruitmentType(),
                request.agencyCode(),
                request.postedDate(),
                request.applicationStartDate(),
                request.applicationEndDate(),
                request.winnerAnnouncementDate(),
                request.originalUrl(),
                request.receptionPlaces().stream().map(ReceptionPlaceRequest::toPlace).toList()
        );
    }

    private static SupplySheetDraft.HousingTypeRow housingType(SupplyRowRequest request, AnnouncementComplex complex,
            HousingComplex housingComplex) {
        return new SupplySheetDraft.HousingTypeRow(SUPPLY_ROW_KEY, null, complex.getId(), housingComplex.getId(), null,
                request.sourceComplexName(), request.sourceHousingTypeName(), null, null,
                request.expectedMoveInMonth(), request.supplyPnu(), request.supplyCategory(), 0);
    }

    private void validateApplicationPeriod(AdminAnnouncementCreateRequest request) {
        if (request.applicationEndDate().isBefore(request.applicationStartDate())) {
            throw new InvalidAnnouncementRequestException();
        }
    }
}
