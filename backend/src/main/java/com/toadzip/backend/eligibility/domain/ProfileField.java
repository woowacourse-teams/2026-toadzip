package com.toadzip.backend.eligibility.domain;

import com.toadzip.backend.eligibility.exception.InvalidEligibilityException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Period;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.Set;

/**
 * Closed current input contract. Uncollected qualifications cannot be expressed as fields.
 * 항목마다 값의 꼴과 묻는 흐름, 그리고 항목별 예외(여부 질문이 '없음'이면 거기 딸린 항목은 해당 없음, 묻지 않았을 때 아는 값, 생년월일 범위)를 안다.
 */
public enum ProfileField {
    BIRTH_DATE(Type.DATE, Flow.ALWAYS, "생년월일", "DATE") {
        @Override
        void validate(FieldValue value, LocalDate today) {
            LocalDate birth = value.date();
            if (birth.isAfter(today)) {
                throw new InvalidEligibilityException("실제 생년월일은 미래일 수 없습니다.");
            }
            if (Period.between(birth, today).getYears() < 19) {
                throw new InvalidEligibilityException("이 입력 기능은 만 19세 이상을 대상으로 합니다.");
            }
        }
    },
    RESIDENCE_REGION(Type.REGION, Flow.ALWAYS, "거주지역", "REGION_CODE"),
    CURRENT_REGION_RESIDENCE_MONTHS(Type.MONTHS, Flow.ALWAYS, "현재 지역 거주기간", "MONTHS"),
    /** 집이 없을 수도 있어 언제나 해당 없음을 받는다. */
    CURRENT_LEASE_END_DATE(Type.DATE, Flow.ALWAYS, "현재 거주 집 계약 종료일", "DATE") {
        @Override
        public boolean allowsNotApplicable(EligibilityProfile profile) {
            return true;
        }
    },
    IS_UNIVERSITY_STUDENT(Type.BOOLEAN, Flow.ALWAYS, "대학생 여부", "BOOLEAN"),
    IS_JOB_SEEKER(Type.BOOLEAN, Flow.ALWAYS, "취업준비생 여부", "BOOLEAN"),
    APPLICANT_OWNS_HOUSE(Type.BOOLEAN, Flow.ALWAYS, "본인 주택 소유 여부", "BOOLEAN"),
    APPLICANT_OWNS_CAR(Type.BOOLEAN, Flow.ALWAYS, "본인 자동차 소유 여부", "BOOLEAN"),
    APPLICANT_CAR_VALUE(Type.MONEY, Flow.ALWAYS, "본인 차량 가격", "KRW", APPLICANT_OWNS_CAR,
            "자동차 없음과 차량 가격이 일치하지 않습니다."),
    APPLICANT_ASSETS(Type.MONEY, Flow.ALWAYS, "본인 자산", "KRW"),
    APPLICANT_MONTHLY_INCOME(Type.MONEY, Flow.ALWAYS, "본인 세전 월평균소득", "KRW_PER_MONTH"),
    FAMILY_TYPE(Type.FAMILY_TYPE, Flow.ALWAYS, "가족 형태", "CODE"),
    /** 본인을 포함하므로 1명 이상이다. 부부는 등본이 다른 배우자도 넣는다(1명으로 답한 부부는 EligibilityProfile이 모르는 값으로 읽는다). */
    REGISTERED_FAMILY_COUNT(Type.COUNT, Flow.ALWAYS, "본인 포함 가족 수", "PEOPLE") {
        @Override
        long minimum() {
            return 1;
        }
    },
    HOUSEHOLD_MONTHLY_INCOME(Type.MONEY, Flow.ALWAYS, "세대 합산 세전 월평균소득", "KRW_PER_MONTH"),
    IS_HOUSEHOLD_SEPARATED(Type.BOOLEAN, Flow.UNMARRIED, "세대분리 여부", "BOOLEAN"),
    HAS_CHILDREN_OR_PREGNANCY(Type.BOOLEAN, Flow.WITH_FAMILY, "자녀 또는 임신 여부", "BOOLEAN"),
    /** 자녀가 없으면 0명이다. */
    CHILDREN_COUNT_INCLUDING_FETUS(Type.COUNT, Flow.WITH_FAMILY, "태아 포함 자녀 수", "PEOPLE",
            HAS_CHILDREN_OR_PREGNANCY, "자녀 없음과 자녀 수가 일치하지 않습니다.") {
        @Override
        public Optional<FieldValue> absentValue() {
            return Optional.of(new FieldValue.Number(0));
        }
    },
    YOUNGEST_CHILD(Type.CHILD_DATE, Flow.WITH_FAMILY, "막내 생년월일 또는 출산예정일", "DATE_EVENT",
            HAS_CHILDREN_OR_PREGNANCY, "자녀 없음이면 막내 정보를 입력할 수 없습니다."),
    MARRIAGE_EVENT(Type.MARRIAGE_DATE, Flow.COUPLE, "혼인신고일 또는 예정일", "DATE_EVENT"),
    IS_DUAL_INCOME(Type.BOOLEAN, Flow.COUPLE, "맞벌이 여부", "BOOLEAN"),
    FAMILY_OWNS_HOUSE(Type.BOOLEAN, Flow.OPTIONAL_FAMILY, "본인 포함 가족 주택 소유 여부", "BOOLEAN"),
    FAMILY_OWNS_CAR(Type.BOOLEAN, Flow.OPTIONAL_FAMILY, "본인 포함 가족 자동차 소유 여부", "BOOLEAN"),
    FAMILY_CAR_VALUE(Type.MONEY, Flow.OPTIONAL_FAMILY, "가족 차량 중 최고 가액", "KRW", FAMILY_OWNS_CAR,
            "자동차 없음과 차량 가격이 일치하지 않습니다."),
    FAMILY_TOTAL_ASSETS(Type.MONEY, Flow.OPTIONAL_FAMILY, "본인 포함 가족 총자산", "KRW"),
    PARENTS_MONTHLY_INCOME(Type.MONEY, Flow.PARENTS_EXCEPTION, "부모님 소득 합계", "KRW_PER_MONTH");

