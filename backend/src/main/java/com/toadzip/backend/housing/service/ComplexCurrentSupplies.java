package com.toadzip.backend.housing.service;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.home.domain.RecruitedHome;
import com.toadzip.backend.announcement.home.dto.HomeResponse;
import com.toadzip.backend.announcement.home.repository.RecruitedHomeRepository;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.supply.domain.SupplySheet;
import com.toadzip.backend.announcement.supply.service.AnnouncementSupplies;
import com.toadzip.backend.housing.dto.response.CurrentAnnouncementHomesResponse;
import com.toadzip.backend.housing.repository.CurrentAnnouncementRow;
import com.toadzip.backend.housing.repository.CurrentAnnouncementTargetRow;
import com.toadzip.backend.housing.repository.CurrentSupplyConditionRow;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 단지 상세의 현재 공고 공급(주택타입별 공급조건, 공고별 공급대상, 주택목록에 있는 이 건물의 집). 공고 공급은 공급 읽기 입구({@link AnnouncementSupplies})로 읽는다:
 * 확정한 공고는 정본이고, 확정 전 공고는 공급이 없다. 공급조건은 이 단지 주택타입에 이어진 공급행의 금액 있는 칸이고, 공급대상은 이 단지
 * 공급행의 '전체'가 아닌 대상을 공고마다 표기별 한 번씩이다. 단지 여러 곳을 함께 모집하는 공급행(SH 지구)은 어느 단지에 어떤 집이
 * 있는지 공고에 없으므로 이 단지의 공급조건·공급대상으로 쓰지 않는다. 다만 주택목록이 있으면 집마다 건물이 정해져 있어 이 건물의 집과
 * 그 집들의 공급대상을 쓴다. 호출하는 쪽의 트랜잭션 안에서 쓴다.
 */
@Component
@RequiredArgsConstructor
class ComplexCurrentSupplies {

    private final AnnouncementRepository announcements;
    private final AnnouncementSupplies supplies;
    private final RecruitedHomeRepository homes;

    /** current는 단지 상세의 현재 공고 목록 순서(게시일·ID 내림차순)다. 결과도 그 공고 순서, 공고 안에서는 공급표 순서다. */
    Result read(long complexId, List<CurrentAnnouncementRow> current) {
        List<Long> ids = current.stream().map(CurrentAnnouncementRow::announcementId).toList();
        if (ids.isEmpty()) {
            return new Result(List.of(), List.of(), List.of(), Set.of());
        }
        Map<Long, Announcement> found = announcements.findAllById(ids).stream()
                .collect(Collectors.toMap(Announcement::getId, Function.identity()));
        Map<Long, AnnouncementSupplies.AnnouncementSupply> read = supplies.read(ids.stream().map(found::get).toList());
        Map<Long, List<RecruitedHome>> homesByAnnouncement = homes.findAllByBuildingAndAnnouncements(complexId, ids).stream()
                .collect(Collectors.groupingBy(home -> home.getAnnouncement().getId()));
        List<CurrentSupplyConditionRow> conditions = new ArrayList<>();
        List<CurrentAnnouncementHomesResponse> currentHomes = new ArrayList<>();
        List<CurrentAnnouncementTargetRow> targets = new ArrayList<>();
        Set<Long> unconfirmed = new HashSet<>();
        for (CurrentAnnouncementRow announcement : current) {
            AnnouncementSupplies.AnnouncementSupply supply = read.get(announcement.announcementId());
            if (!supply.confirmed()) {
                unconfirmed.add(announcement.announcementId());
            }
            SupplySheet sheet = supply.sheet();
            // 관리자가 공고에서 뺀 공급행은 공급표에 없다. 그 행의 집도 보이지 않는다.
            Set<Long> rowIds = sheet.rows().stream().map(SupplySheet.Row::id).collect(Collectors.toSet());
            List<RecruitedHome> recruited = homesByAnnouncement.getOrDefault(announcement.announcementId(), List.of()).stream()
                    .filter(home -> rowIds.contains(home.getSupplyRow().getId())).toList();
            if (!recruited.isEmpty()) {
                currentHomes.add(new CurrentAnnouncementHomesResponse(announcement.announcementId(),
                        recruited.stream().map(HomeResponse::from).toList()));
            }
            Set<Long> homeRowIds = recruited.stream().map(home -> home.getSupplyRow().getId()).collect(Collectors.toSet());
            Set<String> seenLabels = new HashSet<>();
            for (SupplySheet.Row row : sheet.rows()) {
                boolean ownRow = row.complex() != null && row.complex().getId() == complexId;
                if (!ownRow && !homeRowIds.contains(row.id())) {
                    continue;
                }
                boolean ownType = row.housingType() != null
                        && row.housingType().getHousingComplex().getId() == complexId;
                for (SupplySheet.Cell cell : sheet.cells(row.id())) {
                    if (!cell.everyone() && seenLabels.add(cell.label())) {
                        targets.add(new CurrentAnnouncementTargetRow(announcement.announcementId(), row.id(), cell.id(),
                                cell.label()));
                    }
                    if (ownType) {
                        sheet.lease(cell).ifPresent(lease -> conditions.add(new CurrentSupplyConditionRow(
                                announcement.announcementId(), row.id(), row.housingType().getId(), cell.id(),
                                cell.label(), lease.amounts().rentalDeposit(), lease.amounts().monthlyRent(),
                                lease.amounts().convertedDeposit(), announcement.postedDate(), supply.confirmed())));
                    }
                }
            }
        }
        return new Result(List.copyOf(conditions), List.copyOf(targets), List.copyOf(currentHomes), Set.copyOf(unconfirmed));
    }

    /** unconfirmedAnnouncementIds는 공고문으로 확정하기 전이라 공급조건과 공급대상이 없는 공고다. */
    record Result(List<CurrentSupplyConditionRow> conditions, List<CurrentAnnouncementTargetRow> targets,
                  List<CurrentAnnouncementHomesResponse> homes, Set<Long> unconfirmedAnnouncementIds) {
    }
}
