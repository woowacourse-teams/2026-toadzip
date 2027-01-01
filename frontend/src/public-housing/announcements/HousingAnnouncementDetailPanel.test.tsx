import type { NotificationInterestRepository } from '../../notifications/interest/notificationInterestRepository'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router'
import '@testing-library/jest-dom/vitest'
import {
  act,
  fireEvent,
  render as renderUi,
  screen,
  waitFor,
  within,
  type RenderOptions,
} from '@testing-library/react'
import type { ReactElement } from 'react'
import type { AnnouncementHomeLease } from '../../housing/publicHousing'
import { captureProductEvent } from '../../analytics/productAnalytics'
import { afterEach, beforeEach, describe, expect, it, vi, onTestFinished } from 'vitest'
import {
  HousingAnnouncementDetailPanel,
  type HousingAnnouncementDetailData,
} from './HousingAnnouncementDetailPanel.tsx'
import type { EligibilityApplicant } from './eligibilityGuide'
import { NotificationInterestProvider } from '../../notifications/interest/NotificationInterest'
import type { FindComplexFloorPlans } from '../../housing/complexFloorPlans'
import { saveBudget } from '../budget/useBudget'
import { ComplexFloorPlansContext, createComplexFloorPlanStore } from '../floor-plans/ComplexFloorPlansContext'
import { floorPlan } from '../floor-plans/floorPlanTestSupport'
import { ConditionsContext, type ConditionsContextValue } from '../../user/conditions/ConditionsContext'
import { EMPTY_PROFILE, type ComparisonView, type ConditionsRepository } from '../../user/conditions/conditionsModel'

// 상세 맨 아래 의견 링크가 라우터 안에서만 그려지므로 모든 렌더를 라우터로 감싼다.
const render = ((ui: ReactElement, options?: RenderOptions) =>
  renderUi(ui, { wrapper: MemoryRouter, ...options })) as typeof renderUi


function evidenceConditions(): ConditionsContextValue {
  const view: ComparisonView = { announcementId: '101', availability: 'AVAILABLE', referenceDate: '2026-11-06', freshness: 'CURRENT', status: 'ELIGIBLE', profileVersion: 1, evaluatedProfileVersion: 1, eligibleOptionIdsInRegion: ['youth'], scopeNote: null, unconfirmedTypes: [], types: [{
    key: 'youth', label: '청년', status: 'ELIGIBLE', units: '', guidances: [],
    checks: [{ id: 'income', label: '본인 소득', status: 'SATISFIED', mine: '월 230만 원', criterion: '월 256만 원 이하', basis: null, evidence: { page: 6, location: '소득표', fileName: null }, fields: ['APPLICANT_MONTHLY_INCOME'], missingReason: null }],
  }] }
  return {
    mode: 'member', hasProfile: true, memberDraft: null, revision: 1, lastSave: null,
    stored: { version: 1, savedAt: '2026-11-06T00:00:00.000Z', profile: { ...EMPTY_PROFILE, facts: { BIRTH_DATE: { state: 'PROVIDED', value: '1996-03-02' } } } },
    repository: { loadProfile: vi.fn(), saveProfile: vi.fn(), loadListResults: vi.fn(), loadComparison: vi.fn(async (ref: { announcementId: string }) => ({ ...view, announcementId: ref.announcementId })) } as unknown as ConditionsRepository,
    openInput: vi.fn(), restartInput: vi.fn(), openNudge: vi.fn(), clearProfile: vi.fn(), notify: vi.fn(),
  }
}

// 의견 창 대신 넘겨받은 대상을 그대로 보여 주는 자리. 상세가 어떤 대상을 붙였는지 확인한다.
function FeedbackTargetProbe() {
  return <output data-testid="feedback-target">{JSON.stringify((useLocation().state as { feedbackTarget?: unknown } | null)?.feedbackTarget ?? null)}</output>
}

function renderDetail(changes: Partial<HousingAnnouncementDetailData> = {}, props: Partial<Parameters<typeof HousingAnnouncementDetailPanel>[0]> = {}) {
  return render(<HousingAnnouncementDetailPanel detail={detail(changes)} onClose={vi.fn()} {...props} />)
}

const amounts = () => screen.getByRole('heading', { name: '단지·주택형' }).closest('section')!
/** 단지마다 하나인 카드 */
const cards = () => screen.queryAllByRole('list', { name: /공급 단지$/ }).flatMap((list) => [...list.children] as HTMLElement[])
const complexNames = () => cards().map((card) => card.querySelector('strong')!.textContent)
/** 이름 앞 상자에 보이는 모집 수 */
const complexCounts = () => cards().map((card) => card.querySelector('b')?.parentElement!.textContent ?? null)
const columns = () => within(screen.getAllByRole('table', { name: /주택형별 임대 조건/ })[0]).getAllByRole('columnheader').map((header) => header.textContent)
/** 표에서 주택형 한 줄의 칸 글자 */
const rowTexts = () => [...amounts().querySelectorAll('tr')].filter((row) => row.querySelector('th[scope="row"]'))
  .map((row) => [...row.children].map((cell) => cell.textContent))
/** 펼친 자세한 내용까지 읽는다. 접힌 내용은 문서에는 있다. */
const housingType = (name: string) => screen.getByLabelText(`${name} 주택형`)
const core = () => screen.getByRole('region', { name: '공고 요약' })
/** 핵심 정보에서 그 이름의 값 */
const fact = (name: string) => within(core()).getByText(name, { selector: 'dt' }).nextElementSibling!.textContent!.replaceAll('\u00a0', ' ')
const reception = () => screen.getByRole('region', { name: '접수 일정' })
const scheduleRows = (scope: HTMLElement = reception()) => within(scope).getAllByRole('term')
  .map((term) => [term.firstChild!.textContent, term.nextElementSibling!.textContent])

function target(id: string, name: string | null, changes: Partial<HousingAnnouncementDetailData['supplyRows'][number]['targets'][number]> = {}) {
  return { ...supplyRow().targets[0]!, supplyTargetId: id, target: name, priority: null, ...changes }
}

function applicant(changes: Partial<EligibilityApplicant> = {}): EligibilityApplicant {
  return { names: [], who: [], limits: [], others: [], page: null, unresolved: false, ...changes }
}

/** 신청자격 안내의 응답을 [공급대상 이름, 자격 문장, 신청할 수 있는 사람들]로 정한다. */
function respondGuide(targets: readonly (readonly [string, string | null, readonly EligibilityApplicant[]])[], changes: Record<string, unknown> = {}) {
  return vi.mocked(fetch).mockImplementation(async () => new Response(JSON.stringify({ data: {
    announcementId: 201, availability: 'AVAILABLE', unlinked: [], others: [],
    targets: targets.map(([label, applicationCondition, applicants]) => ({ supplyTargets: [{ label, applicationCondition }], applicants })), ...changes,
  } })))
}