    private final Type type;
    private final Flow flow;
    private final String label;
    private final String unit;
    private final ProfileField presence;
    private final String absenceMismatch;

    ProfileField(Type type, Flow flow, String label, String unit) {
        this(type, flow, label, unit, null, null);
    }

    ProfileField(Type type, Flow flow, String label, String unit, ProfileField presence, String absenceMismatch) {
        this.type = type;
        this.flow = flow;
        this.label = label;
        this.unit = unit;
        this.presence = presence;
        this.absenceMismatch = absenceMismatch;
    }

    public Type type() {
        return type;
    }

    public Flow flow() {
        return flow;
    }

    public String label() {
        return label;
    }

    public String unit() {
        return unit;
    }

    public boolean optional() {
        return flow == Flow.OPTIONAL_FAMILY;
    }

    /** 입력 화면이 항목 옆에 보이는 안내 문구. 값의 범위와, 입력값이 공고의 법정 요건과 다를 수 있는 점을 알린다. */
    public String note() {
        return switch (this) {
            case CURRENT_REGION_RESIDENCE_MONTHS ->
                    "현재 거주지역 코드 범위에서 계속 거주한 완료 개월 수(0~1800)입니다. 현재 집 거주기간과 다릅니다.";
            case CURRENT_LEASE_END_DATE ->
                    "현재 거주 집의 계약 종료일입니다. 미래 날짜도 허용합니다. 종료일이 없는 거주는 NOT_APPLICABLE, 모르면 UNKNOWN입니다.";
            case REGISTERED_FAMILY_COUNT -> "본인과 등본에 함께 있는 가족의 수이며 태아는 제외합니다. 부부는 등본이 다른 배우자도 넣습니다.";
            case HOUSEHOLD_MONTHLY_INCOME -> "세대 합산 세전 월평균소득입니다. 선택 가족정보를 생략해도 유지됩니다.";
            case FAMILY_TOTAL_ASSETS, FAMILY_OWNS_HOUSE, FAMILY_OWNS_CAR ->
                    "본인을 포함한 가족 전체 값입니다. 공고의 법정 세대 범위와 같은지 직접 확인해 주세요.";
            case APPLICANT_CAR_VALUE, FAMILY_CAR_VALUE ->
                    "해당 범위의 차량 중 최고 가액입니다. 자동차 없음이면 NOT_APPLICABLE로 입력하며 예외 차량은 원문을 확인합니다.";
            case FAMILY_TYPE -> "한부모라는 답은 법정 지원대상 한부모가족 자격을 뜻하지 않습니다.";
            case YOUNGEST_CHILD, MARRIAGE_EVENT -> "예정일이 지나도 실제 출생일이나 혼인신고일로 바꾸지 않습니다.";
            default -> "미수집 법정 요건은 이 입력에서 추정하지 않습니다.";
        };
    }

    /** 입력한 원시값(JSON 값이나 그 꼴의 자바 값)을 이 항목의 값으로 읽는다. 꼴이나 범위가 맞지 않으면 받지 않는다. */
    public FieldValue read(Object raw) {
        try {
            return type.read(this, raw);
        } catch (DateTimeParseException | ArithmeticException | NumberFormatException exception) {
            throw new InvalidEligibilityException(this + ": 값의 형식이나 범위가 올바르지 않습니다.");
        }
    }

    /** 이 항목이 딸린 여부 질문(차량 가격은 차량 보유, 자녀 수·막내는 자녀 여부). 그 질문이 '없음'이면 이 항목은 해당 없음이다. 딸린 질문이 없으면 null이다. */
    public ProfileField presence() {
        return presence;
    }

    /**
     * 이 항목이 딸린 여부 질문에 '없음'이라고 답했는데 이 항목에 값을 입력했으면 받지 않는다. 묻지 않았어도 아는 값(자녀 수 0명)은 받는다.
     */
    void validateAbsence(EligibilityProfile profile) {
        InputValue input = profile.value(this);
        if (!profile.absent(this) || !input.hasValue()) {
            return;
        }
        if (absentValue().filter(input.value()::equals).isEmpty()) {
            throw new InvalidEligibilityException(absenceMismatch);
        }
    }

