package com.toadzip.backend.eligibility.domain;

import com.toadzip.backend.eligibility.exception.InvalidEligibilityException;

/** 항목 하나의 입력 상태와, 값을 입력했을 때의 값. 값은 항목의 꼴로 읽은 값이다({@link ProfileField#read}). */
public record InputValue(ValueState state, FieldValue value) {
    public InputValue {
        if (state == null || (state == ValueState.PROVIDED) != (value != null)) {
            throw new InvalidEligibilityException("입력 값과 상태가 일치하지 않습니다.");
        }
    }

    public static InputValue unknown() {
        return new InputValue(ValueState.UNKNOWN, null);
    }

    public static InputValue provided(FieldValue value) {
        return new InputValue(ValueState.PROVIDED, value);
    }

    /** 항목에 원시값(JSON 값이나 그 꼴의 자바 값)을 입력했다. */
    public static InputValue provided(ProfileField field, Object raw) {
        return read(field, ValueState.PROVIDED, raw);
    }

    public static InputValue notApplicable() {
        return new InputValue(ValueState.NOT_APPLICABLE, null);
    }

    /** JSON에서 읽은 상태와 원시값을 항목의 입력으로 읽는다. 값은 값을 입력한 상태에만 있어야 한다. */
    public static InputValue read(ProfileField field, ValueState state, Object raw) {
        if (state == null || (state == ValueState.PROVIDED) != (raw != null)) {
            throw new InvalidEligibilityException("입력 값과 상태가 일치하지 않습니다.");
        }
        if (state == ValueState.PROVIDED) {
            return provided(field.read(raw));
        }
        return new InputValue(state, null);
    }

    /** 항목의 꼴로 다시 읽은 입력. 다른 항목의 꼴로 만든 값이면 받지 않는다. */
    InputValue normalize(ProfileField field) {
        if (state != ValueState.PROVIDED) {
            return this;
        }
        return provided(field.read(value.raw()));
    }

    /** 값을 입력했는지. */
    public boolean hasValue() {
        return state == ValueState.PROVIDED;
    }
}
