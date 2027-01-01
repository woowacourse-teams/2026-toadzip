package com.toadzip.backend.announcement.home.service;

import com.toadzip.backend.announcement.complex.domain.AnnouncementComplex;
import com.toadzip.backend.announcement.complex.service.AnnouncementComplexAdminLinks;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.exception.AnnouncementNotFoundException;
import com.toadzip.backend.announcement.home.domain.HomeLease;
import com.toadzip.backend.announcement.home.domain.RecruitedHome;
import com.toadzip.backend.announcement.home.dto.HomeList;
import com.toadzip.backend.announcement.home.dto.HomeResponse;
import com.toadzip.backend.announcement.home.dto.RecruitedHomesRequest;
import com.toadzip.backend.announcement.home.dto.RecruitedHomesSummary;
import com.toadzip.backend.announcement.home.repository.RecruitedHomeRepository;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.service.AnnouncementPublishing;
import com.toadzip.backend.announcement.supply.domain.AnnouncementSupplyTarget;
import com.toadzip.backend.announcement.supply.domain.SupplyRow;
import com.toadzip.backend.announcement.supply.domain.SupplyRowTarget;
import com.toadzip.backend.announcement.supply.repository.SupplyRowRepository;
import com.toadzip.backend.announcement.supply.repository.SupplyRowTargetRepository;
import com.toadzip.backend.announcement.supply.repository.SupplySheetStore;
import com.toadzip.backend.datachange.domain.AdminDataChange;
import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.datachange.exception.AdminDataStaleException;
import com.toadzip.backend.datachange.repository.AdminDataChangeRepository;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * 공고의 주택목록(모집 주택)을 저장한다. 목록은 통째로 바꾼다: 다시 올리면 그 공고의 집을 모두 지우고 새로 넣는다.
 *
 * <p>공고 단지의 연결은 그 모집단위에 속한 집들이 있는 건물이다. 집이 있는 동안 {@link SupplySheetStore}는 그 모집단위·공급대상을 지우거나 주택형과
 * 금액을 붙이지 않고, {@link AnnouncementComplexAdminLinks}는 다른 단지로 잇지 않는다.
 */
@Service
@RequiredArgsConstructor
public class RecruitedHomeService {

    private final AnnouncementRepository announcements;
    private final PurchasedBuildings buildings;
    private final RecruitedHomeRepository homes;
    private final SupplySheetStore supplySheets;
    private final SupplyRowRepository supplyRows;
    private final SupplyRowTargetRepository cells;
    private final AnnouncementComplexAdminLinks complexLinks;
    private final AnnouncementPublishing publishing;
    private final AdminDataChangeRepository changes;
    private final EntityManager entities;
    private final ObjectMapper json;
    private final Clock clock;

    @Transactional(readOnly = true)
    public RecruitedHomesSummary summary(long announcementId) {
        Announcement announcement = announcements.findById(announcementId).orElseThrow(AnnouncementNotFoundException::new);
        return summary(announcement, homes.findAllByAnnouncementId(announcementId));
    }

    @Transactional
    public RecruitedHomesSummary replace(long announcementId, RecruitedHomesRequest request, String actor) {
        Announcement announcement = lock(announcementId, request.version());
        if (announcement.getSupplyType() != RentalType.PURCHASED_RENTAL) {
            throw new AdminDataConflictException("주택목록은 공급유형이 매입임대인 공고에만 저장할 수 있습니다.");
        }
        HomeList list = request.list();
        requireConsistent(request);
        boolean wasPublished = announcement.isPublished();
        List<HomeResponse> before = remove(announcementId);
        List<HousingComplex> places = buildings.resolve(announcement, request.buildings());
        requireDistinctHomes(list, places);
        List<Long> rowIds = createSupply(announcement, request, places, actor);
        List<SupplyRow> rows = supplyRows.findAllById(new LinkedHashSet<>(rowIds));
        linkBuildings(rows, rowIds, list, places, actor);
        homes.saveAll(homesOf(list, rowIds, rows, places));
        announcement.recordAdminChange(clock.instant());
        if (request.publish()) {
            publishing.publish(announcement);
        }
        announcements.flush();
        record(announcement, "REPLACE_HOMES", actor, wasPublished, before);
        return summary(announcement, homes.findAllByAnnouncementId(announcementId));
    }

