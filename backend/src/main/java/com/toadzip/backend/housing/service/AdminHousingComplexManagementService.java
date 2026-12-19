package com.toadzip.backend.housing.service;

import com.toadzip.backend.announcement.complex.repository.AgencyComplexRepository;
import com.toadzip.backend.announcement.complex.repository.AnnouncementComplexRepository;
import com.toadzip.backend.announcement.complex.repository.AnnouncementHousingComplexRepository;
import com.toadzip.backend.announcement.supply.repository.SupplyRowRepository;
import com.toadzip.backend.datachange.dto.AdminChangeResponse;
import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.global.response.AdminPage;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.ComplexHousingTypes;
import com.toadzip.backend.housing.domain.ComplexHousingTypes.NameClash;
import com.toadzip.backend.housing.domain.ComplexVerificationStatus;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.dto.request.AdminHousingComplexCreateRequest.AddressRequest;
import com.toadzip.backend.housing.dto.request.AdminHousingComplexUpdateRequest;
import com.toadzip.backend.housing.dto.request.AdminHousingTypeCreateRequest;
import com.toadzip.backend.housing.dto.request.AdminHousingTypeUpdateRequest;
import com.toadzip.backend.housing.dto.request.AdminSearch;
import com.toadzip.backend.housing.dto.response.AdminDataSummary;
import com.toadzip.backend.housing.dto.response.AdminHousingComplexDetail;
import com.toadzip.backend.housing.exception.AdminHousingComplexNotFoundException;
import com.toadzip.backend.housing.repository.ComplexSummaryQueryRepository;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.housing.repository.HousingComplexReviewRepository;
import com.toadzip.backend.housing.repository.HousingTypeRepository;
import com.toadzip.backend.region.exception.InvalidRegionCodeException;
import com.toadzip.backend.region.repository.RegionCodeResolver;
import java.time.Clock;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class AdminHousingComplexManagementService {
    private final ComplexSummaryQueryRepository adminQueries;
    private final Clock clock;
    private final HousingComplexRepository complexes;
    private final HousingTypeRepository types;
    private final SupplyRowRepository rows;
    private final AnnouncementHousingComplexRepository links;
    private final AnnouncementComplexRepository announcementComplexes;
    private final AgencyComplexRepository agencyComplexes;
    private final ComplexChangeHistory history;
    private final RegionCodeResolver regions;
    private final HousingComplexReviewRepository reviews;
    private final HousingTypeImpactService typeImpacts;

    public AdminHousingComplexManagementService(HousingComplexRepository complexes, HousingTypeRepository types,
            SupplyRowRepository rows, ComplexChangeHistory history, RegionCodeResolver regions,
            HousingComplexReviewRepository reviews, HousingTypeImpactService typeImpacts,
            ComplexSummaryQueryRepository adminQueries, Clock clock, AnnouncementHousingComplexRepository links,
            AnnouncementComplexRepository announcementComplexes, AgencyComplexRepository agencyComplexes) {
        this.complexes = complexes;
        this.adminQueries = adminQueries;
        this.clock = clock;
        this.types = types;
        this.rows = rows;
        this.links = links;
        this.announcementComplexes = announcementComplexes;
        this.agencyComplexes = agencyComplexes;
        this.history = history;
        this.regions = regions;
        this.reviews = reviews;
        this.typeImpacts = typeImpacts;
    }

    public AdminPage<AdminDataSummary> search(AdminSearch search) {
        return search(search, null);
    }

    public AdminPage<AdminDataSummary> search(AdminSearch search, ComplexVerificationStatus verification) {
        return search(search, verification, false, false);
    }

    public AdminPage<AdminDataSummary> search(AdminSearch search, ComplexVerificationStatus verification,
            boolean recruiting, boolean missingCoordinates) {
        String verificationFilter = "";
        if (verification != null) {
            verificationFilter = verification.name();
        }
        var page = adminQueries.searchAdmin(search, verificationFilter, recruiting, missingCoordinates,
                clock.instant().atZone(ZoneId.of("Asia/Seoul")).toLocalDate());
        var statuses = new HashMap<Long, HousingComplexReviewRepository.ReviewStatus>();
        if (!page.isEmpty()) {
            reviews.currentStatuses(page.stream().map(HousingComplex::getId).toList())
                    .forEach(status -> statuses.put(status.getId(), status));
        }
        return new AdminPage<>(page.stream().map(complex -> summary(complex, statuses.get(complex.getId()))).toList(),
                search.page(), page.hasNext(),
                page.getTotalElements(), page.getTotalPages());
    }

    public AdminHousingComplexDetail detail(long id) {
        var complex = find(id);
        var housingTypes = types.findAllIncludingTrashByHousingComplexId(id).stream()
                .map(this::housingTypeData).toList();
        var announcements = links.findAllByHousingComplexIdOrderByAnnouncementIdAsc(id).stream()
                .map(link -> link.getAnnouncement())
                .map(announcement -> new AdminDataSummary(announcement.getId(), announcement.getName(),
                        announcement.getPostedDate().toString(), announcement.getProvider().name(),
                        enumName(announcement.getSupplyType()), announcement.isAdminDeleted(),
                        announcement.isAdminModified(), announcement.isSourceReviewRequired(),
                        announcement.getAdminUpdatedAt(), null, new AdminDataSummary.AnnouncementSummary(
                                announcement.getSourceAnnouncementIdentifier(), announcement.getOriginalUrl(),
                                enumName(announcement.getRecruitmentType()), announcement.getPostedDate(),
                                announcement.getApplicationStartDate(), announcement.getApplicationEndDate(),
                                announcement.getWinnerAnnouncementDate(), announcement.getStatus().name(),
                                announcement.origin(), announcement.isSupplyConfirmed(), announcement.getReleaseStatus().name()))).toList();
        return new AdminHousingComplexDetail(summary(complex), complex.getSourceComplexIdentifier(),
                data(complex), housingTypes, announcements);
    }

    @Transactional
    public AdminHousingComplexDetail update(long id, AdminHousingComplexUpdateRequest request, String actor) {
        var complex = lock(id, request.version());
        var address = request.address();
        if (regions.resolve(address.provinceCode(), address.cityCountyDistrictCode()).isEmpty()) {
            throw new InvalidRegionCodeException();
        }
        var before = data(complex);
        var incoming = HousingComplex.create(request.name(), complex.getSourceComplexIdentifier(),
                request.rentalType(), Address.create(address.roadAddress(), address.pnu(),
                        address.legalDongCode(), address.provinceCode(), address.cityCountyDistrictCode(),
                        address.latitude(), address.longitude()), request.totalHouseholdCount(),
                request.agencyCode(), request.completionDate(), request.heatingType(), request.buildingType(),
                request.corridorType(), request.hasElevator(), request.totalParkingCount(),
                request.overviewImageUrl(), request.moveOutCountLastYear());
        complex.reviseByAdmin(incoming, clock.instant());
        complexes.flush();
        history.record(id, "UPDATE", actor, before, data(complex), request.documentEvidence());
        return detail(id);
    }

    @Transactional
    public void trash(long id, long version, boolean restore, String actor) {
        var complex = lock(id, version);
        if (!restore && (announcementComplexes.existsByHousingComplexIdAndAnnouncementAdminDeletedFalse(id)
                || agencyComplexes.existsByHousingComplexIdAndAnnouncementAdminDeletedFalse(id))) {
            throw new AdminDataConflictException("연결된 공고가 있습니다. 공고 연결을 변경하거나 공고를 먼저 삭제해 주세요.");
        }
        var before = summary(complex);
        if (restore) { complex.restore(clock.instant()); }
        if (!restore) { complex.moveToTrash(clock.instant()); }
        complexes.flush();
        String action = "DELETE";
        if (restore) { action = "RESTORE"; }
        history.record(id, action, actor, before, summary(complex));
    }

    @Transactional
    public AdminHousingComplexDetail updateHousingType(
            long id, long typeId, AdminHousingTypeUpdateRequest request, String actor) {
        var complex = lock(id, request.version());
        if (complex.isAdminDeleted()) {
            throw new AdminDataConflictException("휴지통에서 복구한 뒤 주택형을 수정해 주세요.");
        }
        var type = types.findById(typeId)
                .orElseThrow(() -> new AdminDataConflictException("주택형이 없습니다. 새로 조회해 주세요."));
        if (type.getHousingComplex().getId() != id) {
            throw new AdminDataConflictException("이 단지에 속한 주택형만 수정할 수 있습니다.");
        }
        if (type.isAdminDeleted()) {
            throw new AdminDataConflictException("휴지통에서 복구한 뒤 주택형을 수정해 주세요.");
        }
        var housingTypes = housingTypes(id);
        requireUniqueName(housingTypes.clashOfRevision(type, request.name(), request.exclusiveArea()));
        typeImpacts.check(id, typeId, request.impactToken(), type.changesExclusiveArea(request.exclusiveArea()));
        var before = housingTypeData(type);
        housingTypes.revise(type, request.name(), request.exclusiveArea(), request.householdCount());
        complex.noteHousingTypeRevisionByAdmin(clock.instant());
        complexes.flush();
        history.record(id, "UPDATE_HOUSING_TYPE", actor, before, housingTypeData(type), request.documentEvidence());
        return detail(id);
    }

    @Transactional
    public AdminHousingComplexDetail createHousingType(
            long id, AdminHousingTypeCreateRequest request, String actor) {
        var complex = lock(id, request.version());
        if (complex.isAdminDeleted()) {
            throw new AdminDataConflictException("휴지통에서 복구한 뒤 주택형을 추가해 주세요.");
        }
        String name = request.name().strip();
        requireUniqueName(housingTypes(id).clashOfNew(name, request.exclusiveArea()));
        String identifier = HousingType.ADMIN_SOURCE_PREFIX + UUID.randomUUID();
        var type = request.createdFromAnnouncement()
                ? HousingType.createFromAnnouncement(complex, identifier, name, request.exclusiveArea(),
                        request.supplyArea(), request.householdCount())
                : HousingType.createByAdmin(complex, identifier, name, request.exclusiveArea(), request.supplyArea(),
                        request.householdCount());
        types.save(type);
        complex.noteHousingTypeRevisionByAdmin(clock.instant());
        complexes.flush();
        history.record(id, "CREATE_HOUSING_TYPE", actor, Map.of(), housingTypeData(type), request.documentEvidence());
        return detail(id);
    }

    @Transactional
    public AdminHousingComplexDetail trashHousingType(long id, long typeId, long version, boolean restore, String actor) {
        var complex = lock(id, version);
        var type = types.findIncludingTrashById(typeId)
                .filter(found -> found.getHousingComplex().getId() == id)
                .orElseThrow(() -> new AdminDataConflictException("이 단지에 속한 주택형이 없습니다. 새로 조회해 주세요."));
        // 휴지통 주택형은 공개·후보 조회에서 빠지므로 공급행이 가리키면 연결이 끊긴다.
        if (!restore && rows.existsByHousingType(type)) {
            throw new AdminDataConflictException("이 주택형에 연결된 공급정보가 있습니다. 공고의 공급정보에서 연결을 바꾼 뒤 삭제해 주세요.");
        }
        var before = housingTypeData(type);
        if (restore) { restoreHousingType(id, type); }
        if (!restore) { type.moveToTrash(); }
        complex.noteHousingTypeRevisionByAdmin(clock.instant());
        complexes.flush();
        String action = "DELETE_HOUSING_TYPE";
        if (restore) { action = "RESTORE_HOUSING_TYPE"; }
        history.record(id, action, actor, before, housingTypeData(type));
        return detail(id);
    }

    private void restoreHousingType(long complexId, HousingType trashed) {
        var housingTypes = housingTypes(complexId);
        if (housingTypes.blocksRestore(trashed)) {
            throw new AdminDataConflictException("이 단지에 같은 이름의 주택형이 있어 복구할 수 없습니다. 그 주택형을 수정해 주세요.");
        }
        housingTypes.restore(trashed);
    }

    /** 휴지통 주택형까지 포함한 단지 주택형. 이름 불변식은 휴지통 주택형도 본다. */
    private ComplexHousingTypes housingTypes(long complexId) {
        return ComplexHousingTypes.ofIncludingTrash(types.findAllIncludingTrashByHousingComplexId(complexId));
    }

    private static void requireUniqueName(Optional<NameClash> clash) {
        if (clash.isEmpty()) {
            return;
        }
        if (clash.get() == NameClash.ACTIVE) {
            throw new AdminDataConflictException("이 단지에 같은 이름의 주택형이 있습니다.");
        }
        throw new AdminDataConflictException("휴지통에 같은 이름의 주택형이 있습니다. 복구한 뒤 수정해 주세요.");
    }

    private AdminHousingComplexDetail.HousingTypeItem housingTypeData(HousingType type) {
        return new AdminHousingComplexDetail.HousingTypeItem(type.getId(), type.getName(),
                type.getExclusiveArea(), type.getTotalHouseholdCount(), type.isAdminDeleted());
    }

    public List<AdminChangeResponse> history(long id, int page) {
        find(id);
        return history.page(id, page);
    }

    private HousingComplex find(long id) {
        return complexes.findById(id).orElseThrow(AdminHousingComplexNotFoundException::new);
    }

    /** 관리자 쓰기의 단지 행 잠금. 화면이 본 버전(version)과 다르면 다른 작업이 먼저 바꾼 것이라 거절한다. */
    private HousingComplex lock(long id, long version) {
        var complex = complexes.findByIdForUpdate(id).orElseThrow(AdminHousingComplexNotFoundException::new);
        if (complex.getVersion() != version) {
            throw new AdminDataConflictException("다른 작업에서 변경한 단지입니다. 새로 조회한 뒤 다시 수정해 주세요.");
        }
        return complex;
    }

    private AdminDataSummary summary(HousingComplex complex) {
        return summary(complex, reviews.currentStatuses(List.of(complex.getId())).getFirst());
    }

    /** 단지는 원천 갱신이 없어 원천 검토가 생기지 않으므로 reviewRequired는 늘 false다. */
    private AdminDataSummary summary(HousingComplex complex, HousingComplexReviewRepository.ReviewStatus status) {
        return new AdminDataSummary(complex.getId(), complex.getName(), complex.getAddress().getRoadAddress(),
                complex.getProvider().name(),
                complex.getSupplyType().name(), complex.isAdminDeleted(),
                complex.isAdminModified(), false, complex.getAdminUpdatedAt(),
                new AdminDataSummary.ComplexSummary(complex.getSourceComplexIdentifier(), complex.getCompletionDate(),
                        complex.getTotalHouseholdCount(), complex.getParkingSpaceCount(), complex.getHeatingType(),
                        complex.getHousingType(), complex.getCorridorType(), complex.getElevatorInstalled(),
                        complex.getRecentOneYearMoveOutCount(), status.getStatus(), status.getFieldCount()), null);
    }

    private AdminHousingComplexUpdateRequest data(HousingComplex complex) {
        var address = complex.getAddress();
        return new AdminHousingComplexUpdateRequest(complex.getVersion(), complex.getName(),
                complex.getSupplyType(), complex.getProvider(),
                new AddressRequest(address.getRoadAddress(), address.getPnu(), address.getLegalDongCode(),
                        address.getProvinceCode(), address.getCityCountyDistrictCode(), address.getLatitude(),
                        address.getLongitude()), complex.getTotalHouseholdCount(), complex.getCompletionDate(),
                complex.getHeatingType(), complex.getHousingType(), complex.getCorridorType(),
                complex.getElevatorInstalled(), complex.getParkingSpaceCount(), complex.getImageUrl(),
                complex.getRecentOneYearMoveOutCount());
    }

    private static String enumName(Enum<?> value) {
        return value == null ? null : value.name();
    }
}
