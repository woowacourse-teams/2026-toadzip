package com.toadzip.backend.correction.apply.domain;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * 보정 요청이 고른 JSON 일정·첨부 항목과 그 항목으로 바꿀 기존 항목의 짝을 확인한다. JSON 항목 하나와 기존 항목 하나는 한 번씩만
 * 고를 수 있고, 추출 자료가 미확인으로 남긴 항목은 고를 수 없다. 요청 하나에서 일정과 첨부마다 하나씩 만든다.
 */
public final class CorrectionSelections {

    public enum Kind {
        SCHEDULE("schedules", "미확인 일반 일정은 적용할 수 없습니다.", "현재 공고에 속한 일반 일정을 선택하세요.",
                "하나의 일정에 여러 입력을 적용할 수 없습니다."),
        ATTACHMENT("attachments", "미확인 첨부파일은 적용할 수 없습니다.", "현재 공고에 속한 첨부파일을 선택하세요.",
                "하나의 첨부에 여러 입력을 적용할 수 없습니다.");

        private final String inputPath;
        private final String unresolved;
        private final String notFound;
        private final String duplicate;

        Kind(String inputPath, String unresolved, String notFound, String duplicate) {
            this.inputPath = inputPath;
            this.unresolved = unresolved;
            this.notFound = notFound;
            this.duplicate = duplicate;
        }
    }

    private final Kind kind;
    private final UnresolvedPaths unresolved;
    private final Set<Integer> inputs = new HashSet<>();
    private final Set<Long> existing = new HashSet<>();

    public CorrectionSelections(Kind kind, UnresolvedPaths unresolved) {
        this.kind = kind;
        this.unresolved = unresolved;
    }

    /** 고른 JSON 항목. 목록이 없거나 번호가 목록 밖이거나 이미 골랐거나 빈 항목이면, 또는 미확인 항목이면 거절한다. */
    public <T> T input(List<T> values, int index) {
        if (values == null || index < 0 || index >= values.size() || !inputs.add(index) || values.get(index) == null) {
            throw new IllegalArgumentException("선택한 JSON 항목이 없거나 중복되었습니다.");
        }
        unresolved.verifyResolved(kind.inputPath + "[" + index + "]", kind.unresolved);
        return values.get(index);
    }

    /** 고른 기존 항목. 공고의 지금 항목(known) 중에 없거나 이미 고른 항목이면 거절한다. */
    public <E> E existing(List<E> known, Function<E, Long> idOf, Long id) {
        E found = known.stream().filter(item -> idOf.apply(item).equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(kind.notFound));
        if (!existing.add(idOf.apply(found))) {
            throw new IllegalArgumentException(kind.duplicate);
        }
        return found;
    }
}
