package com.toadzip.backend.announcement.complex.service;

import com.toadzip.backend.announcement.complex.domain.AnnouncementComplex;
import com.toadzip.backend.announcement.complex.repository.AnnouncementComplexRepository;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.supply.domain.SupplyRow;
import com.toadzip.backend.announcement.supply.dto.SupplySheetInput;
import com.toadzip.backend.announcement.supply.dto.SupplySheetView;
import com.toadzip.backend.announcement.supply.repository.SupplyRowRepository;
import com.toadzip.backend.datachange.domain.AdminDataChange;
import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.datachange.repository.AdminDataChangeRepository;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.HousingTypeAreas;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.housing.repository.HousingTypeRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * 공고 단지의 관리자 연결. 어느 공고 단지를 어느 단지로 연결할지 정하고(ADMIN), 그 공고 단지의 주택형(공급행)을 연결 단지의 같은 전용면적 주택형으로
 * 그 자리에서 옮긴다. 공고가 한 이름으로 단지 여러 곳을 부르면(SH 지구) 그 단지들에 모두 잇고 주택형은 떼어 둔다. 정제를 기다리지 않는다. 연결이나 공급행이 바뀌면 이력을 남기고, 공급행의 이전·이후 단지와 주택형도 함께 적는다.
 * PDF·공급 보정 저장(plan → apply)과 공고 단지 연결 변경(relink)이 함께 쓴다.
 */
@Component
@RequiredArgsConstructor
public class AnnouncementComplexAdminLinks {
    private final AdminDataChangeRepository changes;
    private final HousingTypeRepository types;
    private final HousingComplexRepository complexes;
    private final SupplyRowRepository rows;
    private final AnnouncementComplexRepository announcementComplexes;
    private final ObjectMapper json;
    private final Clock clock;

    /** 보정 저장이 관리자 연결로 정하는 공고 단지와 단지, 그 자리에서 같은 면적 주택형으로 맞출 주택형의 저장 key. */
    public record Plan(AnnouncementComplex target, HousingComplex complex, List<String> fillKeys) { }

    /** 보정 저장이 단지 여러 곳에 잇는 공고문 단지 이름과 그 단지들(ID 순서). */
    public record SeveralPlan(String name, List<HousingComplex> complexes) { }

    /**
     * 보정 요청에서 손댄 기존 주택형(changedIds: 주택형 값이나 그 칸의 수·임대조건을 바꾼 주택형)이 속한 공고 단지만 정한다.
     * 관리자가 손대지 않은 공고 단지의 연결은 그대로 둔다.
     * 주택형의 단지는 공고 단지의 연결이므로, 저장 전에도 요청에도 주택타입이 없고 요청에서 단지를 그대로 둔 주택형은 공고 단지의
     * 연결이 바뀔 때 새 연결을 따라가며 그 단지의 같은 면적 주택타입으로 맞춘다. 연결이 그대로면 그 주택형은 건드리지 않는다.
     * 나머지 주택형(단지를 바꿨거나 주택타입을 고르거나 새로 만드는 주택형)이 고른 단지는 하나여야 한다. 관리자가 이번에 단지나
     * 주택타입을 비운 주택형은 다시 채우지 않는다.
     */
    public List<Plan> plan(Announcement announcement, List<SupplySheetView.HousingType> before,
            List<SupplySheetView.HousingType> after, Set<Long> changedIds) {
        var beforeById = before.stream().collect(Collectors.toMap(SupplySheetView.HousingType::id, Function.identity()));
        var ownComplexes = announcementComplexes.findAllByAnnouncementOrderByIdAsc(announcement).stream()
                .collect(Collectors.toMap(AnnouncementComplex::getId, Function.identity()));
        Map<Long, AnnouncementComplex> touched = new TreeMap<>();
        for (var type : after) {
            var previous = type.id() == null ? null : beforeById.get(type.id());
            if (previous != null && previous.announcementComplexId() != null && changedIds.contains(type.id())) {
                touched.put(previous.announcementComplexId(), ownComplexes.get(previous.announcementComplexId()));
            }
        }
        List<Plan> result = new ArrayList<>();
        touched.forEach((targetId, target) -> {
            var members = after.stream().filter(type -> type.id() != null && beforeById.containsKey(type.id())
                    && targetId.equals(beforeById.get(type.id()).announcementComplexId())).toList();
            var following = members.stream().filter(type -> follows(type, beforeById.get(type.id()))).toList();
            var deciding = members.stream().filter(type -> !following.contains(type)).toList();
            if (deciding.isEmpty()) {
                deciding = following;
            }
            var chosen = deciding.stream().map(SupplySheetView.HousingType::housingComplexId).filter(Objects::nonNull)
                    .distinct().toList();
            if (chosen.size() > 1) {
                throw new AdminDataInvalidException(target.getSourceComplexName() + ": 공고문의 한 단지에 속한 주택형은 같은 단지로 연결하세요.");
            }
            if (chosen.isEmpty()) { return; }
            var complex = complexes.findById(chosen.getFirst())
                    .orElseThrow(() -> new AdminDataConflictException("연결할 단지가 없습니다."));
            complex.requireOutOfTrash();
            List<String> fill = List.of();
            if (!linksOnly(target, complex)) {
                fill = following.stream().map(SupplySheetView.HousingType::key).toList();
            }
            result.add(new Plan(target, complex, fill));
        });
        return result;
    }