describe('HousingAnnouncementDetailPanel', () => {
  // 해가 바뀌면 날짜 앞에 '내년', '작년'이 붙으므로 오늘을 고정한다.
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-08-28T03:00:00Z') })
    // 신청자격 안내를 따로 정하지 않은 테스트는 받지 못한 것으로 본다.
    vi.spyOn(globalThis, 'fetch').mockRejectedValue(new TypeError('offline'))
  })
  afterEach(() => { vi.useRealTimers(); vi.restoreAllMocks(); act(() => saveBudget(null)) })

  it('글자 버튼은 이 공고의 종류·ID·제목을 붙여 의견 창으로 넘긴다', () => {
    render(<Routes>
      <Route path="/" element={<HousingAnnouncementDetailPanel detail={detail()} onClose={vi.fn()} />} />
      <Route path="/feedback" element={<FeedbackTargetProbe />} />
    </Routes>)
    fireEvent.click(screen.getByRole('link', { name: '정보가 다르면 알려 주세요' }))
    expect(JSON.parse(screen.getByTestId('feedback-target').textContent ?? 'null'))
      .toEqual({ resource: 'ANNOUNCEMENT', id: 201, name: '성남 행복주택 예비입주자 모집' })
  })

  it('본문 맨 아래에 이 공고를 붙여 의견 창을 여는 글자 버튼을 둔다', () => {
    renderPanel()
    const content = screen.getByRole('region', { name: /상세 내용$/ })
    const link = within(content).getByRole('link', { name: '정보가 다르면 알려 주세요' })
    expect(link).toHaveAttribute('href', '/feedback')
    expect(content.lastElementChild).toContainElement(link)
  })

  it.each([
    { label: 'PDF 우선', fileTypeLabel: '공고문', pdfUrl: 'https://example.com/notice.pdf', expected: '대표.PDF' },
    { label: '정정공고문', fileTypeLabel: '정정공고문', pdfUrl: 'https://example.com/notice.pdf', expected: '대표.PDF' },
    { label: 'PDF 주소 누락', fileTypeLabel: '공고문', pdfUrl: null, expected: '대표.hwpx' },
  ])('$label: 공고문 보기는 참고자료 대신 대표 공고문을 바로 연다', ({ fileTypeLabel, pdfUrl, expected }) => {
    render(<HousingAnnouncementDetailPanel detail={detail({ attachments: [
      { attachmentId: 'ref', fileName: '참고자료.pdf', fileTypeLabel: '참고자료', fileUrl: 'https://example.com/reference.pdf' },
      { attachmentId: 'hwp', fileName: '대표.hwpx', fileTypeLabel, fileUrl: 'https://example.com/notice.hwpx' },
      { attachmentId: 'pdf', fileName: '대표.PDF', fileTypeLabel, fileUrl: pdfUrl },
    ] })} onClose={vi.fn()} />)
    fireEvent.click(screen.getByRole('button', { name: '공고문 보기' }))
    const dialog = screen.getByRole('dialog', { name: '첨부파일' })
    expect(within(dialog).getByText(expected)).toBeVisible()
    expect(within(dialog).queryByRole('list', { name: '확인할 첨부파일' })).not.toBeInTheDocument()
    expect(within(dialog).queryByRole('button', { name: '파일 목록' })).not.toBeInTheDocument()
    fireEvent.click(within(dialog).getByRole('button', { name: '첨부파일 닫기' }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('opens the main PDF notice from an evidence page', async () => {
    const conditions = evidenceConditions()
    render(<ConditionsContext value={conditions}><HousingAnnouncementDetailPanel detail={detail({ attachments: [
      { attachmentId: 'ref', fileName: '참고자료.pdf', fileTypeLabel: '참고자료', fileUrl: 'https://example.com/reference.pdf' },
      { attachmentId: 'pdf', fileName: '대표.PDF', fileTypeLabel: '공고문', fileUrl: 'https://example.com/notice.pdf' },
    ] })} onClose={vi.fn()} /></ConditionsContext>)
    fireEvent.click(await screen.findByRole('button', { name: '근거 공고문 6쪽 소득표 열기' }))
    const dialog = screen.getByRole('dialog', { name: '첨부파일' })
    expect(within(dialog).getByText('대표.PDF')).toBeVisible()
    expect(conditions.notify).not.toHaveBeenCalled()
  })

  it('tells the page when the main notice is not a PDF', async () => {
    const conditions = evidenceConditions()
    render(<ConditionsContext value={conditions}><HousingAnnouncementDetailPanel detail={detail({ attachments: [
      { attachmentId: 'hwp', fileName: '대표.hwpx', fileTypeLabel: '공고문', fileUrl: 'https://example.com/notice.hwpx' },
    ] })} onClose={vi.fn()} /></ConditionsContext>)
    fireEvent.click(await screen.findByRole('button', { name: '근거 공고문 6쪽 소득표 열기' }))
    expect(conditions.notify).toHaveBeenCalledWith('공고문 6쪽을 확인해 주세요')
  })

  it('참고자료만 있으면 공고문 보기를 비활성화하고 첨부파일에서는 열 수 있다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({ attachments: [
      { attachmentId: 'ref', fileName: '참고자료.pdf', fileTypeLabel: '참고자료', fileUrl: 'https://example.com/reference.pdf' },
    ] })} onClose={vi.fn()} />)
    expect(screen.getByRole('button', { name: '공고문 보기' })).toBeDisabled()
    fireEvent.click(screen.getByRole('button', { name: '첨부파일 1개' }))
    expect(screen.getByRole('button', { name: '참고자료.pdf 보기' })).toBeEnabled()
  })

  it('내 조건, 공고 요약, 접수 일정, 단지·주택형, 첨부파일 순서로 보인다', async () => {
    render(<ConditionsContext value={evidenceConditions()}><HousingAnnouncementDetailPanel onClose={vi.fn()}
      detail={detail({ supplyRows: [supplyRow({ targets: [target('y', '청년'), target('n', '신혼부부')] })] })} /></ConditionsContext>)
    await screen.findByRole('button', { name: /근거 공고문/ })
    const headings = screen.getAllByRole('heading').map((heading) => heading.textContent)
    const order = ['내 조건', '공고 요약', '접수 일정', '온라인 접수', '단지·주택형', '신청 대상', '첨부파일']
      .map((text) => headings.findIndex((heading) => heading?.includes(text)))
    expect(order).not.toContain(-1)
    expect(order).toEqual([...order].sort((left, right) => left - right))
  })

  it('핵심 정보에서 접수 시작과 마감, 공급 규모, 지역과 공사, 신청 대상, 게시일과 조회수를 보인다', () => {
    renderDetail({ targets: ['청년', ' ', '고령자'], viewCount: 1234,
      schedules: [legacySchedule({ startAt: '2026-08-28T10:00:00', endAt: '2026-08-30T17:00:00' })] })
    expect(within(core()).getAllByRole('term').map((term) => [term.textContent, fact(term.textContent!)])).toEqual([
      ['접수 시작', '8월 28일 오전 10시'], ['접수 마감', '8월 30일 오후 5시'], ['공급 단지', '2곳'], ['공급 세대', '20세대'],
      ['보증금', '3,200만원'], ['월세', '128,000원'],
      ['지역', '경기 성남시'], ['공사', 'LH'], ['신청 대상', '청년 · 고령자'],
    ])
    expect(core()).toHaveTextContent(/게시 8월 20일조회 1,234$/)
  })

  it('모르는 핵심 정보는 0으로 적거나 숨기지 않고 공고문에서 확인하라고 한다', () => {
    renderDetail({ supplyComplexCount: 0, supplyHouseholdCount: null, targets: [], applicationEndAt: null, supplyRows: [supplyRow({ targets: [target('a', '청년', { applicationCondition: null })] })] })
    expect(['접수 마감', '공급 단지', '공급 세대', '신청 대상'].map(fact)).toEqual(Array(4).fill('공고문에서 확인'))
  })

  it('신청 대상 이름만으로 뜻을 알 수 없으면 공고문이 맨 앞에 적은 사람을 함께 적는다', () => {
    const rows = [supplyRow({ targets: [
      target('a', '가군', { applicationCondition: '의료급여 수급자인 무주택세대구성원 · 한부모가족' }),
      target('b', '나군', { applicationCondition: '북한이탈주민으로 세대 월평균소득 70%(1인 90%, 2인 80%) 이하, 자산요건 충족' }),
    ] })]
    renderDetail({ targets: ['가군', '나군'], supplyRows: rows })
    expect(fact('신청 대상')).toBe('가군: 의료급여 수급자 등\n나군: 북한이탈주민')
  })

  it('이름만으로 뜻을 알 수 없는 대상의 자격을 모르면 공고문에서 확인하라고 한다', () => {
    const rows = [supplyRow({ targets: [target('a', '가군', { applicationCondition: null }), target('b', '나군', { applicationCondition: null })] })]
    renderDetail({ targets: ['가군', '나군'], supplyRows: rows })
    expect(fact('신청 대상')).toBe('가군 · 나군 (자격은 공고문에서 확인)')
  })

  it('대상을 나누지 않는 모집은 모두에게 같은 자격을 신청 대상으로 적는다', () => {
    renderDetail({ targets: [], supplyRows: [supplyRow({ targets: [target('a', '전체', { applicationCondition: '무주택세대구성원인 성년자로, 자동차 4,542만원 이하' })] })] })
    expect(fact('신청 대상')).toBe('성인, 세대원 모두 무주택')
  })

  it('대상을 나누지 않는 모집의 신청 대상에서 무주택을 빠뜨리지 않는다', () => {
    renderDetail({ targets: [], supplyRows: [supplyRow({ targets: [target('all', '전체', { applicationCondition: '만 19세 이상 무주택세대구성원으로 소득 70% 이하' })] })] })
    expect(fact('신청 대상')).toBe('만 19세 이상, 세대원 모두 무주택')
  })

  it('접수일이 단지마다 다를 때만 핵심 정보에서 내 단지의 날짜를 확인하라고 한다', () => {
    const application = (scheduleId: string, complexName: string, date: string) => ({ ...detail().schedules[0], scheduleId, type: 'APPLICATION', name: '접수', complexName, startAt: date, endAt: date })
    const { rerender } = renderDetail({ schedules: [application('1', '가람', '2026-12-29'), application('2', '나래', '2026-12-30')] })
    expect(core()).toHaveTextContent('단지별 접수일이 달라요.')
    rerender(<HousingAnnouncementDetailPanel onClose={vi.fn()} detail={detail({ schedules: [application('1', '가람', '2026-12-29'), application('2', '나래', '2026-12-29')] })} />)
    expect(core()).not.toHaveTextContent('단지별 접수일이 달라요')
  })

  it('핵심 정보의 금액은 주택형과 대상 가운데 가장 낮은 값에 부터를 붙이고, 장기전세에는 월세를 두지 않는다', () => {
    const rows = [supplyRow({ targets: [target('a', '청년', { deposit: 20_000_000, monthlyRent: 90_000 }), target('b', '고령자', { deposit: 15_000_000, monthlyRent: null })] })]
    const { rerender } = renderDetail({ supplyRows: rows })
    expect([fact('보증금'), fact('월세')]).toEqual(['1,500만원부터', '90,000원'])
    rerender(<HousingAnnouncementDetailPanel onClose={vi.fn()} detail={detail({ supplyRows: rows, rentalTypeLabel: '장기전세' })} />)
    expect(within(core()).queryByText('월세')).not.toBeInTheDocument()
  })

  it('관리비를 아는 단지에는 공용관리비를 적고 출처를 밝힌다', () => {
    const { rerender } = renderDetail({ supplyRows: [
      supplyRow({ supplyRowId: 'small', maintenanceFee: 75_100 }), supplyRow({ supplyRowId: 'large', maintenanceFee: 116_600 }),
    ] })
    expect(cards()[0]).toHaveTextContent('공용관리비 약 75,100~116,600원')
    expect(amounts()).toHaveTextContent('공용관리비 출처 K-apt')

    rerender(<HousingAnnouncementDetailPanel onClose={vi.fn()} detail={detail({ supplyRows: [supplyRow()] })} />)
    expect(amounts()).not.toHaveTextContent('공용관리비')
  })

  it('금액을 모르면 핵심 정보와 표에 공고문에서 확인하라고 적고, 실제 0원은 0원으로 적는다', () => {
    const { rerender } = renderDetail({ supplyRows: [supplyRow({ targets: [target('a', '청년', { deposit: null, monthlyRent: null })] })] })
    expect([fact('보증금'), fact('월세')]).toEqual(['공고문에서 확인', '공고문에서 확인'])
    expect(rowTexts()[0].slice(-2)).toEqual(['공고문 확인', '공고문 확인'])
    rerender(<HousingAnnouncementDetailPanel onClose={vi.fn()} detail={detail({ supplyRows: [supplyRow({ targets: [target('a', '청년', { deposit: 0, monthlyRent: 250_000 })] })] })} />)
    expect([fact('보증금'), fact('월세')]).toEqual(['0원', '250,000원'])
    expect(rowTexts()[0].slice(-2)).toEqual(['0원', '250,000원'])
  })

  it('새 집과 예비입주자를 함께 뽑으면 공급 세대를 둘로 나눠 적고, 나눈 수가 전체와 다르면 예비입주자가 섞였다고만 밝힌다', () => {
    const rows = [
      supplyRow({ totalSupplyHouseholdCount: 43, targets: [target('a', '일반', { supplyHouseholdCount: 43, waitlistCount: 0 })] }),
      supplyRow({ supplyRowId: '2', totalSupplyHouseholdCount: 436, targets: [target('b', '일반', { supplyHouseholdCount: 436, waitlistCount: 436 })] }),
    ]
    const { rerender } = renderDetail({ supplyRows: rows, supplyHouseholdCount: 479 })
    expect(fact('공급 세대')).toBe('43세대 · 예비입주자 436명')
    rerender(<HousingAnnouncementDetailPanel onClose={vi.fn()} detail={detail({ supplyRows: rows, supplyHouseholdCount: 500 })} />)
    expect(fact('공급 세대')).toBe('500세대 · 예비입주자 포함')
    const extraWaitlist = [supplyRow({ totalSupplyHouseholdCount: 16, targets: [target('c', '일반', { supplyHouseholdCount: 16, waitlistCount: 30 })] })]
    rerender(<HousingAnnouncementDetailPanel onClose={vi.fn()} detail={detail({ supplyRows: extraWaitlist, supplyHouseholdCount: 16 })} />)
    expect(fact('공급 세대')).toBe('16세대')
  })

  it('모집 수가 모두 예비입주자면 공급 세대라고 하지 않는다', () => {
    renderDetail({ waitlistOnly: true, supplyHouseholdCount: 65 })
    expect(fact('예비입주자')).toBe('65명')
    expect(within(core()).queryByText('공급 세대')).not.toBeInTheDocument()
  })

  it('머리글에 기관 로고와 지역·유형, 접수 상태를 모으고 모르는 값은 뺀다', () => {
    const { rerender } = renderDetail()
    expect(screen.getByRole('img', { name: 'LH' })).toBeVisible()
    expect(screen.getByText('경기 성남시 · 행복주택')).toBeVisible()
    expect(within(screen.getByRole('banner')).getByText('접수중')).toBeVisible()
    expect(screen.getAllByText('정정공고')).toHaveLength(1)
    rerender(<HousingAnnouncementDetailPanel onClose={vi.fn()}
      detail={detail({ regionNames: [], rentalTypeLabel: '공고문 확인', publicationTypeLabel: '일반공고' })} />)
    expect(within(screen.getByRole('banner')).queryByText(/공고문 확인|경기/)).not.toBeInTheDocument()
    expect(screen.queryByText('정정공고')).not.toBeInTheDocument()
    // 로고가 없는 기관은 이름을 적는다.
    rerender(<HousingAnnouncementDetailPanel onClose={vi.fn()} detail={detail({ agencyCode: 'ETC', agencyName: '하남도시공사' })} />)
    expect(screen.getByText('경기 성남시 · 행복주택 · 하남도시공사')).toBeVisible()
  })

  it.each([
    [{ applicationStatus: 'APPLYING', dDay: 2 }, '8월 30일 접수 마감', 'D-2', '접수 마감까지 2일'],
    [{ applicationStatus: 'APPLYING', dDay: 0 }, '오늘 접수 마감', 'D-DAY', '오늘 접수 마감'],
    [{ applicationStatus: 'BEFORE_APPLICATION', dDay: 3 }, '8월 28일 접수 시작', 'D-3', '접수 시작까지 3일'],
    [{ applicationStatus: 'CLOSED', dDay: -3 }, '접수 마감', null, null],
    [{ applicationStatus: 'CONDITIONAL', dDay: 3 }, '조건부 접수', null, null],
  ])('핵심 정보 맨 위에서 접수 시기와 남은 날을 크게 말한다: %o', (changes, text, countdown, spoken) => {
    renderDetail(changes)
    const headline = core().querySelector('p')!
    expect(headline.querySelector('span')).toHaveTextContent(new RegExp(`^${text}$`))
    expect(headline.querySelector('strong')?.textContent ?? null).toBe(countdown)
    expect(headline.querySelector('strong')?.getAttribute('aria-label') ?? null).toBe(spoken)
  })

  it('지난 일정과 지금 접수 중인 일정, 다음 일정을 구분한다', () => {
    // 오늘은 8월 28일 낮 12시
    renderDetail({ schedules: [
      legacySchedule({ name: '인터넷 접수', startAt: '2026-08-28T09:00:00', endAt: '2026-08-29T18:00:00' }),
      legacySchedule({ scheduleId: 'd', type: 'DOCUMENT_SUBMISSION', name: '서류 제출', startAt: '2026-09-01T09:00:00', endAt: '2026-09-02T18:00:00' }),
    ] })
    const badges = () => within(reception()).getAllByRole('term').map((term) => term.querySelector('em')?.textContent ?? null)
    expect(badges()).toEqual([null, '접수중', null, null])
    vi.setSystemTime(new Date('2026-08-30T03:00:00Z'))
    renderUi(<MemoryRouter><HousingAnnouncementDetailPanel onClose={vi.fn()} detail={detail({ schedules: [
      legacySchedule({ name: '인터넷 접수', startAt: '2026-08-28T09:00:00', endAt: '2026-08-29T18:00:00' }),
      legacySchedule({ scheduleId: 'd', type: 'DOCUMENT_SUBMISSION', name: '서류 제출', startAt: '2026-09-01T09:00:00', endAt: '2026-09-02T18:00:00' }),
    ] })} /></MemoryRouter>)
    const later = screen.getAllByRole('region', { name: '접수 일정' })[1]
    expect(within(later).getAllByRole('term').map((term) => term.querySelector('em')?.textContent ?? null)).toEqual([null, null, '다음', null])
  })

  it('남은 일정이 있을 때만 캘린더에 저장할 수 있다', () => {
    const save = () => within(reception()).queryByRole('link', { name: '캘린더에 저장' })
    const { rerender } = renderDetail({ announcementId: '231' })
    expect(save()).toHaveAttribute('href', expect.stringMatching(/\/api\/v1\/announcements\/231\/calendar\.ics$/))
    // 공고일만 남거나 취소된 공고, 모든 일정이 끝난 공고에는 넣을 것이 없다.
    rerender(<HousingAnnouncementDetailPanel onClose={vi.fn()} detail={detail({ applicationStatus: 'CANCELLED' })} />)
    expect(save()).not.toBeInTheDocument()
    vi.setSystemTime(new Date('2027-12-01T03:00:00Z'))
    rerender(<HousingAnnouncementDetailPanel onClose={vi.fn()} detail={detail({ publishedAt: '2027-12-02' })} />)
    expect(save()).not.toBeInTheDocument()
  })

  it('접수 일정이 없으면 공고의 접수 기간과 발표일로 채우고, 있으면 겹쳐 적지 않는다', () => {
    const { rerender } = renderDetail({ schedules: [] })
    expect(scheduleRows()).toEqual([['게시일', '8월 20일'], ['접수', '8월 28일 ~ 30일접수 시각은 공고문에서 확인'], ['당첨 발표', '9월 10일']])
    rerender(<HousingAnnouncementDetailPanel onClose={vi.fn()} detail={detail({ schedules: [
      legacySchedule({ name: '인터넷 접수', startAt: '2026-08-28T09:00:00', endAt: '2026-08-28T18:00:00' }),
      legacySchedule({ scheduleId: 'b', name: '현장 접수', startAt: '2026-08-29T09:00:00', endAt: '2026-08-29T18:00:00' }),
      legacySchedule({ scheduleId: 'w', type: 'WINNER_ANNOUNCEMENT', typeLabel: '당첨자 발표', startAt: '2026-09-10', endAt: null }),
    ] })} />)
    expect(scheduleRows()).toEqual([
      ['게시일', '8월 20일'],
      ['인터넷 접수', '8월 28일 오전 9시 ~ 오후 6시'],
      ['현장 접수', '8월 29일 오전 9시 ~ 오후 6시'],
      ['당첨 발표', '9월 10일'],
    ])
  })

  it('단지마다 되풀이되는 일정은 한 번만 적고, 날짜순으로 두며, 날짜를 모르는 일정은 뒤에 둔다', () => {
    const schedules = Object.freeze(['새솔마을', '봇들마을'].flatMap((complexName, index) => [
      legacySchedule({ scheduleId: `c${index}`, complexName, type: 'CONTRACT', typeLabel: '계약', startAt: null, endAt: null }),
      legacySchedule({ scheduleId: `w${index}`, complexName, type: 'WINNER_ANNOUNCEMENT', typeLabel: '당첨자 발표', startAt: '2026-10-22', endAt: null }),
      legacySchedule({ scheduleId: `a${index}`, complexName }),
    ]))
    const original = JSON.stringify(schedules)
    renderDetail({ schedules })
    expect(scheduleRows()).toEqual([
      ['게시일', '8월 20일'], ['접수', '9월 28일 오전 10시 ~ 오후 4시 10분'], ['당첨 발표', '10월 22일'], ['계약', '공고문에서 확인'],
    ])
    expect(JSON.stringify(schedules)).toBe(original)
  })

  it('우리 단지보다 많은 단지가 일정에 나오면, 이름이 나온 단지 모두의 일정만 공통으로 적는다', () => {
    const names = ['새솔마을', '봇들마을', '전주효자4-1']
    renderDetail({ supplyComplexCount: 2, schedules: [
      ...names.slice(0, 2).map((complexName) => legacySchedule({ scheduleId: `a:${complexName}`, complexName })),
      legacySchedule({ scheduleId: 'later', complexName: names[2], startAt: '2026-09-30', endAt: '2026-09-30' }),
      ...names.map((complexName) => legacySchedule({ scheduleId: `w:${complexName}`, complexName, type: 'WINNER_ANNOUNCEMENT', typeLabel: '당첨자 발표', startAt: '2026-10-22', endAt: null })),
    ] })
    const rowsUnder = (name: string) => scheduleRows(within(reception()).getByRole('heading', { name }).parentElement!)
    expect(rowsUnder('봇들마을 · 새솔마을')).toEqual([['접수', '9월 28일 오전 10시 ~ 오후 4시 10분']])
    expect(rowsUnder('전주효자4-1')).toEqual([['접수', '9월 30일접수 시각은 공고문에서 확인']])
    expect(scheduleRows(within(reception()).getByText('게시일').closest('dl')!)).toEqual([['게시일', '8월 20일'], ['당첨 발표', '10월 22일']])
  })

  it('단지마다 접수일이 다르면 단지 이름 아래에 나눠 적고 순위·조건·출처를 함께 보인다', () => {
    renderDetail({ schedules: [], winnerAnnouncementAt: null, applicationSchedules: [
      applicationSchedule({ scheduleId: '1' }),
      applicationSchedule({ scheduleId: '2', supplyRank: '2순위', state: 'CONDITIONAL', condition: '1순위 미달 시 진행',
        startDate: '2026-09-02', endDate: '2026-09-02', startTime: null, endTime: null }),
      applicationSchedule({ scheduleId: '3', housingComplexId: '102', complexName: '봇들마을', startDate: '2026-09-03', endDate: '2026-09-03', sourcePage: null }),
    ] })
    const first = within(reception()).getByRole('heading', { name: '새솔마을' }).parentElement!
    const second = within(reception()).getByRole('heading', { name: '봇들마을' }).parentElement!
    expect(scheduleRows(first)).toEqual([
      ['1순위 접수', '9월 1일 오전 9시 ~ 오후 6시공고문 3쪽'],
      ['2순위 접수', '9월 2일조건부 · 1순위 미달 시 진행공고문 3쪽'],
    ])
    expect(within(first).getAllByRole('link')[0]).toHaveAttribute('href', 'https://example.com/schedule.pdf#page=3')
    expect(within(second).getByRole('link', { name: '공고문 보기' })).toHaveAttribute('href', 'https://example.com/schedule.pdf')
  })

  it('확정한 접수 일정이 있으면 원천의 접수 일정을 겹쳐 보이지 않고, 안전하지 않은 출처는 링크로 만들지 않는다', () => {
    renderDetail({ schedules: [legacySchedule({ name: '기존 접수' })],
      applicationSchedules: [applicationSchedule({ housingComplexId: null, complexName: null, sourceUrl: 'javascript:alert(1)' })] })
    expect(reception()).not.toHaveTextContent('기존 접수')
    expect(within(reception()).queryByRole('link', { name: /공고문/ })).not.toBeInTheDocument()
  })

  it('단지가 적히지 않은 일정은 확인된 단지의 일정과 섞지 않고 대상을 모른다고 밝힌다', () => {
    renderDetail({ winnerAnnouncementAt: null, schedules: [
      legacySchedule({ scheduleId: 'known', complexName: '새솔마을' }),
      legacySchedule({ scheduleId: 'unknown', complexName: null }),
    ], supplyRows: [supplyRow(), supplyRow({ supplyRowId: '402', complex: { ...supplyRow().complex!, complexId: '102', name: '봇들마을' } })] })
    const rowsUnder = (name: string) => scheduleRows(within(reception()).getByRole('heading', { name }).parentElement!)
    const application = ['접수', '9월 28일 오전 10시 ~ 오후 4시 10분']
    expect(rowsUnder('새솔마을')).toEqual([application])
    expect(rowsUnder('대상 단지는 공고문에서 확인')).toEqual([application])
  })

  it.each([0, 2])('어느 단지를 모집하는지 모르는 공고(%i곳)의 일정은 단지마다 다른 일정처럼 나누지 않는다', (supplyComplexCount) => {
    renderDetail({ supplyRows: [], supplyComplexCount, winnerAnnouncementAt: '2026-10-22', schedules: [legacySchedule({ complexName: null })] })
    expect(scheduleRows()).toEqual([['게시일', '8월 20일'], ['접수', '9월 28일 오전 10시 ~ 오후 4시 10분'], ['당첨 발표', '10월 22일']])
    expect(within(reception()).queryByRole('heading', { name: /단지/ })).not.toBeInTheDocument()
  })

  it('공고문과 맞춰 보지 않은 공고는 기관 목록의 시각을 보이지 않고 날짜만 적는다', () => {
    const schedules = [legacySchedule({ name: '접수', startAt: '2026-08-28T09:30:00', endAt: '2026-08-30T16:05:00' })]
    const { rerender } = renderDetail({ schedules, supplyConfirmed: false })
    expect(reception()).not.toHaveTextContent(/오전|오후/)
    expect(core()).not.toHaveTextContent(/오전|오후/)
    expect(scheduleRows()).toContainEqual(['접수', '8월 28일 ~ 30일접수 시각은 공고문에서 확인'])
    rerender(<HousingAnnouncementDetailPanel onClose={vi.fn()} detail={detail({ schedules, supplyConfirmed: true })} />)
    expect(scheduleRows()).toContainEqual(['접수', '8월 28일 오전 9시 30분 ~ 30일 오후 4시 5분'])
  })

  it('한 순위의 접수일만 알면 합친 기간에 누구나 넣을 수 있다고 하지 않는다', () => {
    const merged = legacySchedule({ name: '접수', startAt: '2026-08-28T10:00:00', endAt: '2026-08-29T16:10:00' })
    const second = legacySchedule({ scheduleId: 's', name: '2순위 신청접수', startAt: '2026-08-29T10:00:00', endAt: '2026-08-29T16:00:00' })
    const { rerender } = renderDetail({ schedules: [merged, second], applicationEndAt: '2026-08-29' })
    // 합친 기간의 시각(오후 4시 10분)이 아니라 순위별 접수의 시각을 쓰고, 모르는 쪽은 날짜만 적는다.
    expect([fact('접수 시작'), fact('접수 마감')]).toEqual(['8월 28일', '8월 29일 오후 4시'])
    expect(scheduleRows()).toEqual(expect.arrayContaining([
      ['전체 순위 접수 기간', '8월 28일 ~ 29일'], ['2순위 신청접수', '8월 29일 오전 10시 ~ 오후 4시'],
    ]))
    expect(screen.getAllByText(/순위별 접수일/).map((line) => line.closest('section')!.getAttribute('aria-label'))).toEqual(['공고 요약', '접수 일정'])
    rerender(<HousingAnnouncementDetailPanel onClose={vi.fn()} detail={detail({ schedules: [merged] })} />)
    expect(scheduleRows().map(([term]) => term)).toContain('접수')
    expect(screen.queryByText(/순위별 접수일/)).not.toBeInTheDocument()
  })

  it('캘린더 파일에 합친 기간만 남아도 저장할 수 있고, 순위별 접수가 모두 말해 주면 지난 뒤에는 두지 않는다', () => {
    const merged = legacySchedule({ name: '접수', startAt: '2020-08-28T10:00:00', endAt: '2099-08-30T16:00:00' })
    const first = legacySchedule({ scheduleId: 'f', name: '1순위 접수', startAt: '2020-08-28T10:00:00', endAt: '2020-08-28T16:00:00' })
    const save = () => within(reception()).queryByRole('link', { name: '캘린더에 저장' })
    const { rerender } = renderDetail({ schedules: [merged, first], winnerAnnouncementAt: null })
    expect(save()).toBeInTheDocument()
    const ended = { ...merged, endAt: '2020-08-28T16:00:00' }
    rerender(<HousingAnnouncementDetailPanel onClose={vi.fn()} detail={detail({ schedules: [ended, first], winnerAnnouncementAt: null })} />)
    expect(save()).not.toBeInTheDocument()
  })

  it('다른 단지의 순위별 접수 때문에 한 단지의 접수를 합친 기간으로 부르지 않는다', () => {
    renderDetail({ supplyConfirmed: true, schedules: [
      legacySchedule({ name: '접수', complexName: '봉동', startAt: '2026-08-28T10:00:00', endAt: '2026-08-29T16:00:00' }),
      legacySchedule({ scheduleId: 's', name: '1순위 접수', complexName: '신세계', startAt: '2026-08-28T10:00:00', endAt: '2026-08-28T16:00:00' }),
    ] })
    expect(scheduleRows()).toContainEqual(['접수', '8월 28일 오전 10시 ~ 29일 오후 4시'])
  })

  it('띄어쓰기만 다른 같은 날의 일정은 시각을 아는 쪽만 적는다', () => {
    renderDetail({ schedules: [
      legacySchedule({ scheduleId: 'a', type: 'ETC', typeLabel: '기타', name: '서류제출 대상자 발표', startAt: '2026-09-12T00:00:00', endAt: '2026-09-12T00:00:00' }),
      legacySchedule({ scheduleId: 'b', type: 'ETC', typeLabel: '기타', name: '서류제출 대상자발표', startAt: '2026-09-12T14:00:00', endAt: '2026-09-12T14:00:00' }),
    ] })
    expect(scheduleRows().filter(([term]) => term!.includes('대상자'))).toEqual([['서류 제출 대상자 발표', '9월 12일 오후 2시']])
  })

  it('소득 유무로 나뉜 대상의 한쪽만 적힌 단지는 모집하지 않는다고 단정하지 않는다', () => {
    const complex = (id: string, name: string) => ({ ...supplyRow().complex!, complexId: id, name })
    renderDetail({ supplyRows: [
      supplyRow({ complex: complex('1', '가마을'), targets: [target('a', '청년(소득 없음)'), target('b', '청년(소득 있음)')] }),
      supplyRow({ supplyRowId: '2', complex: complex('2', '나마을'), targets: [target('c', '대학생'), target('d', '청년(소득 있음)')] }),
      supplyRow({ supplyRowId: '3', complex: complex('3', '다마을'), targets: [target('e', '고령자')] }),
    ] })
    fireEvent.click(screen.getByRole('button', { name: '청년(소득 없음)' }))
    expect(screen.getByRole('heading', { name: '신청 대상' }).parentElement).toHaveTextContent('해당 단지 1곳 · 1곳은 공고문에서 확인')
  })

  it('올해가 아닌 날짜에는 모두 내년을 붙인다', () => {
    renderDetail({ schedules: [], applicationStartAt: '2027-01-05', applicationEndAt: '2027-01-08', winnerAnnouncementAt: '2027-04-29' })
    expect(scheduleRows().map(([, date]) => date)).toEqual(['8월 20일', '내년 1월 5일 ~ 8일접수 시각은 공고문에서 확인', '내년 4월 29일'])
  })

  it('단지 아래에 주택형마다 면적·모집 수·보증금·월세를 접힌 채로도 보인다', () => {
    renderDetail()
    expect(columns()).toEqual(['전용면적', '모집', '보증금', '월세'])
    expect(rowTexts()).toEqual([
      ['36.2㎡11.0평 · 36A', '12세대', '3,200만원', '128,000원'],
      ['44.1㎡13.3평 · 44B', '8세대', '공고문 확인', '공고문 확인'],
    ])
    expect(complexNames()).toEqual(['새솔마을', '봇들마을'])
    expect(complexCounts()).toEqual(['12공급 세대', '8공급 세대'])
    expect(cards()[0]).toHaveTextContent('경기 성남시 수정구총 1,046세대')
  })

  it('단지 이름 앞에 그 단지에서 모집하는 수를 보이고, 여러 단지를 묶어 뽑으면 단지 수로 보이지 않는다', () => {
    const botdeul = { ...supplyRow().complex!, complexId: '102', name: '봇들마을' }
    const pooled = { id: 7, householdCount: 30 }
    const { unmount } = renderDetail({ waitlistOnly: true, supplyRows: [
      supplyRow({ totalSupplyHouseholdCount: 5 }), supplyRow({ supplyRowId: 'b', totalSupplyHouseholdCount: 35 }),
      supplyRow({ supplyRowId: 'c', complex: botdeul, totalSupplyHouseholdCount: null, targets: [] }),
    ] })
    expect(complexCounts()).toEqual(['40예비입주자', null])
    unmount()
    renderDetail({ supplyRows: [
      supplyRow({ sharedRecruitment: pooled }), supplyRow({ supplyRowId: 'b', complex: botdeul, sharedRecruitment: pooled }),
    ] })
    expect(complexCounts()).toEqual([null, null])
  })

  it("'예비'의 뜻은 예비 수를 적은 주택형 표 아래에서만 한 번 알린다", () => {
    const { unmount } = renderDetail({ waitlistOnly: true })
    expect(screen.getAllByText(/공실이 생기면/)).toHaveLength(1)
    expect(screen.getByRole('region', { name: '공고 요약' })).not.toHaveTextContent('공실이 생기면')
    unmount()
    // 예비 수를 모르면 표에 '예비' 칸이 없어 뜻도 적지 않는다.
    renderDetail({ waitlistOnly: true, supplyRows: [supplyRow({ totalSupplyHouseholdCount: null, targets: [target('a', '청년', { supplyHouseholdCount: null, waitlistCount: null })] })] })
    expect(columns()).not.toContain('예비')
    expect(screen.queryByText(/공실이 생기면/)).not.toBeInTheDocument()
  })

  it('대상을 나누지 않은 모집을 누구나 신청할 수 있다고 말하지 않는다', () => {
    const { unmount } = renderDetail({ supplyRows: [supplyRow({ targets: [target('a', '전체', { applicationCondition: null })] })] })
    expect(housingType('새솔마을 36A')).toHaveTextContent('신청 자격은 공고문에서 확인')
    unmount()
    renderDetail({ supplyRows: [supplyRow({ targets: [target('a', '전체', { applicationCondition: '무주택세대구성원' })] })] })
    expect(housingType('새솔마을 36A')).toHaveTextContent('대상 구분 없음')
  })

  it('예비입주자만 모집하면 모집 수를 사람 수로 센다', () => {
    renderDetail({ waitlistOnly: true })
    expect(columns()[1]).toBe('예비')
    expect(rowTexts()[0][1]).toBe('12명')
    expect(housingType('새솔마을 36A')).toHaveTextContent('예비입주자 30명')
    expect(housingType('새솔마을 36A')).not.toHaveTextContent('세대')
  })

  it('이 공고에서 고친 주택형 이름과 면적을 쓰고, 묶음 모집 수를 주택형의 수로 보이지 않는다', () => {
    renderDetail({ supplyRows: [supplyRow({ displayHousingTypeName: '36형 정정', exclusiveArea: 37.5, supplyArea: 52,
      sharedRecruitment: { id: 1, householdCount: 12 } })] })
    expect(rowTexts()[0].slice(0, 2)).toEqual(['37.5㎡11.3평 · 36형 정정', '공통 12세대'])
    expect(housingType('새솔마을 36형 정정')).toHaveTextContent('주택형 통합 모집 · 공급면적 52㎡')
  })

  it('공고가 비운 면적을 단지 기본 면적으로 채우지 않는다', () => {
    renderDetail({ supplyRows: [supplyRow({ exclusiveArea: null, supplyArea: null })] })
    expect(rowTexts()[0][0]).toBe('36A')
    expect(housingType('새솔마을 36A')).not.toHaveTextContent('㎡')
  })

  it('입주 연월을 이번 모집의 입주 예정으로 단정하지 않는다', () => {
    renderDetail({ supplyRows: [supplyRow({ occupancyExpectedYearMonth: '2006-12' })] })
    expect(housingType('새솔마을 36A')).toHaveTextContent('첫 입주 2006년 12월')
    expect(screen.queryByText(/입주 예정|준공/)).not.toBeInTheDocument()
  })

  it('이름이 같은 주택형도 모두 보이고 0세대를 모르는 수로 바꾸지 않는다', () => {
    renderDetail({ supplyRows: Array.from({ length: 12 }, (_, index) => supplyRow({ supplyRowId: `row-${index}`, exclusiveArea: 36 + index, totalSupplyHouseholdCount: index })) })
    expect(rowTexts()).toHaveLength(12)
    expect(rowTexts()[0][1]).toBe('0세대')
  })

  it('대상마다 금액이 다르면 가장 낮은 금액임을 알리고, 펼치면 대상별 금액을 보인다', () => {
    renderDetail({ supplyRows: [supplyRow({ targets: [
      target('y', '청년', { deposit: 180_000_000, monthlyRent: 180_000 }),
      target('n', '신혼부부', { deposit: 18_005_000, monthlyRent: 200_000 }),
    ] })] })
    expect(rowTexts()[0].slice(2)).toEqual(['1,800만원', '180,000원'])
    expect(screen.getByText('신청 대상별 최저 금액')).toBeVisible()
    const toggle = screen.getByRole('button', { name: '새솔마을 대상별 임대 조건·모집 규모 보기' })
    expect(toggle).toHaveAttribute('aria-expanded', 'false')
    fireEvent.click(toggle)
    expect(screen.getByRole('button', { name: '새솔마을 대상별 임대 조건·모집 규모 접기' })).toHaveAttribute('aria-expanded', 'true')
    const [young, newlywed] = within(screen.getByRole('list', { name: '대상별 임대 조건' })).getAllByRole('listitem')
    expect(young).toHaveTextContent('청년보증금 1억 8,000만원월세 180,000원')
    expect(newlywed).toHaveTextContent('신혼부부보증금 1,800만 5,000원월세 200,000원')
    fireEvent.click(screen.getByRole('button', { name: '청년' }))
    expect(rowTexts()[0].slice(2)).toEqual(['1억 8,000만원', '180,000원'])
    expect(screen.queryByText(/최저 금액/)).not.toBeInTheDocument()
    // 화면 낭독기에도 금액이 바뀐 것을 알린다.
    expect(screen.getByText('청년 선택').closest('[aria-live]')).not.toBeNull()
  })

  it('자격이 모두 같으면 고르지 않아도 한 번만 보이고, 단지 카드 안에서는 되풀이하지 않는다', () => {
    const condition = '무주택자, 19~39세, 미혼, 소득 100% 이하'
    renderDetail({ supplyRows: [supplyRow({ targets: [target('y', '청년', { applicationCondition: condition }), target('n', '신혼부부', { applicationCondition: condition })] })] })
    expect(screen.getByRole('group', { name: '신청 자격' })).toHaveTextContent('19~39세, 미혼본인 무주택, 소득 기준도 있어요.')
    fireEvent.click(screen.getByRole('button', { name: /대상별 임대 조건·모집 규모 보기/ }))
    expect(within(screen.getByRole('list', { name: '공급 단지' })).queryByText(/19~39세/)).not.toBeInTheDocument()
  })

  it('신청 자격은 짧게 먼저 보이고, 펼치면 그 아래에 경우마다 기준과 공고문 단추를 보인다', () => {
    renderDetail({ supplyRows: [supplyRow({ targets: [target('y', '청년', {
      applicationCondition: '무주택자, 19~39세, 미혼, 소득 100% 이하 · 무주택자, 5년 이내 사회초년생, 미혼, 소득 100% 이하' })] })] })
    expect(screen.getByRole('heading', { name: '청년 신청 자격' })).toBeVisible()
    const eligibility = screen.getByRole('group', { name: '청년 신청 자격' })
    expect(within(eligibility).getAllByRole('listitem').map(({ textContent }) => textContent)).toEqual(['19~39세, 미혼', '5년 이내 사회초년생, 미혼'])
    expect(eligibility).toHaveTextContent('아래 중 하나에 해당하면 돼요.')
    expect(eligibility).toHaveTextContent('본인 무주택, 소득 기준도 있어요. 빠진 조건이 있을 수 있어요.')
    const detail = within(eligibility).getByRole('heading', { name: '5년 이내 사회초년생, 미혼', hidden: true }).parentElement!
    expect(detail.closest('[inert]')).not.toBeNull()
    fireEvent.click(within(eligibility).getByRole('button', { name: '청년 신청 자격 자세히 보기' }))
    expect(detail.closest('[inert]')).toBeNull()
    expect(detail).toHaveTextContent('5년 이내 사회초년생, 미혼본인 무주택소득 100% 이하')
    // 소득 비율만 보고 신청하지 못한다고 여기지 않게 한다.
    expect(eligibility).toHaveTextContent('1·2인 가구나 맞벌이는 소득 기준이 더 높을 수 있어요.')
    // 펼쳐도 누구의 자격인지는 그대로 보인다.
    expect(within(eligibility).getAllByRole('listitem')).toHaveLength(2)
    fireEvent.click(within(eligibility).getByRole('button', { name: '공고문에서 자격과 순위 확인하기' }))
    expect(screen.getByRole('dialog')).toBeVisible()
  })

  it('경우가 많으면 셋만 먼저 보이고, 저장된 자격이 잘렸을 수 있어 몇 가지가 더 있다고 단정하지 않는다', () => {
    renderDetail({ supplyRows: [supplyRow({ targets: [target('n', '신혼부부', { applicationCondition: '혼인 중 · 혼인 예정 · 한부모 · 주거약자 · 예비 주거약자' })] })] })
    const eligibility = screen.getByRole('group', { name: '신혼부부 신청 자격' })
    expect(within(eligibility).getAllByRole('listitem')).toHaveLength(3)
    expect(eligibility).toHaveTextContent('이 밖에 다른 경우도 있어요.')
    // 하나만 맞으면 되는지 알 수 없으면 그렇다고 적지 않는다.
    expect(eligibility).not.toHaveTextContent('하나에 해당하면 돼요')
  })

  it('펼쳐도 더 볼 자격이 없으면 펼침 단추 대신 공고문 단추를 바로 보인다', () => {
    renderDetail({ supplyRows: [supplyRow({ targets: [target('s', '수급자', { applicationCondition: '무주택세대구성원인 주거급여수급자' })] })] })
    const eligibility = screen.getByRole('group', { name: '수급자 신청 자격' })
    expect(eligibility).toHaveTextContent('주거급여 수급자세대원 모두 무주택 기준도 있어요.')
    expect(within(eligibility).getAllByRole('button').map(({ textContent }) => textContent)).toEqual(['공고문에서 자격과 순위 확인하기'])
  })

  it('안내를 받으면 짧은 요약은 그대로 두고 펼친 내용만 금액과 공고문 쪽수로 바꾼다', async () => {
    const guide = respondGuide([['청년', '무주택자, 19~39세, 미혼, 소득 100% 이하', [applicant({ names: ['청년'], who: ['만 19~39세', '미혼', '본인 무주택'],
      limits: [{ name: '월소득', text: '가구원 수별 1인 458만원, 2인 646만원 이하', details: ['함께 사는 세대원을 모두 합친 금액'] }], others: ['청약통장에 가입해야 해요'], page: 8 })]]])
    renderDetail({ supplyRows: [supplyRow({ targets: [target('y', '청년', { applicationCondition: '무주택자, 19~39세, 미혼, 소득 100% 이하' })] })] })
    const eligibility = screen.getByRole('group', { name: '청년 신청 자격' })
    const summary = '19~39세, 미혼본인 무주택, 소득 기준도 있어요. 빠진 조건이 있을 수 있어요.'
    expect(eligibility).toHaveTextContent(`${summary}신청 자격 자세히 보기19~39세, 미혼본인 무주택소득 100% 이하`)

    expect(await within(eligibility).findByText('가구원 수별 1인 458만원, 2인 646만원 이하')).toBeInTheDocument()
    expect(guide).toHaveBeenCalledWith(expect.stringContaining('/api/v2/announcements/201/eligibility-guide'), expect.anything())
    expect(eligibility).toHaveTextContent(`${summary}신청 자격 자세히 보기만 19~39세, 미혼, 본인 무주택월소득`)
    expect(eligibility).toHaveTextContent('함께 사는 세대원을 모두 합친 금액청약통장에 가입해야 해요')
    expect(eligibility).not.toHaveTextContent('100%')
    fireEvent.click(within(eligibility).getByRole('button', { name: '청년 신청 자격 자세히 보기' }))
    fireEvent.click(within(eligibility).getByRole('button', { name: '공고문 8쪽에서 자격과 순위 확인하기' }))
    expect(screen.getByRole('dialog')).toBeVisible()
  })

  it('자격 문장이 없는 대상은 안내로 요약하고, 안내에서도 누구인지 모르면 정리하지 못했다고 알린다', async () => {
    respondGuide([['신혼부부', null, [applicant({ names: ['신혼부부'], who: ['부부 또는 예비부부', '혼인 7년 이내'], limits: [{ name: '총자산', text: '3억 4,500만원 이하', details: [] }] })]],
      ['수급자', null, [applicant({ names: ['수급자'], who: ['만 65세 이상'], page: 6, unresolved: true })]]], { unlinked: [applicant({ names: ['장기종사자'], others: ['미성년 자녀가 있는 사람'] })] })
    renderDetail({ supplyRows: [supplyRow({ targets: [target('n', '신혼부부', { applicationCondition: null }), target('s', '수급자', { applicationCondition: null })] })] })
    fireEvent.click(screen.getByRole('button', { name: '신혼부부' }))
    const eligibility = await screen.findByRole('group', { name: '신혼부부 신청 자격' })
    expect(eligibility).toHaveTextContent('부부 또는 예비부부, 혼인 7년 이내총자산 기준도 있어요. 빠진 조건이 있을 수 있어요.')
    // 어느 모집인지 모르는 자격은 그 사람이 있다는 것만 알린다.
    expect(eligibility).toHaveTextContent('공고문에는 장기종사자 자격도 따로 적혀 있어요. 어느 모집인지는 공고문에서 확인해 주세요.')
    expect(eligibility).not.toHaveTextContent('미성년 자녀')

    fireEvent.click(screen.getByRole('button', { name: '수급자' }))
    expect(amounts()).toHaveTextContent('신청 자격을 아직 정리하지 못했어요.')
    expect(amounts()).not.toHaveTextContent('만 65세 이상')
    expect(within(amounts()).getByRole('button', { name: '공고문 6쪽에서 자격 확인하기' })).toBeVisible()
  })

  it('자격 문장이 누구인지 이미 적은 대상은 안내의 이름을 되풀이하지 않고, 되풀이되는 설명은 한 번만 적는다', async () => {
    const condition = '무주택자, 19~39세, 미혼, 소득 100% 이하 · 무주택자, 5년 이내 사회초년생, 미혼, 소득 100% 이하'
    const limits = [{ name: '월소득', text: '458만원 이하', details: ['함께 사는 세대원을 모두 합친 금액', '맞벌이 부부는 기준이 더 높아요'] },
      { name: '총자산', text: '2억 5,100만원 이하', details: ['함께 사는 세대원을 모두 합친 금액'] }]
    respondGuide([['청년', condition, [applicant({ names: ['청년'], who: ['만 19~39세', '미혼'], limits }),
      applicant({ names: ['예술인'], who: ['미혼'], limits, others: ['일한 기간이 총 5년 이내인 자'] })]]])
    renderDetail({ supplyRows: [supplyRow({ targets: [target('y', '청년', { applicationCondition: condition })] })] })
    const eligibility = screen.getByRole('group', { name: '청년 신청 자격' })
    await within(eligibility).findByText('458만원 이하')
    expect(eligibility).toHaveTextContent('모두 갖춰야 하는 조건미혼월소득458만원 이하맞벌이 부부는 기준이 더 높아요총자산2억 5,100만원 이하월소득·총자산: 함께 사는 세대원을 모두 합친 금액경우에 따라 확인할 내용일한 기간이 총 5년 이내인 자')
    // 요약은 일하는 사람 모두인데 안내의 이름만 보고 예술인만 된다고 읽지 않게 한다.
    expect(eligibility).not.toHaveTextContent('예술인')
  })

  it('대상을 읽지 못한 단지가 많은 공고는 공고 전체에서 신청할 수 있는 사람을 보이고, 단지마다 다를 수 있다고 알린다', async () => {
    const rowIn = (index: number, name: string) => supplyRow({ supplyRowId: `${index}`, targets: [target(`t${index}`, name, { applicationCondition: null })],
      complex: { ...supplyRow().complex!, complexId: `${index}`, name: `단지${index}호` } })
    respondGuide([['전체', null, [applicant({ names: ['일반'], who: ['서울특별시 거주'] }), applicant({ names: ['우선공급 고령자'], who: ['만 65세 이상', '서울특별시 거주'] })]],
      ['일반', null, [applicant({ names: ['일반'], who: ['서울특별시 거주'] })]]])
    renderDetail({ supplyRows: [rowIn(0, '일반'), rowIn(1, '전체'), rowIn(2, '전체')] })
    const eligibility = await screen.findByRole('group', { name: '신청 자격' })
    expect(within(eligibility).getAllByRole('listitem').map(({ textContent }) => textContent)).toEqual(['일반', '우선공급 고령자, 만 65세 이상'])
    expect(eligibility).toHaveTextContent('단지마다 신청할 수 있는 대상이 다를 수 있어요.')
  })

  it('똑같이 걸린 조건은 한 번만 적고, 서로 다른 금액은 그 사람 옆에 둔다', async () => {
    const assets = { name: '총자산', text: '2억 4,500만원 이하', details: [] }
    respondGuide([['유공자·수급자', null, [
      applicant({ names: ['국가유공자', '참전유공자'], who: ['만 19세 이상', '세대원 모두 무주택'], limits: [{ name: '월소득', text: '344만원 이하', details: [] }, assets] }),
      applicant({ names: ['수급권자'], who: ['만 65세 이상', '세대원 모두 무주택'], limits: [assets] })]]])
    renderDetail({ supplyRows: [supplyRow({ targets: [target('v', '유공자·수급자', { applicationCondition: null })] })] })
    const eligibility = await screen.findByRole('group', { name: '유공자·수급자 신청 자격' })
    expect(eligibility).toHaveTextContent('아래 중 하나에 해당하면 돼요.')
    expect(eligibility).toHaveTextContent('세대원 모두 무주택, 총자산 기준이 있고, 경우에 따라 월소득 기준도 있어요.')
    expect(eligibility).toHaveTextContent('국가유공자, 참전유공자만 19세 이상월소득344만원 이하수급권자만 65세 이상모두 갖춰야 하는 조건세대원 모두 무주택총자산2억 4,500만원 이하')
  })

  it('다른 공고로 바꾸면 앞 공고의 안내를 보이지 않는다', async () => {
    const youth = supplyRow({ targets: [target('y', '청년', { applicationCondition: null })] })
    respondGuide([['청년', null, [applicant({ names: ['청년'], who: ['만 19~39세'] })]]])
    const { rerender } = render(<HousingAnnouncementDetailPanel detail={detail({ supplyRows: [youth] })} onClose={vi.fn()} />)
    expect(await screen.findByText('만 19~39세')).toBeInTheDocument()
    vi.mocked(fetch).mockReturnValue(new Promise(() => {}))
    rerender(<HousingAnnouncementDetailPanel detail={detail({ announcementId: '202', supplyRows: [youth] })} onClose={vi.fn()} />)
    expect(screen.queryByText('만 19~39세')).not.toBeInTheDocument()
    expect(amounts()).not.toHaveTextContent('아직 정리하지 못했어요')
  })

  it('비교할 수 있는 공고인지는 안내로 알고, 받지 못했으면 공급표의 자격으로 짐작한다', async () => {
    const guest = { ...evidenceConditions(), mode: 'guest' as const, hasProfile: false, stored: null }
    const show = (applicationCondition: string | null) => render(<ConditionsContext value={guest}>
      <HousingAnnouncementDetailPanel detail={detail({ supplyRows: [supplyRow({ targets: [target('a', '전체', { applicationCondition })] })] })} onClose={vi.fn()} />
    </ConditionsContext>)
    const compare = () => screen.getByRole('region', { name: '내 조건과 비교' })
    const first = show(null)
    expect(compare()).toHaveTextContent('나에게 맞는 다른 공고 찾기')
    first.unmount()
    respondGuide([['전체', null, [applicant({ who: ['만 19세 이상'] })]]])
    const second = show(null)
    await waitFor(() => expect(compare()).toHaveTextContent('나도 신청할 수 있을까?'))
    second.unmount()
    respondGuide([], { availability: 'NOT_STRUCTURED' })
    show('무주택세대구성원')
    await waitFor(() => expect(compare()).toHaveTextContent('나에게 맞는 다른 공고 찾기'))
  })

  it('일부 경우에만 있는 기준은 모두에게 걸리는 것처럼 적지 않는다', () => {
    renderDetail({ supplyRows: [supplyRow({ targets: [target('s', '창업인·수급자', { applicationCondition: '무주택세대구성원인 창업자, 소득 기준 충족, 청약저축 가입 · 무주택세대구성원인 주거급여수급자' })] })] })
    expect(screen.getByRole('group', { name: '창업인·수급자 신청 자격' })).toHaveTextContent('세대원 모두 무주택 기준이 있고, 경우에 따라 소득, 청약저축 기준도 있어요.')
  })

  it('함께 쓰는 예비자 수는 대상마다 나누지 않고 누구와 함께인지 적는다', () => {
    const shared = { count: 20, targets: ['청년(소득 없음)', '청년(소득 있음)'] }
    const own = { supplyHouseholdCount: null, waitlistCount: null, sharedWaitlistCount: shared }
    renderDetail({ supplyRows: [supplyRow({ totalSupplyHouseholdCount: null, targets: [target('a', '청년(소득 없음)', own), target('b', '청년(소득 있음)', own)] })] })
    expect(rowTexts()[0][1]).toBe('20세대')
    expect(housingType('새솔마을 36A')).toHaveTextContent('예비입주자 20명 · 청년(소득 있음)과 통합 모집')
    expect(housingType('새솔마을 36A')).toHaveTextContent('예비입주자 20명 · 청년(소득 없음)과 통합 모집')
  })

  it('신청 대상을 고르면 자리를 옮기지 않고 모든 단지의 금액과 수를 그 대상으로 바꾼다', () => {
    const botdeul = { ...supplyRow().complex!, complexId: '102', name: '봇들마을' }
    renderDetail({ supplyRows: [
      supplyRow({ targets: [target('y', '청년', { deposit: 30_000_000, monthlyRent: 120_000, waitlistCount: 5 }), target('n', '신혼부부', { deposit: 50_000_000, monthlyRent: 200_000, waitlistCount: 7 })] }),
      supplyRow({ supplyRowId: 'other', complex: botdeul, targets: [target('n2', '신혼부부', { deposit: 40_000_000 }), target('all', '전체', { deposit: null, monthlyRent: null, waitlistCount: null, supplyHouseholdCount: null, priority: '1순위', applicationCondition: '무주택세대구성원' })] }),
      supplyRow({ supplyRowId: 'third', complex: { ...botdeul, complexId: '103', name: '늘푸른마을' }, targets: [target('n3', '신혼부부')] }),
    ] })
    const chips = screen.getByRole('group', { name: '신청 대상' })
    expect(within(chips).getAllByRole('button').map((button) => button.textContent)).toEqual(['전체', '청년', '신혼부부'])
    const before = complexNames()
    fireEvent.click(within(chips).getByRole('button', { name: '신혼부부' }))
    expect(within(chips).getByRole('button', { name: '신혼부부' })).toHaveAttribute('aria-pressed', 'true')
    expect(rowTexts().map((cells) => cells.slice(1))).toEqual([
      ['7세대', '5,000만원', '200,000원'], ['12세대', '4,000만원', '128,000원'], ['12세대', '3,200만원', '128,000원'],
    ])
    fireEvent.click(within(chips).getByRole('button', { name: '청년' }))
    expect(complexNames()).toEqual(before)
    expect(amounts()).toHaveTextContent('청년 모집 없음')
    expect(screen.getByText('전체 3곳 중 해당 단지 2곳')).toBeVisible()
  })

  it('대상을 읽지 못한 단지는 고른 대상을 모집한다고 세지 않고 뒤에서 공고문 확인을 알린다', () => {
    const place = (complexId: string, name: string) => ({ ...supplyRow().complex!, complexId, name })
    renderDetail({ supplyRows: [
      supplyRow({ complex: place('1', '모름마을'), targets: [target('u', '전체', { applicationCondition: null })] }),
      supplyRow({ supplyRowId: 'b', complex: place('2', '나눔마을'), targets: [target('g', '일반'), target('w', '주거약자용')] }),
    ] })
    fireEvent.click(screen.getByRole('button', { name: '주거약자용' }))
    expect(screen.getByText('해당 단지 1곳 · 1곳은 공고문에서 확인')).toBeVisible()
    expect(amounts()).toHaveTextContent('나눔마을')
    expect(amounts()).not.toHaveTextContent('모름마을')
    fireEvent.click(screen.getByRole('button', { name: '대상 미확인 단지 1곳 보기' }))
    expect(amounts().textContent!.indexOf('나눔마을')).toBeLessThan(amounts().textContent!.indexOf('모름마을'))
    expect(amounts()).toHaveTextContent('주거약자용 모집 여부는 공고문에서 확인')
  })

  it('단지가 많은 공고는 시·군·구로 묶고 고른 지역의 단지만 보일 수 있다', () => {
    const rowIn = (index: number, address: string) => supplyRow({ supplyRowId: `${index}`, complex: { ...supplyRow().complex!, complexId: `${index}`, name: `단지${index}호`, address } })
    const districts = ['서울특별시 송파구 가로 1', '서울특별시 강남구 나로 2', '경기도 수원시 장안구 다로 3']
    const changes = { supplyRows: Array.from({ length: 12 }, (_, index) => rowIn(index, districts[index % 3])) }
    const onDistrictChange = vi.fn()
    const onComplexHover = vi.fn()
    const onLeave = vi.fn()
    const { unmount } = renderDetail(changes, { onDistrictChange, onComplexHover, onLeave, onOpenComplex: vi.fn() })
    const headings = () => within(amounts()).getAllByRole('heading', { level: 4 }).map((heading) => heading.textContent).filter((text) => text!.endsWith('곳'))
    // 몇 곳만 먼저 보여 아래의 비교와 신청 방법이 멀지 않게 하되, 지역별 수는 전체로 센다.
    expect(headings()).toEqual(['강남구 4곳', '송파구 4곳'])
    expect(rowTexts()).toHaveLength(5)
    fireEvent.click(screen.getByRole('button', { name: '단지 12곳 모두 보기' }))
    expect(headings()).toEqual(['강남구 4곳', '송파구 4곳', '수원시 장안구 4곳'])
    expect(rowTexts()).toHaveLength(12)
    expect(screen.queryByRole('button', { name: /모두 보기$/ })).not.toBeInTheDocument()
    fireEvent.change(screen.getByRole('combobox', { name: '지역' }), { target: { value: '송파구' } })
    expect(headings()).toEqual(['송파구 4곳'])
    expect(rowTexts()).toHaveLength(4)
    // 지도가 고른 지역과 가리킨 단지를 따라간다.
    expect(onDistrictChange).toHaveBeenLastCalledWith(['0', '3', '6', '9'])
    const complex = screen.getByRole('button', { name: '단지3호 단지 상세 보기' })
    fireEvent.pointerEnter(complex.closest('li')!, { pointerType: 'mouse' })
    expect(onComplexHover).toHaveBeenLastCalledWith('3')
    fireEvent.pointerLeave(complex.closest('li')!, { pointerType: 'mouse' })
    expect(onComplexHover).toHaveBeenLastCalledWith(null)
    // 단지를 보고 돌아와도 고른 지역이 그대로다.
    fireEvent.click(complex)
    unmount()
    renderDetail(changes, { initialPosition: onLeave.mock.calls[0][0], onDistrictChange })
    expect(headings()).toEqual(['송파구 4곳'])
    fireEvent.change(screen.getByRole('combobox', { name: '지역' }), { target: { value: '' } })
    expect(onDistrictChange).toHaveBeenLastCalledWith(null)
    // 펼쳐 둔 단지도 단지를 보고 돌아왔을 때 다시 접히지 않는다.
    expect(rowTexts()).toHaveLength(12)
  })

  it('대상을 고르면 지역별 단지 수도 접어 둔 단지를 빼고 센다', () => {
    const rowIn = (index: number, known: boolean) => supplyRow({ supplyRowId: `${index}`, complex: { ...supplyRow().complex!, complexId: `${index}`, name: `단지${index}호`, address: `서울특별시 ${index % 2 ? '강남구' : '송파구'} 로 ${index}` },
      targets: known ? [target(`g${index}`, '일반'), target(`w${index}`, '주거약자용')] : [target(`u${index}`, '전체', { applicationCondition: null })] })
    renderDetail({ supplyRows: Array.from({ length: 24 }, (_, index) => rowIn(index, index < 12)) })
    const options = () => within(screen.getByRole('combobox', { name: '지역' })).getAllByRole('option').map((option) => option.textContent)
    expect(options()).toEqual(['전체 24곳', '강남구 12곳', '송파구 12곳'])
    fireEvent.click(screen.getByRole('button', { name: '주거약자용' }))
    expect(options()).toEqual(['전체 12곳', '강남구 6곳', '송파구 6곳'])
    fireEvent.click(screen.getByRole('button', { name: '대상 미확인 단지 12곳 보기' }))
    expect(options()).toEqual(['전체 24곳', '강남구 12곳', '송파구 12곳'])
  })

  it('고른 지역에 대상이 확인된 단지가 없어도 지역을 풀지 않고, 확인할 단지를 볼 수 있다', () => {
    const rowIn = (index: number, district: string, targets: ReturnType<typeof target>[]) => supplyRow({ supplyRowId: `${index}`, targets,
      complex: { ...supplyRow().complex!, complexId: `${index}`, name: `단지${index}호`, address: `서울특별시 ${district} 로 ${index}` } })
    renderDetail({ supplyRows: Array.from({ length: 12 }, (_, index) => index < 6
      ? rowIn(index, '강서구', [target(`g${index}`, '일반'), target(`w${index}`, '주거약자용')])
      : rowIn(index, '서초구', [target(`u${index}`, '전체', { applicationCondition: null })])) })
    fireEvent.change(screen.getByRole('combobox', { name: '지역' }), { target: { value: '서초구' } })
    fireEvent.click(screen.getByRole('button', { name: '주거약자용' }))
    expect(screen.getByRole('combobox', { name: '지역' })).toHaveValue('서초구')
    expect(amounts()).toHaveTextContent('서초구에서 주거약자용 모집이 확인된 단지가 없어요.')
    expect(amounts()).not.toHaveTextContent('단지0호')
    fireEvent.click(screen.getByRole('button', { name: '대상 미확인 단지 6곳 보기' }))
    expect(rowTexts()).toHaveLength(6)
  })

  it("'가군'처럼 이름만으로 알 수 없는 대상은 고르기 전에 뜻을 보이고, 어느 군인지와 군별 기준을 단정하지 않는다", () => {
    const other = { ...supplyRow().complex!, complexId: '102', name: '봇들마을' }
    renderDetail({ supplyRows: [
      supplyRow({ targets: [target('a', '가군', { applicationCondition: '생계·의료급여수급자 · 국가유공자, 자산요건 충족 · 생계·의료급여수급자 등' }), target('b', '나군', { applicationCondition: '월평균소득 70% 이하' })] }),
      supplyRow({ supplyRowId: 'other', complex: other, targets: [target('a2', '가군', { applicationCondition: '생계·의료급여수급자 · 국가유공자, 자산요건 충족 · 생계·의료급여수급자 등' }), target('b2', '나군', { applicationCondition: '월평균소득 50% 이하' })] }),
    ] })
    const section = screen.getByRole('heading', { name: '신청 대상' }).parentElement!
    // 단지마다 자격이 다른 나군은 한쪽 자격을 전체의 뜻처럼 적지 않는다.
    expect(within(section).getAllByRole('term').map((term) => [term.textContent, term.nextElementSibling!.textContent])).toEqual([['가군', '생계·의료급여 수급자 등']])
    expect(section).toHaveTextContent('어느 군에 해당하는지는 공고문에서 확인해 주세요.')
    fireEvent.click(within(section).getByRole('button', { name: '가군' }))
    expect(within(section).queryByRole('term')).not.toBeInTheDocument()
    expect(within(section).getByRole('group', { name: '가군 신청 자격' })).toHaveTextContent('생계·의료급여 수급자 등어느 군에 해당하는지는 공고문에서 확인해 주세요.')
    // 군마다 자격이 섞여 저장된 공고가 있어, 군별 자격의 목록과 기준을 보이지 않는다.
    expect(section).not.toHaveTextContent(/기준도 있어요|국가유공자/)
    expect(within(section).queryByRole('button', { name: /자세히 보기/ })).not.toBeInTheDocument()
    expect(within(section).getByRole('button', { name: '공고문에서 자격과 순위 확인하기' })).toBeVisible()
    fireEvent.click(within(section).getByRole('button', { name: '나군' }))
    expect(within(section).getByRole('group', { name: '나군 신청 자격' })).toHaveTextContent('어느 군에 해당하는지는 공고문에서 확인해 주세요.')
  })

  it('단지 대부분의 신청 대상을 읽지 못했으면 대상 고르기 대신 공고문에서 확인하라고 알린다', async () => {
    const rowIn = (index: number, targets: ReturnType<typeof target>[]) => supplyRow({ supplyRowId: `${index}`, targets,
      complex: { ...supplyRow().complex!, complexId: `${index}`, name: `단지${index}호` } })
    const unread = (index: number) => rowIn(index, [target(`u${index}`, '전체', { applicationCondition: null })])
    renderDetail({ supplyRows: [rowIn(0, [target('g', '일반'), target('w', '주거약자용')]), unread(1), unread(2)] })
    expect(screen.queryByRole('button', { name: '일반' })).not.toBeInTheDocument()
    // 안내가 오기 전에는 정리하지 못했다고 단정하지 않고, 자리가 바뀔 단추도 두지 않는다.
    expect(amounts()).toHaveTextContent('신청 자격을 불러오고 있어요.')
    expect(screen.queryByRole('button', { name: /공고문에서 자격/ })).not.toBeInTheDocument()
    // 핵심 정보에도 '일반'이라고 적어 누구나 되는 것처럼 보이게 하지 않는다.
    expect(fact('신청 대상')).toBe('공고문에서 확인')
    expect(rowTexts()).toHaveLength(3)
    fireEvent.click(await screen.findByRole('button', { name: '공고문에서 자격 확인하기' }))
    expect(amounts()).toHaveTextContent('신청 자격을 불러오지 못했어요.')
    expect(screen.getByRole('dialog')).toBeVisible()
  })

  it('단지가 적은 공고는 지역으로 묶지 않는다', () => {
    renderDetail()
    expect(screen.queryByRole('combobox', { name: '지역' })).not.toBeInTheDocument()
  })

  it('새 집과 예비입주자를 함께 뽑는 공고는 줄마다 어느 쪽인지 밝힌다', () => {
    renderDetail({ waitlistOnly: false, supplyRows: [
      supplyRow({ totalSupplyHouseholdCount: 43, targets: [target('new', '전체', { supplyHouseholdCount: 43, waitlistCount: null })] }),
      supplyRow({ supplyRowId: 'b', totalSupplyHouseholdCount: 4, targets: [target('wait', '전체', { supplyHouseholdCount: 4, waitlistCount: 4 })] }),
    ] })
    expect(rowTexts().map(([, count]) => count)).toEqual(['43세대', '예비 4명'])
    expect(complexCounts()).toEqual(['47예비 포함'])
    expect(screen.getByText(/예비입주자는 공실이 생기면 순번에 따라 입주해요/)).toBeVisible()
  })

  it('고른 대상이 없는 주택형만 표에서 빼고 자세한 내용에서는 고른 대상을 짚는다', () => {
    renderDetail({ supplyRows: [
      supplyRow({ targets: [target('y', '청년'), target('n', '신혼부부')] }),
      supplyRow({ supplyRowId: '44', housingType: { ...supplyRow().housingType!, housingTypeId: '44', name: '44A', exclusiveArea: 44 }, targets: [target('n44', '신혼부부')] }),
    ] })
    fireEvent.click(screen.getByRole('button', { name: '청년' }))
    expect(rowTexts()).toHaveLength(1)
    fireEvent.click(screen.getByRole('button', { name: /대상별 임대 조건·모집 규모 보기/ }))
    const [young, newlywed] = within(screen.getAllByRole('list', { name: '대상별 임대 조건' })[0]).getAllByRole('listitem')
    expect(young).toHaveAttribute('data-chosen', 'true')
    expect(newlywed).not.toHaveAttribute('data-chosen')
  })

  it('묶어 뽑는 대상도 그 이름을 고른 사람에게 보이고, 묶음을 고르면 묶음만 보인다', () => {
    renderDetail({ supplyRows: [
      supplyRow({ targets: [target('a', '신혼부부 한부모가족', { deposit: 30_000_000 }), target('b', '청년')] }),
      supplyRow({ supplyRowId: 'other', complex: { ...supplyRow().complex!, complexId: '102', name: '봇들마을' }, targets: [target('c', '신혼부부', { deposit: 40_000_000 })] }),
    ] })
    fireEvent.click(screen.getByRole('button', { name: '신혼부부' }))
    expect(rowTexts().map((cells) => cells[2])).toEqual(['3,000만원', '4,000만원'])
    expect(amounts()).not.toHaveTextContent('모집하지 않아요')
    fireEvent.click(screen.getByRole('button', { name: '신혼부부 한부모가족' }))
    expect(rowTexts()).toHaveLength(1)
    // 신혼부부만 적힌 단지에도 신혼부부는 넣을 수 있어, 모집하지 않는다고 단정하지 않는다.
    expect(amounts()).not.toHaveTextContent('모집하지 않아요')
    fireEvent.click(screen.getByRole('button', { name: '대상 미확인 단지 1곳 보기' }))
    expect(amounts()).toHaveTextContent('신혼부부 한부모가족 모집 여부는 공고문에서 확인')
  })

  it('소득 유무만 다른 모집은 같은 자격으로 보이고, 자격을 읽지 못한 대상은 공고문으로 안내한다', async () => {
    respondGuide([], { availability: 'NOT_STRUCTURED' })
    renderDetail({ supplyRows: [supplyRow({ targets: [target('a', '청년', { applicationCondition: '무주택자, 미혼 · 소득(×)' }),
      target('a2', '청년', { applicationCondition: '무주택자, 미혼 · 소득(○)' }), target('b', '수급자', { applicationCondition: null })] })] })
    const section = screen.getByRole('heading', { name: '신청 대상' }).parentElement!
    fireEvent.click(screen.getByRole('button', { name: '청년' }))
    expect(within(section).getByRole('group', { name: '청년 신청 자격' })).toHaveTextContent('미혼본인 무주택 기준도 있어요.')
    fireEvent.click(screen.getByRole('button', { name: '수급자' }))
    expect(await within(section).findByRole('button', { name: '공고문에서 자격 확인하기' })).toBeVisible()
    expect(section).toHaveTextContent('신청 자격을 아직 정리하지 못했어요.')
  })

  it('단지를 열면 돌아올 자리를 남기고, 받은 자리에서 다시 시작한다', () => {
    const onLeave = vi.fn()
    const onOpenComplex = vi.fn()
    const changes = { supplyRows: [supplyRow({ targets: [target('y', '청년'), target('n', '신혼부부')] })] }
    const { unmount } = renderDetail(changes, { onLeave, onOpenComplex })
    fireEvent.click(screen.getByRole('button', { name: '신혼부부' }))
    screen.getByRole('region', { name: /상세 내용$/ }).scrollTop = 320
    const open = screen.getByRole('button', { name: '새솔마을 단지 상세 보기' })
    expect(open).toHaveAttribute('data-detail-return-focus', 'complex:101')
    fireEvent.click(open)
    expect(onOpenComplex).toHaveBeenCalledExactlyOnceWith('101')
    expect(onLeave).toHaveBeenCalledExactlyOnceWith({ announcementId: '201', target: '신혼부부', district: null, showsAll: false, scrollTop: 320 })
    unmount()
    renderDetail(changes, { initialPosition: onLeave.mock.calls[0][0] })
    expect(screen.getByRole('button', { name: '신혼부부' })).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getByRole('region', { name: /상세 내용$/ }).scrollTop).toBe(320)
  })

  it('단지와 연결되지 않은 공급은 원문 이름으로 나누고 단지 상세 단추를 두지 않는다', () => {
    renderDetail({ supplyRows: [supplyRow({ complex: null, sourceComplexName: '가나다' }), supplyRow({ complex: null, sourceComplexName: '라마바', supplyRowId: '402' })] }, { onOpenComplex: vi.fn() })
    expect(complexNames()).toEqual(['가나다', '라마바'])
    expect(screen.queryByRole('button', { name: /단지 상세 보기/ })).not.toBeInTheDocument()
  })

  describe('단지의 평면도', () => {
    afterEach(() => vi.unstubAllGlobals())
    const other = supplyRow({ supplyRowId: '402', complex: { ...supplyRow().complex!, complexId: '102', name: '가람마을' } })
    const renderWith = (find: FindComplexFloorPlans, onComplexHover?: (complexId: string | null) => void) => render(
      <ComplexFloorPlansContext value={createComplexFloorPlanStore(find)}>
        <HousingAnnouncementDetailPanel detail={detail({ documentLinkUrl: floorPlan('').source.url, supplyRows: [supplyRow(), other] })} onClose={vi.fn()} onComplexHover={onComplexHover} />
      </ComplexFloorPlansContext>,
    )

    it('평면도가 있는 단지의 카드에서만 그 단지의 평면도를 연다', async () => {
      renderWith(async (complexId) => complexId === '101' ? [floorPlan('26A'), floorPlan('36A', { housingTypeIds: ['301'] })] : [])

      fireEvent.click(await screen.findByRole('button', { name: '새솔마을 평면도 보기' }))

      expect(screen.getByRole('dialog', { name: '36A 평면도' })).toHaveAccessibleDescription('36.2㎡ · 11.0평 · 새솔마을')
      expect(screen.queryByRole('button', { name: '가람마을 평면도 보기' })).toBeNull()
    })

    it('지난 공고에만 실려 이번 모집과 이어지지 않는 평면도는 빼고, 남는 것이 없으면 단추를 두지 않는다', async () => {
      const past = { source: { ...floorPlan('').source, url: 'https://apply.lh.or.kr/past' } }
      renderWith(async (complexId) => complexId === '101'
        ? [floorPlan('26A', past), floorPlan('36A', { ...past, housingTypeIds: ['301'] }), floorPlan('44A')]
        : [floorPlan('26A', past)])

      fireEvent.click(await screen.findByRole('button', { name: '새솔마을 평면도 보기' }))

      expect(within(screen.getByRole('group', { name: '주택형' })).getAllByRole('button').map((chip) => chip.textContent)).toEqual(['36A', '44A'])
      expect(screen.queryByRole('button', { name: '가람마을 평면도 보기' })).toBeNull()
    })

    it('단지에는 글자 없이 26만 있어도, 공고가 모집하는 26A에는 지난 공고의 26B 평면도를 잇지 않는다', async () => {
      const past = { housingTypeIds: ['301'], source: { ...floorPlan('').source, url: 'https://apply.lh.or.kr/past' } }
      const row = supplyRow({ displayHousingTypeName: '26A', housingType: { ...supplyRow().housingType!, name: '26' } })
      const show = (...names: string[]) => render(
        <ComplexFloorPlansContext value={createComplexFloorPlanStore(async () => names.map((name) => floorPlan(name, past)))}>
          <HousingAnnouncementDetailPanel detail={detail({ supplyRows: [row] })} onClose={vi.fn()} />
        </ComplexFloorPlansContext>,
      )
      const different = show('26B')
      await act(async () => {})
      expect(screen.queryByRole('button', { name: /평면도 보기/ })).toBeNull()
      different.unmount()

      show('26B', '26')
      fireEvent.click(await screen.findByRole('button', { name: '새솔마을 평면도 보기' }))
      expect(screen.getByRole('dialog', { name: '26형 평면도' })).toBeVisible()
      expect(screen.queryByRole('group', { name: '주택형' })).toBeNull()
    })

    it('평면도 창이 카드를 덮으면 지도에서 그 단지의 강조를 푼다', async () => {
      const onComplexHover = vi.fn()
      renderWith(async (complexId) => complexId === '101' ? [floorPlan('36A')] : [], onComplexHover)
      const open = await screen.findByRole('button', { name: '새솔마을 평면도 보기' })
      fireEvent.pointerOver(open, { pointerType: 'mouse' })
      expect(onComplexHover).toHaveBeenLastCalledWith('101')

      fireEvent.click(open)
      fireEvent.pointerOut(open, { pointerType: 'mouse', relatedTarget: screen.getByRole('dialog') })

      expect(onComplexHover).toHaveBeenLastCalledWith(null)
    })

    it('화면에 가까워진 단지의 평면도만 받는다', async () => {
      const seen = new Map<Element, IntersectionObserverCallback>()
      vi.stubGlobal('IntersectionObserver', class {
        private readonly callback: IntersectionObserverCallback
        constructor(callback: IntersectionObserverCallback) { this.callback = callback }
        observe(element: Element) { seen.set(element, this.callback) }
        disconnect() {}
      })
      const find = vi.fn(async () => [floorPlan('36A')])
      renderWith(find)
      expect(find).not.toHaveBeenCalled()

      const card = cards().find((item) => item.textContent.includes('가람마을'))!
      act(() => seen.get(card)!([{ isIntersecting: true } as IntersectionObserverEntry], {} as IntersectionObserver))

      expect(await screen.findByRole('button', { name: '가람마을 평면도 보기' })).toBeInTheDocument()
      expect(find.mock.calls.map(([complexId]: unknown[]) => complexId)).toEqual(['102'])
    })
  })

  describe('집마다 면적과 금액이 다른 매입임대', () => {
    const building = (complexId: string, name: string, address: string) => ({ ...supplyRow().complex!, complexId, name, address, totalHouseholdCount: null })
    const lease = (supplyTargetId: string, name: string | null, deposit: number | null, monthlyRent: number | null): AnnouncementHomeLease => ({
      supplyTargetId, target: name, deposit, monthlyRent, maxConvertedDeposit: null, minConvertedMonthlyRent: null, noDepositMonthlyRent: null })
    const home = (complexId: string, unitNumber: string, exclusiveArea: number, leases: ReturnType<typeof lease>[]) => ({
      complexId, buildingDong: null, unitNumber, unitTypeName: null, exclusiveArea, roomCount: 2, floorLabel: '3층', elevatorInstalled: false, genderLimit: null, leases })
    const waiting = { supplyHouseholdCount: null, waitlistCount: null, deposit: null, monthlyRent: null, sharedWaitlistCount: { count: 24, targets: ['1순위', '2순위'] } }
    const unit = (id: string, name: string, complexes: ReturnType<typeof building>[], homes: ReturnType<typeof home>[]) => supplyRow({
      supplyRowId: id, sourceComplexName: name, sourceHousingTypeName: '주택군', complex: complexes.length === 1 ? complexes[0] : null, complexes, housingType: null,
      totalSupplyHouseholdCount: null, homes, homesGrouped: true, targets: [target(`${id}1`, '1순위', waiting), target(`${id}2`, '2순위', waiting)] })
    const both = (id: string, deposit: number, rent: number) => [lease(`${id}1`, '1순위', deposit, rent), lease(`${id}2`, '2순위', deposit * 2, rent + 50_000)]
    const purchased = (changes: Partial<HousingAnnouncementDetailData> = {}) => detail({ rentalTypeLabel: '매입임대', supplyComplexCount: 3, supplyHouseholdCount: null, targets: ['1순위', '2순위'], supplyRows: [
      unit('7', '전주시 덕진구', [building('31', '푸른빌', '전북특별자치도 전주시 덕진구 가로 1'), building('32', '하늘빌', '전북특별자치도 전주시 덕진구 가로 2')],
        [home('31', '201', 29.5, both('7', 1_000_000, 200_000)), home('32', '302', 45.1, both('7', 3_000_000, 250_000)), home('31', '101', 19.8, both('7', 2_000_000, 150_000))]),
      unit('8', '김제시', [building('33', '바다빌', '전북특별자치도 김제시 나로 3')], [home('33', '401', 33, both('8', 5_000_000, 90_000))]),
    ], ...changes })
    const homeRows = (card: HTMLElement) => within(within(card).getByRole('table', { name: /호수별 임대 조건/ })).getAllByRole('row').slice(1)
      .map((row) => [...row.children].map((cell) => cell.textContent))
    const buildings = () => screen.getAllByRole('list', { name: /공급 건물$/ }).flatMap((list) => [...list.children] as HTMLElement[])

    it('모집단위마다 건물을 모으고, 건물 카드에서 집마다 면적과 가장 낮은 금액을 견준다', () => {
      renderPurchased()

      expect(screen.getByRole('heading', { name: '전주시 덕진구 공급 3호 · 예비입주자 24명' })).toBeVisible()
      expect(screen.getByRole('heading', { name: '김제시 공급 1호 · 예비입주자 24명' })).toBeVisible()
      const [first] = buildings()
      expect(first).toHaveTextContent('2공급 호수푸른빌')
      expect(first).toHaveTextContent('엘리베이터 없음')
      expect(homeRows(first)).toEqual([
        ['201호29.5㎡ · 8.9평3층 · 방 2개', '100만원', '200,000원'],
        ['101호19.8㎡ · 6.0평3층 · 방 2개', '200만원', '150,000원'],
      ])
      expect(fact('공급 호수')).toBe('건물 3곳 · 4호')
      expect(screen.getByText("모집단위 1곳에만 신청할 수 있어요.")).toBeVisible()
      expect([fact('보증금'), fact('월세')]).toEqual(['100만원부터', '90,000원부터'])
    })

    it('모집단위마다 지난 모집 결과를 보이고, 견주는 목록에서 누르면 그곳만 남긴다', async () => {
      const pastUnit = (unitName: string, applicantCount: number) => ({ unitName, districtName: '전북특별자치도', rounds: [{ announcementDate: '2026-06-25', recruitCount: 10, applicantCount,
        results: [{ unitName, announcementDate: '2026-06-25', recruitCount: 10, applicantCount }] }] })
      const fetcher = vi.fn(async (input: RequestInfo | URL) => String(input).endsWith('/past-results')
        ? new Response(JSON.stringify({ data: { program: 'YOUTH', dataDate: '2026-11-10', sourceUrl: 'https://www.data.go.kr/data/15179716/fileData.do', districts: [], units: [pastUnit('전주시 덕진구', 75), pastUnit('김제시', 8)] } }))
        : new Response(null, { status: 404 }))
      vi.stubGlobal('fetch', fetcher)
      onTestFinished(() => { vi.unstubAllGlobals() })
      renderPurchased()

      const compared = await screen.findByRole('list', { name: /지난 경쟁률/ })
      expect(screen.getByRole('link', { name: 'LH 매입임대 모집 결과, 새 창' })).toBeVisible()
      // 견주는 목록과 같은 값을 곳마다 되풀이하지 않는다.
      expect(screen.queryByRole('button', { name: /^지난 모집/ })).toBeNull()

      fireEvent.click(within(compared).getByRole('button', { name: /김제시/ }))

      expect(screen.getByRole('combobox', { name: '모집단위' })).toHaveValue('김제시')
      expect(screen.getByRole('combobox', { name: '모집단위' })).toHaveFocus()
      expect(buildings()).toHaveLength(1)
      expect(screen.queryByRole('list', { name: /지난 경쟁률/ })).toBeNull()
      const past = () => screen.getByRole('button', { name: /^지난 모집/ })
      expect(past()).toHaveTextContent('지난 모집 결과2026년 6월 · 모집 10명 · 신청 8명미달')
      expect(past()).toHaveAttribute('aria-expanded', 'true')

      fireEvent.change(screen.getByRole('combobox', { name: '모집단위' }), { target: { value: '전주시 덕진구' } })
      expect(past()).toHaveTextContent('7.5 대 1')
      expect(past()).toHaveAttribute('aria-expanded', 'true')

      fireEvent.click(screen.getByRole('button', { name: '모집단위 비교' }))
      expect(screen.getByRole('list', { name: /지난 경쟁률/ })).toBeVisible()
      expect(buildings()).toHaveLength(3)
    })

    it.each([
      ['결과가 없으면', () => new Response(JSON.stringify({ data: { program: null, dataDate: null, sourceUrl: 'https://www.data.go.kr', units: [], districts: [] } }))],
      ['요청이 실패하면', () => new Response(null, { status: 500 })],
      ['응답을 읽을 수 없으면', () => new Response('<html>점검 중</html>')],
    ])('지난 결과를 받는 동안 견주는 목록만큼 자리를 잡고, %s 치운다', async (_, response) => {
      let respond!: (response: Response) => void
      vi.stubGlobal('fetch', vi.fn((input: RequestInfo | URL) => String(input).endsWith('/past-results')
        ? new Promise<Response>((resolve) => { respond = resolve }) : Promise.resolve(new Response(null, { status: 404 }))))
      onTestFinished(() => { vi.unstubAllGlobals() })
      renderPurchased()
      expect(screen.getByText('모집단위별 지난 경쟁률')).toBeInTheDocument()
      expect(screen.queryByRole('list', { name: /지난 경쟁률/ })).toBeNull()

      respond(response())

      await waitFor(() => expect(screen.queryByText('모집단위별 지난 경쟁률')).toBeNull())
      expect(buildings()).toHaveLength(3)
    })

    it('결과 자료가 없는 기관의 매입임대는 지난 결과를 묻지 않는다', () => {
      const request = vi.fn(async (_input: RequestInfo | URL) => new Response(null, { status: 404 }))
      vi.stubGlobal('fetch', request)
      onTestFinished(() => { vi.unstubAllGlobals() })
      renderPurchased({ agencyCode: 'GH' })
      expect(screen.queryByText('모집단위별 지난 경쟁률')).toBeNull()
      expect(request.mock.calls.filter(([url]) => String(url).endsWith('/past-results'))).toEqual([])
    })

    it('모집 수를 모르는 곳이 있으면 그곳과 공고 전체의 수를 공고문에서 확인하라고 적는다', () => {
      const [known, unknown] = purchased().supplyRows
      const blank = { ...unknown, targets: unknown.targets.map((each) => ({ ...each, sharedWaitlistCount: null })) }
      renderPurchased({ waitlistOnly: true, supplyRows: [known, blank] })
      expect(screen.getByRole('heading', { name: '전주시 덕진구 공급 3호 · 예비입주자 24명' })).toBeVisible()
      expect(screen.getByRole('heading', { name: '김제시 공급 1호 · 모집 규모는 공고문에서 확인' })).toBeVisible()
      expect(fact('예비입주자')).toBe('공고문에서 확인')
    })

    it('대상 이름만 있고 자격이 없으면 비회원에게 내 조건과 비교된다고 권하지 않는다', () => {
      const guest: ConditionsContextValue = { ...evidenceConditions(), mode: 'guest', hasProfile: false, stored: null }
      const show = (applicationCondition: string | null) => render(<ConditionsContext value={guest}><HousingAnnouncementDetailPanel onClose={vi.fn()}
        detail={purchased({ supplyRows: purchased().supplyRows.map((row) => ({ ...row, targets: row.targets.map((each) => ({ ...each, applicationCondition })) })) })} /></ConditionsContext>)
      const { unmount } = show(null)
      expect(screen.queryByRole('button', { name: /나도 신청할 수 있을까/ })).not.toBeInTheDocument()
      expect(screen.getByText(/비교할 수 없는 공고예요/)).toBeVisible()
      expect(fact('신청 대상')).toBe('1순위 · 2순위')
      unmount()
      show('무주택세대구성원')
      expect(screen.getByRole('button', { name: /나도 신청할 수 있을까/ })).toBeVisible()
    })

    it('신청 대상을 고르면 모든 집의 금액이 그 대상의 금액으로 바뀐다', () => {
      renderPurchased()
      fireEvent.click(screen.getByRole('button', { name: '2순위' }))
      expect(buildings().map((card) => homeRows(card).map(([, ...amount]) => amount))).toEqual([
        [['200만원', '250,000원'], ['400만원', '200,000원']], [['600만원', '300,000원']], [['1,000만원', '140,000원']],
      ])
    })

    it('모집단위를 고르면 그곳의 건물만 남기고 지도에도 그 건물만 알린다', () => {
      const onDistrictChange = vi.fn()
      renderPurchased({}, { onDistrictChange })
      fireEvent.change(screen.getByRole('combobox', { name: '모집단위' }), { target: { value: '김제시' } })
      expect(buildings().map((card) => card.querySelector('strong')!.textContent)).toEqual(['바다빌'])
      expect(onDistrictChange).toHaveBeenCalledWith(['33'])
    })

    it('건물 상세에서 열면 그 건물을 모집하는 곳을 고른 채로 연다', () => {
      renderPurchased({}, { initialPosition: { announcementId: '201', target: null, district: '김제시 없는구', fromComplexId: '33', scrollTop: 0 } })
      expect(screen.getByRole('combobox', { name: '모집단위' })).toHaveValue('김제시')
    })

    it('집마다 따로 신청하는 공고는 건물만으로 나누고, 정해지지 않은 금액은 0원으로 적지 않는다', () => {
      const place = building('41', '푸른빌', '강원특별자치도 강릉시 가로 1')
      const single = (id: string, unitNumber: string, leases: ReturnType<typeof lease>[]) => supplyRow({ supplyRowId: id, sourceComplexName: '푸른빌', sourceHousingTypeName: `${unitNumber}호`, homesGrouped: false,
        complex: place, complexes: [place], housingType: null, totalSupplyHouseholdCount: null, homes: [home('41', unitNumber, 20, leases)],
        targets: [target(id, '전체', { supplyHouseholdCount: null, deposit: null, monthlyRent: null })] })
      renderPurchased({ supplyComplexCount: 1, supplyRows: [single('1', '201', [lease('1', null, 1_000_000, 100_000)]), single('2', '202', [])] })

      expect(buildings()).toHaveLength(1)
      expect(fact('공급 호수')).toBe('건물 1곳 · 2호')
      expect(screen.queryByText('공급 세대')).not.toBeInTheDocument()
      expect(screen.queryByText(/모집 규모는 공고문에서|모집단위/)).not.toBeInTheDocument()
      expect(homeRows(buildings()[0]).map(([, ...amount]) => amount)).toEqual([['100만원', '100,000원'], ['공고문 확인', '공고문 확인']])
      expect(screen.queryByRole('combobox', { name: '모집단위' })).not.toBeInTheDocument()
    })

    it('한 건물에 집이 많으면 몇 채만 먼저 보이고 눌러서 모두 본다', () => {
      const place = building('51', '큰빌', '강원특별자치도 원주시 가로 1')
      renderPurchased({ supplyRows: [unit('9', '원주시', [place], Array.from({ length: 9 }, (_, index) => home('51', `${index + 1}01`, 20, both('9', 1_000_000, 100_000))))] })
      expect(homeRows(buildings()[0])).toHaveLength(6)
      fireEvent.click(screen.getByRole('button', { name: '4호 더 보기' }))
      expect(homeRows(buildings()[0])).toHaveLength(9)
    })

    it('보증금을 올리거나 없앨 수 있으면 그때의 월세를 펼친 내용에 적는다', () => {
      const place = building('61', '전환빌', '강원특별자치도 원주시 가로 1')
      const converted = { ...lease('91', '1순위', 1_000_000, 200_000), maxConvertedDeposit: 11_000_000, minConvertedMonthlyRent: 150_000, noDepositMonthlyRent: 204_000 }
      renderPurchased({ supplyRows: [unit('9', '원주시', [place], [home('61', '101', 20, [converted])])] })
      fireEvent.click(screen.getByRole('button', { name: '전환빌 보증금 전환 보기' }))
      expect(screen.getByRole('article', { name: '전환빌 101호' })).toHaveTextContent('최대 보증금 1,100만원 · 월세 150,000원보증금 0원 · 월세 204,000원')
    })

    it('보증금에 쓸 자금을 넣으면 고른 신청 대상의 금액과 공고에 적힌 전환 조건으로 집마다 월 부담을 보인다', () => {
      saveBudget({ cash: 10_000_000, loanRate: 6 })
      const place = building('61', '전환빌', '강원특별자치도 원주시 남산로 25')
      const converted = { ...lease('91', '1순위', 1_000_000, 200_000), maxConvertedDeposit: 12_000_000, minConvertedMonthlyRent: 150_000, noDepositMonthlyRent: 204_000 }
      renderPurchased({ supplyRows: [unit('9', '원주시', [place], [home('61', '101', 20, [converted, lease('92', '2순위', 14_000_000, 100_000)])])] })
      const cost = () => screen.getByRole('row', { name: /^101호.*예상 월 부담/ }).textContent
      // 2순위가 보증금은 높아도 이자를 더한 월 부담은 가장 낮다. 2순위에는 전환 조건이 없으므로 1순위의 전환 금액을 옆에 두지 않는다.
      expect(cost()).toBe('101호 예상 월 부담120,000원2순위 기준 · 부족한 보증금 400만원 · 월 이자 20,000원')

      fireEvent.click(screen.getByRole('button', { name: '1순위' }))
      expect(cost()).toBe('101호 예상 월 부담200,000원이자 없음101호 보증금 최대 전환 시160,000원보증금 1,200만원 · 월세 150,000원부족한 보증금 200만원 · 월 이자 10,000원')
      fireEvent.click(screen.getByRole('button', { name: '전환빌 대상별 임대 조건·보증금 전환 보기' }))
      expect(screen.getByRole('article', { name: '전환빌 101호' })).toHaveTextContent(
        '1순위보증금 100만원월세 200,000원예상 월 부담 200,000원이자 없음최대 보증금 1,200만원 · 월세 150,000원예상 월 부담 160,000원부족한 보증금 200만원 · 월 이자 10,000원보증금 0원 · 월세 204,000원예상 월 부담 204,000원이자 없음')
    })

    function renderPurchased(changes: Partial<HousingAnnouncementDetailData> = {}, props: Partial<Parameters<typeof HousingAnnouncementDetailPanel>[0]> = {}) {
      return render(<HousingAnnouncementDetailPanel detail={purchased(changes)} onClose={vi.fn()} {...props} />)
    }
  })

  it('장기전세는 월세 칸을 두지 않는다', () => {
    renderDetail({ rentalTypeLabel: '장기전세' })
    expect(columns()).not.toContain('월세')
    for (const card of cards()) expect(card).not.toHaveTextContent('월세')
  })

  it('장기전세의 월 부담은 보증금 이자뿐이다', () => {
    saveBudget({ cash: 0, loanRate: 6 })
    renderDetail({ rentalTypeLabel: '장기전세', supplyRows: [supplyRow({ targets: [target('a', '청년', { deposit: 100_000_000, monthlyRent: null })] })] })
    expect(screen.getByRole('row', { name: /예상 월 부담/ })).toHaveTextContent('500,000원부족한 보증금 1억원의 월 이자')
    expect(screen.getByRole('button', { name: /^월 부담 계산/ }).parentElement).not.toHaveTextContent('월세')
  })

  it('금액을 모르는 공고에는 월 부담 계산을 두지 않는다', () => {
    renderDetail({ supplyRows: [supplyRow({ targets: [target('a', '청년', { deposit: null, monthlyRent: 90_000 })] })] })
    expect(screen.queryByRole('button', { name: /월 부담 계산/ })).not.toBeInTheDocument()
  })

  it('공고문을 정리하기 전에는 아는 단지 수만 말하고, 정리했는데 비었으면 공고문으로 보낸다', () => {
    const { rerender } = renderDetail({ supplyConfirmed: false, supplyRows: [] })
    expect(screen.getByText('임대 조건 확인 중')).toBeVisible()
    expect(screen.getByText('공급 단지 2곳 · 임대 조건은 공고문에서 확인')).toBeVisible()
    expect(screen.getByText(/공고문 대조 전 일정이에요/)).toBeVisible()
    rerender(<HousingAnnouncementDetailPanel onClose={vi.fn()} detail={detail({ supplyRows: [] })} />)
    expect(screen.getByText('단지·임대 조건은 공고문에서 확인')).toBeVisible()
    expect(screen.queryByText(/확인 중|대조 전/)).not.toBeInTheDocument()
  })

  it('접수 방법마다 묶고 방법 안에서 같은 안내와 전화번호는 한 번만 적는다', () => {
    const place = { address: null, url: null, phoneNumber: '16001004', guidance: '점심시간 제외', methodLabel: '현장' }
    renderDetail({ receptionPlaces: [
      { ...place, name: 'LH청약플러스', methodLabel: '인터넷', url: 'https://apply.lh.or.kr', phoneNumber: null, guidance: null },
      { ...place, name: '수정구 주민센터', address: '경기도 성남시 수정구 1' },
      { ...place, name: '분당구 주민센터', address: '경기도 성남시 분당구 1' },
    ] })
    const section = screen.getByRole('region', { name: '신청 방법' })
    expect(within(section).getAllByRole('heading').map((heading) => heading.textContent)).toEqual(['인터넷 접수', '현장 접수'])
    expect(within(section).getByRole('link', { name: '접수 사이트' })).toHaveAttribute('href', 'https://apply.lh.or.kr/')
    expect(within(section).getAllByText('점심시간 제외')).toHaveLength(1)
    expect(within(section).getAllByRole('link', { name: '1600-1004' })).toHaveLength(1)
  })

  it('접수처를 모르면 신청 방법 자리에서 기관 사이트로 보내고 이동을 집계한다', () => {
    renderDetail({ announcementId: '303', receptionPlaces: [] })
    const section = screen.getByRole('region', { name: '신청 방법' })
    const link = within(section).getByRole('link', { name: 'LH 공고 보기' })
    expect(screen.getAllByRole('link', { name: 'LH 공고 보기' })).toHaveLength(1)
    expect(link).toHaveAttribute('href', 'https://example.com/notice')
    // jsdom은 다른 주소로 가는 이동을 구현하지 않아 클릭의 기본 동작만 막는다.
    section.addEventListener('click', (event) => event.preventDefault())
    vi.mocked(captureProductEvent).mockClear()
    fireEvent.click(link)
    expect(captureProductEvent).toHaveBeenCalledExactlyOnceWith('announcement_source_clicked', expect.objectContaining({ announcement_id: '303' }))
  })

  it('안전하지 않은 주소는 어디에도 링크로 만들지 않는다', () => {
    renderDetail({ documentLinkUrl: 'javascript:alert(1)', attachments: [],
      receptionPlaces: [{ name: '접수처', methodLabel: '인터넷', address: null, phoneNumber: null, guidance: null, url: 'javascript:alert(2)' }] })
    expect(document.body.innerHTML).not.toContain('javascript:')
    expect(screen.getByRole('button', { name: '공고문 보기' })).toBeDisabled()
  })

  it('긴 정정 내용은 접어 두고, 짧으면 펼치는 단추를 두지 않는다', () => {
    const { rerender } = renderDetail({ correctionOrCancellationReason: `1. 접수 일정 변경 2. ${'주택형 정정 '.repeat(30)}` })
    const section = screen.getByRole('region', { name: '정정 내용' })
    expect(section.querySelector('p')!.textContent).toMatch(/변경\n2\. /)
    expect(section.querySelector('p')).toHaveAttribute('data-clamped')
    fireEvent.click(within(section).getByRole('button', { name: '정정 내용 모두 보기' }))
    expect(section.querySelector('p')).not.toHaveAttribute('data-clamped')
    rerender(<HousingAnnouncementDetailPanel onClose={vi.fn()} detail={detail({ announcementId: '202', publicationTypeLabel: '취소공고', correctionOrCancellationReason: '사업 취소' })} />)
    expect(within(screen.getByRole('region', { name: '취소 사유' })).queryByRole('button')).not.toBeInTheDocument()
  })

  it.each([
    ['BEFORE_APPLICATION', /알림 받기$/, '공고문 보기'],
    ['APPLYING', '공고문 보기', /알림 받기$/],
  ])('%s에는 지금 필요한 일을 앞에 둔다', async (applicationStatus, first, second) => {
    render(<NotificationInterestProvider repository={{ record: vi.fn(), loadStatus: async () => ({ userId: '1', settingsRevision: 0, targets: [] }) }}>
      <HousingAnnouncementDetailPanel detail={detail({ applicationStatus })} onClose={vi.fn()} />
    </NotificationInterestProvider>)
    const lead = await screen.findByRole('button', { name: first })
    expect(lead.compareDocumentPosition(screen.getByRole('button', { name: second })) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  })

  it('회원은 이메일 없이 공고 알림을 저장한다', async () => {
    const record = vi.fn<NotificationInterestRepository['record']>().mockImplementation(async event => ({ ...event, outcome: 'ACTIVATED', occurredAt: '2026-10-09T00:00:00Z', settingsRevision: 1, currentTarget: { active: true, expiresAt: '2027-04-07T00:00:00Z', noticeVersion: 'notification-2026-10-09-v1', requestedAt: '2026-10-09T00:00:00Z' } }))
    render(
      <NotificationInterestProvider repository={{ record, loadStatus: async () => ({ userId: '1', settingsRevision: 0, targets: [] }) }}>
        <HousingAnnouncementDetailPanel detail={detail()} onClose={vi.fn()} />
      </NotificationInterestProvider>,
    )
    await waitFor(() => expect(screen.getByRole('button', { name: '성남 행복주택 예비입주자 모집 알림 받기' })).toBeEnabled())
    fireEvent.click(screen.getByRole('button', { name: '성남 행복주택 예비입주자 모집 알림 받기' }))
    expect(record).not.toHaveBeenCalled()
    fireEvent.click(await screen.findByRole('button', { name: '신청하기' }))
    await waitFor(() => expect(record).toHaveBeenCalledWith(expect.objectContaining({
      eventType: 'CONFIRMED', source: 'ANNOUNCEMENT_DETAIL', targetType: 'ANNOUNCEMENT', targetId: '201',
    })))
    expect(screen.getByRole('dialog', { name: '알림을 설정했어요' })).toBeVisible()
    localStorage.clear()
  })

  it.each([
    ['16700003', '1670-0003'],
    ['021234567', '02-123-4567'],
    ['0212345678', '02-1234-5678'],
    ['0311234567', '031-123-4567'],
    ['01012345678', '010-1234-5678'],
    ['1670-0003', '1670-0003'],
    ['대표 16700003 / 0311234567 (내선 123)', '대표 1670-0003 / 031-123-4567 (내선 123)'],
    ['공고문 참조', '공고문 참조'],
  ])('문의 전화번호 %s의 구분 기호와 안내를 보존한다', (phoneNumber, expected) => {
    render(<HousingAnnouncementDetailPanel detail={detail({ receptionPlaces: [{
      name: '상담센터', methodLabel: '전화', address: null, url: null, phoneNumber, guidance: null,
    }] })} onClose={vi.fn()} />)
    expect(screen.getByText(expected)).toBeVisible()
  })

  it('상세 제목에 focus를 옮길 때 목록과 페이지를 스크롤하지 않는다', () => {
    const focus = vi.spyOn(HTMLHeadingElement.prototype, 'focus')
    renderPanel()
    expect(screen.getByRole('heading', {
      name: '성남 행복주택 예비입주자 모집',
    })).toHaveFocus()
    expect(focus).toHaveBeenCalledWith({ preventScroll: true })
    focus.mockRestore()
  })


  it('닫기 버튼과 패널 Escape가 각각 닫기 콜백을 한 번 호출한다', () => {
    const onClose = vi.fn()
    renderPanel({ onClose })
    const panel = screen.getByRole('complementary')

    fireEvent.click(within(panel).getByRole('button', { name: '공고 상세 닫기' }))
    expect(onClose).toHaveBeenCalledTimes(1)

    fireEvent.keyDown(panel, { key: 'Escape' })
    expect(onClose).toHaveBeenCalledTimes(2)
  })
})