    /** 주택목록만 지운다. 공급표와 단지 연결은 그대로 남고, 그 뒤로 공급표 화면에서 고칠 수 있다. */
    @Transactional
    public RecruitedHomesSummary clear(long announcementId, long version, String actor) {
        Announcement announcement = lock(announcementId, version);
        List<HomeResponse> before = remove(announcementId);
        if (before.isEmpty()) {
            throw new AdminDataConflictException("지울 주택목록이 없습니다.");
        }
        announcement.recordAdminChange(clock.instant());
        announcements.flush();
        record(announcement, "CLEAR_HOMES", actor, announcement.isPublished(), before);
        return summary(announcement, List.of());
    }

    private Announcement lock(long announcementId, long version) {
        Announcement announcement = announcements.findByIdForUpdate(announcementId)
                .orElseThrow(AnnouncementNotFoundException::new);
        announcement.requireOutOfTrash();
        if (announcement.getVersion() != version) {
            throw new AdminDataStaleException("공고가 바뀌었습니다. 최신 값을 다시 불러온 뒤 주택목록을 올려 주세요.");
        }
        return announcement;
    }

    /** 화면이 돌려준 목록의 순번이 서로 맞는지. */
    private static void requireConsistent(RecruitedHomesRequest request) {
        HomeList list = request.list();
        boolean known = !list.homes().isEmpty() && request.buildings().size() == list.buildings().size()
                && list.homes().stream().allMatch(home -> home.building() >= 0 && home.building() < list.buildings().size()
                        && (list.groups().isEmpty() ? home.group() == null : list.groups().contains(home.group()))
                        && home.leases().stream().allMatch(lease -> lease.column() >= 0
                                && lease.column() < list.leaseColumns().size()));
        if (!known) {
            throw new AdminDataInvalidException("주택목록의 건물·주택군·금액이 서로 맞지 않습니다. 파일을 다시 올려 주세요.");
        }
        if (request.reserveCounts().size() != list.groups().size()) {
            throw new AdminDataInvalidException("주택군마다 예비입주자 모집인원을 하나씩 보내야 합니다.");
        }
    }

    /** 주소가 다른 두 건물을 한 단지로 골랐을 때 같은 동·호가 겹치면 어느 집인지 알 수 없다. */
    private static void requireDistinctHomes(HomeList list, List<HousingComplex> places) {
        Set<List<Object>> seen = new HashSet<>();
        for (HomeList.Home home : list.homes()) {
            HousingComplex place = places.get(home.building());
            String dong = home.buildingDong() == null ? "" : home.buildingDong().strip();
            if (!seen.add(List.of(place.getId(), dong, String.valueOf(home.unitNumber()).strip()))) {
                throw new AdminDataInvalidException(place.getName() + " " + dong + " " + home.unitNumber() + "호가 두 번 있습니다.");
            }
        }
    }

    /** 공급표를 목록으로 새로 쓰고 집마다 그 집이 든 공급행의 ID를 돌려준다. */
    private List<Long> createSupply(Announcement announcement, RecruitedHomesRequest request, List<HousingComplex> places,
            String actor) {
        HomeSupplySheet sheet = HomeSupplySheet.of(request.list(), places, request.reserveCounts(),
                announcement.getRecruitmentType());
        Map<String, Long> saved = supplySheets.replace(announcement, sheet.draft()).housingTypes();
        complexLinks.removeUnused(announcement, actor);
        return sheet.rowKeyOfHome().stream().map(saved::get).toList();
    }

    /** 공고 단지마다 그 집들이 있는 건물로 잇는다. */
    private void linkBuildings(List<SupplyRow> rows, List<Long> rowIds, HomeList list, List<HousingComplex> places,
            String actor) {
        Map<Long, AnnouncementComplex> complexOfRow = rows.stream()
                .collect(Collectors.toMap(SupplyRow::getId, SupplyRow::getAnnouncementComplex));
        Map<AnnouncementComplex, Set<HousingComplex>> placesOf = new LinkedHashMap<>();
        for (int index = 0; index < rowIds.size(); index++) {
            placesOf.computeIfAbsent(complexOfRow.get(rowIds.get(index)), ignored -> new LinkedHashSet<>())
                    .add(places.get(list.homes().get(index).building()));
        }
        complexLinks.linkHomeBuildings(placesOf, actor);
    }

