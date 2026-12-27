package com.toadzip.backend.eligibility.service;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.home.dto.HomeResponse;
import com.toadzip.backend.announcement.home.service.RecruitedHomes;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.supply.domain.SupplyQuota;
import com.toadzip.backend.announcement.supply.domain.SupplySheet;
import com.toadzip.backend.announcement.supply.service.AnnouncementSupplies;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Target;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Unit;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * AI 추출 초안의 신청 단위: 공고 공급 읽기 입구({@link AnnouncementSupplies#read})가 보이는 공급행과 그 칸의 공급대상이다. 공고문으로
 * 정본을 확정하기 전 공고는 공급이 없어 단위도 없다. 공고 상세·단지 상세와 같은 공급표를 읽는다.
 * 칸이 없는 공급행(관리자가 대상을 모두 뺀 행)은 신청할 대상이 없으므로 뺀다. 대상 수는 그 칸이 든 가장 작은 당첨 묶음의 수이고,
 * 그 수가 0인데 예비 묶음이 있으면 예비 묶음의 수다. 대상 수는 모집 여부 판단에만 쓴다.
 * 호출하는 쪽의 트랜잭션 안에서 쓴다.
 */
@Component
class EligibilityDraftUnits {

    private final AnnouncementRepository announcements;
    private final AnnouncementSupplies supplies;
    private final RecruitedHomes homes;

    EligibilityDraftUnits(AnnouncementRepository announcements, AnnouncementSupplies supplies, RecruitedHomes homes) {
        this.announcements = announcements;
        this.supplies = supplies;
        this.homes = homes;
    }

    List<Unit> units(long announcementId) {
        return announcements.findById(announcementId).map(this::units).orElse(List.of());
    }

    private List<Unit> units(Announcement announcement) {
        SupplySheet sheet = supplies.read(announcement).sheet();
        Map<Long, List<HomeResponse>> homesByRow = homes.ofAnnouncement(announcement.getId());
        List<Unit> units = new ArrayList<>();
        for (SupplySheet.Row row : sheet.rows()) {
            int homeCount = homesByRow.getOrDefault(row.id(), List.of()).size();
            List<Target> targets = sheet.cells(row.id()).stream().map(cell -> new Target(cell.label(),
                    cell.applicationCondition(), cell.groups(), recruitingCount(sheet, cell, homeCount))).toList();
            if (!targets.isEmpty()) {
                units.add(unit(announcement, row, Long.toString(row.id()), targets));
            }
        }
        return List.copyOf(units);
    }

    /**
     * 신청자격 경로를 이을지 정하는 대상의 모집수. 모집수(당첨자)가 0이어도 예비자를 모집하면 신청할 수 있는 대상이라 예비자 수를 쓴다
     * (예비입주자 모집 공고에 모집수 0이 저장된 경우). 주택목록에 집이 있는 공급행(매입임대)은 당첨자 수가 없고 예비자 수도 비어 있을 수 있어,
     * 예비자 수를 모르면 목록에 있는 집 수를 쓴다.
     */
    private static Integer recruitingCount(SupplySheet sheet, SupplySheet.Cell cell, int homeCount) {
        Integer winners = sheet.smallestCount(cell, SupplyQuota.Kind.WINNER);
        Integer reserves = sheet.smallestCount(cell, SupplyQuota.Kind.RESERVE);
        if (winners == null && homeCount > 0) {
            return reserves != null ? reserves : homeCount;
        }
        return winners != null && winners == 0 && reserves != null && reserves > 0 ? reserves : winners;
    }

    private static Unit unit(Announcement announcement, SupplySheet.Row row, String key, List<Target> targets) {
        Optional<HousingComplex> complex = Optional.ofNullable(row.complex());
        Optional<HousingType> type = Optional.ofNullable(row.housingType()).filter(found -> !found.isAdminDeleted());
        String complexLabel = Optional.ofNullable(row.sourceComplexName()).filter(name -> !name.isBlank())
                .or(() -> complex.map(HousingComplex::getName)).orElse(null);
        return new Unit(key, complexLabel, row.displayTypeName(), row.exclusiveArea(),
                complex.map(HousingComplex::getId).orElse(null), type.map(HousingType::getId).orElse(null),
                rentalType(announcement, row.complexes()),
                row.complexes().stream().map(linked -> linked.getAddress().getCityCountyDistrictCode()).distinct().toList(),
                targets);
    }

    /** 저장된 공급유형 코드 원문: 공고의 공급유형, 없으면 단지의 공급유형이다. 서비스가 화면 이름으로 바꾼다. */
    private static String rentalType(Announcement announcement, List<HousingComplex> complexes) {
        if (announcement.getSupplyType() != null) {
            return announcement.getSupplyType().legacyStoredValue();
        }
        List<String> types = complexes.stream().map(found -> found.getSupplyType().name()).distinct().toList();
        return types.size() == 1 ? types.getFirst() : null;
    }
}