    /** 해당 없음으로 저장할 수 있는지. 이 항목이 딸린 여부 질문이 '없음'일 때만 받는다. */
    public boolean allowsNotApplicable(EligibilityProfile profile) {
        return presence != null && profile.provided(presence, false);
    }

    /** 묻지 않았어도 아는 값. 가족 형태 때문에 묻지 않은 여부는 '아니요', 자녀 수는 0명이다. */
    public Optional<FieldValue> absentValue() {
        if (type == Type.BOOLEAN) {
            return Optional.of(new FieldValue.Flag(false));
        }
        return Optional.empty();
    }

    /** 입력 흐름이 받은 값의 항목별 범위(생년월일). 날짜 사건은 실제 날짜가 미래일 수 없다. */
    void validate(FieldValue value, LocalDate today) {
        if (value.futureEventOn(today)) {
            throw new InvalidEligibilityException("실제 신고일과 생년월일은 미래일 수 없습니다.");
        }
    }

    /** 수 항목의 가장 작은 값. */
    long minimum() {
        return 0;
    }

    public enum Type {
        BOOLEAN {
            @Override
            FieldValue read(ProfileField field, Object raw) {
                return new FieldValue.Flag(typed(raw, Boolean.class));
            }
        },
        DATE {
            @Override
            FieldValue read(ProfileField field, Object raw) {
                if (raw instanceof LocalDate date) {
                    return new FieldValue.Day(date);
                }
                return new FieldValue.Day(LocalDate.parse(typed(raw, String.class)));
            }
        },
        REGION {
            @Override
            FieldValue read(ProfileField field, Object raw) {
                String code = typed(raw, String.class);
                if (!code.matches("([0-9]{2}|[0-9]{5}|[0-9]{10})")) {
                    throw new InvalidEligibilityException("지역 코드 형식이 올바르지 않습니다.");
                }
                return new FieldValue.Code(code);
            }
        },
        MONEY {
            @Override
            FieldValue read(ProfileField field, Object raw) {
                return new FieldValue.Number(number(field, raw));
            }
        },
        COUNT {
            @Override
            FieldValue read(ProfileField field, Object raw) {
                long count = number(field, raw);
                if (count > 100) {
                    throw new InvalidEligibilityException("인원수가 허용 범위를 벗어났습니다.");
                }
                return new FieldValue.Number(count);
            }
        },
        MONTHS {
            @Override
            FieldValue read(ProfileField field, Object raw) {
                long months = number(field, raw);
                if (months > 1800) {
                    throw new InvalidEligibilityException("거주기간은 0~1800의 완료 개월 수로 입력해 주세요.");
                }
                return new FieldValue.Number(months);
            }
        },
        FAMILY_TYPE {
            @Override
            FieldValue read(ProfileField field, Object raw) {
                String code = typed(raw, String.class);
                if (!Set.of("UNMARRIED", "SINGLE_PARENT", "COUPLE_OR_ENGAGED").contains(code)) {
                    throw new InvalidEligibilityException("알 수 없는 가족 형태입니다.");
                }
                return new FieldValue.Code(code);
            }
        },
        CHILD_DATE {
            @Override
            FieldValue read(ProfileField field, Object raw) {
                return event(raw, Set.of("BORN", "EXPECTED"));
            }
        },
        MARRIAGE_DATE {
            @Override
            FieldValue read(ProfileField field, Object raw) {
                return event(raw, Set.of("REGISTERED", "PLANNED"));
            }
        };

        abstract FieldValue read(ProfileField field, Object raw);

        private static <T> T typed(Object raw, Class<T> type) {
            if (!type.isInstance(raw)) {
                throw new InvalidEligibilityException("입력 값의 타입이 올바르지 않습니다.");
            }
            return type.cast(raw);
        }

        private static long number(ProfileField field, Object raw) {
            Number number = typed(raw, Number.class);
            long result = new BigDecimal(number.toString()).longValueExact();
            if (result < field.minimum()) {
                throw new InvalidEligibilityException(field + ": 음수 또는 허용되지 않는 인원수입니다.");
            }
            return result;
        }

        private static DateEvent event(Object raw, Set<String> kinds) {
            DateEvent event = DateEvent.from(raw);
            if (!kinds.contains(event.kind())) {
                throw new InvalidEligibilityException("날짜 종류가 항목과 다릅니다.");
            }
            return event;
        }
    }

    public enum Flow {
        ALWAYS(false),
        UNMARRIED(false),
        WITH_FAMILY(true),
        COUPLE(true),
        OPTIONAL_FAMILY(false),
        PARENTS_EXCEPTION(false);

        private final boolean impliesAbsence;

        Flow(boolean impliesAbsence) {
            this.impliesAbsence = impliesAbsence;
        }

        /** 가족 형태 때문에 묻지 않았으면 없다고 볼 수 있는 흐름. 미혼은 자녀·임신이 없고, 부부가 아니면 혼인·맞벌이가 없다. */
        public boolean impliesAbsence() {
            return impliesAbsence;
        }
    }
}
