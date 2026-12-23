package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.supply.dto.SupplySheetInput;
import com.toadzip.backend.announcement.supply.dto.SupplySheetView;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.HousingTypeChange;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.HousingTypeValue;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.TypeValues;
import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.HousingType.AnnouncementValues;
import com.toadzip.backend.housing.domain.ComplexHousingTypes;
import com.toadzip.backend.housing.domain.ComplexHousingTypes.Rename;
import com.toadzip.backend.housing.domain.ComplexHousingTypes.RenameClash;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.housing.service.ComplexChangeHistory;
import com.toadzip.backend.housing.repository.HousingTypeRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * PDF 보정 저장에서 공고문의 주택형 이름·공급면적·세대수와 기본 보증금·월 임대료를 공고 주택형(신청형)이 고른 단지 주택형에 반영한다.
 * 공고 값은 요청 공급표의 주택형 key(rowKey)로 그 주택형을 가리킨다.
 * 관리자가 직접 고친 필드와 더 이른 공고 값은 주택형이 걸러 낸다({@link HousingType#afterAnnouncement}).
 */
@Service
@RequiredArgsConstructor
class AnnouncementHousingTypeWriter {

    private static final ZoneId POSTED_DATE_ZONE = ZoneId.of("Asia/Seoul");

    private final HousingTypeRepository types;
    private final HousingComplexRepository complexes;
    private final ComplexChangeHistory history;
    private final Clock clock;

    /**
     * 반영할 공고 값. 주택형 세대수 합이 단지 전체 세대수와 맞는 단지에서 공고 세대수가 그 합을 깨면, 공고문의 다른 수(여러 주택형을 합친
     * 건설호수 등)를 읽은 것이므로 이미 있던 세대수는 바꾸지 않도록 그 값을 빼고 warnings에 남긴다. 비어 있던 세대수와 새 주택형의 세대수는
     * 공고 값으로 채우되, 그래서 맞던 합이 어긋나면 warnings에 남긴다.
     * 미리보기와 적용은 이 값으로 {@link #plan}·{@link #apply}를 부른다. 적용은 새 주택형을 만들고 대신한 주택형을 휴지통으로 옮긴 뒤라 그때
     * 다시 판단하면 미리보기와 답이 달라진다.
     */
    List<HousingTypeValue> keepingHouseholdTotals(LocalDate postedDate, SupplySheetPlan planned,
            List<HousingTypeValue> values, List<String> warnings) {
        Set<Long> replaced = planned.replacedHousingTypes().stream()
                .map(ReplacedNumberOnlyTypes.Notice::housingTypeId).collect(Collectors.toSet());
        Set<Long> kept = new HashSet<>();
        householdChanges(postedDate, planned, values, replaced)
                .forEach((complexId, change) -> kept.addAll(keptCounts(complexId, change, replaced, warnings)));
        return values.stream().map(value -> {
            Long typeId = planned.housingType(value.rowKey()).housingTypeId();
            if (typeId == null || !kept.contains(typeId)) { return value; }
            return new HousingTypeValue(value.rowKey(), value.name(), value.supplyArea(), null, value.basicDeposit(),
                    value.basicMonthlyRent());
        }).toList();
    }

    /** 단지 하나에 반영할 공고 세대수. next는 이미 있는 주택형의 세대수(id별, 지금 값과 같아도 넣는다)이고 added는 새 주택형의 세대수 합이다. */
    private record HouseholdChange(Map<Long, Integer> next, int added) {
        static final HouseholdChange NONE = new HouseholdChange(Map.of(), 0);

        HouseholdChange with(HouseholdChange other) {
            Map<Long, Integer> merged = new LinkedHashMap<>(next);
            merged.putAll(other.next());
            return new HouseholdChange(merged, added + other.added());
        }

        HouseholdChange without(Set<Long> typeIds) {
            Map<Long, Integer> remaining = new LinkedHashMap<>(next);
            remaining.keySet().removeAll(typeIds);
            return new HouseholdChange(remaining, added);
        }
    }

    /** 공고 세대수를 받거나 주택형이 새로 생기거나 휴지통으로 가는(replaced) 단지마다의 변경. */
    private Map<Long, HouseholdChange> householdChanges(LocalDate postedDate, SupplySheetPlan planned,
            List<HousingTypeValue> values, Set<Long> replaced) {
        Map<Long, HouseholdChange> result = new TreeMap<>();
        for (var target : targets(planned, values, new ArrayList<>())) {
            if (target.housingTypeId() == null) {
                int added = Objects.requireNonNullElse(target.values().householdCount(), 0);
                result.merge(target.type().housingComplexId(), new HouseholdChange(Map.of(), added),
                        HouseholdChange::with);
                continue;
            }
            var type = storedType(target.housingTypeId());
            Integer next = type.afterAnnouncement(target.values(), postedAt(postedDate)).householdCount();
            boolean sameAsAnnounced = next != null && next.equals(target.values().householdCount());
            if (sameAsAnnounced || !Objects.equals(next, type.getTotalHouseholdCount())) {
                result.merge(type.getHousingComplex().getId(), new HouseholdChange(Map.of(type.getId(), next), 0),
                        HouseholdChange::with);
            }
        }
        replaced.forEach(id -> result.putIfAbsent(storedType(id).getHousingComplex().getId(), HouseholdChange.NONE));
        return result;
    }

    /** 이 단지에서 공고 값으로 바꾸지 않고 둘 주택형. 둔 까닭과, 두고도 맞던 합이 어긋나면 그 사실을 warnings에 남긴다. */
    private Set<Long> keptCounts(long complexId, HouseholdChange change, Set<Long> replaced, List<String> warnings) {
        var stored = ComplexHousingTypes.ofIncludingTrash(types.findAllIncludingTrashByHousingComplexId(complexId));
        Set<Long> kept = new LinkedHashSet<>();
        var announced = stored.householdTotal(change.next(), replaced, change.added());
        if (announced.keepsCounts()) {
            change.next().keySet().stream().filter(id -> storedType(id).getTotalHouseholdCount() != null
                    && !storedType(id).getTotalHouseholdCount().equals(change.next().get(id))).forEach(kept::add);
        }
        for (long typeId : kept) {
            var type = storedType(typeId);
            warnings.add(type.getName() + ": 공고 값으로 바꾸면 주택형 세대수 합이 단지 전체 " + announced.complexTotal()
                    + "세대와 어긋나 세대수 " + type.getTotalHouseholdCount() + "을(를) 유지합니다(공고 "
                    + change.next().get(typeId) + ").");
        }
        var saved = stored.householdTotal(change.without(kept).next(), replaced, change.added());
        if (saved.breaks()) {
            warnings.add("주택형 세대수 합 " + saved.after() + "세대가 단지 전체 " + saved.complexTotal()
                    + "세대와 어긋납니다. 세대수를 확인하세요.");
        }
        return kept;
    }

    private HousingType storedType(long id) {
        return types.findById(id).orElseThrow(() -> new AdminDataConflictException("연결할 주택형을 찾을 수 없습니다."));
    }

    /**
     * 저장하면 바뀌는 주택형 값. plan은 저장할 공급표이고, 공고 값은 단지 주택형을 정한 공고 주택형에만 받는다.
     * 관리자 수정값이나 더 최근 공고 값을 유지하는 필드는 warnings에 남긴다.
     */
    List<HousingTypeChange> plan(LocalDate postedDate, SupplySheetPlan planned, List<HousingTypeValue> values,
            List<String> warnings) {
        var postedAt = postedAt(postedDate);
        var targets = targets(planned, values, warnings);
        Map<String, HousingType> stored = new HashMap<>();
        for (var target : targets) {
            if (target.housingTypeId() == null) { continue; }
            stored.put(target.typeKey(), types.findById(target.housingTypeId())
                    .orElseThrow(() -> new AdminDataConflictException("연결할 주택형을 찾을 수 없습니다.")));
        }
        var blocked = blockedRenames(planned, targets, stored, postedAt);
        List<HousingTypeChange> result = new ArrayList<>();
        for (var target : targets) {
            var incoming = target.values();
            var clash = blocked.get(target.typeKey());
            if (target.housingTypeId() != null) {
                var type = stored.get(target.typeKey());
                if (clash != null) {
                    warnings.add(keptName(type.getName(), incoming.name(), clash));
                    incoming = withoutName(incoming);
                }
                var after = type.afterAnnouncement(incoming, postedAt);
                warnings.addAll(kept(type, incoming, after, postedAt));
                if (!same(values(type.announcementValues()), values(after))) {
                    result.add(new HousingTypeChange(target.rowKey(), type.getId(), type.getName(),
                            values(type.announcementValues()), values(after)));
                }
                continue;
            }
            var created = target.created();
            if (clash != null) {
                warnings.add(keptName(created.name(), incoming.name(), clash));
                incoming = withoutName(incoming);
            }
            result.add(new HousingTypeChange(target.rowKey(), null, created.name(), null,
                    new TypeValues(firstPresent(incoming.name(), created.name()),
                            firstPresent(incoming.supplyArea(), created.supplyArea()), incoming.householdCount(),
                            incoming.basicDeposit(), incoming.basicMonthlyRent())));
        }
        return List.copyOf(result);
    }

    /**
     * 미리보기한 공고 값을 반영한다. 관리자 주택형 수정과 엇갈리지 않도록 단지를 id 순서로 잠그고, 값이 바뀐 주택형은
     * 단지 이력에 남기며 단지 버전을 올려 열려 있던 관리자 수정 화면이 공고 값을 덮지 않게 한다.
     * createdTypeIds는 저장한 주택형 key(after)별로 이 저장에서 새로 만든 단지 주택형 ID다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void apply(Announcement announcement, LocalDate postedDate, SupplySheetPlan planned, List<HousingTypeValue> values,
            Map<String, Long> createdTypeIds, String actor) {
        var addressed = targets(planned, values, new ArrayList<>());
        Map<String, HousingType> picked = new HashMap<>();
        for (var target : addressed) {
            long typeId = target.housingTypeId() != null ? target.housingTypeId() : createdTypeIds.get(target.type().key());
            picked.put(target.typeKey(), types.findById(typeId).orElseThrow());
        }
        var blocked = blockedRenames(planned, addressed, picked, postedAt(postedDate));
        Map<HousingType, AnnouncementValues> targets = new LinkedHashMap<>();
        for (var target : addressed) {
            var incoming = target.values();
            if (blocked.containsKey(target.typeKey())) { incoming = withoutName(incoming); }
            targets.put(picked.get(target.typeKey()), incoming);
        }
        var complexIds = new TreeSet<Long>();
        targets.keySet().forEach(type -> complexIds.add(type.getHousingComplex().getId()));
        var locked = complexIds.stream().map(id -> complexes.findByIdForUpdate(id).orElseThrow())
                .collect(Collectors.toMap(complex -> complex.getId(), Function.identity()));
        var postedAt = postedAt(postedDate);
        for (var target : targets.entrySet()) {
            var type = target.getKey();
            var before = data(announcement, postedDate, type);
            if (!type.observeAnnouncement(target.getValue(), postedAt)) { continue; }
            var complex = locked.get(type.getHousingComplex().getId());
            complex.noteHousingTypeRevisionByAdmin(clock.instant());
            types.flush();
            history.record(complex.getId(), "UPDATE_HOUSING_TYPE_FROM_PDF", actor, before,
                    data(announcement, postedDate, type));
        }
    }

    /** 저장하면 반영한 공고 게시 시각이 앞당겨지는 기존 주택형이 있으면 true다. 값이 같아도 저장할 이유가 된다. */
    boolean advancesObservation(LocalDate postedDate, SupplySheetPlan planned, List<HousingTypeValue> values) {
        var postedAt = postedAt(postedDate);
        return targets(planned, values, new ArrayList<>()).stream()
                .map(Target::housingTypeId).filter(Objects::nonNull)
                .map(id -> types.findById(id).orElseThrow())
                .anyMatch(type -> type.getAnnouncementObservedAt() == null || postedAt.isAfter(type.getAnnouncementObservedAt()));
    }

    /**
     * 단지 주택형 하나에 반영할 공고 값과 그 값을 처음 보낸 공고 주택형(rowKey는 요청 key). housingTypeId가 없으면 이 저장에서 만드는
     * created다.
     */
    private record Target(String rowKey, SupplySheetView.HousingType type, Long housingTypeId,
            SupplySheetInput.NewHousingType created, AnnouncementValues values) {
        String typeKey() { return housingTypeId != null ? "type:" + housingTypeId : createdKey(type); }

        Target with(AnnouncementValues merged) { return new Target(rowKey, type, housingTypeId, created, merged); }
    }

    /**
     * 공고 값을 단지 주택형마다 하나로 모은다. 같은 단지 주택형을 고른 공고 주택형들이 한 필드에 서로 다른 값을 주면 어느 쪽이 맞는지
     * 알 수 없으므로 그 필드는 지금 값을 유지한다. 저장 전체를 막지 않고 warnings에 남긴다.
     */
    private List<Target> targets(SupplySheetPlan planned, List<HousingTypeValue> values, List<String> warnings) {
        var seen = new HashSet<String>();
        Map<String, Target> result = new LinkedHashMap<>();
        Map<String, Set<String>> conflicts = new HashMap<>();
        for (var value : values) {
            var type = planned.housingType(value.rowKey());
            if (type == null || !seen.add(value.rowKey())) {
                throw new AdminDataInvalidException("주택형 공고 값의 주택형이 없거나 중복입니다: " + value.rowKey());
            }
            if (type.housingTypeId() == null && type.newHousingType() == null) {
                throw new AdminDataInvalidException(type.name() + ": 단지 주택형을 정한 주택형에만 공고 값을 반영합니다.");
            }
            var addressed = new Target(value.rowKey(), type, type.housingTypeId(), type.newHousingType(), null);
            String typeKey = addressed.typeKey();
            // 한쪽만 바꾸면 공고 보증금과 마이홈 월 임대료가 섞인 채 공고문 출처로 남는다.
            if ((value.basicDeposit() == null) != (value.basicMonthlyRent() == null)) {
                throw new AdminDataInvalidException(type.name() + ": 기본 보증금과 월 임대료는 함께 보내야 합니다.");
            }
            var incoming = new AnnouncementValues(blankToNull(value.name()), value.supplyArea(), value.householdCount(),
                    value.basicDeposit(), value.basicMonthlyRent());
            var previous = result.get(typeKey);
            if (previous == null) {
                result.put(typeKey, addressed.with(incoming));
                continue;
            }
            var kept = conflicts.computeIfAbsent(typeKey, key -> new LinkedHashSet<>());
            var merged = previous.values();
            if (differs(merged.name(), incoming.name())) { kept.add("이름"); }
            if (differs(merged.supplyArea(), incoming.supplyArea())) { kept.add("공급면적"); }
            if (differs(merged.householdCount(), incoming.householdCount())) { kept.add("세대수"); }
            if (differs(merged.basicDeposit(), incoming.basicDeposit())
                    || differs(merged.basicMonthlyRent(), incoming.basicMonthlyRent())) { kept.add("기본 임대조건"); }
            boolean keepPrice = kept.contains("기본 임대조건");
            result.put(typeKey, previous.with(new AnnouncementValues(
                    kept.contains("이름") ? null : firstPresent(merged.name(), incoming.name()),
                    kept.contains("공급면적") ? null : firstPresent(merged.supplyArea(), incoming.supplyArea()),
                    kept.contains("세대수") ? null : firstPresent(merged.householdCount(), incoming.householdCount()),
                    keepPrice ? null : firstPresent(merged.basicDeposit(), incoming.basicDeposit()),
                    keepPrice ? null : firstPresent(merged.basicMonthlyRent(), incoming.basicMonthlyRent()))));
        }
        conflicts.forEach((key, fields) -> {
            if (!fields.isEmpty()) {
                warnings.add(result.get(key).type().name() + ": 같은 주택형을 고른 공고 주택형의 공고 값이 서로 달라 "
                        + "지금 값을 유지합니다: " + String.join("·", fields));
            }
        });
        return List.copyOf(result.values());
    }

    private static <T> T firstPresent(T first, T second) {
        return first != null ? first : second;
    }

    private static boolean differs(Object left, Object right) {
        if (left == null || right == null) { return false; }
        if (left instanceof BigDecimal decimal) { return decimal.compareTo((BigDecimal) right) != 0; }
        return !left.equals(right);
    }

    /** 공고 게시일의 서울 자정. 게시일은 이 저장에서 고친 값을 쓴다. */
    private static Instant postedAt(LocalDate postedDate) {
        return postedDate.atStartOfDay(POSTED_DATE_ZONE).toInstant();
    }

    /** 이 저장에서 만드는 주택형의 대상 key. 한 저장에서 같은 단지·이름의 새 주택형은 하나를 만든다. */
    private static String createdKey(SupplySheetView.HousingType type) {
        return "new:" + SupplySheetRules.newTypeKey(type);
    }

    /**
     * 공고 값의 이름으로 바꾸면 같은 단지에 같은 이름 주택형이 둘이 되는 대상(typeKey별 까닭). 단지 주택타입은 이름으로 나누므로 이름만
     * 반영하지 않는다. 단지마다 이 저장에서 바꾸는 이름과 새로 만드는 주택형의 이름을 모두 모아 {@link ComplexHousingTypes#blockedRenames}로
     * 판단한다. 새 주택형은 공고 값이 없어도 그 이름을 차지한다. picked는 대상의 단지 주택형(typeKey별)이고 아직 만들지 않은 새 주택형은
     * 없다. 미리보기와 적용이 같은 답을 내도록, 적용에서 이미 만든 새 주택형은 저장된 주택형으로 함께 본다. postedAt은 공고 게시 시각이다.
     */
    private Map<String, RenameClash> blockedRenames(SupplySheetPlan planned, List<Target> targets,
            Map<String, HousingType> picked, Instant postedAt) {
        Map<Long, Map<String, Rename>> byComplex = new TreeMap<>();
        for (var type : planned.after().housingTypes()) {
            var created = type.newHousingType();
            if (created == null) { continue; }
            byComplex.computeIfAbsent(type.housingComplexId(), id -> new LinkedHashMap<>())
                    .put(createdKey(type), Rename.ofNew(created.name(), created.exclusiveArea(), null));
        }
        for (var target : targets) {
            var type = picked.get(target.typeKey());
            if (type == null) {
                var created = target.created();
                byComplex.get(target.type().housingComplexId())
                        .put(target.typeKey(), Rename.ofNew(created.name(), created.exclusiveArea(), target.values().name()));
                continue;
            }
            // 관리자가 고친 이름이나 더 최근 공고의 이름을 지키는 주택형은 공고 이름을 갖지 않으므로 실제로 반영할 이름으로 본다.
            byComplex.computeIfAbsent(type.getHousingComplex().getId(), id -> new LinkedHashMap<>())
                    .put(target.typeKey(), Rename.of(type, type.afterAnnouncement(target.values(), postedAt).name()));
        }
        Map<String, RenameClash> result = new HashMap<>();
        byComplex.forEach((complexId, renames) -> result.putAll(ComplexHousingTypes
                .ofIncludingTrash(types.findAllIncludingTrashByHousingComplexId(complexId)).blockedRenames(renames)));
        return result;
    }

    private static String keptName(String label, String name, RenameClash clash) {
        if (clash == RenameClash.STORED) {
            return label + ": 같은 단지에 '" + name + "' 주택형이 있어 이름을 바꾸지 않습니다.";
        }
        return label + ": 이번 저장에서 같은 단지의 다른 주택형도 '" + name + "' 이름을 쓰려 해 이름을 바꾸지 않습니다.";
    }

    private static AnnouncementValues withoutName(AnnouncementValues values) {
        return new AnnouncementValues(null, values.supplyArea(), values.householdCount(), values.basicDeposit(), values.basicMonthlyRent());
    }

    private static List<String> kept(HousingType type, AnnouncementValues incoming, AnnouncementValues after,
            Instant postedAt) {
        var observed = type.getAnnouncementObservedAt();
        if (observed != null && postedAt.isBefore(observed)) {
            return List.of(type.getName() + ": 더 최근 공고(" + observed.atZone(POSTED_DATE_ZONE).toLocalDate()
                    + ")의 주택형 값을 유지합니다.");
        }
        List<String> result = new ArrayList<>();
        var name = blankToNull(incoming.name());
        if (name != null && !name.strip().equals(after.name())) {
            result.add(type.getName() + ": 관리자가 고친 주택형 이름을 유지합니다.");
        }
        if (incoming.householdCount() != null && !incoming.householdCount().equals(after.householdCount())) {
            result.add(type.getName() + ": 관리자가 고친 세대수를 유지합니다.");
        }
        return result;
    }

    private static Map<String, Object> data(Announcement announcement, LocalDate postedDate, HousingType type) {
        var data = new LinkedHashMap<String, Object>();
        data.put("id", type.getId());
        data.put("name", type.getName());
        data.put("exclusiveArea", type.getExclusiveArea());
        data.put("supplyArea", type.getSupplyArea());
        data.put("householdCount", type.getTotalHouseholdCount());
        var price = type.announcementValues();
        data.put("basicDeposit", price.basicDeposit());
        data.put("basicMonthlyRent", price.basicMonthlyRent());
        data.put("announcementId", announcement.getId());
        data.put("announcementPostedDate", postedDate);
        return data;
    }

    private static TypeValues values(AnnouncementValues values) {
        return new TypeValues(values.name(), values.supplyArea(), values.householdCount(), values.basicDeposit(),
                values.basicMonthlyRent());
    }

    private static boolean same(TypeValues left, TypeValues right) {
        return Objects.equals(left.name(), right.name()) && Objects.equals(left.householdCount(), right.householdCount())
                && Objects.equals(left.basicDeposit(), right.basicDeposit())
                && Objects.equals(left.basicMonthlyRent(), right.basicMonthlyRent())
                && (left.supplyArea() == null ? right.supplyArea() == null
                        : right.supplyArea() != null && left.supplyArea().compareTo(right.supplyArea()) == 0);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
