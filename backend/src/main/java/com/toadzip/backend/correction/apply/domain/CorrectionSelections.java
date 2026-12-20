package com.toadzip.backend.correction.apply.domain;

import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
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

    /** 요청이 고른 JSON 항목 번호와 그 항목으로 바꿀 기존 항목 ID. 기존 항목이 없으면 새 항목으로 더한다. */
    public record Choice(int inputIndex, Long existingId) { }

    /** 값이 바뀌는 고른 항목. before는 기존 항목의 지금 값이고 새 항목이면 null이다. */
    public record ItemChange<V>(int inputIndex, Long existingId, V before, V after) { }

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
            throw new AdminDataInvalidException("선택한 JSON 항목이 없거나 중복되었습니다.");
        }
        unresolved.verifyResolved(kind.inputPath + "[" + index + "]", kind.unresolved);
        return values.get(index);
    }

    /**
     * 고른 항목마다 JSON 값(inputs)과 기존 항목(known)을 짝지어 값이 바뀌는 것만 고른 순서대로 돌려준다. 항목마다 JSON 값을 고르고
     * verify로 확인한 뒤 기존 항목을 찾는다. 같은 JSON 항목이나 같은 기존 항목을 두 번 고르면 거절한다.
     */
    public <V, E> List<ItemChange<V>> changes(List<V> inputs, List<Choice> choices, Consumer<V> verify, List<E> known,
            Function<E, Long> idOf, Function<E, V> valueOf) {
        List<ItemChange<V>> result = new ArrayList<>();
        for (Choice choice : choices) {
            V value = input(inputs, choice.inputIndex());
            verify.accept(value);
            V previous = choice.existingId() == null ? null : valueOf.apply(existing(known, idOf, choice.existingId()));
            if (!value.equals(previous)) {
                result.add(new ItemChange<>(choice.inputIndex(), choice.existingId(), previous, value));
            }
        }
        return List.copyOf(result);
    }

    /** 고른 기존 항목. 공고의 지금 항목(known) 중에 없거나 이미 고른 항목이면 거절한다. */
    public <E> E existing(List<E> known, Function<E, Long> idOf, Long id) {
        E found = known.stream().filter(item -> idOf.apply(item).equals(id)).findFirst()
                .orElseThrow(() -> new AdminDataInvalidException(kind.notFound));
        if (!existing.add(idOf.apply(found))) {
            throw new AdminDataInvalidException(kind.duplicate);
        }
        return found;
    }
}
