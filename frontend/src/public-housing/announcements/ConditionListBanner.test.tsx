import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { ConditionsContext, type ConditionsContextValue } from '../../user/conditions/ConditionsContext'
import { LATER, emptyDraft, setAnswer, setFamilyDetails, toProfile } from '../../user/conditions/conditionDraft'
import { EMPTY_PROFILE, type ConditionsRepository, type ListConditionResult } from '../../user/conditions/conditionsModel'
import type { AnnouncementListItem } from '../../housing/publicHousing'
import { ConditionListBanner } from './ConditionListBanner'

const items = [{ announcementId: '1', applicationStatus: 'APPLYING' }, { announcementId: '2', applicationStatus: 'APPLYING' }, { announcementId: '3', applicationStatus: 'CLOSED' }] as AnnouncementListItem[]
const result = (id: string, eligibleInRegion: boolean): [string, ListConditionResult] => [id, { announcementId: id, availability: 'AVAILABLE', freshness: 'CURRENT', hasUnconfirmedTypes: false, missingInputs: [], eligibleInRegion, best: null }]

const fullAnswers = {
  BIRTH_DATE: '1996-03-02', RESIDENCE_REGION: '11140', IS_UNIVERSITY_STUDENT: false, IS_JOB_SEEKER: false, APPLICANT_OWNS_HOUSE: false,
  APPLICANT_OWNS_CAR: false, APPLICANT_ASSETS: 1, APPLICANT_MONTHLY_INCOME: 1, FAMILY_TYPE: 'UNMARRIED', IS_HOUSEHOLD_SEPARATED: true,
  FAMILY_OWNS_HOUSE: false, FAMILY_OWNS_CAR: false, FAMILY_TOTAL_ASSETS: 1, HOUSEHOLD_MONTHLY_INCOME: 1,
} as const
function profile(missingAssets: boolean) {
  let draft = setFamilyDetails(setAnswer(emptyDraft(), 'FAMILY_TYPE', 'UNMARRIED'), 'PROVIDED')
  for (const [field, answer] of Object.entries(fullAnswers)) draft = setAnswer(draft, field as never, answer)
  if (missingAssets) draft = setAnswer(draft, 'APPLICANT_ASSETS', LATER)
  return toProfile(draft)
}

function context(extra: Partial<ConditionsContextValue> = {}): ConditionsContextValue {
  return {
    mode: 'member', hasProfile: true, memberDraft: null, revision: 1, lastSave: null,
    stored: { version: 1, savedAt: null, profile: profile(true) }, repository: {} as ConditionsRepository,
    openInput: vi.fn(), restartInput: vi.fn(), openNudge: vi.fn(), clearProfile: vi.fn(), notify: vi.fn(), ...extra,
  }
}

function renderBanner(value: ConditionsContextValue, props: Partial<Parameters<typeof ConditionListBanner>[0]> = {}) {
  const onToggleFilter = vi.fn()
  const view = render(<ConditionsContext value={value}><ConditionListBanner items={items}
    results={new Map([result('1', true), result('2', false)])} filtering={false} onToggleFilter={onToggleFilter} {...props} /></ConditionsContext>)
  return { ...view, onToggleFilter }
}

const needing = (id: string, eligible: boolean): [string, ListConditionResult] => [id, { ...result(id, eligible)[1], missingInputs: ['APPLICANT_ASSETS'] }]

