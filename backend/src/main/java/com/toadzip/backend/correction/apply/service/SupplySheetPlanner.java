package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.announcement.complex.repository.AnnouncementComplexRepository;
import com.toadzip.backend.announcement.complex.service.AnnouncementComplexAdminLinks;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.schedule.repository.AnnouncementApplicationScheduleRepository;
import com.toadzip.backend.announcement.supply.dto.SupplySheetInput;
import com.toadzip.backend.announcement.supply.dto.SupplySheetView;
import com.toadzip.backend.announcement.supply.repository.SupplySheetViewQueryRepository;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.housing.repository.HousingTypeRepository;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * 공급표 보정 요청({@link SupplySheetInput})을 지금 공급표에 맞춰 저장할 공급표를 정한다. 저장은 하지 않는다. 규칙은
 * {@link SupplySheetRules}가 정하고, 여기서는 규칙이 볼 저장값을 읽어 넘기고 공고 단지 관리자 연결({@link AnnouncementComplexAdminLinks})을
 * 정한다. 읽기는 예외를 던지지 않고, 없는 값의 거절은 규칙이 원래 검사 순서대로 한다.
 */
@Component
@RequiredArgsConstructor
class SupplySheetPlanner {
    private final HousingComplexRepository complexes;
    private final HousingTypeRepository types;
    private final AnnouncementComplexRepository announcementComplexes;
    private final AnnouncementApplicationScheduleRepository schedules;
    private final SupplySheetViewQueryRepository sheetViews;
    private final AnnouncementComplexAdminLinks adminLinks;
    private final ReplacedNumberOnlyTypes replacedNumberOnlyTypes;
    private final ObjectMapper json;

    SupplySheetPlan plan(Announcement announcement, SupplySheetView before, SupplySheetInput input,
            SupplySheetProtection protection) {
        var rules = new SupplySheetRules(announcement, stored(announcement, input), protection);
        var sheet = rules.sheet(before, input);
        var after = sheet.after();
        rules.checkNewTypes(after.housingTypes(), typesIncludingTrash(after.housingTypes()));
        // 결과는 버린다. 공급표 쓰기(SupplySheetDraft.of)가 하는 칸·묶음·임대조건 참조 검증을 미리보기에서도 돌려 적용 때 거절될 입력을 먼저 막는다.
        new SupplySheetPlan(before, after, sheet.housingTypeKeys(), sheet.targetAdminModified(), List.of(), List.of(),
                List.of(), List.of(), List.of(), Map.of(), List.of(), false).draft(Map.of(), Map.of());
        var severalLinks = adminLinks.planSeveral(announcement, input.complexes());
        boolean changed = !severalLinks.isEmpty() || !canonical(before).equals(canonical(after));
        // 접수 일정 단지는 공급표가 바뀔 때만 본다(바뀌지 않으면 연결을 지우는 단지가 없다).
        var scheduled = changed ? scheduledComplexIds(announcement.getId()) : Set.<Long>of();
        var warnings = new ArrayList<>(rules.warnings(sheet, changed, scheduled));
        var links = adminLinks.plan(announcement, before.housingTypes(), after.housingTypes(),
                SupplySheetRules.touchedIds(before, after));
        rules.checkOneComplexPerAnnouncementComplex(after.housingTypes(), links);
        warnings.addAll(adminLinks.warnings(links));
        var severalWarnings = adminLinks.severalWarnings(severalLinks);
        warnings.addAll(severalWarnings);
        var replaced = changed ? replacedNumberOnlyTypes.warnings(announcement.getId(), after) : List.<String>of();
        warnings.addAll(replaced);
        return new SupplySheetPlan(before, after, sheet.housingTypeKeys(), sheet.targetAdminModified(), warnings, replaced,
                severalWarnings, links, severalLinks, sheet.severalComplexIds(), rules.candidates(after), changed);
    }

