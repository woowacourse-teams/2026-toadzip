import { describe, expect, it } from 'vitest'
import {
  LATER,
  emptyDraft,
  firstQuestions,
  fromProfile,
  isAnswered,
  laterQuestions,
  livesAlone,
  missingFields,
  questionOf,
  questionOrder,
  questionRange,
  setAnswer,
  toProfile,
  todayInSeoul,
  validateDate,
  type ConditionDraft,
} from './conditionDraft'

const TODAY = '2026-11-06'
const base: ConditionDraft = {
  ...emptyDraft(),
  answers: {
    BIRTH_DATE: '1996-03-02',
    RESIDENCE_REGION: '11140',
    CURRENT_REGION_RESIDENCE_MONTHS: 24,
    CURRENT_LEASE_END_DATE: '2027-05-01',
    IS_UNIVERSITY_STUDENT: false,
    IS_JOB_SEEKER: false,
    APPLICANT_OWNS_HOUSE: false,
    APPLICANT_OWNS_CAR: false,
    APPLICANT_ASSETS: 30_000_000,
    APPLICANT_MONTHLY_INCOME: 2_300_000,
    FAMILY_TYPE: 'UNMARRIED',
    IS_HOUSEHOLD_SEPARATED: true,
    REGISTERED_FAMILY_COUNT: 1,
  },
  familyDetails: 'SKIPPED',
}
const couple = setAnswer(base, 'FAMILY_TYPE', 'COUPLE_OR_ENGAGED')

describe('first questions', () => {
  it('asks an unmarried applicant only what most announcements compare', () => {
    expect(firstQuestions(base, TODAY)).toEqual({
      1: ['BIRTH_DATE', 'RESIDENCE_REGION', 'IS_UNIVERSITY_STUDENT'],
      2: ['FAMILY_TYPE', 'REGISTERED_FAMILY_COUNT'],
      3: ['FAMILY_OWNS_HOUSE', 'FAMILY_OWNS_CAR', 'HOUSEHOLD_MONTHLY_INCOME', 'FAMILY_TOTAL_ASSETS'],
    })
  })

  it('adds the marriage, children and second income of a couple', () => {
    expect(firstQuestions(couple, TODAY)[2]).toEqual(['FAMILY_TYPE', 'MARRIAGE_EVENT', 'CHILDREN_COUNT_INCLUDING_FETUS', 'REGISTERED_FAMILY_COUNT'])
    expect(firstQuestions(couple, TODAY)[3]).toContain('IS_DUAL_INCOME')
    expect(firstQuestions(setAnswer(couple, 'HAS_CHILDREN_OR_PREGNANCY', true), TODAY)[2]).toContain('YOUNGEST_CHILD')
    expect(firstQuestions(setAnswer(base, 'FAMILY_TYPE', 'SINGLE_PARENT'), TODAY)[2]).toEqual(['FAMILY_TYPE', 'CHILDREN_COUNT_INCLUDING_FETUS', 'YOUNGEST_CHILD', 'REGISTERED_FAMILY_COUNT'])
  })

  it('leaves marriage and children for later when a couple is 65 or older', () => {
    const senior = setAnswer(couple, 'BIRTH_DATE', '1961-11-06')
    expect(firstQuestions(senior, TODAY)[2]).toEqual(['FAMILY_TYPE', 'REGISTERED_FAMILY_COUNT'])
    expect(laterQuestions(senior, TODAY)).toEqual(expect.arrayContaining(['MARRIAGE_EVENT', 'CHILDREN_COUNT_INCLUDING_FETUS']))
    expect(firstQuestions(setAnswer(couple, 'BIRTH_DATE', '1961-11-07'), TODAY)[2]).toContain('MARRIAGE_EVENT')
  })

  it('asks the car value only when the family owns a car', () => {
    expect(questionOrder(base, TODAY)).not.toContain('FAMILY_CAR_VALUE')
    expect(questionOrder(setAnswer(base, 'FAMILY_OWNS_CAR', true), TODAY)).toContain('FAMILY_CAR_VALUE')
  })

  it('narrows the range of question counts as the family type, children and car are answered', () => {
    expect(questionRange(emptyDraft(), TODAY)).toEqual([9, 14])
    expect(questionRange(setAnswer(emptyDraft(), 'BIRTH_DATE', '1958-05-20'), TODAY)).toEqual([9, 12])
    expect(questionRange(base, TODAY)).toEqual([9, 10])
    expect(questionRange(couple, TODAY)).toEqual([12, 14])
    const longest = setAnswer(setAnswer(couple, 'HAS_CHILDREN_OR_PREGNANCY', true), 'FAMILY_OWNS_CAR', true)
    expect(questionRange(longest, TODAY)).toEqual([14, 14])
    expect(questionOrder(longest, TODAY)).toHaveLength(14)
  })
})

