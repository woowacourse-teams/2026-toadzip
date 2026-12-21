package com.toadzip.backend.eligibility.domain;

import com.toadzip.backend.eligibility.domain.ProfileRule.FieldRule;

import java.time.LocalDate;
import java.util.Map;
import java.util.Set;

/**
 * 판정 조건을 회원 입력 하나로 읽는 판정 문맥(기준일, 회원 입력, 소득 기준표, 지역)이다. 입력 상태(묻지 않음·기다림·해당 없음·모름)는
 * 여기서 가르고, 입력한 값의 비교는 조건 종류가 한다({@link FieldRule#compare}).
 */
public final class ProfileRuleEvaluator {
    private final LocalDate referenceDate;
    private final EligibilityProfile profile;
    private final Map<Long, IncomeStandard> standards;
    private final RegionMembership regions;

    public ProfileRuleEvaluator(
            LocalDate referenceDate,
            EligibilityProfile profile,
            Map<Long, IncomeStandard> standards,
            RegionMembership regions) {
        this.referenceDate = referenceDate;
        this.profile = profile;
        this.standards = Map.copyOf(standards);
        this.regions = regions;
    }

    public RuleReading evaluate(ProfileRule rule) {
        return rule.read(this);
    }

    /** 입력 항목 하나를 비교하는 조건을 입력 상태에 따라 읽는다. */
    RuleReading compare(FieldRule rule) {
        var access = profile.access(rule.field());
        if (access.state() == EligibilityProfile.AccessState.NOT_COLLECTED) {
            return knownFromFamilyType(rule);
        }
        if (access.state() == EligibilityProfile.AccessState.WAITING) {
            return RuleReading.missing(access.dependencies());
        }
        InputValue input = profile.value(rule.field());
        if (profile.absent(rule.field()) && rule.readAbsent().isPresent()) {
            return rule.readAbsent().get();
        }
        if (input.state() == ValueState.NOT_APPLICABLE && profile.absent(rule.field())
                && rule.field().absentValue().isPresent()) {
            return rule.compare(rule.field().absentValue().get(), this);
        }
        if (input.state() == ValueState.NOT_APPLICABLE) {
            return RuleReading.matched(false, Map.of("field", rule.field(), "inputState", input.state()));
        }
        if (!input.hasValue()) {
            return RuleReading.missing(Set.of(rule.field()));
        }
        return rule.compare(input.value(), this);
    }

    /**
     * 가족 형태 때문에 묻지 않은 값. 미혼이면 자녀·임신이 없고 부부가 아니면 혼인·맞벌이가 없다고 보고 비교한다(해당 없는 여부는
     * '아니요', 없는 자녀는 0명). 일반 사용자가 스스로 판단하는 수준이라 직접 확인으로 미루지 않는다. 그 밖의 값(부모 소득 등)은 직접
     * 확인이다.
     */
    private RuleReading knownFromFamilyType(FieldRule rule) {
        if (!rule.field().flow().impliesAbsence()) {
            return RuleReading.manual();
        }
        return rule.field().absentValue()
                .map(value -> rule.compare(value, this))
                .orElseGet(() -> RuleReading.matched(false,
                        Map.of("field", rule.field(), "inputState", ValueState.NOT_APPLICABLE)));
    }

    LocalDate referenceDate() {
        return referenceDate;
    }

    EligibilityProfile profile() {
        return profile;
    }

    RegionMembership regions() {
        return regions;
    }

    /** 공개 내용이 가리키는 소득 기준표. 공개 검증을 거친 내용이면 언제나 있다. */
    IncomeStandard standard(long id) {
        IncomeStandard standard = standards.get(id);
        if (standard == null) {
            throw new IllegalStateException("공개 내용의 소득 기준표가 없습니다.");
        }
        return standard;
    }
}
