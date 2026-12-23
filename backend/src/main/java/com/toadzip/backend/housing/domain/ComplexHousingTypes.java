package com.toadzip.backend.housing.domain;

import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 한 단지의 주택형과 이름 불변식. 단지 주택타입은 공고문 표기 이름으로 나누므로(59B-1과 59D-1은 면적이 같아도 다르다), 같은
 * 이름({@link HousingTypeNames#sameType}) 주택형은 단지에 하나만 둔다. 휴지통 주택형도 복구하면 겹치므로 함께 본다.
 *
 * <p>주택형을 만들고({@link #createByAdmin}, {@link #createFromAnnouncement}) 관리자가 고치고({@link #revise}) 복구하는
 * ({@link #restore}) 일은 이 객체로만 한다. 공고 값으로 이름을 바꾸는 PDF 반영은 한 저장에서 바꾸는 이름을 모두 모아
 * {@link #blockedRenames}로 판단한다. 이 쓰기들은 모두 단지 행을 잠근 뒤 주택형을 읽으므로 이 판단과 저장 사이에 다른 요청이 같은 단지에
 * 같은 이름 주택형을 끼워 넣지 않는다. 새 쓰기 경로도 단지 행을 먼저 잠그고 이 객체로 한다.
 */
public final class ComplexHousingTypes {

    /** 같은 이름 주택형이 어디에 있는지. 휴지통 밖에 있으면 {@link #ACTIVE}다. */
    public enum NameClash {
        ACTIVE,
        TRASHED
    }

    /** 같은 저장에서 다른 주택형 이름과 겹쳐 이름을 바꾸지 않는 까닭. */
    public enum RenameClash {
        /** 휴지통 밖 다른 주택형의 지금 이름과 겹친다. */
        STORED,
        /** 같은 저장의 다른 주택형이 가질 수 있는 이름(지금 이름이나 바꾸려는 이름)과 겹친다. */
        SAME_SAVE
    }

    /**
     * 한 저장에서 공고 값으로 바꾸려는 주택형 이름. type은 이름을 바꿀 주택형이고, 이 저장에서 새로 만들어 아직 저장하지 않았으면
     * null이다. currentName은 지금 이름(새 주택형은 만들 이름), name은 바꾸려는 이름(없으면 null)이다.
     */
    public record Rename(HousingType type, String currentName, BigDecimal exclusiveArea, String name) {

        public static Rename of(HousingType type, String name) {
            return new Rename(type, type.getName(), type.getExclusiveArea(), name);
        }

        /** 이 저장에서 currentName으로 새로 만들 주택형의 이름을 name으로 바꾼다. */
        public static Rename ofNew(String currentName, BigDecimal exclusiveArea, String name) {
            return new Rename(null, currentName, exclusiveArea, name);
        }

        private boolean renames() {
            return name != null && !HousingTypeNames.sameType(name, exclusiveArea, currentName, exclusiveArea);
        }
    }

    private final List<HousingType> types;

    private ComplexHousingTypes(List<HousingType> types) {
        this.types = types;
    }

    /** types는 한 단지의 휴지통을 포함한 주택형이다. 휴지통 주택형이 빠지면 {@link NameClash#TRASHED}를 알 수 없다. */
    public static ComplexHousingTypes ofIncludingTrash(Collection<HousingType> types) {
        return new ComplexHousingTypes(new ArrayList<>(types));
    }

    /**
     * 관리자가 단지 상세에서 주택형을 만든다({@link HousingType#createByAdmin}). 휴지통 단지면 이름보다 먼저 휴지통으로 거절하고, 같은
     * 이름 주택형이 있으면 만들지 않고 거절한다.
     */
    public HousingType createByAdmin(HousingComplex complex, String sourceIdentifier, String name, BigDecimal exclusiveArea,
            BigDecimal supplyArea, Integer householdCount) {
        complex.requireOutOfTrash();
        requireNewName(name, exclusiveArea);
        return added(HousingType.createByAdmin(complex, sourceIdentifier, name, exclusiveArea, supplyArea, householdCount));
    }

    /**
     * 공고문 값으로 주택형을 만든다({@link HousingType#createFromAnnouncement}). 휴지통 단지면 먼저 거절하고, 같은 이름 주택형이
     * 있으면 만들지 않고 거절한다. 한 객체로 여럿을 만들면 앞서 만든 주택형과도 비교한다.
     */
    public HousingType createFromAnnouncement(HousingComplex complex, String sourceIdentifier, String name,
            BigDecimal exclusiveArea, BigDecimal supplyArea, Integer householdCount) {
        complex.requireOutOfTrash();
        requireNewName(name, exclusiveArea);
        return added(HousingType.createFromAnnouncement(complex, sourceIdentifier, name, exclusiveArea, supplyArea,
                householdCount));
    }

    private HousingType added(HousingType created) {
        types.add(created);
        return created;
    }

    private void requireNewName(String name, BigDecimal exclusiveArea) {
        requireUnique(clashOfNew(name, exclusiveArea));
    }

    private static void requireUnique(Optional<NameClash> clash) {
        if (clash.isEmpty()) {
            return;
        }
        if (clash.get() == NameClash.ACTIVE) {
            throw new AdminDataConflictException("이 단지에 같은 이름의 주택형이 있습니다.");
        }
        throw new AdminDataConflictException("휴지통에 같은 이름의 주택형이 있습니다. 복구한 뒤 수정해 주세요.");
    }

    /** 새 주택형(name, exclusiveArea)이 단지의 주택형과 이름이 겹치는지. */
    public Optional<NameClash> clashOfNew(String name, BigDecimal exclusiveArea) {
        return clash(name, exclusiveArea, null);
    }

    /**
     * 주택형 하나를 (name, exclusiveArea)로 고칠 때 다른 주택형과 이름이 겹치는지. 이름을 바꾸지 않는 수정은 이미 같은 이름 주택형이
     * 둘인 기존 단지에서도 막지 않는다. 면적만 바꿔도 숫자 형명(059.9300A)이 다른 주택형(59A)과 같은 집이 될 수 있어 함께 본다.
     */
    public Optional<NameClash> clashOfRevision(HousingType revised, String name, BigDecimal exclusiveArea) {
        BigDecimal currentArea = revised.getExclusiveArea();
        boolean areaChanged = revised.changesExclusiveArea(exclusiveArea);
        if (!areaChanged && HousingTypeNames.sameType(revised.getName(), currentArea, name, exclusiveArea)) {
            return Optional.empty();
        }
        return clash(name, exclusiveArea, revised);
    }

    /**
     * 한 저장에서 공고 값으로 여러 주택형 이름을 함께 바꿀 때 이름을 바꾸지 않을 것과 그 까닭(renames의 key별). 휴지통 밖 다른 주택형의
     * 지금 이름이나, 같은 저장의 다른 주택형이 가질 수 있는 이름(지금 이름과 바꾸려는 이름)과 겹치면 바꾸지 않는다. 겹치는 쪽을 모두
     * 바꾸지 않으므로 어느 쪽을 먼저 보느냐에 따라 결과가 달라지지 않는다. 지금 이름과 같은 이름은 바꾸는 것이 아니라 겹치지 않는다. 면적은
     * 바꾸지 않는다. 휴지통 주택형 이름과만 겹치면 바꾼다(그 주택형은 복구할 때 막힌다).
     */
    public <K> Map<K, RenameClash> blockedRenames(Map<K, Rename> renames) {
        Map<K, RenameClash> result = new LinkedHashMap<>();
        renames.forEach((key, rename) -> {
            if (!rename.renames()) {
                return;
            }
            if (clash(rename.name(), rename.exclusiveArea(), rename.type()).filter(NameClash.ACTIVE::equals).isPresent()) {
                result.put(key, RenameClash.STORED);
                return;
            }
            boolean sameSave = renames.values().stream()
                    .filter(other -> other != rename)
                    .anyMatch(other -> takes(other.currentName(), other, rename)
                            || other.renames() && takes(other.name(), other, rename));
            if (sameSave) {
                result.put(key, RenameClash.SAME_SAVE);
            }
        });
        return result;
    }

    /**
     * 공고 값을 반영하기 전과 뒤의 주택형 세대수 합. next는 이미 있는 주택형의 반영한 뒤 세대수(id별)로, 공고 값이 지금 값과 같은 주택형도
     * 넣고 공고 값을 받지 않는 주택형은 뺀다. removed는 이 저장에서 휴지통으로 가는 주택형 id, added는 새로 만드는 주택형의 세대수
     * 합이다. 휴지통 주택형은 세지 않는다.
     */
    public HouseholdTotal householdTotal(Map<Long, Integer> next, Set<Long> removed, int added) {
        var active = types.stream().filter(type -> !type.isAdminDeleted()).toList();
        var remaining = active.stream().filter(type -> !removed.contains(type.getId())).toList();
        Integer complexTotal = active.stream().findFirst()
                .map(type -> type.getHousingComplex().getTotalHouseholdCount()).orElse(null);
        return new HouseholdTotal(complexTotal, householdSum(active, Map.of()), householdSum(remaining, next) + added,
                sums(active.stream().filter(type -> type.getTotalHouseholdCount() != null
                        && type.getTotalHouseholdCount().equals(next.get(type.getId())))
                        .map(HousingType::getTotalHouseholdCount).toList()));
    }

    /**
     * 단지 전체 세대수(모르면 null)와, 공고 값을 반영하기 전과 뒤의 주택형 세대수 합. announcedSums는 지금 값이 공고 값과 같은 주택형
     * 몇 개의 세대수 합으로 나올 수 있는 수(0 포함)다.
     */
    public record HouseholdTotal(Integer complexTotal, int before, int after, Set<Integer> announcedSums) {

        /** 전체와 맞던 합이 어긋나는지. */
        public boolean breaks() {
            return complexTotal != null && before == complexTotal && after != complexTotal;
        }

        /**
         * 이미 있던 세대수를 그대로 둘지. 전체와 맞던 합이 공고 값으로 어긋날 때 그렇다. 비어 있던 세대수를 이 공고 값으로 채워 합이
         * 전체를 넘은 단지도 채우기 전에 맞던 단지로 본다. 그러지 않으면 같은 공고를 다시 적용할 때 지켜 둔 세대수가 바뀐다.
         */
        public boolean keepsCounts() {
            return complexTotal != null && announcedSums.contains(before - complexTotal) && after != complexTotal;
        }
    }

    /** counts에서 몇 개를 골라 더해 나올 수 있는 합. 하나도 고르지 않은 0을 포함한다. */
    private static Set<Integer> sums(List<Integer> counts) {
        Set<Integer> result = new HashSet<>(Set.of(0));
        for (int count : counts) {
            result.addAll(result.stream().map(sum -> sum + count).toList());
        }
        return result;
    }

    private static int householdSum(List<HousingType> types, Map<Long, Integer> next) {
        return types.stream().map(type -> next.getOrDefault(type.getId(), type.getTotalHouseholdCount()))
                .filter(Objects::nonNull).mapToInt(Integer::intValue).sum();
    }

    private static boolean takes(String otherName, Rename other, Rename rename) {
        return HousingTypeNames.sameType(otherName, other.exclusiveArea(), rename.name(), rename.exclusiveArea());
    }

    /** 휴지통 주택형을 복구하면 휴지통 밖의 다른 주택형과 이름이 겹치는지. */
    public boolean blocksRestore(HousingType trashed) {
        return clash(trashed.getName(), trashed.getExclusiveArea(), trashed).filter(NameClash.ACTIVE::equals).isPresent();
    }

    /**
     * 관리자가 주택형 하나를 고친다. 휴지통 주택형이면 이름보다 먼저 휴지통으로 거절하고, 다른 주택형과 이름이 겹치면
     * ({@link #clashOfRevision}) 고치지 않고 거절한다.
     */
    public void revise(HousingType type, String name, BigDecimal exclusiveArea, Integer householdCount) {
        type.requireOutOfTrash();
        requireUnique(clashOfRevision(type, name, exclusiveArea));
        type.reviseByAdmin(name, exclusiveArea, householdCount);
    }

    /** 휴지통 주택형을 복구한다. 휴지통 밖의 다른 주택형과 이름이 겹치면({@link #blocksRestore}) 복구하지 않고 거절한다. */
    public void restore(HousingType trashed) {
        if (blocksRestore(trashed)) {
            throw new AdminDataConflictException("이 단지에 같은 이름의 주택형이 있어 복구할 수 없습니다. 그 주택형을 수정해 주세요.");
        }
        trashed.restore();
    }

    private Optional<NameClash> clash(String name, BigDecimal exclusiveArea, HousingType except) {
        var same = types.stream()
                .filter(type -> !same(type, except))
                .filter(type -> HousingTypeNames.sameType(type.getName(), type.getExclusiveArea(), name, exclusiveArea))
                .toList();
        if (same.stream().anyMatch(type -> !type.isAdminDeleted())) {
            return Optional.of(NameClash.ACTIVE);
        }
        if (!same.isEmpty()) {
            return Optional.of(NameClash.TRASHED);
        }
        return Optional.empty();
    }

    // 같은 영속성 컨텍스트가 아니어도 같은 행이면 같은 주택형이다.
    private static boolean same(HousingType type, HousingType other) {
        return type == other || other != null && type.getId() != null && type.getId().equals(other.getId());
    }
}