describe('later questions', () => {
  it('keeps the applicant amounts for later unless the applicant lives alone', () => {
    expect(livesAlone(base)).toBe(true)
    expect(questionOf('APPLICANT_ASSETS', base)).toBe('FAMILY_TOTAL_ASSETS')
    expect(laterQuestions(base, TODAY)).toEqual(['CURRENT_REGION_RESIDENCE_MONTHS', 'CURRENT_LEASE_END_DATE', 'IS_HOUSEHOLD_SEPARATED'])
    const withParents = setAnswer(base, 'REGISTERED_FAMILY_COUNT', 3)
    expect(questionOf('APPLICANT_ASSETS', withParents)).toBe('APPLICANT_ASSETS')
    expect(laterQuestions(withParents, TODAY)).toEqual(['CURRENT_REGION_RESIDENCE_MONTHS', 'CURRENT_LEASE_END_DATE', 'APPLICANT_ASSETS', 'APPLICANT_MONTHLY_INCOME', 'IS_HOUSEHOLD_SEPARATED'])
  })

  it('offers the parents income only for a separated student with no income', () => {
    expect(laterQuestions(base, TODAY)).not.toContain('PARENTS_MONTHLY_INCOME')
    const student = setAnswer(setAnswer(base, 'IS_UNIVERSITY_STUDENT', true), 'APPLICANT_MONTHLY_INCOME', 0)
    expect(laterQuestions(student, TODAY)).toContain('PARENTS_MONTHLY_INCOME')
  })
})

describe('answers', () => {
  it('does not assume family or child counts when only family type is selected', () => {
    const single = setAnswer(emptyDraft(), 'FAMILY_TYPE', 'UNMARRIED')
    expect(single.answers.REGISTERED_FAMILY_COUNT).toBeUndefined()
    const parent = setAnswer(emptyDraft(), 'FAMILY_TYPE', 'SINGLE_PARENT')
    expect(parent.answers.REGISTERED_FAMILY_COUNT).toBeUndefined()
    expect(parent.answers.CHILDREN_COUNT_INCLUDING_FETUS).toBeUndefined()
  })

  it('locks family ownership to true when the applicant owns a house or a car', () => {
    const owner = { ...setAnswer(base, 'APPLICANT_OWNS_HOUSE', true), familyDetails: 'PROVIDED' as const }
    const tidy = setAnswer(owner, 'APPLICANT_OWNS_CAR', true)
    expect(tidy.answers.FAMILY_OWNS_HOUSE).toBe(true)
    expect(tidy.answers.FAMILY_OWNS_CAR).toBe(true)
  })

  it('counts later answers as answered and a date event without a date as unanswered', () => {
    expect(isAnswered('CURRENT_LEASE_END_DATE', setAnswer(base, 'CURRENT_LEASE_END_DATE', LATER))).toBe(true)
    expect(isAnswered('MARRIAGE_EVENT', setAnswer(couple, 'MARRIAGE_EVENT', { kind: 'PLANNED', date: '' }))).toBe(false)
  })
})

