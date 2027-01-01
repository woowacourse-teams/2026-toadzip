package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.announcement.supply.dto.SupplySheetView;
import com.toadzip.backend.announcement.supply.repository.SupplyRowRepository;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.HousingTypeAreas;
import com.toadzip.backend.housing.domain.HousingTypeNames;
import com.toadzip.backend.housing.dto.response.AdminHousingComplexDetail;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.housing.repository.HousingTypeRepository;
import com.toadzip.backend.housing.service.ComplexChangeHistory;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 공급표가 정한 주택형이 대신하는 숫자 형명 주택형을 휴지통으로 옮긴다. 마이홈은 전용면적이 같은 여러 주택타입(25A·25B)을 숫자만 있는
 * 형명 하나('25')로 합쳐 적으므로, 같은 단지·같은 면적에 공고문이 정한 주택형이 있으면 그 이름이 '25A'든 '39.04'든 같은 '25'든 숫자
 * 형명은 같은 집이 두 번 보이는 중복이다. 공고에 없는 같은 면적 주택타입(25B)은 함께 화면에서 빠진다(공급정보는 공고문 PDF가 정본).
 * 공급표가 연결했거나 다른 공급행이 쓰는 주택형, 공고 값을 반영한 주택형, 관리자가 고쳤거나 휴지통에서 되살린 주택형, 휴지통 단지의
 * 주택형은 옮기지 않는다.
 */
@Component
@RequiredArgsConstructor
class ReplacedNumberOnlyTypes {

    static final String ACTION = "DELETE_HOUSING_TYPE_REPLACED";

    private final HousingTypeRepository types;
    private final HousingComplexRepository complexes;
    private final SupplyRowRepository rows;
    private final ComplexChangeHistory history;
    private final Clock clock;

    /** 저장하면 휴지통으로 옮길 단지 주택형과 그 미리보기 안내. */
    record Notice(long housingTypeId, String message) { }

    /** 저장하면 휴지통으로 옮길 주택형. 새로 만들 주택형은 만들 이름으로 본다. */
    List<Notice> notices(long announcementId, SupplySheetView after) {
        // 이번 공고의 기존 연결은 저장할 공급표로 교체되므로 다른 공고의 연결만 따로 확인한다.
        return replaced(after, Map.of(), type -> rows.existsInOtherAnnouncement(type.getId(), announcementId))
                .stream().map(item -> new Notice(item.type().getId(), warning(item))).toList();
    }

    /**
     * 공급표를 쓴 뒤 대신한 숫자 형명 주택형을 휴지통으로 옮긴다. typeIds는 저장한 주택형 key별로 연결한 단지 주택형 ID(이 저장에서 만든
     * 주택형 포함)다. 관리자 주택형 수정과 엇갈리지 않도록 단지를 id 순서로 잠그고 단지 이력과 버전을 남긴다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void moveToTrash(SupplySheetView after, Map<String, Long> typeIds, String actor) {
        var replaced = replaced(after, typeIds, rows::existsByHousingType);
        var complexIds = new TreeSet<Long>();
        replaced.forEach(item -> complexIds.add(item.type().getHousingComplex().getId()));
        Map<Long, HousingComplex> locked = new LinkedHashMap<>();
        complexIds.forEach(id -> locked.put(id, complexes.findByIdForUpdate(id).orElseThrow()));
        for (var item : replaced) {
            var type = item.type();
            var before = data(type);
            type.moveToTrash();
            locked.get(type.getHousingComplex().getId()).noteHousingTypeRevisionByAdmin(clock.instant());
            var trashed = new LinkedHashMap<String, Object>();
            trashed.put("id", type.getId());
            trashed.put("name", type.getName());
            trashed.put("exclusiveArea", type.getExclusiveArea());
            trashed.put("householdCount", type.getTotalHouseholdCount());
            trashed.put("deleted", true);
            trashed.put("reason", "공고문 주택타입 '" + item.replacedBy() + "'와(과) 같은 집");
            history.record(type.getHousingComplex().getId(), ACTION, actor, before, trashed);
        }
        types.flush();
    }

    private record Replaced(HousingType type, String replacedBy) { }

    private record Announced(long complexId, String name, BigDecimal exclusiveArea) { }

    private List<Replaced> replaced(SupplySheetView after, Map<String, Long> typeIds, Predicate<HousingType> inUse) {
        Set<Long> complexIds = new HashSet<>();
        after.housingTypes().forEach(type -> { if (type.housingComplexId() != null) { complexIds.add(type.housingComplexId()); } });
        if (complexIds.isEmpty()) {
            return List.of();
        }
        Map<Long, HousingType> stored = new LinkedHashMap<>();
        types.findAllByHousingComplexIdIn(List.copyOf(complexIds)).forEach(type -> stored.put(type.getId(), type));
        Set<Long> linked = new HashSet<>();
        List<Announced> announced = new ArrayList<>();
        for (var type : after.housingTypes()) {
            if (type.housingComplexId() == null) { continue; }
            Long typeId = type.housingTypeId() != null ? type.housingTypeId() : typeIds.get(type.key());
            var linkedType = typeId == null ? null : stored.get(typeId);
            if (typeId != null) { linked.add(typeId); }
            // 연결한 단지 주택타입의 면적과 공고문 면적이 다르면 어느 쪽도 중복을 지울 근거로 쓸 수 없다.
            if (linkedType != null && agreesWithSheet(type.exclusiveArea(), linkedType.getExclusiveArea())) {
                announced.add(new Announced(type.housingComplexId(), linkedType.getName(), linkedType.getExclusiveArea()));
            } else if (type.newHousingType() != null && agreesWithSheet(type.exclusiveArea(), type.newHousingType().exclusiveArea())) {
                announced.add(new Announced(type.housingComplexId(), type.newHousingType().name(),
                        type.newHousingType().exclusiveArea()));
            }
        }
        List<Replaced> result = new ArrayList<>();
        for (var candidate : stored.values()) {
            if (linked.contains(candidate.getId()) || candidate.isAdminModified() || candidate.getAnnouncementObservedAt() != null
                    || candidate.getHousingComplex().isAdminDeleted() || !HousingTypeNames.numberOnly(candidate.getName())) {
                continue;
            }
            announced.stream()
                    .filter(item -> item.complexId() == candidate.getHousingComplex().getId()
                            && HousingTypeAreas.sameArea(candidate.getExclusiveArea(), item.exclusiveArea()))
                    .findFirst()
                    .filter(item -> !inUse.test(candidate))
                    .ifPresent(item -> result.add(new Replaced(candidate, item.name())));
        }
        return result;
    }

    private static boolean agreesWithSheet(BigDecimal sheetArea, BigDecimal typeArea) {
        return typeArea != null && (sheetArea == null || HousingTypeAreas.sameArea(sheetArea, typeArea));
    }

    private static String warning(Replaced item) {
        var type = item.type();
        // 단지가 여럿인 공고는 단지마다 같은 이름의 주택타입이 있어 단지를 함께 알린다.
        return "단지 '" + type.getHousingComplex().getName() + "'의 주택타입 '" + type.getName() + "'(전용 " + type.getExclusiveArea().stripTrailingZeros().toPlainString()
                + "㎡)은(는) 공고문 주택타입 '" + item.replacedBy() + "'와(과) 같은 집이라 저장하면 휴지통으로 옮깁니다.";
    }

    private static AdminHousingComplexDetail.HousingTypeItem data(HousingType type) {
        return new AdminHousingComplexDetail.HousingTypeItem(type.getId(), type.getName(), type.getExclusiveArea(),
                type.getTotalHouseholdCount(), type.isAdminDeleted());
    }
}