    /**
     * 요청이 단지 여러 곳을 고른 공고문 단지 이름 가운데 지금 연결과 다른 것. 이름마다 단지가 두 곳 이상인지, 그 주택형이 단지를 비웠는지는
     * 보정 규칙이 먼저 본다.
     */
    public List<SeveralPlan> planSeveral(Announcement announcement, List<SupplySheetInput.Complex> requested) {
        var own = announcementComplexes.findAllByAnnouncementOrderByIdAsc(announcement);
        return requested.stream().filter(SupplySheetInput.Complex::namesSeveralComplexes).filter(complex -> {
            var current = named(own, complex.name());
            return current.isEmpty() || !current.get().linkedComplexIds().equals(Set.copyOf(complex.housingComplexIds()));
        }).map(complex -> new SeveralPlan(complex.name().strip(), complexes.findAllById(complex.housingComplexIds()).stream()
                .sorted(Comparator.comparing(HousingComplex::getId)).toList())).toList();
    }

    private static boolean linksOnly(AnnouncementComplex target, HousingComplex complex) {
        return target.soleComplex() != null && target.soleComplex().getId().equals(complex.getId());
    }

    private static Optional<AnnouncementComplex> named(List<AnnouncementComplex> own, String name) {
        return own.stream().filter(complex -> complex.getSourceComplexName().strip().equals(name.strip())).findFirst();
    }

    private static boolean follows(SupplySheetView.HousingType after, SupplySheetView.HousingType before) {
        return after.housingTypeId() == null && after.newHousingType() == null && before.housingTypeId() == null
                && Objects.equals(after.housingComplexId(), before.housingComplexId());
    }

    public List<String> warnings(List<Plan> plans) {
        return plans.stream().map(plan -> plan.target().getSourceComplexName() + ": 공고 단지를 " + plan.complex().getName()
                + "에 관리자 연결합니다." + (plan.fillKeys().isEmpty() ? ""
                : " 주택타입을 고르지 않은 같은 단지 주택형 " + plan.fillKeys().size() + "개도 이 단지에 연결하고, 같은 전용면적 주택형이 하나면 그 주택형으로 맞춥니다.")).toList();
    }

