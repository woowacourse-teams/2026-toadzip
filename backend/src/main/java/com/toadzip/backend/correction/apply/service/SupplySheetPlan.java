package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.announcement.complex.service.AnnouncementComplexAdminLinks;
import com.toadzip.backend.announcement.supply.domain.LeaseTerms;
import com.toadzip.backend.announcement.supply.domain.SupplySheetDraft;
import com.toadzip.backend.announcement.supply.dto.SupplySheetView;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 공급표 보정 요청을 저장된 공급표에 맞춘 결과. after는 저장할 공급표이고, 저장된 개체에 맞춘 개체는 보기 key("row:{id}" 등)를,
 * 새 개체는 요청 key를 쓴다. housingTypeKeys는 요청 주택형 key → after 주택형 key, targetAdminModified는 after 공급대상 key별 관리자
 * 수정 표시다(보기에는 싣지 않는다). replacedHousingTypes와 severalComplexLinks는 warnings 가운데 저장하면 휴지통으로 옮길 숫자 형명 주택형
 * 안내와 단지 여러 곳에 잇는 안내다.
 * severalLinks는 이번에 단지 여러 곳에 잇는 공고문 단지이고, severalComplexIds는 단지 여러 곳을 가리키는 after 주택형 key별 단지 ID다.
 * changed가 false면 저장할 공급표가 지금과 같다.
 */
record SupplySheetPlan(SupplySheetView before, SupplySheetView after, Map<String, String> housingTypeKeys,
        Map<String, Boolean> targetAdminModified, List<String> warnings, List<String> replacedHousingTypes,
        List<String> severalComplexLinks,
        List<AnnouncementComplexAdminLinks.Plan> links, List<AnnouncementComplexAdminLinks.SeveralPlan> severalLinks,
        Map<String, Set<Long>> severalComplexIds,
        List<Object> candidates, boolean changed) {

    public SupplySheetPlan {
        housingTypeKeys = Map.copyOf(housingTypeKeys);
        targetAdminModified = Map.copyOf(targetAdminModified);
        warnings = List.copyOf(warnings);
        replacedHousingTypes = List.copyOf(replacedHousingTypes);
        severalComplexLinks = List.copyOf(severalComplexLinks);
        links = List.copyOf(links);
        severalLinks = List.copyOf(severalLinks);
        severalComplexIds = Map.copyOf(severalComplexIds);
        candidates = List.copyOf(candidates);
    }

    /** 저장한 뒤 이 공고의 주택형이 가리키는 단지 전부. */
    public Set<Long> linkedComplexIds() {
        Set<Long> result = new HashSet<>();
        after.housingTypes().stream().map(SupplySheetView.HousingType::housingComplexId).filter(Objects::nonNull)
                .forEach(result::add);
        severalComplexIds.values().forEach(result::addAll);
        return result;
    }

    /** 요청 주택형 key가 가리키는 저장할 주택형. 없으면 null이다. */
    public SupplySheetView.HousingType housingType(String inputKey) {
        String key = housingTypeKeys.get(inputKey);
        if (key == null) { return null; }
        return after.housingTypes().stream().filter(type -> type.key().equals(key)).findFirst().orElseThrow();
    }

    /**
     * 저장할 공급표. createdTypeIds는 after 주택형 key별로 이 저장에서 만든 단지 주택형 ID, announcementComplexIds는 저장 때 정한 공고
     * 단지 ID다(미리보기 검증에서는 둘 다 비어 있다).
     */
    SupplySheetDraft draft(Map<String, Long> createdTypeIds, Map<String, Long> announcementComplexIds) {
        return SupplySheetDraft.of(
                after.housingTypes().stream().map(type -> new SupplySheetDraft.HousingTypeRow(type.key(), type.id(),
                        announcementComplexIds.getOrDefault(type.key(), type.announcementComplexId()),
                        type.housingComplexId(),
                        type.housingTypeId() != null ? type.housingTypeId() : createdTypeIds.get(type.key()),
                        type.complexName(), type.name(), type.exclusiveArea(), type.supplyArea(), type.expectedMoveInMonth(),
                        type.supplyPnu(), type.category(), type.displayOrder())).toList(),
                after.targets().stream().map(target -> new SupplySheetDraft.Target(target.key(), target.label(),
                        target.applicationCondition(), target.groups(), target.displayOrder(),
                        targetAdminModified.getOrDefault(target.key(), false))).toList(),
                after.cells().stream().map(cell -> new SupplySheetDraft.Cell(cell.key(), cell.housingType(), cell.target(),
                        cell.displayOrder())).toList(),
                after.quotas().stream().map(quota -> new SupplySheetDraft.Quota(quota.kind(), quota.count(), quota.members(),
                        quota.adminModified())).toList(),
                after.leaseTerms().stream().map(lease -> new SupplySheetDraft.Lease(new LeaseTerms.Amounts(lease.rentalDeposit(),
                        lease.monthlyRent(), lease.convertedDeposit()), lease.members(), lease.adminModified())).toList());
    }
}
