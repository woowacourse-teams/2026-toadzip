import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ConditionsContext, type ConditionsContextValue, type LastSave } from '../../user/conditions/ConditionsContext'
import { EMPTY_PROFILE, type CheckView, type ComparisonView, type ConditionsRepository, type FactValue, type ProfileField, type TypeView } from '../../user/conditions/conditionsModel'
import { EligibilityComparisonSection, type EligibilitySectionDetail } from './EligibilityComparisonSection'

afterEach(() => vi.useRealTimers())

const detail = (extra: Partial<EligibilitySectionDetail> = {}): EligibilitySectionDetail => ({
  announcementId: '1', title: '회현 행복주택', rentalTypeLabel: '행복주택', applicationStatus: 'APPLYING', targets: [], ...extra,
})

const check = (id: string, status: CheckView['status'], extra: Partial<CheckView> = {}): CheckView => ({
  id, label: id, status, mine: null, criterion: '기준값', basis: null, evidence: null, fields: ['APPLICANT_ASSETS'], missingReason: null, ...extra,
})
const type = (key: string, label: string, status: TypeView['status'], checks: CheckView[], extra: Partial<TypeView> = {}): TypeView => ({
  key, label, status, units: '', checks, guidances: [], ...extra,
})

const happyView = (types: TypeView[], extra: Partial<ComparisonView> = {}): ComparisonView => ({
  announcementId: '1', availability: 'AVAILABLE', referenceDate: '2026-11-06', freshness: 'CURRENT', status: 'ELIGIBLE', profileVersion: 1, evaluatedProfileVersion: 1, eligibleOptionIdsInRegion: ['youth'], scopeNote: null, unconfirmedTypes: [], types, ...extra,
})

const youthNeed = type('youth', '청년', 'UNDETERMINED', [
  check('나이', 'SATISFIED', { mine: '만 30세', criterion: '만 19~39세', fields: ['BIRTH_DATE'] }),
  check('본인 소득', 'SATISFIED', { mine: '월 230만 원', criterion: '월 256만 4,238원 이하', basis: '2026 중위소득 100%·1인', fields: ['APPLICANT_MONTHLY_INCOME'] }),
  check('본인 자산', 'INPUT_NEEDED', { criterion: '2억 5,400만 원 이하', missingReason: 'LATER', fields: ['APPLICANT_ASSETS'] }),
])
const newlywedNot = type('newlywed', '신혼부부', 'INELIGIBLE', [
  check('가족 형태', 'NOT_SATISFIED', { mine: '미혼', criterion: '부부·예비부부', fields: ['FAMILY_TYPE'] }),
  check('무주택 세대', 'INPUT_NEEDED', { missingReason: 'FAMILY_SKIPPED', fields: ['FAMILY_OWNS_HOUSE'] }),
])
const seniorMatched = type('senior', '고령자', 'ELIGIBLE', [check('나이', 'SATISFIED', { mine: '만 70세', fields: ['BIRTH_DATE'] })])

const storedWith = (values: Partial<Record<ProfileField, FactValue>>) => ({
  version: 1, savedAt: '2026-11-06T00:00:00.000Z',
  profile: { ...EMPTY_PROFILE, facts: Object.fromEntries(Object.entries(values).map(([field, value]) => [field, { state: 'PROVIDED' as const, value }])) },
})

function context(repository: Partial<ConditionsRepository>, extra: Partial<ConditionsContextValue> = {}): ConditionsContextValue {
  return {
    mode: 'member',
    repository: { loadProfile: vi.fn(), saveProfile: vi.fn(), loadListResults: vi.fn(), loadComparison: vi.fn(), ...repository } as ConditionsRepository,
    stored: { version: 1, savedAt: '2026-11-06T00:00:00.000Z', profile: { ...EMPTY_PROFILE, facts: { BIRTH_DATE: { state: 'PROVIDED', value: '1996-03-02' } } } },
    hasProfile: true, memberDraft: null, revision: 1, lastSave: null,
    openInput: vi.fn(), restartInput: vi.fn(), openNudge: vi.fn(), clearProfile: vi.fn(), notify: vi.fn(),
    ...extra,
  }
}

/** 저장하면 정보 버전과 갱신 번호가 함께 오른다. */
function afterSave(value: ConditionsContextValue, save: Partial<LastSave> = {}): ConditionsContextValue {
  const revision = value.revision + 1
  return { ...value, hasProfile: true, stored: { ...value.stored!, version: value.stored!.version + 1 }, revision,
    lastSave: { revision, origin: 'detail', kind: 'partial', fields: ['APPLICANT_ASSETS'], announcementId: '1', ...save } }
}
/** 서버는 저장한 뒤 재판정한다. 끝나면 정보 버전은 그대로 두고 갱신 번호만 오른다. */
const afterReevaluation = (value: ConditionsContextValue): ConditionsContextValue => ({ ...value, revision: value.revision + 1 })

function renderSection(value: ConditionsContextValue, item = detail(), onOpenEvidence = vi.fn()) {
  const view = render(<ConditionsContext value={value}><EligibilityComparisonSection detail={item} onOpenEvidence={onOpenEvidence} /></ConditionsContext>)
  return { ...view, onOpenEvidence, rerenderWith: (next: ConditionsContextValue, nextItem = item) => view.rerender(<ConditionsContext value={next}><EligibilityComparisonSection detail={nextItem} onOpenEvidence={onOpenEvidence} /></ConditionsContext>) }
}

