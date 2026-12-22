package com.toadzip.backend.announcement.home.service;

import com.toadzip.backend.announcement.complex.domain.AnnouncementComplex;
import com.toadzip.backend.announcement.complex.service.AnnouncementComplexAdminLinks;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.exception.AnnouncementNotFoundException;
import com.toadzip.backend.announcement.home.domain.HomeLease;
import com.toadzip.backend.announcement.home.domain.RecruitedHome;
import com.toadzip.backend.announcement.home.dto.HomeList;
import com.toadzip.backend.announcement.home.dto.HomeListPreview;
import com.toadzip.backend.announcement.home.dto.HomeListPreview.SupplyRowOption;
import com.toadzip.backend.announcement.home.dto.HomeResponse;
import com.toadzip.backend.announcement.home.dto.RecruitedHomesRequest;
import com.toadzip.backend.announcement.home.dto.RecruitedHomesRequest.Target;
import com.toadzip.backend.announcement.home.dto.RecruitedHomesSummary;
import com.toadzip.backend.announcement.home.repository.RecruitedHomeRepository;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.service.AnnouncementPublishing;
import com.toadzip.backend.announcement.supply.domain.AnnouncementSupplyTarget;
import com.toadzip.backend.announcement.supply.domain.SupplyRow;
import com.toadzip.backend.announcement.supply.domain.SupplyRowTarget;
import com.toadzip.backend.announcement.supply.domain.SupplySheet;
import com.toadzip.backend.announcement.supply.repository.SupplyRowRepository;
import com.toadzip.backend.announcement.supply.repository.SupplyRowTargetRepository;
import com.toadzip.backend.announcement.supply.repository.SupplySheetStore;
import com.toadzip.backend.announcement.supply.service.AnnouncementSupplies;
import com.toadzip.backend.datachange.domain.AdminDataChange;
import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.datachange.exception.AdminDataStaleException;
import com.toadzip.backend.datachange.repository.AdminDataChangeRepository;
import com.toadzip.backend.housing.domain.HousingComplex;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
    private final AnnouncementSupplies supplies;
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

    /** 엑셀에서 읽은 목록을 저장에 필요한 선택지와 함께 돌려준다. 아무것도 저장하지 않는다. */
    @Transactional(readOnly = true)
    public HomeListPreview preview(long announcementId, HomeList list) {
        Announcement announcement = announcements.findById(announcementId).orElseThrow(AnnouncementNotFoundException::new);
        announcement.requireOutOfTrash();
        SupplySheet sheet = supplies.read(announcement).sheet();
        return new HomeListPreview(announcement.getVersion(), list,
                list.buildings().stream().map(building -> buildings.registeredAt(building.address())).toList(),
                sheet.rows().stream().map(row -> new SupplyRowOption(row.id(), row.sourceComplexName(), row.displayTypeName(),
                        sheet.cells(row.id()).stream().map(cell -> new Target(cell.label(), cell.applicationCondition())).toList()))
                        .toList());
    }

    @Transactional
    public RecruitedHomesSummary replace(long announcementId, RecruitedHomesRequest request, String actor) {
        Announcement announcement = lock(announcementId, request.version());
        if (announcement.getSupplyType() == null) {
            throw new AdminDataConflictException("공고의 공급유형을 먼저 정한 뒤 주택목록을 올려 주세요.");
        }
        HomeList list = request.list();
        requireConsistent(request);
        List<HomeResponse> before = remove(announcementId);
        List<HousingComplex> places = buildings.resolve(announcement, request.buildings());
        requireDistinctHomes(list, places);
        List<Long> rowIds = request.supplyRowIds() == null ? createSupply(announcement, list, places, actor)
                : attachedRows(announcement, request);
        List<SupplyRow> rows = supplyRows.findAllById(new LinkedHashSet<>(rowIds));
        linkBuildings(announcement, rows, rowIds, list, places, actor);
        homes.saveAll(homesOf(request, rowIds, rows, places));
        announcement.recordAdminChange(clock.instant());
        if (request.publish()) {
            publishing.publish(announcement);
        }
        announcements.flush();
        record(announcementId, "REPLACE_HOMES", actor, before);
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
        record(announcementId, "CLEAR_HOMES", actor, before);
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
        if (request.supplyRowIds() == null) {
            return;
        }
        if (list.groups().isEmpty()) {
            throw new AdminDataInvalidException("집마다 신청하는 목록은 공급표를 목록으로 새로 만들어야 합니다.");
        }
        if (request.supplyRowIds().size() != list.groups().size() || Set.copyOf(request.supplyRowIds()).size() != list.groups().size()) {
            throw new AdminDataInvalidException("주택군마다 공급표의 서로 다른 주택형을 하나씩 골라 주세요.");
        }
        if (request.leaseTargets() == null || request.leaseTargets().size() != list.leaseColumns().size()) {
            throw new AdminDataInvalidException("금액 열마다 공급대상을 골라 주세요.");
        }
        List<String> targets = request.leaseTargets().stream().flatMap(List::stream).map(RecruitedHomeService::key).toList();
        if (Set.copyOf(targets).size() != targets.size()) {
            throw new AdminDataInvalidException("공급대상 하나에는 금액 열을 하나만 고를 수 있습니다.");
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

    private List<Long> createSupply(Announcement announcement, HomeList list, List<HousingComplex> places, String actor) {
        HomeSupplySheet sheet = HomeSupplySheet.of(list, places, announcement.getRecruitmentType());
        Map<String, Long> saved = supplySheets.replace(announcement, sheet.draft()).housingTypes();
        complexLinks.removeUnused(announcement, actor);
        return sheet.rowKeyOfHome().stream().map(saved::get).toList();
    }

    /** 지금 공급표에서 고른 주택형. 주택형에 이미 이 단지 밖의 금액이 있으면 어느 것이 맞는지 알 수 없어 거절한다. */
    private List<Long> attachedRows(Announcement announcement, RecruitedHomesRequest request) {
        SupplySheet sheet = supplies.read(announcement).sheet();
        Map<Long, SupplySheet.Row> known = sheet.rows().stream()
                .collect(Collectors.toMap(SupplySheet.Row::id, row -> row, (left, right) -> left, LinkedHashMap::new));
        for (Long rowId : request.supplyRowIds()) {
            SupplySheet.Row row = known.get(rowId);
            if (row == null) {
                throw new AdminDataInvalidException("이 공고의 공급표에 없는 주택형입니다. 다시 불러온 뒤 골라 주세요.");
            }
            if (sheet.cells(rowId).stream().anyMatch(cell -> sheet.lease(cell).isPresent())) {
                throw new AdminDataConflictException(row.sourceComplexName()
                        + ": 공급표에 금액이 이미 있습니다. 공급표에서 금액을 지운 뒤 주택목록을 올려 주세요.");
            }
        }
        List<String> groups = request.list().groups();
        return request.list().homes().stream().map(home -> request.supplyRowIds().get(groups.indexOf(home.group()))).toList();
    }

    /** 공고 단지마다 그 집들이 있는 건물로 잇는다. */
    private void linkBuildings(Announcement announcement, List<SupplyRow> rows, List<Long> rowIds, HomeList list,
            List<HousingComplex> places, String actor) {
        Map<Long, AnnouncementComplex> complexOfRow = rows.stream()
                .collect(Collectors.toMap(SupplyRow::getId, SupplyRow::getAnnouncementComplex));
        Map<AnnouncementComplex, Set<HousingComplex>> placesOf = new LinkedHashMap<>();
        for (int index = 0; index < rowIds.size(); index++) {
            placesOf.computeIfAbsent(complexOfRow.get(rowIds.get(index)), ignored -> new LinkedHashSet<>())
                    .add(places.get(list.homes().get(index).building()));
        }
        complexLinks.linkHomeBuildings(announcement, placesOf, Set.copyOf(rowIds), actor);
    }

    private List<RecruitedHome> homesOf(RecruitedHomesRequest request, List<Long> rowIds, List<SupplyRow> rows,
            List<HousingComplex> places) {
        Map<Long, SupplyRow> rowById = rows.stream().collect(Collectors.toMap(SupplyRow::getId, row -> row));
        Map<Long, Map<String, SupplyRowTarget>> cellsOf = new HashMap<>();
        cells.findAllBySupplyRowIdIn(rowById.keySet()).forEach(cell -> cellsOf
                .computeIfAbsent(cell.getSupplyRow().getId(), ignored -> new HashMap<>()).put(cell.getTarget().key(), cell));
        List<Set<String>> targetsOfColumn = targetsOfColumn(request);
        List<RecruitedHome> result = new ArrayList<>();
        for (int index = 0; index < rowIds.size(); index++) {
            HomeList.Home home = request.list().homes().get(index);
            SupplyRow row = rowById.get(rowIds.get(index));
            try {
                result.add(RecruitedHome.create(row, places.get(home.building()), home.unit(),
                        leases(home, cellsOf.getOrDefault(row.getId(), Map.of()), targetsOfColumn), index));
            } catch (IllegalArgumentException exception) {
                throw new AdminDataInvalidException(home.unitNumber() + "호: " + exception.getMessage());
            }
        }
        return result;
    }

    /** 금액 열마다 그 금액을 쓸 공급대상의 키. 공급표를 목록으로 만들 때는 열 이름이 곧 공급대상이다. */
    private static List<Set<String>> targetsOfColumn(RecruitedHomesRequest request) {
        if (request.supplyRowIds() != null) {
            return request.leaseTargets().stream()
                    .map(targets -> targets.stream().map(RecruitedHomeService::key).collect(Collectors.toSet())).toList();
        }
        return request.list().leaseColumns().stream().map(name -> Set.of(AnnouncementSupplyTarget.key(
                name.isBlank() ? AnnouncementSupplyTarget.EVERYONE : name, ""))).toList();
    }

    private static List<HomeLease> leases(HomeList.Home home, Map<String, SupplyRowTarget> cells, List<Set<String>> targetsOfColumn) {
        return home.leases().stream().flatMap(lease -> {
            List<SupplyRowTarget> chosen = targetsOfColumn.get(lease.column()).stream().map(cells::get)
                    .filter(Objects::nonNull).toList();
            if (chosen.isEmpty()) {
                throw new IllegalArgumentException("금액을 넣을 공급대상이 공급표의 이 주택형에 없습니다.");
            }
            HomeLease.Amounts amounts = new HomeLease.Amounts(lease.rentalDeposit(), lease.monthlyRent(),
                    lease.maxConvertedDeposit(), lease.minConvertedMonthlyRent(), lease.noDepositMonthlyRent());
            return chosen.stream().map(cell -> HomeLease.create(cell, amounts));
        }).toList();
    }

    private static String key(Target target) {
        return AnnouncementSupplyTarget.key(target.label(), target.applicationCondition());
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

    private void record(long announcementId, String action, String actor, List<HomeResponse> before) {
        changes.save(new AdminDataChange("ANNOUNCEMENT", announcementId, action, actor,
                json.writeValueAsString(Map.of("homes", before)),
                json.writeValueAsString(Map.of("homes", responses(announcementId)))));
    }

    private static RecruitedHomesSummary summary(Announcement announcement, List<RecruitedHome> saved) {
        return new RecruitedHomesSummary(announcement.getId(), announcement.getVersion(), announcement.isPublished(), saved.size(),
                (int) saved.stream().map(home -> home.getBuilding().getId()).distinct().count(),
                (int) saved.stream().map(home -> home.getSupplyRow().getId()).distinct().count());
    }
}
