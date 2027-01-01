import { fireEvent, render, screen, within } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { ConditionsContext, type ConditionsContextValue } from '../conditions/ConditionsContext'
import { LATER, emptyDraft, setAnswer, setFamilyDetails, toProfile } from '../conditions/conditionDraft'
import type { ConditionsRepository } from '../conditions/conditionsModel'
import { ConditionManagement } from './ConditionManagement'

function partialProfile() {
  let draft = setFamilyDetails(setAnswer(emptyDraft(), 'FAMILY_TYPE', 'UNMARRIED'), 'SKIPPED')
  for (const [field, value] of Object.entries({
    BIRTH_DATE: '1996-03-02', RESIDENCE_REGION: '11140', CURRENT_REGION_RESIDENCE_MONTHS: 24, CURRENT_LEASE_END_DATE: '2027-05-01', IS_UNIVERSITY_STUDENT: false, IS_JOB_SEEKER: false, APPLICANT_OWNS_HOUSE: false,
    APPLICANT_OWNS_CAR: false, APPLICANT_ASSETS: LATER, APPLICANT_MONTHLY_INCOME: 2_300_000, IS_HOUSEHOLD_SEPARATED: true, REGISTERED_FAMILY_COUNT: 1,
  })) draft = setAnswer(draft, field as never, value)
  return toProfile(draft)
}

function context(extra: Partial<ConditionsContextValue> = {}): ConditionsContextValue {
  return {
    mode: 'member', hasProfile: true, memberDraft: null, revision: 1, lastSave: null,
    stored: { version: 2, savedAt: '2026-11-05T03:00:00.000Z', profile: partialProfile() }, repository: {} as ConditionsRepository,
    openInput: vi.fn(), restartInput: vi.fn(), openNudge: vi.fn(), clearProfile: vi.fn(), notify: vi.fn(), ...extra,
  }
}

const renderManagement = (value: ConditionsContextValue) => render(<ConditionsContext value={value}><ConditionManagement onBrowseAnnouncements={() => {}} /></ConditionsContext>)

describe('ConditionManagement', () => {
  it('lists what every announcement compares first and offers to fill what is missing', () => {
    const value = context()
    renderManagement(value)
    expect(screen.getByText('11월 5일 저장')).toBeInTheDocument()
    expect(screen.getByText('9개 중 5개 입력했어요')).toBeInTheDocument()
    const money = screen.getByRole('region', { name: '집·소득·자산' })
    expect(within(money).getAllByRole('button').map((row) => row.textContent)).toEqual(['주택 입력하기', '자동차 입력하기', '월소득 입력하기', '총자산 입력하기'])
    fireEvent.click(within(money).getByRole('button', { name: '총자산 입력하기' }))
    expect(value.openInput).toHaveBeenCalledWith({ mode: 'partial', fields: ['FAMILY_TOTAL_ASSETS'], origin: 'mypage' }, {})
    fireEvent.click(screen.getByRole('button', { name: '빈 항목 4개 입력하기' }))
    expect(value.openInput).toHaveBeenLastCalledWith({ mode: 'partial', fields: ['FAMILY_OWNS_HOUSE', 'FAMILY_OWNS_CAR', 'HOUSEHOLD_MONTHLY_INCOME', 'FAMILY_TOTAL_ASSETS'], origin: 'mypage' }, {})
  })

  it('opens just the pressed answer to change it', () => {
    const value = context()
    renderManagement(value)
    fireEvent.click(screen.getByRole('button', { name: '거주지역 서울 중구 수정' }))
    expect(value.openInput).toHaveBeenCalledWith({ mode: 'partial', fields: ['RESIDENCE_REGION'], origin: 'mypage' }, {})
    const later = screen.getByRole('region', { name: '일부 공고만 보는 조건' })
    fireEvent.click(within(later).getByRole('button', { name: '현재 지역 거주기간 2년 수정' }))
    expect(value.openInput).toHaveBeenLastCalledWith({ mode: 'partial', fields: ['CURRENT_REGION_RESIDENCE_MONTHS'], origin: 'mypage' }, {})
  })

  it.each([
    [{ state: 'UNKNOWN' as const }, 4, '입력하기'],
    [{ state: 'PROVIDED' as const, value: '99999' }, 5, '다시 고르기'],
    [{ state: 'PROVIDED' as const, value: '29110' }, 5, '다시 고르기'],
  ] as const)('offers to enter a missing or unrecognized residence region (%j)', (region, progress, prompt) => {
    const profile = partialProfile()
    const value = context({ stored: {
      version: 2, savedAt: null, profile: { ...profile, facts: { ...profile.facts, RESIDENCE_REGION: region } },
    } })
    renderManagement(value)

    if ('value' in region) expect(screen.queryByText(region.value)).not.toBeInTheDocument()
    expect(screen.getByText(`9개 중 ${progress}개 입력했어요`)).toBeInTheDocument()
    const fillRegion = screen.getByRole('button', { name: `거주지역 ${prompt}` })
    expect(fillRegion).toHaveTextContent(prompt)
    fireEvent.click(fillRegion)
    expect(value.openInput).toHaveBeenCalledWith({ mode: 'partial', fields: ['RESIDENCE_REGION'], origin: 'mypage' }, {})
  })

  it('clears all conditions after confirmation', () => {
    const value = context()
    renderManagement(value)
    fireEvent.click(screen.getByRole('button', { name: '입력 정보 모두 지우기' }))
    const confirm = screen.getByRole('alertdialog', { name: '입력 정보를 모두 지울까요?' })
    expect(confirm).toHaveTextContent('공고 상세의 자격 비교도 함께 사라져요. 다시 비교하려면 처음부터 입력해야 해요.')
    fireEvent.click(within(confirm).getByRole('button', { name: '모두 지우기' }))
    expect(value.clearProfile).toHaveBeenCalled()
  })

  it('invites to enter conditions when nothing is saved', () => {
    const value = context({ hasProfile: false, stored: null })
    renderManagement(value)
    expect(screen.getByText('아직 입력한 내 조건이 없어요')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '내 조건 입력하기' }))
    expect(value.openInput).toHaveBeenCalledWith({ mode: 'full', step: 1, origin: 'mypage' }, { resume: true })
  })
})