function renderPanel({
  onClose = vi.fn(),
  onOpenComplex = vi.fn(),
}: {
  onClose?: () => void
  onOpenComplex?: (complexId: string) => void
} = {}) {
  return render(
    <HousingAnnouncementDetailPanel
      detail={detail()}
      onClose={onClose}
      onOpenComplex={onOpenComplex}
    />,
  )
}

function detail(
  changes: Partial<HousingAnnouncementDetailData> = {},
): HousingAnnouncementDetailData {
  return {
    agencyCode: 'LH',
    agencyName: '한국토지주택공사',
    announcementId: '201',
    applicationEndAt: '2026-08-30',
    applicationStartAt: '2026-08-28',
    applicationStatus: 'APPLYING',
    applicationStatusLabel: '접수중',
    attachments: [
      {
        attachmentId: '601',
        fileName: '공고문.pdf',
        fileTypeLabel: '공고문',
        fileUrl: 'https://example.com/notice.pdf',
      },
      {
        attachmentId: '602',
        fileName: '참고자료.pdf',
        fileTypeLabel: '참고자료',
        fileUrl: null,
      },
    ],
    correctionOrCancellationReason: '접수 일정 정정',
    dDay: 2,
    documentLinkUrl: 'https://example.com/notice',
    publicationTypeLabel: '정정공고',
    publishedAt: '2026-08-20',
    receptionPlaces: [{
      address: null,
      methodLabel: '온라인',
      name: 'LH청약플러스',
      phoneNumber: null,
      url: 'https://example.com/apply',
      guidance: null,
    }],
    regionNames: ['경기 성남시'],
    rentalTypeLabel: '행복주택',
    schedules: [{
      endAt: '2026-09-02T18:00:00',
      name: '서류 제출',
      scheduleId: '501',
      startAt: '2026-09-01T09:00:00',
      type: 'DOCUMENT_SUBMISSION',
      typeLabel: '서류 제출',
    }],
    supplyComplexCount: 2,
    supplyHouseholdCount: 20,
    supplyRows: [
      supplyRow(),
      supplyRow({
        complex: {
          address: '경기 성남시 분당구',
          complexId: '102',
          name: '봇들마을',
          overviewImageUrl: 'https://example.com/botdeul.jpg',
          totalHouseholdCount: 794,
        },
        housingType: {
          exclusiveArea: 44.1,
          floorPlan3dImageUrl: null,
          floorPlanImageUrl: 'https://example.com/44b.png',
          housingTypeId: '302',
          name: '44B',
          supplyArea: 60.2,
        },
        sourceComplexName: '봇들마을',
        sourceHousingTypeName: '44B',
        supplyRowId: '402',
        targets: [],
        totalSupplyHouseholdCount: 8,
      }),
    ],
    targets: ['청년'],
    title: '성남 행복주택 예비입주자 모집',
    viewCount: 0,
    winnerAnnouncementAt: '2026-09-10',
    ...changes,
  }
}

