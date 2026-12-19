package com.toadzip.backend.eligibility.domain;

import java.time.LocalDate;
import java.util.Optional;

/**
 * 회원이 입력한 값 하나. 항목 타입마다 정해진 꼴이고({@link ProfileField.Type#read}), 판정은 꼴에 맞는 값만 꺼내 쓴다. 검증한 판정
 * 조건은 항목 타입에 맞는 값만 꺼내므로, 맞지 않는 값을 꺼내면 검증되지 않은 조건이라는 오류다. 판정 조건이 받는 항목은 판정 조건
 * 검증이 묶는다(예: 기준일 대비 일수는 계약 종료일만).
 */
public sealed interface FieldValue permits FieldValue.Flag, FieldValue.Number, FieldValue.Day, FieldValue.Code,
        DateEvent {

    /** JSON과 판정 근거(providedValue)에 싣는 값. */
    Object raw();

    /** 일치 비교에 쓰는 글자 꼴. */
    default String text() {
        return raw().toString();
    }

    default long number() {
        throw new IllegalStateException("수가 아닌 입력입니다.");
    }

    /** 날짜 항목의 날짜. 날짜 사건은 사건 날짜(예정일 포함)를 돌려주므로, 실제로 있었던 날짜만 쓰려면 {@link #actualDate()}를 쓴다. */
    default LocalDate date() {
        throw new IllegalStateException("날짜가 아닌 입력입니다.");
    }

    default String code() {
        throw new IllegalStateException("코드가 아닌 입력입니다.");
    }

    /** 실제로 있었던 날짜(생년월일, 출생·혼인신고일). 예정일이면 비어 있다. */
    default Optional<LocalDate> actualDate() {
        return Optional.empty();
    }

    /** 아직 일어나지 않은 예정 사건(출산·혼인 예정)인지. */
    default boolean upcoming() {
        return false;
    }

    /** 실제 사건이라고 입력했는데 그 날짜가 기준일보다 뒤인지. */
    default boolean futureEventOn(LocalDate reference) {
        return false;
    }

    /** 여부. */
    record Flag(boolean value) implements FieldValue {
        @Override
        public Object raw() {
            return value;
        }
    }

    /** 금액·인원·개월 수. */
    record Number(long value) implements FieldValue {
        @Override
        public Object raw() {
            return value;
        }

        @Override
        public long number() {
            return value;
        }
    }

    /** 날짜(생년월일, 계약 종료일). */
    record Day(LocalDate value) implements FieldValue {
        @Override
        public Object raw() {
            return value;
        }

        @Override
        public LocalDate date() {
            return value;
        }

        @Override
        public Optional<LocalDate> actualDate() {
            return Optional.of(value);
        }
    }

    /** 정해진 코드(지역 코드, 가족 형태). */
    record Code(String value) implements FieldValue {
        @Override
        public Object raw() {
            return value;
        }

        @Override
        public String code() {
            return value;
        }
    }
}