    public List<String> severalWarnings(List<SeveralPlan> plans) {
        return plans.stream().map(plan -> plan.name() + ": 공고 단지를 단지 " + plan.complexes().size() + "곳("
                + plan.complexes().stream().map(HousingComplex::getName).collect(Collectors.joining(", "))
                + ")에 관리자 연결합니다. 모집수와 금액은 단지마다 나누지 않고 이 이름으로 보입니다.").toList();
    }

    /** 단지 여러 곳에 잇기로 한 공고 단지를 잇고 그 주택형의 주택타입 연결을 뗀다. 공고 단지는 {@link #ensure}가 만들어 두었다. */
    public void applySeveral(Announcement announcement, List<SeveralPlan> plans, String actor) {
        if (plans.isEmpty()) { return; }
        var own = announcementComplexes.findAllByAnnouncementOrderByIdAsc(announcement);
        for (var plan : plans) {
            var target = named(own, plan.name()).orElseThrow();
            link(target, plan.complexes(), members(announcement, target), actor);
        }
    }

    /** 정한 연결을 저장하고 주택타입을 고르지 않은 주택형을 연결 단지로 맞춘다. written은 저장 key별 저장된 공급행이다. */
    public void apply(List<Plan> plans, Map<String, SupplyRow> written, String actor) {
        for (var plan : plans) {
            link(plan.target(), List.of(plan.complex()), plan.fillKeys().stream().map(written::get).toList(), actor);
        }
    }

    /**
     * 공고 단지가 없는 정본 행이 생기지 않게 저장할 주택형마다 공고 단지를 정한다. 공고 단지를 고르지 않은 주택형은 (공고, 단지명)의
     * 공고 단지를 찾거나 만든다. 주택형이 고른 단지가 있고 그 공고 단지가 아직 단지에 이어지지 않았으면 그 단지로 관리자 연결한다.
     * 이번 관리자 연결(links)이 정하는 공고 단지는 {@link #apply}가 잇는다. 돌려주는 값은 주택형 key별 공고 단지 ID다. 고른 단지와
     * 다른 단지에 이어진 공고 단지는 계획({@code SupplySheetPlanner})이 막는다. 공고 단지를 새로 만들 때는 이름이 같은 PDF 단지(pdfComplexes)의
     * 주소·세대수를 담는다. 이미 있는 공고 단지의 값은 바꾸지 않는다. 여러 곳에 이어진 공고 단지는 주택형을 쓰기 전에 고른 한 곳으로 바꿔야
     * 그 단지의 주택형을 이을 수 있어 {@link #apply}를 기다리지 않는다.
     */
    public Map<String, Long> ensure(Announcement announcement, List<SupplySheetView.HousingType> after,
            List<Plan> links, List<SupplySheetInput.Complex> pdfComplexes, String actor) {
        var own = new ArrayList<>(announcementComplexes.findAllByAnnouncementOrderByIdAsc(announcement));
        var planned = links.stream().map(link -> link.target().getId()).collect(Collectors.toSet());
        Map<String, Long> result = new LinkedHashMap<>();
        for (var type : after) {
            var target = type.announcementComplexId() == null
                    ? findOrCreate(announcement, own, type.complexName(), pdfComplexes)
                    : own.stream().filter(complex -> complex.getId().equals(type.announcementComplexId())).findFirst()
                            .orElseThrow(() -> new AdminDataInvalidException(type.name() + ": 이 공고의 공고 단지가 아닙니다."));
            boolean unlinked = target.soleComplex() == null && !planned.contains(target.getId());
            if (type.housingComplexId() != null && (unlinked || target.linksSeveralComplexes())) {
                link(target, List.of(complexes.findById(type.housingComplexId()).orElseThrow()), List.of(), actor);
            }
            result.put(type.key(), target.getId());
        }
        return result;
    }

