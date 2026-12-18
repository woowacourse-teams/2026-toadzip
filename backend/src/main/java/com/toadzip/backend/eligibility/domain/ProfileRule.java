package com.toadzip.backend.eligibility.domain;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Only predicates over the closed current input contract; no selection or special-status rules.
 * 조건 조합이거나 입력 항목 하나를 비교하는 조건이다. 종류마다 그 비교에 쓰는 값만 가진다.
 */
public sealed interface ProfileRule permits ProfileRule.Combination, ProfileRule.FieldRule {

    /** 조건 조합. ALL은 모두, ANY는 하나 이상 충족해야 한다. */
    record Combination(Kind kind, List<ProfileRule> children) implements ProfileRule {
        public Combination {
            Objects.requireNonNull(kind);
            children = EligibilityContent.immutable(children);
        }

        public enum Kind {
            ALL,
            ANY
        }
    }

    /** 입력 항목 하나를 비교하는 조건. */
    sealed interface FieldRule extends ProfileRule permits Equals, Range, RegionIn, MoneyCeiling, IncomeCeiling {
        ProfileField field();
    }

    /** 입력값이 기준값과 같아야 한다. */
    record Equals(ProfileField field, String expected) implements FieldRule {
        public Equals {
            Objects.requireNonNull(field);
            Objects.requireNonNull(expected);
        }
    }

    /** 입력값에서 구한 수가 하한과 상한 사이(양 끝 포함)여야 한다. 무엇을 세는지는 종류가 정한다. */
    record Range(Kind kind, ProfileField field, long minimum, long maximum) implements FieldRule {
        public Range {
            Objects.requireNonNull(kind);
            Objects.requireNonNull(field);
        }

        public enum Kind {
            /** 기준일의 만 나이. */
            AGE,
            /** 입력한 수 그대로(인원, 거주 개월 수). */
            NUMBER,
            /** 기준일부터 입력한 날짜까지의 일수. 지난 날짜는 음수다. */
            DAYS_FROM_REFERENCE,
            /** 입력한 날짜부터 기준일까지 지난 개월 수. */
            MONTHS_SINCE
        }
    }

    /** 거주지역이 기준 지역 중 하나에 속해야 한다. */
    record RegionIn(ProfileField field, List<String> regions) implements FieldRule {
        public RegionIn {
            Objects.requireNonNull(field);
            regions = EligibilityContent.immutable(regions);
        }
    }

    /** 금액이 고정 상한 이하여야 한다. */
    record MoneyCeiling(ProfileField field, long maximum) implements FieldRule {
        public MoneyCeiling {
            Objects.requireNonNull(field);
        }
    }

    /** 소득이 소득 기준표에서 구한 상한 이하여야 한다. */
    record IncomeCeiling(ProfileField field, IncomeLimit limit) implements FieldRule {
        public IncomeCeiling {
            Objects.requireNonNull(field);
            Objects.requireNonNull(limit);
        }
    }

    record IncomeLimit(
            long standardTableId,
            int percent,
            Map<Long, Integer> sizeExtraPercent,
            ProfileField familyCountField,
            Long fixedFamilyCount) {
        public IncomeLimit {
            if (sizeExtraPercent == null) {
                sizeExtraPercent = Map.of();
            }
            sizeExtraPercent = Map.copyOf(sizeExtraPercent);
        }
    }
}