function supplyRow(
  changes: Partial<HousingAnnouncementDetailData['supplyRows'][number]> = {},
): HousingAnnouncementDetailData['supplyRows'][number] {
  return {
    complex: {
      address: '경기 성남시 수정구',
      complexId: '101',
      name: '새솔마을',
      overviewImageUrl: null,
      totalHouseholdCount: 1046,
    },
    housingType: {
      exclusiveArea: 36.2,
      floorPlan3dImageUrl: null,
      floorPlanImageUrl: null,
      housingTypeId: '301',
      name: '36A',
      supplyArea: 50.1,
    },
    occupancyExpectedYearMonth: '202611',
    sourceComplexName: '새솔마을',
    sourceHousingTypeName: '36A',
    supplyRowId: '401',
    targets: [{
      applicationCondition: '무주택 세대구성원',
      convertibleDeposit: null,
      deposit: 32000000,
      monthlyRent: 128000,
      priority: '1순위',
      supplyHouseholdCount: 12,
      supplyTargetId: '701',
      target: '청년',
      waitlistCount: 30,
    }],
    totalSupplyHouseholdCount: 12,
    ...changes,
  }
}

function applicationSchedule(overrides = {}) {
  return {
    scheduleId: '1', housingComplexId: '101', complexName: '새솔마을', supplyRank: '1순위',
    state: 'CONFIRMED', condition: null, startDate: '2026-09-01', endDate: '2026-09-01',
    startTime: '09:00:00', endTime: '18:00:00', sourceUrl: 'https://example.com/schedule.pdf',
    sourcePage: 3, ...overrides,
  }
}

function legacySchedule(
  overrides: Partial<HousingAnnouncementDetailData['schedules'][number]> = {},
): HousingAnnouncementDetailData['schedules'][number] {
  return { scheduleId: 'application', type: 'APPLICATION', typeLabel: '접수', name: null,
    startAt: '2026-09-28T10:00:00', endAt: '2026-09-28T16:10:00', ...overrides }
}

vi.mock('../../analytics/productAnalytics', async (original) => ({
  ...await original<typeof import('../../analytics/productAnalytics')>(), captureProductEvent: vi.fn(),
}))

vi.mock('../../privacy/usePrivacy', () => {
  const notices = [{ key: 'NOTIFICATION_NOTICE', version: 'notification-2026-10-09-v1' }]
  return { usePrivacyNotices: () => ({ notices, error: false, retry: vi.fn() }) }
})
