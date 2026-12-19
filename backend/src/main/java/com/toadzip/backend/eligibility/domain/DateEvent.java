package com.toadzip.backend.eligibility.domain;

import com.toadzip.backend.eligibility.exception.InvalidEligibilityException;

import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** 날짜 사건(막내 출생·출산 예정, 혼인신고·혼인 예정). 출생·신고는 실제로 있었던 날짜이고 예정은 아직 일어나지 않았다. */
public record DateEvent(String kind, LocalDate date) implements FieldValue {
    public DateEvent {
        if (kind == null || date == null) {
            throw new InvalidEligibilityException("날짜 종류와 날짜가 필요합니다.");
        }
    }

    public static DateEvent from(Object value) {
        if (value instanceof DateEvent event) {
            return event;
        }
        if (value instanceof Map<?, ?> fields && fields.keySet().equals(Set.of("kind", "date"))) {
            if (fields.get("kind") instanceof String kind
                    && fields.get("date") instanceof String date) {
                return new DateEvent(kind, LocalDate.parse(date));
            }
        }
        throw new InvalidEligibilityException("날짜 사건의 형식이 올바르지 않습니다.");
    }

    public boolean actual() {
        return Set.of("REGISTERED", "BORN").contains(kind);
    }

    @Override
    public Object raw() {
        return this;
    }

    @Override
    public Optional<LocalDate> actualDate() {
        if (actual()) {
            return Optional.of(date);
        }
        return Optional.empty();
    }

    @Override
    public boolean upcoming() {
        return !actual();
    }

    @Override
    public boolean futureEventOn(LocalDate reference) {
        return actual() && date.isAfter(reference);
    }
}