    /**
     * 이번 저장에서 관리자가 공고 단지의 주택형을 모두 단지 없이 두면 그 공고 단지의 단지 연결을 푼다(관리자 결정으로 남겨 정제가 다시
     * 잇지 않는다). 저장 전에 단지가 있던 주택형이 하나라도 있던 공고 단지만 본다. 처음부터 단지 없던 주택형만 있는 공고 단지는 관리자가
     * 비운 것이 아니라서 건드리지 않는다. 이번에 단지 여러 곳에 잇는 공고 단지(several)의 주택형은 단지를 비운 것이 아니다.
     * announcementComplexIds는 {@link #ensure}가 정한 주택형 key별 공고 단지 ID다.
     */
    public void unlinkEmptied(Announcement announcement, List<SupplySheetView.HousingType> typesBefore,
            List<SupplySheetView.HousingType> typesAfter, Map<String, Long> announcementComplexIds,
            List<SeveralPlan> several, String actor) {
        Set<String> severalNames = several.stream().map(SeveralPlan::name).collect(Collectors.toSet());
        Set<Long> linkedBefore = typesBefore.stream()
                .filter(type -> type.housingComplexId() != null && type.announcementComplexId() != null)
                .map(SupplySheetView.HousingType::announcementComplexId).collect(Collectors.toSet());
        Map<Long, Boolean> anyLinkedType = new LinkedHashMap<>();
        typesAfter.forEach(type -> anyLinkedType.merge(announcementComplexIds.get(type.key()),
                type.housingComplexId() != null, Boolean::logicalOr));
        for (var target : announcementComplexes.findAllByAnnouncementOrderByIdAsc(announcement)) {
            if (target.linkedComplexIds().isEmpty() || severalNames.contains(target.getSourceComplexName().strip())
                    || !linkedBefore.contains(target.getId())
                    || !Boolean.FALSE.equals(anyLinkedType.get(target.getId()))) {
                continue;
            }
            requireHomesInside(target, Set.of());
            String before = linkData(target, List.of());
            if (target.unlinkByAdmin(actor, clock.instant())) {
                changes.save(new AdminDataChange("ANNOUNCEMENT_COMPLEX", target.getId(), "UNLINK_BY_ADMIN", actor, before,
                        linkData(target, List.of())));
            }
        }
    }

    /**
     * 관리자 등록·JSON 등록의 공급행이 가리킬 공고 단지. (공고, 단지명)의 공고 단지를 찾거나 만들고, 고른 단지가 있으면 그 단지로
     * 관리자 연결한다. 이미 다른 단지에 이어진 공고 단지면 거절한다.
     */
    public AnnouncementComplex declare(Announcement announcement, String complexName, HousingComplex complex, String actor) {
        var target = findOrCreate(announcement,
                new ArrayList<>(announcementComplexes.findAllByAnnouncementOrderByIdAsc(announcement)), complexName, List.of());
        if (complex == null) { return target; }
        if (!target.linkedComplexes().isEmpty() && !linksOnly(target, complex)) {
            throw new IllegalArgumentException(complexName.strip() + ": 공고문의 한 단지에 속한 주택형은 같은 단지로 연결하세요.");
        }
        if (target.linkedComplexes().isEmpty()) { link(target, List.of(complex), List.of(), actor); }
        return target;
    }

    /** (공고, 단지명)의 공고 단지. 없으면 이름이 같은 PDF 단지의 주소·세대수로 만들어 own에 더한다. */
    private AnnouncementComplex findOrCreate(Announcement announcement, List<AnnouncementComplex> own,
            String complexName, List<SupplySheetInput.Complex> pdfComplexes) {
        String name = complexName.strip();
        var found = named(own, name);
        if (found.isPresent()) { return found.get(); }
        var pdf = pdfComplexes.stream().filter(complex -> complex.name().strip().equals(name)).findFirst();
        String roadAddress = pdf.map(SupplySheetInput.Complex::roadAddress).filter(address -> !address.isBlank())
                .map(String::strip).orElse(null);
        var created = announcementComplexes.save(AnnouncementComplex.declare(announcement, name, roadAddress,
                pdf.map(SupplySheetInput.Complex::totalHouseholdCount).orElse(null)));
        own.add(created);
        return created;
    }