describe('toProfile', () => {
  it('preserves household income, family count and optional family values without a family-type answer', () => {
    const draft: ConditionDraft = { ...emptyDraft(), familyDetails: 'PROVIDED', answers: {
      HOUSEHOLD_MONTHLY_INCOME: 3000000, REGISTERED_FAMILY_COUNT: 2, FAMILY_TOTAL_ASSETS: 100000000,
    } }
    const result = toProfile(draft)
    expect(result.familyDetailsState).toBe('PROVIDED')
    expect(result.facts.HOUSEHOLD_MONTHLY_INCOME).toEqual({ state: 'PROVIDED', value: 3000000 })
    expect(result.facts.REGISTERED_FAMILY_COUNT).toEqual({ state: 'PROVIDED', value: 2 })
    expect(result.facts.FAMILY_TOTAL_ASSETS).toEqual({ state: 'PROVIDED', value: 100000000 })
  })

  it('does not turn UNKNOWN family type into a couple flow', () => {
    const draft = fromProfile({ familyDetailsState: 'NOT_STARTED', facts: { FAMILY_TYPE: { state: 'UNKNOWN' } } })
    expect(questionOrder(draft, TODAY)).not.toContain('MARRIAGE_EVENT')
    expect(isAnswered('FAMILY_TYPE', draft)).toBe(false)
  })

  it('clears the previous region duration when the residence region changes', () => {
    const updated = setAnswer(base, 'RESIDENCE_REGION', '48240')
    expect(toProfile(updated).facts.CURRENT_REGION_RESIDENCE_MONTHS?.state).not.toBe('PROVIDED')
    expect(setAnswer(base, 'RESIDENCE_REGION', '11140').answers.CURRENT_REGION_RESIDENCE_MONTHS).toBe(24)
  })

  it('keeps unconfirmed counts missing when an unrelated amount changes', () => {
    const loaded = fromProfile({ familyDetailsState: 'NOT_STARTED', facts: {
      FAMILY_TYPE: { state: 'PROVIDED', value: 'COUPLE_OR_ENGAGED' },
      REGISTERED_FAMILY_COUNT: { state: 'UNKNOWN' }, CHILDREN_COUNT_INCLUDING_FETUS: { state: 'UNKNOWN' },
      HAS_CHILDREN_OR_PREGNANCY: { state: 'PROVIDED', value: true },
    } })
    const saved = toProfile(setAnswer(loaded, 'HOUSEHOLD_MONTHLY_INCOME', 3000000))
    expect(saved.facts.REGISTERED_FAMILY_COUNT?.state).not.toBe('PROVIDED')
    expect(saved.facts.CHILDREN_COUNT_INCLUDING_FETUS?.state).not.toBe('PROVIDED')
  })

  it('preserves supplied dependent facts while their branch answers are unknown', () => {
    const loaded = fromProfile({ familyDetailsState: 'PROVIDED', facts: {
      FAMILY_TYPE: { state: 'PROVIDED', value: 'COUPLE_OR_ENGAGED' },
      APPLICANT_OWNS_CAR: { state: 'UNKNOWN' }, FAMILY_OWNS_CAR: { state: 'UNKNOWN' },
      APPLICANT_CAR_VALUE: { state: 'PROVIDED', value: 20000000 }, FAMILY_CAR_VALUE: { state: 'PROVIDED', value: 20000000 },
      HAS_CHILDREN_OR_PREGNANCY: { state: 'UNKNOWN' }, CHILDREN_COUNT_INCLUDING_FETUS: { state: 'PROVIDED', value: 2 },
      YOUNGEST_CHILD: { state: 'PROVIDED', value: { kind: 'BORN', date: '2020-01-01' } },
    } })
    const saved = toProfile(setAnswer(loaded, 'HOUSEHOLD_MONTHLY_INCOME', 3000000))
    for (const field of ['APPLICANT_CAR_VALUE', 'FAMILY_CAR_VALUE', 'CHILDREN_COUNT_INCLUDING_FETUS', 'YOUNGEST_CHILD'] as const) {
      expect(saved.facts[field]?.state).toBe('PROVIDED')
    }
  })

  it('drops answers of inactive branches from the saved profile', () => {
    const married = setAnswer(couple, 'MARRIAGE_EVENT', { kind: 'REGISTERED', date: '2025-04-01' })
    const switchedToUnmarried = setAnswer(married, 'FAMILY_TYPE', 'UNMARRIED')
    expect(switchedToUnmarried.answers.MARRIAGE_EVENT).toBeDefined()
    expect(toProfile(switchedToUnmarried).facts.MARRIAGE_EVENT).toBeUndefined()
  })

  it('stores NOT_APPLICABLE for car value without a car and for children fields without children', () => {
    const childless = setAnswer(couple, 'HAS_CHILDREN_OR_PREGNANCY', false)
    const facts = toProfile({ ...childless, familyDetails: 'PROVIDED', answers: { ...childless.answers, FAMILY_OWNS_CAR: false } }).facts
    expect(facts.APPLICANT_CAR_VALUE).toEqual({ state: 'NOT_APPLICABLE' })
    expect(facts.FAMILY_CAR_VALUE).toEqual({ state: 'NOT_APPLICABLE' })
    expect(facts.CHILDREN_COUNT_INCLUDING_FETUS).toEqual({ state: 'NOT_APPLICABLE' })
    expect(facts.YOUNGEST_CHILD).toEqual({ state: 'NOT_APPLICABLE' })
  })

  it('stores HAS_CHILDREN_OR_PREGNANCY true for a single parent', () => {
    expect(toProfile(setAnswer(base, 'FAMILY_TYPE', 'SINGLE_PARENT')).facts.HAS_CHILDREN_OR_PREGNANCY).toEqual({ state: 'PROVIDED', value: true })
  })

  it('stores later answers as UNKNOWN and omits family facts when family details are skipped', () => {
    const later = setAnswer(base, 'APPLICANT_ASSETS', LATER)
    const profile = toProfile({ ...later, answers: { ...later.answers, FAMILY_OWNS_HOUSE: false } })
    expect(profile.facts.APPLICANT_ASSETS).toEqual({ state: 'UNKNOWN' })
    expect(profile.facts.FAMILY_OWNS_HOUSE).toBeUndefined()
    expect(profile.familyDetailsState).toBe('SKIPPED')
  })

  it('round-trips a stored profile and asks the car value again once a car appears', () => {
    const back = fromProfile(toProfile(setAnswer(base, 'APPLICANT_ASSETS', LATER)))
    expect(back.answers).toEqual({ ...base.answers, APPLICANT_ASSETS: LATER })
    expect(back.familyDetails).toBe('SKIPPED')
    expect(back.provinceCode).toBe('11')
    const childless = fromProfile(toProfile(setAnswer(couple, 'HAS_CHILDREN_OR_PREGNANCY', false)))
    expect(isAnswered('YOUNGEST_CHILD', setAnswer(childless, 'HAS_CHILDREN_OR_PREGNANCY', true))).toBe(false)
  })
})

