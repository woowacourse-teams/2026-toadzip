package com.toadzip.backend.housing.repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

import com.toadzip.backend.housing.query.domain.ComplexSort;

public record ComplexSummaryCursor(
        ComplexSort sort,
        SortValue primaryValue,
        long complexId
) {
    public sealed interface SortValue permits DateValue, DecimalValue, RecruitingDateValue {

        Object jdbcValue();

        String encodedValue();
    }

    public record DateValue(LocalDate value) implements SortValue {
        public DateValue {
            Objects.requireNonNull(value);
        }

        @Override
        public Object jdbcValue() {
            return value;
        }

        @Override
        public String encodedValue() {
            return value.toString();
        }
    }

    /** 모집 중인지와 대표 공고일을 "1:2026-08-27"처럼 한 값으로 묶는다. 글자 순서가 곧 정렬 순서다. */
    public record RecruitingDateValue(boolean recruiting, LocalDate postedDate) implements SortValue {
        public RecruitingDateValue {
            Objects.requireNonNull(postedDate);
        }

        @Override
        public Object jdbcValue() {
            return encodedValue();
        }

        @Override
        public String encodedValue() {
            if (recruiting) {
                return "1:" + postedDate;
            }
            return "0:" + postedDate;
        }
    }

    public record DecimalValue(BigDecimal value) implements SortValue {
        public DecimalValue {
            Objects.requireNonNull(value);
        }

        @Override
        public Object jdbcValue() {
            return value;
        }

        @Override
        public String encodedValue() {
            return value.toPlainString();
        }
    }
}