    /**
     * 요청 주택형이 가리킨 단지(휴지통 포함, 이미 연결된 주택형은 휴지통 단지를 그대로 둘 수 있다)와 그 단지들의 주택형, 요청이 고른
     * 주택형(휴지통 제외, 휴지통 주택형은 따로)을 한 번씩 모아 읽는다.
     */
    private SupplySheetRules.Stored stored(Announcement announcement, SupplySheetInput input) {
        Set<Long> complexIds = input.housingTypes().stream().map(SupplySheetInput.HousingType::housingComplexId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        input.complexes().stream().filter(SupplySheetInput.Complex::namesSeveralComplexes)
                .forEach(complex -> complexIds.addAll(complex.housingComplexIds()));
        Set<Long> typeIds = input.housingTypes().stream().map(SupplySheetInput.HousingType::housingTypeId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, HousingComplex> complexById = complexes.findAllById(complexIds).stream()
                .collect(Collectors.toMap(HousingComplex::getId, Function.identity()));
        List<HousingType> complexTypes = complexIds.isEmpty() ? List.of()
                : types.findAllByHousingComplexIdIn(complexIds);
        Map<Long, HousingType> typeById = new HashMap<>();
        types.findAllById(typeIds).forEach(type -> typeById.put(type.getId(), type));
        // 휴지통 주택형은 위 읽기에 없다. 없는 주택형과 가려 휴지통 오류로 거절하도록 빠진 것만 휴지통까지 읽는다.
        Map<Long, HousingType> trashedTypeById = new HashMap<>();
        typeIds.stream().filter(id -> !typeById.containsKey(id)).forEach(id -> types.findIncludingTrashById(id)
                .ifPresent(type -> trashedTypeById.put(id, type)));
        complexTypes.forEach(type -> typeById.put(type.getId(), type));
        var typesByComplex = complexTypes.stream()
                .collect(Collectors.groupingBy(type -> type.getHousingComplex().getId()));
        return new SupplySheetRules.Stored(announcementComplexes.findAllByAnnouncementOrderByIdAsc(announcement),
                complexById, typeById, trashedTypeById, typesByComplex, sheetViews.targetAdminModified(announcement.getId()));
    }

    /** 새 주택형을 만들 단지별 주택형(휴지통 포함). 새 주택형이 있는 단지만 읽는다. */
    private Map<Long, List<HousingType>> typesIncludingTrash(List<SupplySheetView.HousingType> planned) {
        Map<Long, List<HousingType>> result = new HashMap<>();
        planned.stream().filter(type -> type.newHousingType() != null)
                .map(SupplySheetView.HousingType::housingComplexId)
                .distinct().forEach(id -> result.put(id, types.findAllIncludingTrashByHousingComplexId(id)));
        return result;
    }

    private Set<Long> scheduledComplexIds(long announcementId) {
        return schedules.findAllByAnnouncementIdIn(List.of(announcementId)).stream()
                .filter(schedule -> schedule.getHousingComplex() != null)
                .map(schedule -> schedule.getHousingComplex().getId()).collect(Collectors.toSet());
    }

    /** 목록 순서와 무관하게 같은 공급표인지 가리는 값. 숫자·날짜는 ObjectMapper 트리 값으로 비교한다. */
    private Object canonical(SupplySheetView sheet) {
        var value = new LinkedHashMap<String, Object>();
        value.put("housingTypes", sheet.housingTypes().stream().sorted(Comparator.comparing(SupplySheetView.HousingType::key))
                .map(type -> new SupplySheetView.HousingType(type.key(), type.id(), type.announcementComplexId(), type.complexName(),
                        type.housingComplexId(), null, type.housingTypeId(), type.newHousingType(), type.name(),
                        SupplySheetViewQueryRepository.area(type.exclusiveArea()), SupplySheetViewQueryRepository.area(type.supplyArea()),
                        type.expectedMoveInMonth(), type.supplyPnu(), type.category(), type.displayOrder(), type.adminModified()))
                .toList());
        value.put("targets", sheet.targets().stream().sorted(Comparator.comparing(SupplySheetView.Target::key)).toList());
        value.put("cells", sheet.cells().stream().sorted(Comparator.comparing(SupplySheetView.Cell::key)).toList());
        value.put("quotas", sheet.quotas().stream().map(quota -> List.of(quota.kind(), quota.count(),
                SupplySheetRules.memberKey(quota.members()), quota.adminModified()))
                .sorted(Comparator.comparing(Object::toString)).toList());
        value.put("leases", sheet.leaseTerms().stream().map(lease -> Arrays.asList(String.valueOf(lease.rentalDeposit()),
                String.valueOf(lease.monthlyRent()), String.valueOf(lease.convertedDeposit()),
                SupplySheetRules.memberKey(lease.members()), lease.adminModified()))
                .sorted(Comparator.comparing(Object::toString)).toList());
        return json.valueToTree(value);
    }
}