    private List<RecruitedHome> homesOf(HomeList list, List<Long> rowIds, List<SupplyRow> rows,
            List<HousingComplex> places) {
        Map<Long, SupplyRow> rowById = rows.stream().collect(Collectors.toMap(SupplyRow::getId, row -> row));
        Map<Long, Map<String, SupplyRowTarget>> cellsOf = new HashMap<>();
        cells.findAllBySupplyRowIdIn(rowById.keySet()).forEach(cell -> cellsOf
                .computeIfAbsent(cell.getSupplyRow().getId(), ignored -> new HashMap<>()).put(cell.getTarget().key(), cell));
        // 공급표를 목록으로 만들었으므로 금액 열의 이름이 곧 공급대상이다.
        List<String> targetOfColumn = list.leaseColumns().stream().map(name -> AnnouncementSupplyTarget.key(
                name.isBlank() ? AnnouncementSupplyTarget.EVERYONE : name, "")).toList();
        List<RecruitedHome> result = new ArrayList<>();
        for (int index = 0; index < rowIds.size(); index++) {
            HomeList.Home home = list.homes().get(index);
            SupplyRow row = rowById.get(rowIds.get(index));
            try {
                result.add(RecruitedHome.create(row, places.get(home.building()), home.unit(), home.group() != null,
                        leases(home, cellsOf.get(row.getId()), targetOfColumn), index));
            } catch (IllegalArgumentException exception) {
                throw new AdminDataInvalidException(home.unitNumber() + "호: " + exception.getMessage());
            }
        }
        return result;
    }

    private static List<HomeLease> leases(HomeList.Home home, Map<String, SupplyRowTarget> cells, List<String> targetOfColumn) {
        return home.leases().stream().map(lease -> HomeLease.create(cells.get(targetOfColumn.get(lease.column())),
                new HomeLease.Amounts(lease.rentalDeposit(), lease.monthlyRent(), lease.maxConvertedDeposit(),
                        lease.minConvertedMonthlyRent(), lease.noDepositMonthlyRent()))).toList();
    }

    private List<HomeResponse> responses(long announcementId) {
        return homes.findAllByAnnouncementId(announcementId).stream().map(HomeResponse::from).toList();
    }

    /**
     * 공고의 집을 모두 지우고 지우기 전 값을 돌려준다. 집이 남아 있으면 공급표와 단지 연결을 바꿀 수 없어 저장은 늘 이것부터 한다. 지운 집을
     * 영속성 컨텍스트에 남기면 뒤이어 지우는 공급행을 가리켜 flush가 실패한다.
     */
    private List<HomeResponse> remove(long announcementId) {
        List<RecruitedHome> stored = homes.findAllByAnnouncementId(announcementId);
        List<HomeResponse> removed = stored.stream().map(HomeResponse::from).toList();
        stored.forEach(entities::detach);
        homes.deleteAllByAnnouncementId(announcementId);
        return removed;
    }

    /** 저장하면서 공개도 하므로 공개 여부를 함께 남긴다. */
    private void record(Announcement announcement, String action, String actor, boolean wasPublished,
            List<HomeResponse> before) {
        changes.save(new AdminDataChange("ANNOUNCEMENT", announcement.getId(), action, actor,
                json.writeValueAsString(Map.of("published", wasPublished, "homes", before)),
                json.writeValueAsString(Map.of("published", announcement.isPublished(), "homes",
                        responses(announcement.getId())))));
    }

    private static RecruitedHomesSummary summary(Announcement announcement, List<RecruitedHome> saved) {
        return new RecruitedHomesSummary(announcement.getId(), announcement.getVersion(), announcement.isPublished(), saved.size(),
                (int) saved.stream().map(home -> home.getBuilding().getId()).distinct().count(),
                (int) saved.stream().map(home -> home.getSupplyRow().getId()).distinct().count());
    }
}