    /**
     * 공고 단지 하나의 연결 단지를 관리자가 바꾼다. 그 공고 단지의 제외하지 않은 공급행도 새 단지의 같은 전용면적 주택형으로 옮긴다. 단지를
     * 여러 곳 고르면 공급행의 주택형 연결을 뗀다. 지금 연결과 같은 단지로 확인만 하면 공급행의 주택형 연결은 건드리지 않는다.
     */
    public void relink(Announcement announcement, long announcementComplexId, Set<Long> housingComplexIds, String actor) {
        var target = announcementComplexes.findById(announcementComplexId)
                .filter(complex -> complex.getAnnouncement().getId().equals(announcement.getId()))
                .orElseThrow(() -> new AdminDataInvalidException("이 공고의 공고 단지가 아닙니다."));
        var chosen = complexes.findAllById(housingComplexIds);
        if (chosen.size() != housingComplexIds.size()) {
            throw new AdminDataInvalidException("연결할 단지가 없습니다.");
        }
        boolean confirmOnly = target.linkedComplexIds().equals(housingComplexIds);
        link(target, chosen, confirmOnly ? List.of() : members(announcement, target), actor);
    }

    /**
     * 공고 단지마다 주택목록의 집들이 있는 건물로 잇고 그 주택형의 주택타입 연결을 뗀다. 공고 단지의 연결은 집이 있는 건물 전부이므로, 공고
     * 단지의 주택형 가운데 목록에 없는 것이 있으면 그 주택형이 어느 건물의 것인지 알 수 없어 거절한다. listedRowIds는 목록에 있는 공급행이다.
     */
    public void linkHomeBuildings(Announcement announcement, Map<AnnouncementComplex, Set<HousingComplex>> buildings,
            Set<Long> listedRowIds, String actor) {
        // 공고 단지가 집 수만큼 있을 수 있어 공급행을 한 번만 읽는다.
        Map<Long, List<SupplyRow>> members = rows.findAllByAnnouncement(announcement).stream()
                .filter(row -> !row.isAdminExcluded() && row.getAnnouncementComplex() != null)
                .collect(Collectors.groupingBy(row -> row.getAnnouncementComplex().getId()));
        buildings.forEach((target, places) -> {
            List<SupplyRow> own = members.getOrDefault(target.getId(), List.of());
            if (own.stream().anyMatch(row -> !listedRowIds.contains(row.getId()))) {
                throw new AdminDataInvalidException(target.getSourceComplexName() + ": 같은 단지 이름의 주택형 가운데 주택목록에 없는 것이 있습니다.");
            }
            // 저장할 집들의 건물로 잇는 자리라 지금 저장된 집과 견주지 않는다. 면적은 집마다 달라 주택타입을 고르지 않는다.
            writeLink(target, List.copyOf(places), own, List.of(), actor);
        });
    }

    /**
     * 주택형이 하나도 없는 공고 단지를 지운다. 공고 단지는 공급표가 부른 이름이라 주택형 없이는 뜻이 없고, 남겨 두면 연결한 단지를 휴지통으로
     * 옮기지 못한다. 단지에 이어 둔 것이었으면 그 연결을 이력에 남긴다.
     */
    public void removeUnused(Announcement announcement, String actor) {
        Set<Long> used = rows.findAllByAnnouncement(announcement).stream().map(SupplyRow::getAnnouncementComplex)
                .filter(Objects::nonNull).map(AnnouncementComplex::getId).collect(Collectors.toSet());
        List<AnnouncementComplex> unused = announcementComplexes.findAllByAnnouncementOrderByIdAsc(announcement).stream()
                .filter(complex -> !used.contains(complex.getId())).toList();
        unused.stream().filter(complex -> !complex.linkedComplexIds().isEmpty()).forEach(complex -> changes.save(
                new AdminDataChange("ANNOUNCEMENT_COMPLEX", complex.getId(), "REMOVE_UNUSED", actor, linkData(complex, List.of()), "{}")));
        announcementComplexes.deleteAll(unused);
    }

