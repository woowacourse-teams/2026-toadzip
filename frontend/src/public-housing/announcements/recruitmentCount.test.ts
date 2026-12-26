import { describe, expect, it } from 'vitest'
import type { AnnouncementSupplyTarget } from '../../housing/publicHousing.ts'
import { complexRecruitmentCount, recruitmentCount, recruitsBeyondWaitlist, recruitsOnlyWaitlist } from './recruitmentCount.ts'

const target = (changes: Partial<AnnouncementSupplyTarget>): AnnouncementSupplyTarget => ({
  supplyTargetId: 'id', target: '청년', priority: null, applicationCondition: null, supplyHouseholdCount: null,
  waitlistCount: null, deposit: null, monthlyRent: null, convertibleDeposit: null, ...changes,
})
const row = (targets: AnnouncementSupplyTarget[], totalSupplyHouseholdCount: number | null = null) => ({ targets, totalSupplyHouseholdCount })

describe('recruitmentCount', () => {
  const young = target({ waitlistCount: 5 })
  const newlywed = target({ target: '신혼부부', supplyHouseholdCount: 7 })

  it('대상을 고르지 않으면 주택형 전체 수를, 고르면 그 대상의 수를 돌려준다', () => {
    expect(recruitmentCount(row([young, newlywed], 20), [young, newlywed])).toEqual({ count: 20, shared: false })
    expect(recruitmentCount(row([young, newlywed], 20), [young])).toEqual({ count: 5, shared: false })
  })

  it('전체 수를 모르면 대상별 수를 더하되 함께 쓰는 수는 한 번만 더한다', () => {
    const shared = { count: 15, targets: ['청년(소득 없음)', '청년(소득 있음)'] }
    const [without, withIncome] = [target({ sharedWaitlistCount: shared }), target({ sharedWaitlistCount: { ...shared, targets: [...shared.targets].reverse() } })]
    expect(recruitmentCount(row([without, withIncome, newlywed]), [without, withIncome, newlywed])).toEqual({ count: 22, shared: false })
    expect(recruitmentCount(row([without, withIncome, newlywed]), [without])).toEqual({ count: 15, shared: true })
  })

  it('여러 주택형을 묶어 모집하면 묶음의 수임을 알린다', () => {
    expect(recruitmentCount({ ...row([], 3), sharedRecruitment: { id: 1, householdCount: 12 } }, [])).toEqual({ count: 12, shared: true })
    expect(recruitmentCount({ ...row([], 3), sharedRecruitment: { id: 1, householdCount: null } }, [])).toBeNull()
  })

  it('0세대와 모르는 수를 구분한다', () => {
    expect(recruitmentCount(row([], 0), [])).toEqual({ count: 0, shared: false })
    expect(recruitmentCount(row([target({})]), [target({})])).toBeNull()
  })
})

it.each([
  ['모집 수와 예비입주자 수가 모두 같음', [{ supplyHouseholdCount: 5, waitlistCount: 5 }, { waitlistCount: 3 }], true],
  ['하나라도 다름', [{ supplyHouseholdCount: 5, waitlistCount: 5 }, { supplyHouseholdCount: 5, waitlistCount: 10 }], false],
  ['예비입주자 수를 모름', [{ supplyHouseholdCount: 5 }], false],
  ['대상이 없음', [], false],
])('%s이면 예비입주자만 모집하는지: %s', (_, targets, expected) => {
  expect(recruitsOnlyWaitlist([{ targets: targets.map(target) }])).toBe(expected)
})

it('모집 수와 예비입주자 수가 다른 주택형이 있으면 바로 계약하는 집도 모집하는 공고로 본다', () => {
  const same = target({ supplyHouseholdCount: 7, waitlistCount: 7 })
  expect(recruitsBeyondWaitlist([row([same]), row([target({ supplyHouseholdCount: 16, waitlistCount: 30 })])])).toBe(true)
  expect(recruitsBeyondWaitlist([row([same]), row([target({ waitlistCount: 30 })])])).toBe(false)
})

describe('complexRecruitmentCount', () => {
  const young = target({ waitlistCount: 5 })
  const newlywed = target({ target: '신혼부부', waitlistCount: 7 })
  const whole = (...rows: ReturnType<typeof row>[]) => rows.map((one) => ({ row: one, targets: one.targets }))

  it('주택형마다의 수를 더하고 하나라도 모르면 적은 수를 보이지 않는다', () => {
    const rows = [row([young], 12), row([newlywed], 8)]
    expect(complexRecruitmentCount(whole(...rows), rows)).toEqual({ count: 20, shared: false })
    const partly = [...rows, row([target({})])]
    expect(complexRecruitmentCount(whole(...partly), partly)).toBeNull()
    expect(complexRecruitmentCount([], rows)).toBeNull()
  })

  it('묶어 뽑는 수는 한 번만 더하고, 빠진 주택형이나 대상과 함께 뽑으면 함께 쓰는 수라고 알린다', () => {
    const pooled = (targets: AnnouncementSupplyTarget[]) => ({ ...row(targets), sharedRecruitment: { id: 1, householdCount: 30 } })
    const rows = [pooled([young]), pooled([newlywed])]
    expect(complexRecruitmentCount(whole(...rows), rows)).toEqual({ count: 30, shared: false })
    expect(complexRecruitmentCount([{ row: rows[0], targets: [young] }], rows)).toEqual({ count: 30, shared: true })
    const both = pooled([young, newlywed])
    expect(complexRecruitmentCount([{ row: both, targets: [young] }], [both])).toEqual({ count: 30, shared: true })
  })
})
