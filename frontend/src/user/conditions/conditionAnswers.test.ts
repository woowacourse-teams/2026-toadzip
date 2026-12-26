import { describe, expect, it } from 'vitest'
import { answer, answerChildren, answerOwner, answerSituation, childrenOf, ownerOf, settle, shownAnswer, situationOf } from './conditionAnswers'
import { emptyDraft, isAnswered, setAnswer, toProfile, type ConditionDraft } from './conditionDraft'

const family = (type: string, count: number) => answer(answer(emptyDraft(), 'FAMILY_TYPE', type), 'REGISTERED_FAMILY_COUNT', count)
const alone = family('UNMARRIED', 1)
const withParents = family('UNMARRIED', 3)

describe('one question that decides several items', () => {
  it.each([
    ['none', false, false],
    ['me', true, true],
    ['others', false, true],
  ] as const)('records who owns a house or a car (%s)', (owner, applicant, household) => {
    const draft = answerOwner(answerOwner(withParents, 'FAMILY_OWNS_HOUSE', owner), 'FAMILY_OWNS_CAR', owner)
    expect(draft.answers).toMatchObject({ APPLICANT_OWNS_HOUSE: applicant, FAMILY_OWNS_HOUSE: household, APPLICANT_OWNS_CAR: applicant, FAMILY_OWNS_CAR: household })
    expect(draft.familyDetails).toBe('PROVIDED')
    expect(ownerOf(draft, 'FAMILY_OWNS_HOUSE')).toBe(owner)
  })

  it.each([
    ['student', true, false],
    ['seeker', false, true],
    ['none', false, false],
  ] as const)('records the student and job seeker answers together (%s)', (situation, student, seeker) => {
    const draft = answerSituation(emptyDraft(), situation)
    expect(draft.answers).toMatchObject({ IS_UNIVERSITY_STUDENT: student, IS_JOB_SEEKER: seeker })
    expect(situationOf(draft)).toBe(situation)
  })

  it('records whether a couple has children along with how many', () => {
    const couple = family('COUPLE_OR_ENGAGED', 2)
    expect(toProfile(answerChildren(couple, 0)).facts).toMatchObject({ HAS_CHILDREN_OR_PREGNANCY: { value: false }, CHILDREN_COUNT_INCLUDING_FETUS: { state: 'NOT_APPLICABLE' } })
    expect(toProfile(answerChildren(couple, 2)).facts).toMatchObject({ HAS_CHILDREN_OR_PREGNANCY: { value: true }, CHILDREN_COUNT_INCLUDING_FETUS: { value: 2 } })
    expect(childrenOf(answerChildren(couple, 0))).toBe(0)
  })
})

describe('household amounts', () => {
  it('fills the applicant amounts only when the applicant lives alone', () => {
    expect(answer(alone, 'HOUSEHOLD_MONTHLY_INCOME', 2_300_000).answers).toMatchObject({ HOUSEHOLD_MONTHLY_INCOME: 2_300_000, APPLICANT_MONTHLY_INCOME: 2_300_000 })
    const shared = answer(answer(withParents, 'HOUSEHOLD_MONTHLY_INCOME', 5_000_000), 'FAMILY_TOTAL_ASSETS', 100_000_000)
    expect(shared.answers.APPLICANT_MONTHLY_INCOME).toBeUndefined()
    expect(shared.answers.APPLICANT_ASSETS).toBeUndefined()
  })

  it('asks the household again when living alone changes and keeps the applicant amounts', () => {
    const answered = answerOwner(answer(answer(alone, 'HOUSEHOLD_MONTHLY_INCOME', 2_300_000), 'FAMILY_TOTAL_ASSETS', 30_000_000), 'FAMILY_OWNS_HOUSE', 'none')
    const moved = answer(answered, 'REGISTERED_FAMILY_COUNT', 3)
    for (const field of ['HOUSEHOLD_MONTHLY_INCOME', 'FAMILY_TOTAL_ASSETS', 'FAMILY_OWNS_HOUSE'] as const) expect(moved.answers[field]).toBeUndefined()
    expect(moved.answers).toMatchObject({ APPLICANT_MONTHLY_INCOME: 2_300_000, APPLICANT_ASSETS: 30_000_000 })
    const married = answer(answered, 'FAMILY_TYPE', 'COUPLE_OR_ENGAGED')
    expect(married.answers.HOUSEHOLD_MONTHLY_INCOME).toBeUndefined()
    expect(answer(answered, 'REGISTERED_FAMILY_COUNT', 1).answers.HOUSEHOLD_MONTHLY_INCOME).toBe(2_300_000)
  })

  it('shows what an applicant living alone already saved and fills the household with it', () => {
    const saved: ConditionDraft = { ...setAnswer(setAnswer(alone, 'APPLICANT_ASSETS', 30_000_000), 'APPLICANT_OWNS_HOUSE', false), familyDetails: 'SKIPPED' }
    expect(shownAnswer(saved, 'FAMILY_TOTAL_ASSETS')).toBe(30_000_000)
    expect(ownerOf(saved, 'FAMILY_OWNS_HOUSE')).toBe('none')
    expect(isAnswered('FAMILY_TOTAL_ASSETS', saved)).toBe(false)
    const settled = settle(settle(saved, 'FAMILY_TOTAL_ASSETS'), 'FAMILY_OWNS_HOUSE')
    expect(settled.answers).toMatchObject({ FAMILY_TOTAL_ASSETS: 30_000_000, FAMILY_OWNS_HOUSE: false })
    expect(settled.familyDetails).toBe('PROVIDED')
  })

  it('drops the older car value when my car would cost more than the most expensive family car', () => {
    const owner = answer(answerOwner(withParents, 'FAMILY_OWNS_CAR', 'me'), 'FAMILY_CAR_VALUE', 18_000_000)
    const raised = settle(answer(owner, 'APPLICANT_CAR_VALUE', 20_000_000), 'APPLICANT_CAR_VALUE')
    expect(raised.answers).toMatchObject({ APPLICANT_CAR_VALUE: 20_000_000 })
    expect(raised.answers.FAMILY_CAR_VALUE).toBeUndefined()
    const lowered = settle(answer(settle(answer(owner, 'APPLICANT_CAR_VALUE', 18_000_000), 'APPLICANT_CAR_VALUE'), 'FAMILY_CAR_VALUE', 9_000_000), 'FAMILY_CAR_VALUE')
    expect(lowered.answers.FAMILY_CAR_VALUE).toBe(9_000_000)
    expect(lowered.answers.APPLICANT_CAR_VALUE).toBeUndefined()
  })
})