describe('missingFields', () => {
  it('counts first questions without a value and leaves out what only some announcements need', () => {
    const { CURRENT_LEASE_END_DATE: _, ...answers } = base.answers
    expect(missingFields({ ...base, answers }, TODAY)).toEqual(['FAMILY_OWNS_HOUSE', 'FAMILY_OWNS_CAR', 'HOUSEHOLD_MONTHLY_INCOME', 'FAMILY_TOTAL_ASSETS'])
    expect(missingFields(setAnswer(base, 'RESIDENCE_REGION', undefined), TODAY)).toContain('RESIDENCE_REGION')
  })
})

describe('validateDate', () => {
  it('rejects a future actual date and an applicant younger than 19', () => {
    expect(validateDate('BIRTH_DATE', '2010-01-01', null, TODAY)).toBe('만 19세 이상부터 이용할 수 있어요.')
    expect(validateDate('BIRTH_DATE', '2026-02-30', null, TODAY)).toBe('올바른 날짜를 입력해 주세요.')
    expect(validateDate('MARRIAGE_EVENT', '2027-03-01', 'REGISTERED', TODAY)).toBe('미래 날짜는 입력할 수 없어요.')
    expect(validateDate('MARRIAGE_EVENT', '2027-03-01', 'PLANNED', TODAY)).toBeNull()
  })

  it('rejects a planned event that has already passed', () => {
    expect(validateDate('MARRIAGE_EVENT', '2023-04-01', 'PLANNED', TODAY)).toMatch(/'신고했어요'를 골라/)
    expect(validateDate('YOUNGEST_CHILD', '2020-01-01', 'EXPECTED', TODAY)).toMatch(/'태어났어요'를 골라/)
    expect(validateDate('YOUNGEST_CHILD', TODAY, 'EXPECTED', TODAY)).toBeNull()
  })

  it('reads today in Seoul time', () => {
    expect(todayInSeoul(new Date('2026-11-05T16:00:00Z'))).toBe('2026-11-06')
  })
})
