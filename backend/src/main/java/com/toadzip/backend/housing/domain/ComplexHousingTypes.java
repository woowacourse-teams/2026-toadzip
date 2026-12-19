package com.toadzip.backend.housing.domain;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 한 단지의 주택형과 이름 불변식. 단지 주택타입은 공고문 표기 이름으로 나누므로(59B-1과 59D-1은 면적이 같아도 다르다), 같은
 * 이름({@link HousingTypeNames#sameType}) 주택형은 단지에 하나만 둔다. 휴지통 주택형도 복구하면 겹치므로 함께 본다.
 *
 * <p>주택형을 만들거나 이름을 바꾸는 쓰기(관리자 주택형 추가·수정·복구, 공급표·PDF 보정, PDF 자동 공개)는 모두 쓰기 소유권 안에서만
 * 돌므로 이 판단과 저장 사이에 다른 요청이 같은 단지에 같은 이름 주택형을 끼워 넣지 않는다. 새 쓰기 경로도 쓰기 소유권 안에서 이 객체로
 * 확인한다. 다만 한 저장 안에서 여러 주택형 이름을 함께 바꾸는 PDF 반영은 서로의 새 이름을 보지 않는다(저장된 이름하고만 비교한다).
 */
public final class ComplexHousingTypes {

    /** 같은 이름 주택형이 어디에 있는지. 휴지통 밖에 있으면 {@link #ACTIVE}다. */
    public enum NameClash {
        ACTIVE,
        TRASHED
    }

    private final List<HousingType> types;

    private ComplexHousingTypes(List<HousingType> types) {
        this.types = types;
    }

    /** types는 한 단지의 휴지통을 포함한 주택형이다. 휴지통 주택형이 빠지면 {@link NameClash#TRASHED}를 알 수 없다. */
    public static ComplexHousingTypes ofIncludingTrash(Collection<HousingType> types) {
        return new ComplexHousingTypes(List.copyOf(types));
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
     * 공고 값의 이름(name)으로 주택형 이름을 바꾸면 휴지통 밖의 다른 주택형과 겹치는지. 면적은 바꾸지 않는다. 지금 이름과 같은 이름이면
     * 바꾸는 것이 아니므로 겹치지 않는다.
     */
    public boolean takesActiveName(HousingType renamed, String name) {
        BigDecimal area = renamed.getExclusiveArea();
        if (name == null || HousingTypeNames.sameType(name, area, renamed.getName(), area)) {
            return false;
        }
        return clash(name, area, renamed).filter(NameClash.ACTIVE::equals).isPresent();
    }

    /** 휴지통 주택형을 복구하면 휴지통 밖의 다른 주택형과 이름이 겹치는지. */
    public boolean blocksRestore(HousingType trashed) {
        return clash(trashed.getName(), trashed.getExclusiveArea(), trashed).filter(NameClash.ACTIVE::equals).isPresent();
    }

    /** 관리자가 주택형 하나를 고친다. 다른 주택형과 이름이 겹치면({@link #clashOfRevision}) 고치지 않고 거절한다. */
    public void revise(HousingType type, String name, BigDecimal exclusiveArea, Integer householdCount) {
        if (clashOfRevision(type, name, exclusiveArea).isPresent()) {
            throw new IllegalStateException("단지에 같은 이름의 주택형이 있어 주택형을 고칠 수 없다.");
        }
        type.reviseByAdmin(name, exclusiveArea, householdCount);
    }

    /** 휴지통 주택형을 복구한다. 휴지통 밖의 다른 주택형과 이름이 겹치면({@link #blocksRestore}) 복구하지 않고 거절한다. */
    public void restore(HousingType trashed) {
        if (blocksRestore(trashed)) {
            throw new IllegalStateException("단지에 같은 이름의 주택형이 있어 주택형을 복구할 수 없다.");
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