describe('ConditionListBanner', () => {
  it('비회원에게는 내 조건 입력을 권하는 창을 연다', () => {
    const value = context({ mode: 'guest', hasProfile: false, stored: null })
    renderBanner(value, { results: new Map() })
    fireEvent.click(screen.getByRole('button', { name: /나에게 맞는 공고 찾기/ }))
    expect(value.openNudge).toHaveBeenCalledWith('list')
  })

  it.each([
    [2, '입력하던 내용이 남아 있어요'],
    [4, '입력은 끝났고 저장만 남았어요'],
  ])('쓰던 내 조건(묶음 %s)이 있으면 이어서 입력하게 한다', (step, description) => {
    const value = context({ hasProfile: false, stored: { version: 0, savedAt: null, profile: EMPTY_PROFILE }, memberDraft: { step } })
    renderBanner(value, { results: new Map() })
    const row = screen.getByRole('button', { name: /쓰던 내 조건 이어서 입력하기/ })
    expect(row).toHaveTextContent(description)
    fireEvent.click(row)
    expect(value.openInput).toHaveBeenCalledWith({ mode: 'full', step: 1, origin: 'list' }, { resume: true })
  })

  it('맞는 공고 수를 알리고 누르면 그 공고만 보게 한다', () => {
    const { onToggleFilter } = renderBanner(context())
    fireEvent.click(screen.getByRole('button', { name: '내 조건에 맞는 공고 1건' }))
    expect(onToggleFilter).toHaveBeenCalledOnce()
  })

  it('아직 다 불러오지 않았으면 센 범위를 함께 알린다', () => {
    renderBanner(context(), { hasMore: true })
    expect(screen.getByRole('button', { name: /내 조건에 맞는 공고 1건/ })).toHaveTextContent('지금까지 불러온 공고 3건에서 찾았어요')
  })

  it('맞는 공고만 볼 때 숨긴 수와 되돌리는 단추를 보인다', () => {
    const { onToggleFilter } = renderBanner(context(), { filtering: true })
    expect(screen.getByText('내 조건에 맞는 공고만 보고 있어요 · 2건 숨김')).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '모든 공고 보기' }))
    expect(onToggleFilter).toHaveBeenCalledOnce()
  })

  it('비교에 모자란 항목이 있으면 그 항목만 입력하게 한다', () => {
    const value = context()
    renderBanner(value, { filtering: true, results: new Map([result('1', true), needing('2', false)]) })
    fireEvent.click(screen.getByRole('button', { name: '내 조건 1개 더 입력' }))
    expect(value.openInput).toHaveBeenCalledWith({ mode: 'partial', fields: ['APPLICANT_ASSETS'], origin: 'list' }, {})
  })

  it('맞는 공고가 없으면 0건 대신 내 조건을 고치거나 채우게 한다', () => {
    const value = context()
    renderBanner(value, { results: new Map([needing('1', false)]) })
    const row = screen.getByRole('button', { name: /내 조건에 맞는 공고가 없어요/ })
    expect(row).toHaveTextContent('내 조건 1개 더 입력')
    fireEvent.click(row)
    expect(value.openInput).toHaveBeenCalledWith({ mode: 'partial', fields: ['APPLICANT_ASSETS'], origin: 'list' }, {})
  })

  it('비교하는 동안에는 수를 말하지 않는다', () => {
    renderBanner(context(), { results: new Map(), loading: true })
    expect(screen.getByRole('status')).toHaveTextContent('내 조건과 비교하고 있어요')
    expect(screen.queryByRole('button')).not.toBeInTheDocument()
  })

  it('비교에 실패하면 다시 비교하게 한다', () => {
    const onRetry = vi.fn()
    renderBanner(context(), { error: true, onRetry })
    fireEvent.click(screen.getByRole('button', { name: /내 조건과 비교하지 못했어요/ }))
    expect(onRetry).toHaveBeenCalledOnce()
  })

  it('무엇을 보일지 정해지기 전에는 글 없이 자리만 둔다', () => {
    const { container } = renderBanner(context({ mode: 'loading' }))
    expect(container.firstElementChild).toBeInTheDocument()
    expect(container).toHaveTextContent('')
  })

  it.each(['disabled', 'error'] as const)('내 조건을 쓸 수 없을 때(%s)는 아무것도 보이지 않는다', (mode) => {
    expect(renderBanner(context({ mode })).container).toBeEmptyDOMElement()
  })
})
