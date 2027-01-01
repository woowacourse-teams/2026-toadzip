package com.toadzip.backend.announcement.home.service;

import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.announcement.home.domain.RecruitedHome;
import com.toadzip.backend.announcement.home.dto.HomeList;
import com.toadzip.backend.announcement.supply.domain.SourceSupplySheet;
import com.toadzip.backend.announcement.supply.domain.SupplyCategory;
import com.toadzip.backend.announcement.supply.domain.SupplyQuota;
import com.toadzip.backend.announcement.supply.domain.SupplySheetDraft;
import com.toadzip.backend.housing.domain.HousingComplex;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * 주택목록만으로 만드는 공급표. 신청자가 고르는 단위가 주택형 한 줄이다: 주택군이 있으면 주택군마다, 없으면 집마다. 공급대상은 금액 열의 이름이다.
 * 예비입주자 모집인원은 주택군의 모든 공급대상이 함께 쓰는 수로 두고, 당첨 모집수는 비운다. 집 수는 모집수가 아니다(예비자는 집 수의 몇 배를
 * 뽑는다).
 */
record HomeSupplySheet(SupplySheetDraft draft, List<String> rowKeyOfHome) {

    private static final String GROUP_TYPE_NAME = "주택군";

    /** buildings는 list.buildings와 같은 순서로 정한 단지, reserveCounts는 list.groups와 같은 순서의 예비입주자 모집인원이다. */
    static HomeSupplySheet of(HomeList list, List<HousingComplex> buildings, List<Integer> reserveCounts,
            RecruitmentType recruitment) {
        SupplyCategory category = recruitment == RecruitmentType.NEW ? SupplyCategory.NEW_SUPPLY : SupplyCategory.RESUPPLY;
        Map<String, SourceSupplySheet.Row> rows = new LinkedHashMap<>();
        List<String> keys = new ArrayList<>();
        List<String> buildingNames = distinctNames(list, buildings);
        for (HomeList.Home home : list.homes()) {
            boolean grouped = home.group() != null;
            String key = grouped ? groupKey(home.group()) : "home:" + keys.size();
            keys.add(key);
            rows.computeIfAbsent(key, ignored -> row(key,
                    grouped ? home.group() : buildingNames.get(home.building()),
                    grouped ? groupTypeName(list, home.group()) : unitName(home), category, rows.size(), list.leaseColumns()));
        }
        SupplySheetDraft draft = SourceSupplySheet.draft(List.copyOf(rows.values()));
        return new HomeSupplySheet(withReserves(draft, list.groups(), reserveCounts), List.copyOf(keys));
    }

    private static SupplySheetDraft withReserves(SupplySheetDraft draft, List<String> groups, List<Integer> reserveCounts) {
        List<SupplySheetDraft.Quota> quotas = new ArrayList<>(draft.quotas());
        for (int index = 0; index < groups.size(); index++) {
            if (reserveCounts.get(index) != null) {
                String key = groupKey(groups.get(index));
                quotas.add(new SupplySheetDraft.Quota(SupplyQuota.Kind.RESERVE, reserveCounts.get(index), draft.cells().stream()
                        .filter(cell -> cell.housingTypeKey().equals(key)).map(SupplySheetDraft.Cell::key).toList(), false));
            }
        }
        return SupplySheetDraft.of(draft.housingTypes(), draft.targets(), draft.cells(), quotas, draft.leases());
    }

    private static String groupKey(String group) {
        return "group:" + group;
    }

    private static SourceSupplySheet.Row row(String key, String complexName, String typeName, SupplyCategory category,
            int order, List<String> targets) {
        return new SourceSupplySheet.Row(new SupplySheetDraft.HousingTypeRow(key, null, null, null, null, complexName,
                typeName, null, null, null, null, category, order), false, null,
                IntStream.range(0, targets.size()).mapToObj(index -> new SourceSupplySheet.Target(targets.get(index), "",
                        null, null, null, index)).toList());
    }

    /** 주택군의 집이 모두 같은 공급형이면 그 이름이다. */
    private static String groupTypeName(HomeList list, String group) {
        List<String> names = list.homes().stream().filter(home -> group.equals(home.group()))
                .map(home -> home.unitTypeName() == null ? "" : home.unitTypeName()).distinct().toList();
        return names.size() == 1 && !names.getFirst().isEmpty() ? names.getFirst() : GROUP_TYPE_NAME;
    }

    private static String unitName(HomeList.Home home) {
        RecruitedHome.Unit unit = home.unit();
        return RecruitedHome.Unit.name(unit.buildingDong(), unit.unitNumber());
    }

    /** 공고 단지는 이름으로 구분하므로 이름이 같은 건물은 주소를 붙여 가른다. */
    private static List<String> distinctNames(HomeList list, List<HousingComplex> buildings) {
        List<String> names = buildings.stream().map(building -> building.getName().strip()).toList();
        Set<String> once = new HashSet<>();
        Set<String> repeated = new HashSet<>();
        for (String name : names) {
            if (!once.add(name)) {
                repeated.add(name);
            }
        }
        return IntStream.range(0, names.size()).mapToObj(index -> repeated.contains(names.get(index))
                ? names.get(index) + " (" + list.buildings().get(index).address() + ")" : names.get(index)).toList();
    }
}