// '호출 안 됨'은 effect가 돌기 전에 보면 거짓으로 통과한다. act는 끝날 때 setImmediate 작업을 하나 더 예약하는데,
// 이미 예약된 React effect 작업이 그보다 먼저 돌므로 그 뒤에 확인한다.
const flushEffects = () => act(async () => {})

describe('EligibilityComparisonSection', () => {
  it('invites guests to compare without loading a comparison', () => {
    const value = context({ loadComparison: vi.fn(async () => happyView([youthNeed])) }, { mode: 'guest', hasProfile: false, stored: null })
    renderSection(value)
    fireEvent.click(screen.getByRole('button', { name: /^나도 신청할 수 있을까/ }))
    expect(value.openInput).toHaveBeenCalledWith({ mode: 'full', step: 1, origin: 'detail' }, { announcementId: '1', resume: true })
    expect(value.repository.loadComparison).not.toHaveBeenCalled()
  })

  it('비교할 수 없는 공고에서는 비회원에게 비교된다고 하지 않고 다른 공고로 잇는다', () => {
    const value = context({}, { mode: 'guest', hasProfile: false, stored: null })
    render(<ConditionsContext value={value}><EligibilityComparisonSection unread detail={detail()} onOpenEvidence={vi.fn()} /></ConditionsContext>)
    expect(screen.queryByRole('button', { name: /^나도 신청할 수 있을까/ })).not.toBeInTheDocument()
    expect(screen.getByText(/비교할 수 없는 공고예요/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '나에게 맞는 다른 공고 찾기' }))
    expect(value.openInput).toHaveBeenCalledWith({ mode: 'full', step: 1, origin: 'list' }, { announcementId: '1', resume: true })
  })

  it('offers to resume a member draft', async () => {
    const value = context({ loadComparison: vi.fn(async () => happyView([youthNeed])) }, { hasProfile: false, memberDraft: { step: 2 } })
    renderSection(value)
    const resume = await screen.findByRole('button', { name: /쓰던 내 조건 이어서 입력하기/ })
    expect(resume).toHaveTextContent('입력하던 내용이 남아 있어요')
    fireEvent.click(screen.getByRole('button', { name: '처음부터 다시 입력' }))
    expect(value.restartInput).toHaveBeenCalledWith('detail', '1')
  })

  it.each(['CLOSED', 'CANCELLED'] as const)('모집이 끝난 공고(%s)에서는 비교를 권하지 않는다', async (applicationStatus) => {
    const { container } = renderSection(context({}, { mode: 'guest', hasProfile: false, stored: null }), detail({ applicationStatus }))
    await flushEffects()
    expect(container).toBeEmptyDOMElement()
  })

  it('공고가 뽑는 유형으로 무엇을 알게 되는지 말하고, 이름으로 뜻을 모르는 유형은 부르지 않는다', () => {
    const guest = context({}, { mode: 'guest', hasProfile: false, stored: null })
    const { rerenderWith } = renderSection(guest, detail({ targets: ['대학생', '청년', '고령자'] }))
    const invite = () => screen.getByRole('button', { name: /^나도 신청할 수 있을까/ })
    expect(invite()).toHaveTextContent('질문 9~14개에 답하면 내게 맞는 유형을 찾아 드려요')
    for (const targets of [['가군', '나군'], ['가군 (생계·의료급여수급자 등)', '나군(일반 등)']]) {
      rerenderWith(guest, detail({ targets }))
      expect(invite()).toHaveTextContent('공고 기준과 비교해 알려 드려요')
    }
  })

  it('입력하지 않은 회원에게는 빈 판정 대신 비회원과 같은 진입 상자만 보인다', async () => {
    const load = vi.fn(async () => happyView([youthNeed, newlywedNot]))
    renderSection(context({ loadComparison: load }, { hasProfile: false }))
    await waitFor(() => expect(load).toHaveBeenCalled())
    await flushEffects()
    expect(screen.getByRole('button', { name: /^나도 신청할 수 있을까/ })).toBeInTheDocument()
    expect(screen.queryByRole('list', { name: '신청 유형' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '내 조건 수정' })).not.toBeInTheDocument()
  })

  it('이 공고의 답을 먼저 말하고, 맞는 유형부터 까닭과 함께 늘어놓는다', async () => {
    renderSection(context({ loadComparison: vi.fn(async () => happyView([youthNeed, newlywedNot, seniorMatched])) }))
    expect(await screen.findByText('고령자 유형에 지원할 수 있어요')).toBeInTheDocument()
    const rows = within(screen.getByRole('list', { name: '신청 유형' })).getAllByRole('listitem').filter((row) => row.querySelector(':scope > details'))
    expect(rows.map((row) => row.querySelector('summary')?.textContent)).toEqual(['고령자지원 가능', '청년입력 필요 · 본인 자산', '신혼부부맞지 않음 · 가족 형태'])
    expect(rows[0].querySelector('details')).not.toHaveAttribute('open')
  })

  it('조건이 같은 선택지는 한 줄로 묶고, 유형이 많으면 앞의 것만 먼저 보인다', async () => {
    const many = ['가', '나', '다', '라', '마', '바', '사', '아'].flatMap((label) => ['26A', '36B'].map((unit) =>
      type(`${label}-${unit}`, label, 'ELIGIBLE', [check('나이', 'SATISFIED')], { units: `행복단지 ${unit}` })))
    const { container } = renderSection(context({ loadComparison: vi.fn(async () => happyView(many)) }))
    fireEvent.click(await screen.findByRole('button', { name: '유형 2개 더 보기' }))
    expect(container.querySelectorAll('ul > li > details')).toHaveLength(8)
    expect(screen.queryByRole('button', { name: /더 보기/ })).not.toBeInTheDocument()
  })

  it('전부터 맞던 유형을 방금 입력 덕분에 맞게 된 것처럼 알리지 않는다', async () => {
    const load = vi.fn(async () => happyView([seniorMatched, youthNeed]))
    const value = context({ loadComparison: load })
    const { rerenderWith } = renderSection(value)
    await screen.findByText('고령자 유형에 지원할 수 있어요')
    rerenderWith(afterSave(value))
    await waitFor(() => expect(value.notify).toHaveBeenCalledWith('본인 자산을 저장했어요'))
  })

  it('비교하거나 입력할 것이 남았을 때만 알려 다른 버튼이 주색을 양보하게 한다', async () => {
    const leading = vi.fn()
    const render_ = (value: ConditionsContextValue, unread = false) => render(<ConditionsContext value={value}><EligibilityComparisonSection detail={detail()} unread={unread} onOpenEvidence={vi.fn()} onLeadingChange={leading} /></ConditionsContext>)
    render_(context({}, { mode: 'guest', hasProfile: false, stored: null })).unmount()
    expect(leading).toHaveBeenLastCalledWith(true)
    render_(context({}, { mode: 'guest', hasProfile: false, stored: null }), true).unmount()
    expect(leading).toHaveBeenLastCalledWith(false)
    // 신청 대상은 읽혔지만 판정 규칙이 없는 공고는 응답을 받은 뒤에 안다.
    render_(context({ loadComparison: vi.fn(async () => happyView([], { availability: 'NOT_STRUCTURED' })) }, { hasProfile: false }))
    expect(leading).toHaveBeenLastCalledWith(true)
    await screen.findByText(/비교할 수 없는 공고예요/)
    expect(leading).toHaveBeenLastCalledWith(false)
    cleanup()
    render_(context({ loadComparison: vi.fn(async () => happyView([youthNeed, newlywedNot])) }))
    await screen.findByText('본인 자산만 입력하면 알 수 있어요')
    expect(leading).toHaveBeenLastCalledWith(true)
    cleanup()
    render_(context({ loadComparison: vi.fn(async () => happyView([seniorMatched, youthNeed])) }))
    await screen.findByText('고령자 유형에 지원할 수 있어요')
    expect(leading).toHaveBeenLastCalledWith(false)
  })

  // 서버는 가족 형태 때문에 묻지 않은 항목을 '입력 필요'가 아니라 미충족(해당 없음)으로 돌려준다.
  it('저장할 때 빠지는 항목은 고치게 하지 않고 값만 보인다', async () => {
    const newlywed = type('newlywed', '신혼부부', 'INELIGIBLE', [
      check('가족 형태', 'NOT_SATISFIED', { mine: '미혼', fields: ['FAMILY_TYPE'] }),
      check('혼인기간', 'NOT_SATISFIED', { mine: '해당 없음', fields: ['MARRIAGE_EVENT'] }),
      check('무주택 세대', 'INPUT_NEEDED', { fields: ['FAMILY_OWNS_HOUSE'] }),
    ])
    renderSection(context({ loadComparison: vi.fn(async () => happyView([newlywed])) }, { stored: storedWith({ FAMILY_TYPE: 'UNMARRIED' }) }))
    const rows = within(await screen.findByRole('list', { name: '신혼부부 항목별 비교' })).getAllByRole('listitem')
    expect(within(rows[0]).getByRole('button', { name: '가족 형태 수정, 지금 값 미혼' })).toBeInTheDocument()
    expect(within(rows[1]).queryByRole('button')).not.toBeInTheDocument()
    expect(rows[1]).toHaveTextContent('해당 없음')
    expect(within(rows[2]).getByRole('button', { name: '가족 주택 소유 입력하기' })).toBeInTheDocument()
  })

  it('내 값이 길면 단추에 넣지 않고 되풀이 없이 기준 아래에 적는다', async () => {
    const wed = type('wed', '신혼부부', 'INELIGIBLE', [check('신혼부부 또는 한부모가족', 'NOT_SATISFIED', { mine: '부부·예비부부 · 2010-05-20 · 부부·예비부부 · 해당 없음', fields: ['FAMILY_TYPE', 'MARRIAGE_EVENT'] })])
    renderSection(context({ loadComparison: vi.fn(async () => happyView([wed])) }))
    const fix = await screen.findByRole('button', { name: '신혼부부 또는 한부모가족 수정, 지금 값 부부·예비부부 · 2010-05-20 · 해당 없음' })
    expect(fix).toHaveTextContent(/^수정하기$/)
    expect(screen.getByText('내 정보 부부·예비부부 · 2010-05-20 · 해당 없음')).toBeInTheDocument()
  })

  it('자녀가 없다고 답한 부부의 자녀 수는 자녀가 있는지부터 고친다', async () => {
    const parent = type('parent', '다자녀', 'INELIGIBLE', [check('자녀 수', 'NOT_SATISFIED', { mine: '해당 없음', fields: ['CHILDREN_COUNT_INCLUDING_FETUS'] })])
    const value = context({ loadComparison: vi.fn(async () => happyView([parent])) }, { stored: storedWith({ FAMILY_TYPE: 'COUPLE_OR_ENGAGED', HAS_CHILDREN_OR_PREGNANCY: false }) })
    renderSection(value)
    fireEvent.click(within(await screen.findByRole('list', { name: '다자녀 항목별 비교' })).getByRole('button'))
    expect(value.openInput).toHaveBeenCalledWith({ mode: 'partial', fields: ['HAS_CHILDREN_OR_PREGNANCY'], origin: 'detail' }, { announcementId: '1' })
  })

  it('비교할 수 없는 공고에서 시작한 입력을 저장하면 맞는 공고로 한 번만 보낸다', async () => {
    const browse = vi.fn()
    const at = (value: ConditionsContextValue) => <ConditionsContext value={value}><EligibilityComparisonSection detail={detail()} onOpenEvidence={vi.fn()} onBrowseMatched={browse} /></ConditionsContext>
    const load = vi.fn(async () => happyView([], { availability: 'NOT_STRUCTURED' }))
    const before = context({ loadComparison: load }, { hasProfile: false })
    const view = render(at(before))
    fireEvent.click(await screen.findByRole('button', { name: '나에게 맞는 다른 공고 찾기' }))
    expect(before.openInput).toHaveBeenCalledWith({ mode: 'full', step: 1, origin: 'list' }, { announcementId: '1', resume: true })
    expect(browse).not.toHaveBeenCalled()
    const saved = afterSave(before, { origin: 'list', kind: 'full', fields: [] })
    view.rerender(at(saved))
    await waitFor(() => expect(browse).toHaveBeenCalledTimes(1))
    // 뒤로 돌아와 같은 공고를 다시 열어도 또 보내지 않는다.
    view.unmount()
    render(at(saved))
    await screen.findByRole('button', { name: '나에게 맞는 다른 공고 찾기' })
    await flushEffects()
    expect(browse).toHaveBeenCalledTimes(1)
  })

  it('목록에서 시작한 입력을 저장했을 때는 보던 공고를 떠나지 않는다', async () => {
    const browse = vi.fn()
    const value = context({ loadComparison: vi.fn(async () => happyView([seniorMatched])) }, { revision: 2, lastSave: { revision: 2, origin: 'list', kind: 'full', fields: [], announcementId: null } })
    render(<ConditionsContext value={value}><EligibilityComparisonSection detail={detail()} onOpenEvidence={vi.fn()} onBrowseMatched={browse} /></ConditionsContext>)
    await screen.findByText('이 공고에 지원할 수 있어요')
    await flushEffects()
    expect(browse).not.toHaveBeenCalled()
  })

  it('처음 입력해 비교한 뒤 갈 곳을 잃은 초점을 답으로 옮긴다', async () => {
    const value = context({ loadComparison: vi.fn(async () => happyView([seniorMatched])) }, { hasProfile: false })
    const { rerenderWith } = renderSection(value)
    await screen.findByRole('button', { name: /^나도 신청할 수 있을까/ })
    rerenderWith(afterSave(value, { kind: 'full', fields: [] }))
    await waitFor(() => expect(screen.getByRole('group', { name: '이 공고에 지원할 수 있어요' })).toHaveFocus())
    // 저장했다는 알림은 입력 창을 닫으며 이미 나왔다.
    expect(value.notify).not.toHaveBeenCalled()
  })

  it('모두 맞지 않으면 함께 걸리는 조건을 말하고 맞는 다른 공고로 잇는다', async () => {
    const region = check('거주지역', 'NOT_SATISFIED', { fields: ['RESIDENCE_REGION'], mine: '서울' })
    const value = context({ loadComparison: vi.fn(async () => happyView([type('a', '청년', 'INELIGIBLE', [region]), type('b', '고령자', 'INELIGIBLE', [region])])) })
    const onBrowseMatched = vi.fn()
    render(<ConditionsContext value={value}><EligibilityComparisonSection detail={detail()} onOpenEvidence={vi.fn()} onBrowseMatched={onBrowseMatched} /></ConditionsContext>)
    expect(await screen.findByText('모든 유형에서 거주지역 조건이 맞지 않아요.')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '나에게 맞는 다른 공고 찾기' }))
    expect(onBrowseMatched).toHaveBeenCalledOnce()
  })

  it('모집하는지 몰라 비교하지 않은 유형을 알리고, 그때는 맞는 유형이 없다고 말하지 않는다', async () => {
    const region = check('거주지역', 'NOT_SATISFIED', { fields: ['RESIDENCE_REGION'], mine: '서울' })
    const types = [type('a', '청년', 'INELIGIBLE', [region]), type('b', '고령자', 'INELIGIBLE', [region])]
    renderSection(context({ loadComparison: vi.fn(async () => happyView(types, { unconfirmedTypes: ['대학생', '취업준비생 신청자격'] })) }))
    expect(await screen.findByText('비교한 유형은 내 조건과 맞지 않아요')).toBeInTheDocument()
    expect(screen.queryByText('내 조건에 맞는 유형이 없어요')).not.toBeInTheDocument()
    expect(screen.getByText('비교한 유형 모두 거주지역 조건이 맞지 않아요.')).toBeInTheDocument()
    expect(screen.getByText('대학생, 취업준비생 유형은 이번에 모집하는지 확인하지 못해 비교하지 않았어요. 공고문에서 확인해 주세요.')).toBeInTheDocument()
  })

  it('비교할 유형이 하나도 없는 공고도 비교하지 못한 유형을 알리며 열린다', async () => {
    renderSection(context({ loadComparison: vi.fn(async () => happyView([], { status: 'NOT_EVALUATED', unconfirmedTypes: ['청년', '사회초년생'] })) }))
    expect(await screen.findByText('비교한 조건이 없어요')).toBeInTheDocument()
    expect(screen.getByText(/^청년, 사회초년생 유형은 이번에 모집하는지 확인하지 못해/)).toBeInTheDocument()
  })

  it('접수가 끝난 공고를 연 회원에게는 맞는 다른 공고를 찾게 한다', async () => {
    const onBrowseMatched = vi.fn()
    const value = context({ loadComparison: vi.fn(async () => happyView([], { freshness: 'NOT_AVAILABLE' })) })
    render(<ConditionsContext value={value}><EligibilityComparisonSection detail={detail({ applicationStatus: 'CLOSED' })} onOpenEvidence={vi.fn()} onBrowseMatched={onBrowseMatched} /></ConditionsContext>)
    expect(await screen.findByText('접수가 끝난 공고라 비교하지 않아요.')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '나에게 맞는 다른 공고 찾기' }))
    expect(onBrowseMatched).toHaveBeenCalledOnce()
  })

  it('유형이 하나면 바로 조건을 펼쳐 내 값과 기준을 보인다', async () => {
    renderSection(context({ loadComparison: vi.fn(async () => happyView([youthNeed])) }))
    expect(await screen.findByText('본인 자산만 입력하면 알 수 있어요')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: '내 조건과 비교' })).toBeInTheDocument()
    const rows = within(screen.getByRole('list', { name: '청년 항목별 비교' })).getAllByRole('listitem')
    expect(within(rows[0]).getByRole('img', { name: '입력 필요' })).toBeInTheDocument()
    expect(rows[0]).toHaveTextContent('기준 2억 5,400만 원 이하')
    expect(within(rows[0]).getByRole('button', { name: '본인 자산 입력하기' })).toBeInTheDocument()
    expect(rows[2]).toHaveTextContent('기준 월 256만 4,238원 이하 (2026 중위소득 100%·1인)')
    // 맞는 항목은 오른쪽에 내 값만 진하게 보인다.
    expect(rows[2].querySelector('b')).toHaveTextContent(/^월 230만 원$/)
    expect(rows[2]).not.toHaveTextContent('내 정보')
    expect(screen.getByText(/11월 6일에 저장한 내 조건을 공고 기준일\(2026.11.06\)로 비교했어요\./)).toBeInTheDocument()
    expect(screen.queryByRole('list', { name: '신청 유형' })).not.toBeInTheDocument()
  })

  it('keeps a group condition in one row with one input button that opens every missing item', async () => {
    const group = check('혼인기간 또는 자녀 나이', 'INPUT_NEEDED', { criterion: '혼인 7년 이내 또는 막내 자녀 만 6세 이하',
      fields: ['MARRIAGE_EVENT', 'YOUNGEST_CHILD'], missingReason: 'UNANSWERED' })
    const value = context({ loadComparison: vi.fn(async () => happyView([type('newlywed', '신혼부부', 'UNDETERMINED', [group])])) }, { stored: storedWith({ FAMILY_TYPE: 'COUPLE_OR_ENGAGED', HAS_CHILDREN_OR_PREGNANCY: true }) })
    renderSection(value)
    const list = await screen.findByRole('list', { name: '신혼부부 항목별 비교' })
    const rows = within(list).getAllByRole('listitem')
    expect(rows).toHaveLength(1)
    expect(rows[0]).toHaveTextContent('기준 혼인 7년 이내 또는 막내 자녀 만 6세 이하')
    fireEvent.click(within(rows[0]).getByRole('button', { name: '혼인기간 또는 자녀 나이 입력하기' }))
    expect(value.openInput).toHaveBeenCalledWith({ mode: 'partial', fields: ['MARRIAGE_EVENT', 'YOUNGEST_CHILD'], origin: 'detail' }, { announcementId: '1' })
  })

  it('opens a partial input from a missing item and highlights rows that changed after saving', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const load = vi.fn(async () => happyView([youthNeed]))
    const value = context({ loadComparison: load })
    const { rerenderWith } = renderSection(value)
    // 답 줄과 조건 줄에서 같은 입력을 연다.
    const [fromAnswer, fromRow] = await screen.findAllByRole('button', { name: '본인 자산 입력하기' })
    fireEvent.click(fromAnswer)
    fireEvent.click(fromRow)
    expect(value.openInput).toHaveBeenCalledTimes(2)
    expect(value.openInput).toHaveBeenCalledWith({ mode: 'partial', fields: ['APPLICANT_ASSETS'], origin: 'detail' }, { announcementId: '1' })
    const matched = type('youth', '청년', 'ELIGIBLE', youthNeed.checks.map((item) => item.id === '본인 자산' ? { ...item, status: 'SATISFIED' as const, mine: '3,000만 원' } : item))
    load.mockImplementation(async () => happyView([matched]))
    rerenderWith(afterSave(value))
    expect((await screen.findByText('3,000만 원', { exact: false })).closest('li')).toHaveTextContent('3,000만 원')
    expect(screen.queryByRole('button', { name: '본인 자산 입력하기' })).not.toBeInTheDocument()
    expect(screen.getByText('방금 확인했어요')).toBeInTheDocument()
    expect(value.notify).toHaveBeenCalledWith('본인 자산을 저장했어요 · 이 공고에 지원할 수 있어요')
    await act(async () => { vi.advanceTimersByTime(6100) })
    expect(screen.queryByText('방금 확인했어요')).not.toBeInTheDocument()
  })

  it('펼친 유형에서 항목을 채워도 다시 비교한 뒤 그 유형이 펼쳐져 있다', async () => {
    const load = vi.fn(async () => happyView([youthNeed, newlywedNot]))
    const value = context({ loadComparison: load })
    const { rerenderWith } = renderSection(value)
    const youth = async () => (await screen.findByText('청년', { selector: 'summary strong' })).closest('details')!
    const row = await youth()
    row.open = true
    fireEvent(row, new Event('toggle'))
    let finish: (view: ComparisonView) => void = () => {}
    load.mockImplementation(() => new Promise<ComparisonView>((resolve) => { finish = resolve }))
    rerenderWith(afterSave(value))
    // 다시 비교하는 동안 이전 판정은 보이지 않는다.
    expect(await screen.findByRole('status')).toHaveTextContent('불러오고 있어요')
    expect(screen.queryByRole('list', { name: '신청 유형' })).not.toBeInTheDocument()
    await act(async () => finish(happyView([{ ...youthNeed, status: 'ELIGIBLE', checks: youthNeed.checks.map((item) => ({ ...item, status: 'SATISFIED' as const })) }, newlywedNot])))
    expect(await youth()).toHaveAttribute('open')
    expect(within(await youth()).getByText('방금 확인했어요')).toBeInTheDocument()
    // 누른 단추가 사라져도 키보드 자리는 결과가 바뀐 유형에 남는다.
    expect((await youth()).querySelector('summary')).toHaveFocus()
    expect(value.notify).toHaveBeenCalledWith('본인 자산을 저장했어요 · 청년: 지원 가능')
  })

  it('저장 뒤 재판정이 끝날 때까지 보던 결과와 초점을 그대로 둔다', async () => {
    const load = vi.fn(async () => happyView([youthNeed, newlywedNot]))
    const value = context({ loadComparison: load })
    const { rerenderWith } = renderSection(value)
    await screen.findByText('청년', { selector: 'summary strong' })
    const matched = [{ ...youthNeed, status: 'ELIGIBLE' as const, checks: youthNeed.checks.map((item) => ({ ...item, status: 'SATISFIED' as const })) }, newlywedNot]
    load.mockImplementation(async () => happyView(matched))
    const saved = afterSave(value)
    rerenderWith(saved)
    const youth = () => screen.getByText('청년', { selector: 'summary strong' }).closest('summary')
    await waitFor(() => expect(youth()).toHaveFocus())
    let finish: (view: ComparisonView) => void = () => {}
    load.mockImplementation(() => new Promise<ComparisonView>((resolve) => { finish = resolve }))
    rerenderWith(afterReevaluation(saved))
    await waitFor(() => expect(load).toHaveBeenCalledTimes(3))
    expect(youth()).toHaveFocus()
    expect(screen.queryByText(/불러오고 있어요/)).not.toBeInTheDocument()
    await act(async () => finish(happyView(matched)))
    expect(youth()).toHaveFocus()
    expect(value.notify).toHaveBeenCalledTimes(1)
  })

  it('재판정이 끝나야 결과가 오는 공고에서도 바뀐 결과를 알리고 초점을 옮긴다', async () => {
    const load = vi.fn(async () => happyView([youthNeed, newlywedNot]))
    const value = context({ loadComparison: load })
    const { rerenderWith } = renderSection(value)
    await screen.findByText('청년', { selector: 'summary strong' })
    load.mockImplementation(async () => happyView([], { freshness: 'RECHECKING' }))
    const saved = afterSave(value)
    rerenderWith(saved)
    // 고친 정보로 판정하기 전에는 이전 판정을 보이지 않는다.
    expect(await screen.findByText('현재 정보로 다시 확인하고 있어요.')).toBeVisible()
    expect(screen.queryByRole('list', { name: '신청 유형' })).not.toBeInTheDocument()
    load.mockImplementation(async () => happyView([{ ...youthNeed, status: 'ELIGIBLE', checks: youthNeed.checks.map((item) => ({ ...item, status: 'SATISFIED' as const })) }, newlywedNot]))
    rerenderWith(afterReevaluation(saved))
    const youth = (await screen.findByText('청년', { selector: 'summary strong' })).closest('details')!
    expect(youth.querySelector('summary')).toHaveFocus()
    expect(within(youth).getByText('방금 확인했어요')).toBeInTheDocument()
    expect(value.notify).toHaveBeenCalledWith('본인 자산을 저장했어요 · 청년: 지원 가능')
  })

  it('does not highlight rows after a full save', async () => {
    const load = vi.fn(async () => happyView([youthNeed]))
    const value = context({ loadComparison: load })
    const { rerenderWith } = renderSection(value)
    await screen.findByText('본인 자산만 입력하면 알 수 있어요')
    const matched = type('youth', '청년', 'ELIGIBLE', youthNeed.checks.map((item) => ({ ...item, status: 'SATISFIED' as const, mine: '값' })))
    load.mockImplementation(async () => happyView([matched]))
    rerenderWith(afterSave(value, { kind: 'full', fields: [] }))
    expect(await screen.findByText('이 공고에 지원할 수 있어요')).toBeInTheDocument()
    expect(screen.queryByText('방금 확인했어요')).not.toBeInTheDocument()
  })

  it('offers one input for several missing items only when more than one is missing', async () => {
    const two = type('youth', '청년', 'UNDETERMINED', [
      check('본인 자산', 'INPUT_NEEDED', { fields: ['APPLICANT_ASSETS'] }),
      check('본인 소득', 'INPUT_NEEDED', { fields: ['APPLICANT_MONTHLY_INCOME'] }),
    ])
    const value = context({ loadComparison: vi.fn(async () => happyView([two])) })
    renderSection(value)
    fireEvent.click(await screen.findByRole('button', { name: '2가지 한 번에 입력하기' }))
    expect(value.openInput).toHaveBeenCalledWith({ mode: 'partial', fields: ['APPLICANT_ASSETS', 'APPLICANT_MONTHLY_INCOME'], origin: 'detail' }, { announcementId: '1' })
  })

  it('opens the full family step to fix a family type mismatch', async () => {
    const value = context({ loadComparison: vi.fn(async () => happyView([newlywedNot])) })
    renderSection(value)
    fireEvent.click(await screen.findByRole('button', { name: '가족 형태 수정, 지금 값 미혼' }))
    expect(value.openInput).toHaveBeenCalledWith({ mode: 'full', step: 3, origin: 'detail' }, { announcementId: '1' })
    // 미충족 칩은 내 값만 보인다.
    expect(screen.getByRole('button', { name: '가족 형태 수정, 지금 값 미혼' })).toHaveTextContent(/^미혼$/)
    expect(screen.queryByRole('button', { name: /한 번에 입력하기/ })).not.toBeInTheDocument()
  })

  it('shows uncollected mandatory qualification separately without treating a family type as qualified', async () => {
    const path = type('single-parent', '지원대상 한부모가족 신청자격', 'UNDETERMINED', [check('서울 거주', 'SATISFIED', { mine: '서울' })], {
      qualifications: [{ title: '지원대상 한부모가족', body: '법정 증명 요건', items: [], evidence: null }],
    })
    renderSection(context({ loadComparison: vi.fn(async () => happyView([path], { status: 'UNDETERMINED' })) }))
    expect(await screen.findByText('법정 증명 요건')).toBeInTheDocument()
    expect(screen.getByText('입력한 조건이 맞아요. 지원대상 한부모가족에 해당하면 지원할 수 있어요.')).toBeInTheDocument()
    const row = screen.getByText('법정 증명 요건').closest('li')!
    expect(within(row).getByRole('img', { name: '공고문 확인' })).toBeInTheDocument()
    expect(screen.queryByText('이 공고에 지원할 수 있어요')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /입력하기/ })).not.toBeInTheDocument()
  })

  it('opens evidence pages from rows and guidances', async () => {
    const withEvidence = type('youth', '청년', 'ELIGIBLE', [check('나이', 'SATISFIED', { mine: '만 30세', evidence: { page: 5, location: null, fileName: null } })],
      { guidances: [{ kind: 'PROCEDURE', title: '중복 신청 불가', body: '한 유형만', items: [], evidence: { page: 3, location: null, fileName: null } }] })
    const { onOpenEvidence } = renderSection(context({ loadComparison: vi.fn(async () => happyView([withEvidence])) }))
    fireEvent.click(await screen.findByRole('button', { name: '근거 공고문 5쪽 열기' }))
    expect(onOpenEvidence).toHaveBeenCalledWith({ evidence: { page: 5, location: null, fileName: null }, label: '나이' })
    expect(screen.getByText('신청 절차')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '근거 공고문 3쪽 열기' }))
    expect(onOpenEvidence).toHaveBeenLastCalledWith({ evidence: { page: 3, location: null, fileName: null }, label: '중복 신청 불가' })
  })

  it('shows each item of a guidance as its own list row', async () => {
    const listed = type('youth', '청년', 'ELIGIBLE', [check('나이', 'SATISFIED')],
      { guidances: [{ kind: 'REQUIRED_CHECK', title: '신청 전에 확인할 자격', body: '판정에 넣지 않은 자격이에요.',
        items: ['세대원이 가진 자동차는 한 대씩 따져 모두 가액이 4,542만원 이하', '외국인은 신청 불가합니다.'], evidence: null }] })
    renderSection(context({ loadComparison: vi.fn(async () => happyView([listed])) }))
    const first = await screen.findByText('세대원이 가진 자동차는 한 대씩 따져 모두 가액이 4,542만원 이하')
    expect(first.tagName).toBe('LI')
    expect(screen.getByText('외국인은 신청 불가합니다.').tagName).toBe('LI')
    // 묶음 제목이 이미 직접 확인할 것이라고 말하므로 목록 제목과 설명은 되풀이하지 않는다.
    expect(screen.queryByText('신청 전에 확인할 자격')).not.toBeInTheDocument()
  })

  it('이름이 신청자격뿐인 유형은 주택형으로 부른다', async () => {
    const types = ['29', '37'].map((name) => type(name, '신청자격', 'ELIGIBLE', [check('나이', 'SATISFIED', { criterion: name })], { units: `증평송산5단지 국민임대 ${name}` }))
    renderSection(context({ loadComparison: vi.fn(async () => happyView(types)) }))
    expect(await screen.findByText('29형, 37형 유형에 지원할 수 있어요')).toBeInTheDocument()
  })

  it('titles the application exclusions without an emoji', async () => {
    const excluded = type('a', '신청자격', 'UNDETERMINED', [], { exclusions: [{ kind: 'APPLICATION_EXCLUSION', title: '불법전대자 입주자격 제한',
      body: '4년이 지나지 않으면 선정되지 않아요.', items: [], evidence: null }] })
    renderSection(context({ loadComparison: vi.fn(async () => happyView([excluded])) }))
    expect(await screen.findByText('신청 불가능한 특수 경우')).toBeInTheDocument()
    expect(screen.queryByText(/⚠️/)).not.toBeInTheDocument()
  })

  it('비교할 수 없는 공고에서는 회원에게도 같은 안내를 보이고 맞는 다른 공고로 잇는다', async () => {
    const onBrowseMatched = vi.fn()
    const value = context({ loadComparison: vi.fn(async () => happyView([], { availability: 'NOT_STRUCTURED' })) })
    render(<ConditionsContext value={value}><EligibilityComparisonSection detail={detail()} onOpenEvidence={vi.fn()} onBrowseMatched={onBrowseMatched} /></ConditionsContext>)
    expect(await screen.findByText(/비교할 수 없는 공고예요. 신청 자격은 공고문에서 확인해 주세요./)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '나에게 맞는 다른 공고 찾기' }))
    expect(onBrowseMatched).toHaveBeenCalledOnce()
  })

  it('ignores a late comparison for a previous announcement', async () => {
    let resolveFirst: (view: ComparisonView) => void = () => {}
    const load = vi.fn((ref: { announcementId: string }) => ref.announcementId === '1'
      ? new Promise<ComparisonView>((resolve) => { resolveFirst = resolve })
      : Promise.resolve(happyView([seniorMatched], { announcementId: '2' })))
    const value = context({ loadComparison: load as ConditionsRepository['loadComparison'] })
    const { rerenderWith } = renderSection(value)
    rerenderWith(value, detail({ announcementId: '2' }))
    expect(await screen.findByText('이 공고에 지원할 수 있어요')).toBeInTheDocument()
    await act(async () => { resolveFirst(happyView([newlywedNot])) })
    expect(screen.queryByText('이 공고는 내 조건과 맞지 않아요')).not.toBeInTheDocument()
    expect(screen.getByText('이 공고에 지원할 수 있어요')).toBeInTheDocument()
  })

  it('shows a retry for a failed comparison', async () => {
    const load = vi.fn().mockRejectedValueOnce(new Error('x')).mockResolvedValue(happyView([seniorMatched]))
    renderSection(context({ loadComparison: load }))
    fireEvent.click(await screen.findByRole('button', { name: '다시 시도' }))
    expect(await screen.findByText('이 공고에 지원할 수 있어요')).toBeInTheDocument()
  })

  it('asks a member without saved conditions once per visit on a comparable announcement', async () => {
    sessionStorage.clear(); localStorage.clear()
    const value = context({ loadComparison: vi.fn(async () => happyView([youthNeed])) }, { hasProfile: false })
    const { unmount } = renderSection(value)
    await screen.findByRole('button', { name: /^나도 신청할 수 있을까/ })
    await waitFor(() => expect(value.openNudge).toHaveBeenCalledWith('detail', { announcementId: '1' }))
    unmount()
    const again = context({ loadComparison: vi.fn(async () => happyView([youthNeed])) }, { hasProfile: false })
    renderSection(again)
    await screen.findByRole('button', { name: /^나도 신청할 수 있을까/ })
    await flushEffects()
    expect(again.openNudge).not.toHaveBeenCalled()
  })

  it('does not ask while a guest draft from the login is still being saved', async () => {
    sessionStorage.clear(); localStorage.clear()
    sessionStorage.setItem('toadzip:condition-handoff', JSON.stringify({ draft: { answers: {}, familyDetails: null, provinceCode: null }, origin: 'detail', announcementId: '1', expiresAt: Date.now() + 60_000 }))
    const value = context({ loadComparison: vi.fn(async () => happyView([youthNeed])) }, { hasProfile: false })
    renderSection(value)
    await screen.findByRole('button', { name: /^나도 신청할 수 있을까/ })
    await flushEffects()
    expect(value.openNudge).not.toHaveBeenCalled()
    sessionStorage.clear()
  })

  it('does not ask during the snooze or for guests', async () => {
    sessionStorage.clear()
    localStorage.setItem('toadzip:condition-nudge-snooze-until', String(Date.now() + 60_000))
    const member = context({ loadComparison: vi.fn(async () => happyView([youthNeed])) }, { hasProfile: false })
    const { unmount } = renderSection(member)
    await screen.findByRole('button', { name: /^나도 신청할 수 있을까/ })
    await flushEffects()
    expect(member.openNudge).not.toHaveBeenCalled()
    unmount()
    localStorage.clear()
    const guest = context({ loadComparison: vi.fn(async () => happyView([youthNeed])) }, { mode: 'guest', hasProfile: false, stored: null })
    renderSection(guest)
    await screen.findByRole('button', { name: /^나도 신청할 수 있을까/ })
    await flushEffects()
    expect(guest.openNudge).not.toHaveBeenCalled()
  })

  it('renders nothing without the conditions feature', () => {
    const { container } = render(<EligibilityComparisonSection detail={detail()} onOpenEvidence={vi.fn()} />)
    expect(container).toBeEmptyDOMElement()
  })
})