    /** 이 공고 단지의 제외하지 않은 공급행. */
    private List<SupplyRow> members(Announcement announcement, AnnouncementComplex target) {
        return rows.findAllByAnnouncement(announcement).stream().filter(row -> !row.isAdminExcluded()
                && row.getAnnouncementComplex() != null && row.getAnnouncementComplex().getId().equals(target.getId())).toList();
    }

    private void link(AnnouncementComplex target, List<HousingComplex> chosen, Collection<SupplyRow> rows, String actor) {
        requireHomesInside(target, chosen.stream().map(HousingComplex::getId).collect(Collectors.toSet()));
        writeLink(target, chosen, rows,
                chosen.size() == 1 && !rows.isEmpty() ? types.findAllByHousingComplex(chosen.getFirst()) : List.of(), actor);
    }

    /**
     * 공급행 주택형은 행의 전용면적과 신청형 이름으로 candidates에서 {@link HousingTypeAreas#pick}으로 고른다. 단지가 여러 곳이면 어느
     * 단지의 주택형인지 공고에 없으므로 candidates를 비워 연결을 뗀다.
     */
    private void writeLink(AnnouncementComplex target, List<HousingComplex> chosen, Collection<SupplyRow> rows,
            List<HousingType> candidates, String actor) {
        String before = linkData(target, rows);
        boolean changed = target.linkByAdmin(chosen, actor, clock.instant());
        for (var row : rows) {
            HousingType type = HousingTypeAreas.pick(candidates, row.getExclusiveArea(), row.getHousingTypeName())
                    .orElse(null);
            changed |= row.relinkByAdminMatch(type);
        }
        if (changed) {
            changes.save(new AdminDataChange("ANNOUNCEMENT_COMPLEX", target.getId(), "LINK_BY_ADMIN", actor, before, linkData(target, rows)));
        }
    }

    /** 주택목록이 있는 공고 단지의 연결은 집이 있는 건물이다. 다른 단지로 이으면 집이 공고에 없는 건물에 남는다. */
    private void requireHomesInside(AnnouncementComplex target, Set<Long> complexIds) {
        Set<Long> buildings = announcementComplexes.findHomeBuildingIds(target.getId());
        if (!buildings.isEmpty() && !buildings.equals(complexIds)) {
            throw new AdminDataConflictException(target.getSourceComplexName()
                    + ": 주택목록의 건물로 이어진 단지입니다. 주택목록을 지우거나 다시 올려서 바꿔 주세요.");
        }
    }

    private String linkData(AnnouncementComplex target, Collection<SupplyRow> rows) {
        var data = new LinkedHashMap<String, Object>();
        var complexIds = target.linkedComplexIds();
        data.put("announcementId", target.getAnnouncement().getId());
        data.put("sourceComplexName", target.getSourceComplexName());
        data.put("housingComplexId", complexIds.size() == 1 ? complexIds.iterator().next() : null);
        if (complexIds.size() > 1) { data.put("housingComplexIds", complexIds); }
        data.put("linkMethod", target.getLinkMethod());
        data.put("linkedBy", target.getLinkedBy());
        data.put("linkedAt", target.getLinkedAt());
        data.put("rows", rows.stream().map(row -> {
            var value = new LinkedHashMap<String, Object>();
            value.put("id", row.getId());
            // 행의 단지는 공고 단지의 연결이다. 이력 모양은 그대로 둔다.
            value.put("housingComplexId", data.get("housingComplexId"));
            value.put("housingTypeId", row.getHousingType() == null ? null : row.getHousingType().getId());
            return value;
        }).toList());
        return json.writeValueAsString(data);
    }
}
