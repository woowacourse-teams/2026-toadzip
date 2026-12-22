import type { NotificationInterestRepository } from '../../notifications/interest/notificationInterestRepository'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router'
/// <reference types="node" />

import '@testing-library/jest-dom/vitest'
import {
  fireEvent,
  render as renderUi,
  screen,
  waitFor,
  within,
  type RenderOptions,
} from '@testing-library/react'
import type { ReactElement } from 'react'
import { captureProductEvent } from '../../analytics/productAnalytics'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  HousingAnnouncementDetailPanel,
  type HousingAnnouncementDetailData,
} from './HousingAnnouncementDetailPanel.tsx'
import { NotificationInterestProvider } from '../../notifications/interest/NotificationInterest'
import { ConditionsContext, type ConditionsContextValue } from '../../user/conditions/ConditionsContext'
import { EMPTY_PROFILE, type ComparisonView, type ConditionsRepository } from '../../user/conditions/conditionsModel'

// 상세 맨 아래 의견 링크가 라우터 안에서만 그려지므로 모든 렌더를 라우터로 감싼다.
const render = ((ui: ReactElement, options?: RenderOptions) =>
  renderUi(ui, { wrapper: MemoryRouter, ...options })) as typeof renderUi


function evidenceConditions(): ConditionsContextValue {
  const view: ComparisonView = { announcementId: '101', availability: 'AVAILABLE', referenceDate: '2026-11-06', freshness: 'CURRENT', status: 'ELIGIBLE', profileVersion: 1, evaluatedProfileVersion: 1, eligibleOptionIdsInRegion: ['youth'], scopeNote: null, types: [{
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

describe('HousingAnnouncementDetailPanel', () => {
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

  it('puts 내 조건 비교 in the 자격 area and opens the main PDF notice from an evidence page', async () => {
    const conditions = evidenceConditions()
    render(<ConditionsContext value={conditions}><HousingAnnouncementDetailPanel detail={detail({ attachments: [
      { attachmentId: 'ref', fileName: '참고자료.pdf', fileTypeLabel: '참고자료', fileUrl: 'https://example.com/reference.pdf' },
      { attachmentId: 'pdf', fileName: '대표.PDF', fileTypeLabel: '공고문', fileUrl: 'https://example.com/notice.pdf' },
    ] })} onClose={vi.fn()} /></ConditionsContext>)
    const area = screen.getByRole('region', { name: '자격 영역' })
    fireEvent.click(await within(area).findByRole('button', { name: '근거 공고문 6쪽 소득표 열기' }))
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

  beforeEach(() => localStorage.removeItem('toadzip.area-unit'))
  it('공고에서 정정한 주택형명·면적을 우선하고 공통 모집 인원을 개별 세대수로 표시하지 않는다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({ supplyRows: [supplyRow({
      displayHousingTypeName: '36형 정정', exclusiveArea: 37.5, supplyArea: 52,
      sharedRecruitment: { id: 1, householdCount: 12 },
    })] })} onClose={vi.fn()} />)
    const table = screen.getByRole('table', { name: '새솔마을 주택형별 금액' })
    const row = within(table).getByRole('rowheader', { name: /37.5㎡/ }).closest('tr')!
    expect(row).toHaveTextContent('36형 정정')
    expect(within(row).getByRole('cell', { name: '공통' })).toBeVisible()
    expect(within(row).queryByRole('cell', { name: '12' })).not.toBeInTheDocument()
    const housingType = screen.getByRole('article', { name: '새솔마을 36형 정정 주택형' })
    expect(housingType).toHaveTextContent('공통 합계 · 개별 미확정')
    expect(housingType).toHaveTextContent('공급면적52㎡')
  })

  it('과거의 원문 입주월을 이번 모집의 입주 예정이나 준공일자로 단정하지 않는다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({ supplyRows: [supplyRow({
      occupancyExpectedYearMonth: '2006-12', supplyTypeLabel: '재공급',
    })] })} onClose={vi.fn()} />)
    const housingType = screen.getByRole('article', { name: '새솔마을 36A 주택형' })
    expect(within(housingType).getByText('최초 입주 연월').nextElementSibling).toHaveTextContent('2006.12')
    expect(within(housingType).queryByText(/입주 예정|준공/)).not.toBeInTheDocument()
    expect(screen.getByText('최초 입주 연월은 원문 기준이며, 이번 모집의 입주 일정과 다를 수 있어요.')).toBeVisible()
  })

  it('공고 면적이 명시적으로 누락되면 단지 기본 면적으로 채우지 않는다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({ supplyRows: [supplyRow({
      exclusiveArea: null, supplyArea: null,
    })] })} onClose={vi.fn()} />)
    const table = screen.getByRole('table', { name: '새솔마을 주택형별 금액' })
    expect(within(table).getByRole('rowheader', { name: /공고문 확인/ })).toBeVisible()
    expect(table).not.toHaveTextContent('36.2㎡')
    const housingType = screen.getByRole('article', { name: '새솔마을 36A 주택형' })
    expect(housingType).not.toHaveTextContent('36.2㎡')
    expect(housingType).not.toHaveTextContent('50.1㎡')
    expect(housingType).toHaveTextContent('공급면적공고문 확인')
  })

  it('면적 버튼 하나로 모든 단지의 주택형 표와 상세 면적을 함께 전환하고 원본 면적을 보존한다', () => {
    const firstRow = supplyRow()
    render(<HousingAnnouncementDetailPanel detail={detail({ supplyRows: [
      firstRow,
      supplyRow({ supplyRowId: 'larger', housingType: { ...firstRow.housingType!, housingTypeId: 'larger', name: '44A', exclusiveArea: 44.1 } }),
      detail().supplyRows[1],
    ] })} onClose={vi.fn()} />)
    expect(screen.getAllByRole('button', { name: '평 전환' })).toHaveLength(1)
    fireEvent.click(screen.getByRole('button', { name: '평 전환' }))
    const first = screen.getByRole('table', { name: '새솔마을 주택형별 금액' })
    expect(within(first).getByRole('rowheader', { name: /10.95평/ })).toBeVisible()
    expect(within(first).getByRole('rowheader', { name: /13.34평/ })).toBeVisible()
    expect(within(screen.getByRole('table', { name: '봇들마을 주택형별 금액' })).getByRole('rowheader', { name: /13.34평/ })).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '㎡ 전환' }))
    expect(within(first).getByRole('rowheader', { name: /36.2㎡/ })).toBeVisible()
    expect(within(first).getByRole('rowheader', { name: /44.1㎡/ })).toBeVisible()
  })

  it('단지 여러 곳을 함께 모집하는 묶음은 단지 수로 알리고, 펼치면 각 단지 상세로 간다', () => {
    const onOpenComplex = vi.fn()
    const base = supplyRow().complex!
    render(<HousingAnnouncementDetailPanel detail={detail({ supplyComplexCount: 2, supplyRows: [supplyRow({ sourceComplexName: '마곡지구', complex: null, housingType: null,
      complexes: [{ ...base, complexId: '101', name: '마곡1단지' }, { ...base, complexId: '102', name: '마곡2단지' }] })] })} onClose={vi.fn()} onOpenComplex={onOpenComplex} />)

    const card = screen.getByRole('article', { name: '마곡지구 단지' })
    expect(card).toHaveTextContent('2개 단지에서 함께 모집')
    expect(card).not.toHaveTextContent('주소: 공고문 확인')
    expect(screen.getByText(/^2개 단지 · /)).toBeVisible()
    expect(within(card).queryByRole('button', { name: /단지 상세 보기/ })).not.toBeInTheDocument()

    fireEvent.click(within(within(card).getByRole('list', { name: '마곡지구 단지 목록' })).getByRole('button', { name: '마곡2단지' }))
    expect(onOpenComplex).toHaveBeenCalledWith('102')
  })

  it('집마다 면적과 금액이 다른 모집은 가장 낮은 값에 물결표를 붙이고, 펼치면 집마다 보이며 고른 대상의 금액으로 바뀐다', () => {
    const base = supplyRow().complex!
    const home = (complexId: string, unitNumber: string, exclusiveArea: number, youth: number, newlywed: number) => ({
      complexId, buildingDong: null, unitNumber, unitTypeName: null, exclusiveArea, roomCount: 2, floorLabel: '3층', elevatorInstalled: true, genderLimit: null,
      leases: [['1', '청년', youth], ['2', '신혼부부', newlywed]].map(([supplyTargetId, target, monthlyRent]) => ({ supplyTargetId: String(supplyTargetId), target: String(target),
        deposit: 1_000_000, monthlyRent: Number(monthlyRent), maxConvertedDeposit: null, minConvertedMonthlyRent: null, noDepositMonthlyRent: null })),
    })
    const target = (supplyTargetId: string, name: string) => ({ ...supplyRow().targets[0], supplyTargetId, target: name, priority: null, deposit: null, monthlyRent: null })
    render(<HousingAnnouncementDetailPanel detail={detail({ supplyComplexCount: 5, supplyRows: [supplyRow({ sourceComplexName: '수원시', complex: null, housingType: null, exclusiveArea: null,
      complexes: [{ ...base, complexId: '101', name: '푸른빌' }, { ...base, complexId: '102', name: '하늘빌' }],
      targets: [target('1', '청년'), target('2', '신혼부부')],
      homes: [home('101', '201', 29.5, 200_000, 300_000), home('102', '302', 45.1, 250_000, 350_000)] })] })} onClose={vi.fn()} />)

    expect(within(screen.getByRole('region', { name: '공고 요약' })).getByText('외 3곳')).toBeVisible()
    const card = screen.getByRole('article', { name: '수원시 단지' })
    const [summary] = within(card).getAllByRole('table')
    expect(within(summary).getByRole('rowheader', { name: /29.5㎡\u2060~/ })).toBeVisible()
    expect(within(summary).getByText('20만원\u2060~')).toBeVisible()

    const homes = within(card).getByRole('table', { name: '수원시 집별 면적과 금액' })
    expect(within(homes).getByRole('row', { name: /302호\s*45.1㎡\s*하늘빌 · 3층 · 방 2개 · 승강기/ })).toHaveTextContent('25만원')

    fireEvent.click(within(screen.getByRole('group', { name: /신청 대상을 고르면/ })).getByRole('button', { name: '신혼부부' }))
    expect(within(homes).getByRole('row', { name: /302호/ })).toHaveTextContent('35만원')
  })

  it('평 전환 시 누락된 면적을 0평으로 만들지 않고 실제 0은 보존한다', () => {
    const row = supplyRow()
    render(<HousingAnnouncementDetailPanel detail={detail({ supplyRows: [
      supplyRow({ housingType: null, sourceHousingTypeName: '미확인형' }),
      supplyRow({ supplyRowId: 'zero', housingType: { ...row.housingType!, exclusiveArea: 0 } }),
    ] })} onClose={vi.fn()} />)
    fireEvent.click(screen.getByRole('button', { name: '평 전환' }))
    const table = screen.getByRole('table', { name: '새솔마을 주택형별 금액' })
    const missing = within(table).getByRole('rowheader', { name: /미확인형/ })
    expect(missing).toHaveTextContent('공고문 확인')
    expect(missing).not.toHaveTextContent('0평')
    expect(within(table).getByRole('rowheader', { name: /^0평/ })).toBeVisible()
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

  it('유효한 조감도만 표시하고 이미지가 없는 단지의 빈 안내는 숨긴다', () => {
    renderPanel()
    const withoutImage = screen.getByRole('article', { name: '새솔마을 단지' })
    expect(within(withoutImage).queryByText(/조감도/)).not.toBeInTheDocument()
    expect(within(withoutImage).queryByRole('img')).not.toBeInTheDocument()
    const withImage = screen.getByRole('article', { name: '봇들마을 단지' })
    expect(within(withImage).getByRole('img', { name: '봇들마을 단지 조감도' }))
      .toHaveAttribute('src', 'https://example.com/botdeul.jpg')
  })

  it('확인 중 안내의 공고 사이트 링크도 화면 아래 링크처럼 원문 이동을 집계한다', () => {
    render(<HousingAnnouncementDetailPanel
      detail={detail({ announcementId: '303', supplyConfirmed: false, supplyRows: [], supplyHouseholdCount: null })}
      onClose={vi.fn()} />)
    const housing = screen.getByRole('heading', { name: '단지·주택형' }).closest('section')!
    // jsdom은 다른 주소로 가는 이동을 구현하지 않아 클릭의 기본 동작만 막는다.
    housing.addEventListener('click', (event) => event.preventDefault())
    vi.mocked(captureProductEvent).mockClear()
    fireEvent.click(within(housing).getByRole('link', { name: '공고 사이트로 이동' }))
    expect(captureProductEvent).toHaveBeenCalledTimes(1)
    expect(captureProductEvent).toHaveBeenCalledWith('announcement_source_clicked',
      expect.objectContaining({ announcement_id: '303' }))
  })

  it('공고문 확인 전이라 공급정보가 없으면 단지·주택형 대신 확인 중 안내와 공고 사이트 링크를 보인다', () => {
    render(<HousingAnnouncementDetailPanel
      detail={detail({ supplyConfirmed: false, supplyRows: [], supplyHouseholdCount: null })} onClose={vi.fn()} />)
    const housing = screen.getByRole('heading', { name: '단지·주택형' }).closest('section')!
    expect(within(housing).getByText('공고문을 확인하고 있어요')).toBeVisible()
    expect(within(housing).getByText(
      '세대수·주택형·임대조건은 공고문 확인이 끝나면 보여 드려요. 그 전에는 공고문에서 확인해 주세요.')).toBeVisible()
    const link = within(housing).getByRole('link', { name: '공고 사이트로 이동' })
    expect(link).toHaveAttribute('href', 'https://example.com/notice')
    expect(link).toHaveAttribute('target', '_blank')
    // 머리글 요약은 연결 단지 수만 보이고, 없는 세대수와 빈 단지 안내는 적지 않는다.
    expect(within(housing).getByText('2개 단지')).toBeVisible()
    expect(housing).not.toHaveTextContent('공급 세대수')
    expect(housing).not.toHaveTextContent('단지 정보')
    expect(within(housing).queryByRole('table')).not.toBeInTheDocument()
    const core = screen.getByRole('heading', { name: '공고 핵심 정보' }).closest('section')!
    expect(within(core).getByText('공급 세대').parentElement).toHaveTextContent(/^공급 세대공고문 확인$/)
  })

  it('공고문 확인 전 안내는 공고 사이트 주소가 없으면 링크를, 연결 단지가 없으면 단지 수를 빼고 보인다', () => {
    render(<HousingAnnouncementDetailPanel onClose={vi.fn()} detail={detail({
      supplyConfirmed: false, supplyRows: [], supplyHouseholdCount: null, supplyComplexCount: 0,
      documentLinkUrl: 'javascript:alert(1)',
    })} />)
    const housing = screen.getByRole('heading', { name: '단지·주택형' }).closest('section')!
    expect(within(housing).getByText('공고문을 확인하고 있어요')).toBeVisible()
    expect(within(housing).queryByRole('link')).not.toBeInTheDocument()
    expect(housing).not.toHaveTextContent('개 단지')
  })

  it('예비입주자만 모집하는 공고는 모집수를 공급 세대 대신 예비입주자 수로 한 번만 보인다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({ waitlistOnly: true })} onClose={vi.fn()} />)
    expect(screen.getByText('예비입주자', { selector: 'dt' }).nextElementSibling).toHaveTextContent('20명')
    expect(screen.queryByText('공급 세대', { selector: 'dt' })).not.toBeInTheDocument()

    const housing = screen.getByRole('heading', { name: '단지·주택형' }).closest('section')!
    expect(within(housing).getByText('2개 단지 · 예비입주자 20명')).toBeVisible()
    const firstComplex = within(housing).getByRole('article', { name: '새솔마을 단지' })
    const table = within(firstComplex).getByRole('table', { name: '새솔마을 주택형별 금액' })
    expect(within(table).getAllByRole('columnheader').map((header) => header.textContent))
      .toEqual(['면적', '예비입주자', '보증금', '월 임대료'])

    fireEvent.click(within(firstComplex).getByRole('button', { name: /전체 대상 보기/ }))
    const housingType = within(firstComplex).getByRole('article', { name: '새솔마을 36A 주택형' })
    expect(housingType).toHaveTextContent('예비입주자 12명')
    // 대상 줄은 예비입주자 수 하나만 보이고 같은 모집을 '공급 N세대'로 또 보이지 않는다.
    expect(housingType).toHaveTextContent('예비입주자 30명')
    expect(housingType).not.toHaveTextContent('공급 12세대')
  })

  it.each([true, undefined])('공고문으로 확인한 공급정보(%s)는 단지·주택형 표를 보이고 확인 중 안내를 두지 않는다', (supplyConfirmed) => {
    render(<HousingAnnouncementDetailPanel detail={detail({ supplyConfirmed })} onClose={vi.fn()} />)
    const housing = screen.getByRole('heading', { name: '단지·주택형' }).closest('section')!
    expect(within(housing).getByRole('table', { name: '새솔마을 주택형별 금액' })).toBeVisible()
    expect(within(housing).getByText('2개 단지 · 공급 20세대')).toBeVisible()
    expect(housing).not.toHaveTextContent('공고문을 확인하고 있어요')
    expect(within(housing).queryByRole('link', { name: '공고 사이트로 이동' })).not.toBeInTheDocument()
  })

  it('공고문으로 확인했는데 공급정보가 비어 있으면 확인 중 안내가 아니라 빈 단지 안내를 보인다', () => {
    render(<HousingAnnouncementDetailPanel
      detail={detail({ supplyConfirmed: true, supplyRows: [], supplyHouseholdCount: null })} onClose={vi.fn()} />)
    const housing = screen.getByRole('heading', { name: '단지·주택형' }).closest('section')!
    expect(within(housing).getByText('단지 정보: 공고문 확인')).toBeVisible()
    expect(within(housing).getByText('0개 단지 · 공급 세대수: 공고문 확인')).toBeVisible()
    expect(housing).not.toHaveTextContent('공고문을 확인하고 있어요')
  })

  it('신청 대상을 핵심 정보의 한 행으로 표시하고 공백 대상은 제외한다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({ targets: [' 청년 ', '', '  ', '신혼부부'] })} onClose={vi.fn()} />)
    const core = screen.getByRole('heading', { name: '공고 핵심 정보' }).closest('section')!
    expect(within(core).getByText('신청 대상').parentElement).toHaveTextContent('청년 · 신혼부부')
    expect(screen.queryByRole('heading', { name: '신청 대상' })).not.toBeInTheDocument()
  })

  it('표시할 조건이 전혀 없는 대상과 안전하지 않은 평면도는 숨기고 0원 조건은 보존한다', () => {
    const emptyTarget = { supplyTargetId: 'empty', target: ' ', priority: null, applicationCondition: '',
      supplyHouseholdCount: null, waitlistCount: null, deposit: null, monthlyRent: null, convertibleDeposit: null }
    const row = supplyRow({ targets: [emptyTarget], housingType: { ...supplyRow().housingType!,
      floorPlanImageUrl: 'javascript:alert(1)', floorPlan3dImageUrl: ' ' } })
    const { rerender } = render(<HousingAnnouncementDetailPanel detail={detail({ supplyRows: [row] })} onClose={vi.fn()} />)
    expect(screen.queryByRole('list', { name: '대상별 공급 조건' })).not.toBeInTheDocument()
    expect(screen.queryByText(/평면도/)).not.toBeInTheDocument()
    rerender(<HousingAnnouncementDetailPanel detail={detail({ supplyRows: [{ ...row,
      targets: [emptyTarget, { ...emptyTarget, supplyTargetId: 'free', monthlyRent: 0 }] }] })} onClose={vi.fn()} />)
    const targets = screen.getByRole('list', { name: '대상별 공급 조건' })
    expect(within(targets).getAllByRole('listitem')).toHaveLength(1)
    expect(within(targets).getByText('0원')).toBeVisible()
    const table = screen.getByRole('table', { name: '새솔마을 주택형별 금액' })
    expect(within(table).getByRole('cell', { name: '0원' })).toBeVisible()
  })

  it('대상끼리 함께 쓰는 예비자 수는 대상마다 나누지 않고 공통 수와 함께 쓰는 대상으로 보인다', () => {
    const shared = { count: 20, targets: ['청년(소득 없음)', '청년(소득 있음)'] }
    const target = (supplyTargetId: string, name: string) => ({ supplyTargetId, target: name, priority: null, applicationCondition: null,
      supplyHouseholdCount: null, waitlistCount: null, deposit: 13_780_000, monthlyRent: 166_640, convertibleDeposit: null,
      sharedSupplyHouseholdCount: null, sharedWaitlistCount: shared })
    render(<HousingAnnouncementDetailPanel detail={detail({ supplyRows: [supplyRow({ targets: [target('a', '청년(소득 없음)'), target('b', '청년(소득 있음)')] })] })} onClose={vi.fn()} />)
    const [withoutIncome, withIncome] = within(screen.getByRole('list', { name: '대상별 공급 조건' })).getAllByRole('listitem')
    expect(withoutIncome).toHaveTextContent('예비입주자 공통 20명 · 청년(소득 있음)과 함께')
    expect(withIncome).toHaveTextContent('예비입주자 공통 20명 · 청년(소득 없음)과 함께')
  })

  it('자격·요약·일정·주택형 링크로 상세 내부를 이동하고 직접 스크롤한 구역을 추적한다', () => {
    const { rerender } = render(<HousingAnnouncementDetailPanel detail={detail()} onClose={vi.fn()} />)
    const navigation = screen.getByRole('navigation', { name: '공고 상세 섹션' })
    expect(within(navigation).getAllByRole('link').map((link) => link.textContent)).toEqual(['자격', '요약', '일정', '주택형'])
    const eligibility = within(navigation).getByRole('link', { name: '자격' })
    const summary = within(navigation).getByRole('link', { name: '요약' })
    const schedule = within(navigation).getByRole('link', { name: '일정' })
    const housing = within(navigation).getByRole('link', { name: '주택형' })
    const scroll = screen.getByRole('region', { name: '성남 행복주택 예비입주자 모집 상세 내용' })
    const sections = [eligibility, summary, schedule, housing].map((link) => document.getElementById(link.getAttribute('href')!.slice(1))!)
    expect(sections.every(Boolean)).toBe(true)
    expect(scroll).not.toContainElement(navigation)
    expect(eligibility).toHaveAttribute('aria-current', 'location')
    const rect = (top: number) => ({ top, bottom: top + 400, height: 400, width: 480, left: 0, right: 480, x: 0, y: top, toJSON: () => ({}) })
    vi.spyOn(scroll, 'getBoundingClientRect').mockImplementation(() => rect(100))
    Object.defineProperties(scroll, { clientHeight: { configurable: true, value: 400 }, scrollHeight: { configurable: true, value: 2400 } })
    sections.forEach((section, index) => vi.spyOn(section, 'getBoundingClientRect')
      .mockImplementation(() => rect(100 + index * 600 - scroll.scrollTop)))
    scroll.scrollTo = vi.fn((options: ScrollToOptions) => {
      scroll.scrollTop = Math.min(options.top ?? 0, 2000)
      fireEvent.scroll(scroll)
    }) as typeof scroll.scrollTo

    fireEvent.click(summary)
    expect(scroll.scrollTop).toBe(600)
    expect(sections[1]).toHaveFocus()
    expect(summary).toHaveAttribute('aria-current', 'location')
    fireEvent.click(schedule)
    expect(scroll.scrollTop).toBe(1200)
    expect(schedule).toHaveAttribute('aria-current', 'location')
    expect(summary).not.toHaveAttribute('aria-current')
    scroll.scrollTop = 2000
    fireEvent.scroll(scroll)
    expect(housing).toHaveAttribute('aria-current', 'location')
    scroll.scrollTop = 300
    fireEvent.scroll(scroll)
    expect(eligibility).toHaveAttribute('aria-current', 'location')
    fireEvent.click(housing)
    expect(housing).toHaveAttribute('aria-current', 'location')
    fireEvent.click(eligibility)
    expect(scroll.scrollTop).toBe(0)
    expect(eligibility).toHaveAttribute('aria-current', 'location')
    scroll.scrollTop = 600
    fireEvent.scroll(scroll)
    rerender(<HousingAnnouncementDetailPanel detail={detail({ announcementId: '202' })} onClose={vi.fn()} />)
    expect(scroll.scrollTop).toBe(0)
    expect(eligibility).toHaveAttribute('aria-current', 'location')
    vi.restoreAllMocks()
  })

  it('주택형 내용이 없더라도 주택형 링크는 빈 단지 정보 영역에 연결한다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({ supplyRows: [] })} onClose={vi.fn()} />)
    const navigation = screen.getByRole('navigation', { name: '공고 상세 섹션' })
    const housing = within(navigation).getByRole('link', { name: '주택형' })
    const section = document.getElementById(housing.getAttribute('href')!.slice(1))!
    expect(within(section).getByText('단지 정보: 공고문 확인')).toBeVisible()
  })

  it('공통 일정 카드에서 단지명을 각각 보여 주고 일정은 한 번만 표시한다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({ schedules: [
      legacySchedule({ scheduleId: 'a', complexName: '새솔마을' }),
      legacySchedule({ scheduleId: 'b', complexName: '봇들마을' }),
    ] })} onClose={vi.fn()} />)
    const group = screen.getByRole('region', { name: '봇들마을 · 새솔마을 접수 일정' })
    expect(within(group).getByRole('heading', { name: '공통 일정' })).toBeVisible()
    const targets = within(group).getByRole('group', { name: '대상 단지' })
    expect(within(targets).getByText('새솔마을')).toBeVisible()
    expect(within(targets).getByText('봇들마을')).toBeVisible()
    const timeline = within(group).getByRole('list', { name: '접수 일정' })
    expect(within(timeline).getAllByRole('listitem')).toHaveLength(1)
    expect(within(timeline).getByRole('heading', { name: '접수' })).toBeVisible()
  })

  it('단지가 많으면 일부만 먼저 보여 주되 나머지 단지명을 펼쳐 확인할 수 있다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({ schedules:
      ['가람마을', '나래마을', '다솜마을', '라온마을', '마루마을'].map((complexName, index) =>
        legacySchedule({ scheduleId: `schedule-${index}`, complexName })),
    })} onClose={vi.fn()} />)
    const group = screen.getByRole('region', { name: '가람마을 · 나래마을 · 다솜마을 · 라온마을 · 마루마을 접수 일정' })
    const toggle = within(group).getByRole('button', { name: '외 3개 단지' })
    expect(toggle).toHaveAttribute('aria-expanded', 'false')
    expect(within(group).getByText('가람마을')).toBeVisible()
    expect(within(group).getByText('마루마을')).not.toBeVisible()
    fireEvent.click(toggle)
    expect(toggle).toHaveAttribute('aria-expanded', 'true')
    expect(within(group).getByText('마루마을')).toBeVisible()
    expect(within(group).getAllByRole('listitem')).toHaveLength(1)
    fireEvent.click(toggle)
    expect(within(group).getByText('마루마을')).not.toBeVisible()
  })

  it('같은 일정의 대상 단지들을 모으고 서로 다른 접수일은 해당 단지명 아래 표시한다', () => {
    const schedules = Object.freeze([
      legacySchedule({ scheduleId: 'a', complexName: '새솔마을' }),
      legacySchedule({ scheduleId: 'b', complexName: '봇들마을', startAt: '2026-09-30T10:00:00', endAt: '2026-09-30T16:10:00' }),
      legacySchedule({ scheduleId: 'c', complexName: '가람마을' }),
      legacySchedule({ scheduleId: 'duplicate-a', complexName: '새솔마을' }),
      ...['새솔마을', '봇들마을', '가람마을'].map((complexName, index) => legacySchedule({
        scheduleId: `winner-${index}`, complexName, type: 'WINNER_ANNOUNCEMENT', typeLabel: '당첨자 발표',
        startAt: '2026-10-22', endAt: null,
      })),
    ])
    const original = JSON.stringify(schedules)
    render(<HousingAnnouncementDetailPanel detail={detail({ schedules })} onClose={vi.fn()} />)

    const shared = screen.getByRole('region', { name: '가람마을 · 새솔마을 접수 일정' })
    expect(within(shared).getByRole('heading', { name: '공통 일정' })).toBeVisible()
    expect(within(shared).getAllByRole('heading', { name: '접수' })).toHaveLength(1)
    expect(within(shared).getByText('2026.09.28 10:00')).toBeVisible()
    const other = screen.getByRole('region', { name: '봇들마을 접수 일정' })
    expect(within(other).getByText('2026.09.30 10:00')).toBeVisible()
    expect(within(other).queryByText('2026.09.28 10:00')).not.toBeInTheDocument()
    const followUps = screen.getByRole('region', { name: '가람마을 · 봇들마을 · 새솔마을 후속 일정' })
    expect(within(followUps).getAllByRole('heading', { name: '당첨자 발표' })).toHaveLength(1)
    expect(JSON.stringify(schedules)).toBe(original)
  })

  it('단지 미확인 일정은 같은 날짜라도 확인된 단지에 포함시키지 않는다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({ schedules: [
      legacySchedule({ scheduleId: 'known', complexName: '새솔마을' }),
      legacySchedule({ scheduleId: 'unknown', complexName: null }),
    ] })} onClose={vi.fn()} />)
    expect(screen.getByRole('region', { name: '새솔마을 접수 일정' })).toBeVisible()
    const unknown = screen.getByRole('region', { name: '대상 단지: 공고문 확인 접수 일정' })
    expect(within(unknown).getByRole('heading', { name: '접수' })).toBeVisible()
    expect(screen.queryByRole('region', { name: '전체 단지 공통 접수 일정' })).not.toBeInTheDocument()
  })

  it('단지가 적힌 일정이 없으면 단지 하나인 공고는 그 단지, 여럿인 공고는 전체 단지 공통으로 묶는다', () => {
    const schedules = [legacySchedule({ scheduleId: 'only', complexName: null })]
    const { rerender } = render(<HousingAnnouncementDetailPanel detail={detail({ schedules,
      supplyRows: [supplyRow()] })} onClose={vi.fn()} />)
    expect(screen.getByRole('region', { name: '새솔마을 접수 일정' })).toBeVisible()
    expect(screen.queryByText(/대상 단지: 공고문 확인/)).not.toBeInTheDocument()

    rerender(<HousingAnnouncementDetailPanel detail={detail({ schedules, supplyRows: [
      supplyRow(),
      supplyRow({ supplyRowId: '402', sourceComplexName: '봇들마을',
        complex: { ...supplyRow().complex!, complexId: '102', name: '봇들마을' } }),
    ] })} onClose={vi.fn()} />)
    expect(screen.getByRole('region', { name: '전체 단지 공통 접수 일정' })).toBeVisible()
    rerender(<HousingAnnouncementDetailPanel detail={detail({ schedules, supplyRows: [] })} onClose={vi.fn()} />)
    expect(screen.getByRole('region', { name: '대상 단지: 공고문 확인 접수 일정' })).toBeVisible()
  })

  it('검토된 일정도 내용과 출처가 같으면 대상 단지명 아래 한 번만 표시한다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({ applicationSchedules: [
      applicationSchedule(),
      applicationSchedule({ scheduleId: 'other', housingComplexId: '102', complexName: '봇들마을' }),
      applicationSchedule({ scheduleId: 'duplicate' }),
      applicationSchedule({ scheduleId: 'later', startDate: '2026-09-02', endDate: '2026-09-02' }),
    ] })} onClose={vi.fn()} />)
    const shared = screen.getByRole('region', { name: '봇들마을 · 새솔마을 접수 일정' })
    expect(within(shared).getAllByRole('listitem')).toHaveLength(1)
    expect(within(shared).getByText('2026.09.01 09:00')).toBeVisible()
    expect(within(screen.getByRole('region', { name: '새솔마을 접수 일정' }))
      .getByText('2026.09.02 09:00')).toBeVisible()
  })

  it.each([
    { sourcePage: 4 },
    { sourceUrl: 'https://example.com/corrected.pdf' },
    { startTime: '10:00:00' },
  ])('검토된 일정의 출처나 시각이 다르면 대상 단지를 합치지 않는다: %s', (overrides) => {
    render(<HousingAnnouncementDetailPanel detail={detail({ applicationSchedules: [
      applicationSchedule(),
      applicationSchedule({ scheduleId: 'other', housingComplexId: '102', complexName: '봇들마을', ...overrides }),
    ] })} onClose={vi.fn()} />)
    expect(within(screen.getByRole('region', { name: '새솔마을 접수 일정' })).getAllByRole('listitem')).toHaveLength(1)
    expect(within(screen.getByRole('region', { name: '봇들마을 접수 일정' })).getAllByRole('listitem')).toHaveLength(1)
    expect(screen.queryByRole('region', { name: '봇들마을 · 새솔마을 접수 일정' })).not.toBeInTheDocument()
  })

  it('중복된 후속 일정은 한 번만 표시하고 서로 다른 접수일은 날짜순으로 분리한다', () => {
    const schedules = Object.freeze(['2026-09-30', '2026-09-28', '2026-10-01'].flatMap((date, index) => [
      Object.freeze(legacySchedule({ scheduleId: `application-${index}`,
        startAt: `${date}T10:00:00`, endAt: `${date}T16:10:00` })),
      Object.freeze(legacySchedule({ scheduleId: `winner-${index}`, type: 'WINNER_ANNOUNCEMENT',
        typeLabel: '당첨자 발표', startAt: '2026-10-22', endAt: null })),
      Object.freeze(legacySchedule({ scheduleId: `document-${index}`, type: 'DOCUMENT_SUBMISSION',
        typeLabel: '서류제출', startAt: '2026-10-22', endAt: '2026-10-29' })),
    ]))
    const original = JSON.stringify(schedules)
    render(<HousingAnnouncementDetailPanel detail={detail({ schedules,
      winnerAnnouncementAt: '2026-10-22' })} onClose={vi.fn()} />)

    const applications = screen.getByRole('list', { name: '접수 일정' })
    expect(within(applications).getAllByRole('heading', { name: '접수' })).toHaveLength(3)
    expect([...applications.querySelectorAll('time')].map((time) => time.dateTime)).toEqual([
      '2026-09-28T10:00:00', '2026-09-28T16:10:00',
      '2026-09-30T10:00:00', '2026-09-30T16:10:00',
      '2026-10-01T10:00:00', '2026-10-01T16:10:00',
    ])
    expect(within(applications).queryByText('당첨자 발표')).not.toBeInTheDocument()
    expect(within(applications).queryByText('서류제출')).not.toBeInTheDocument()
    const followUps = screen.getByRole('list', { name: '후속 일정' })
    expect(within(followUps).getAllByRole('heading', { name: '당첨자 발표' })).toHaveLength(1)
    expect(within(followUps).getAllByRole('heading', { name: '서류제출' })).toHaveLength(1)
    expect(JSON.stringify(schedules)).toBe(original)
  })

  it('종류·이름·시작·종료가 모두 같은 일정만 묶고 날짜가 없는 접수는 뒤에 둔다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({
      winnerAnnouncementAt: null,
      schedules: [
        legacySchedule({ scheduleId: 'unknown', startAt: null, endAt: null }),
        legacySchedule(),
        legacySchedule({ scheduleId: 'duplicate' }),
        legacySchedule({ scheduleId: 'name', name: '현장 접수' }),
        legacySchedule({ scheduleId: 'start', startAt: '2026-09-28T11:00:00' }),
        legacySchedule({ scheduleId: 'end', endAt: '2026-09-28T17:00:00' }),
        legacySchedule({ scheduleId: 'type', type: 'DOCUMENT_SUBMISSION', typeLabel: '서류제출' }),
      ],
    })} onClose={vi.fn()} />)
    const applications = screen.getByRole('list', { name: '접수 일정' })
    expect(within(applications).getAllByRole('listitem')).toHaveLength(5)
    expect(within(applications).getByRole('heading', { name: '현장 접수' })).toBeVisible()
    expect(within(applications).getByText('2026.09.28 11:00')).toBeVisible()
    expect(within(applications).getByText('2026.09.28 17:00')).toBeVisible()
    expect(within(applications).getAllByRole('listitem').at(-1)).toHaveTextContent('공고문 확인')
    expect(within(screen.getByRole('list', { name: '후속 일정' }))
      .getByRole('heading', { name: '서류제출' })).toBeVisible()
  })

  it('단지별 접수도 날짜순으로 표시하고 다른 단지·순위·조건은 유지한다', () => {
    const schedules = Object.freeze([
      applicationSchedule({ scheduleId: 'later', supplyRank: '2순위', startDate: '2026-09-02', endDate: '2026-09-02' }),
      applicationSchedule(),
      applicationSchedule({ scheduleId: 'duplicate' }),
      applicationSchedule({ scheduleId: 'rank', supplyRank: '우선공급' }),
      applicationSchedule({ scheduleId: 'conditional', state: 'CONDITIONAL', condition: '미달 시 진행' }),
      applicationSchedule({ scheduleId: 'other', housingComplexId: '102', complexName: '봇들마을' }),
    ])
    const original = JSON.stringify(schedules)
    render(<HousingAnnouncementDetailPanel detail={detail({ applicationSchedules: schedules })} onClose={vi.fn()} />)
    const firstComplex = screen.getByRole('region', { name: '새솔마을 접수 일정' })
    const cards = within(firstComplex).getAllByRole('listitem')
    expect(cards).toHaveLength(3)
    expect(within(cards[0]!).getByRole('heading', { name: '우선공급' })).toBeVisible()
    expect(within(cards[2]!).getByRole('heading', { name: '2순위' })).toBeVisible()
    expect(within(firstComplex).getByRole('heading', { name: '우선공급' })).toBeVisible()
    expect(within(firstComplex).getByText('미달 시 진행')).toBeVisible()
    const shared = screen.getByRole('region', { name: '봇들마을 · 새솔마을 접수 일정' })
    expect(within(shared).getAllByRole('listitem')).toHaveLength(1)
    expect(within(shared).getByRole('heading', { name: '1순위' })).toBeVisible()
    expect(JSON.stringify(schedules)).toBe(original)
  })

  it('접수일 없이 발표일만 있으면 후속 일정에 표시한다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({ schedules: [],
      applicationStartAt: null, applicationEndAt: null })} onClose={vi.fn()} />)
    const reception = screen.getByRole('heading', { name: '접수 일정' }).closest('section')!
    expect(within(reception).getByText('공고문 확인')).toBeVisible()
    expect(within(reception).queryByRole('table')).not.toBeInTheDocument()
    expect(within(screen.getByRole('list', { name: '후속 일정' }))
      .getByRole('heading', { name: '당첨자 발표' })).toBeVisible()
  })

  it('단지 연결 ID가 없어도 제공된 단지명을 보존하고 전체 공통 일정과 구분한다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({
      supplyRows: [supplyRow({ complex: null, sourceComplexName: '미연결 단지' })],
      applicationSchedules: [
        applicationSchedule({ scheduleId: 'named', housingComplexId: null, complexName: '이름만 제공된 단지' }),
        applicationSchedule({ scheduleId: 'common', housingComplexId: null, complexName: null }),
      ],
    })} onClose={vi.fn()} />)
    expect(screen.getByRole('region', { name: '이름만 제공된 단지 접수 일정' })).toBeVisible()
    expect(screen.getByRole('region', { name: '전체 단지 공통 접수 일정' })).toBeVisible()
  })

  it('접수 외의 일정 종류와 시작일 없는 일정도 후속 일정에서 누락하지 않는다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({
      winnerAnnouncementAt: null,
      schedules: [
        legacySchedule({ scheduleId: 'unknown', type: null, typeLabel: '기타', startAt: null, endAt: null }),
        legacySchedule({ scheduleId: 'contract', type: 'CONTRACT', typeLabel: '계약',
          startAt: '2026-11-10', endAt: '2026-11-12' }),
        legacySchedule({ scheduleId: 'etc', type: 'ETC', typeLabel: '추가 안내',
          startAt: null, endAt: '2026-11-01' }),
      ],
    })} onClose={vi.fn()} />)
    const followUps = screen.getByRole('list', { name: '후속 일정' })
    expect(within(followUps).getAllByRole('heading')
      .map((header) => header.textContent).filter((text) => !['시작', '종료'].includes(text!)))
      .toEqual(['추가 안내', '계약', '기타'])
    expect(within(followUps).getByText('2026.11.01')).toBeVisible()
  })

  it('단지와 공급 순위별 확정·조건부 접수 일정을 구분하고 공통 일정을 보존한다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({
      applicationSchedules: [
        applicationSchedule({ scheduleId: '3', housingComplexId: null, complexName: null, supplyRank: null }),
        applicationSchedule({ scheduleId: '1' }),
        applicationSchedule({ scheduleId: '2', supplyRank: '2순위', state: 'CONDITIONAL',
          condition: '1순위 미달 시 진행', startDate: '2026-09-02', endDate: '2026-09-02',
          startTime: null, endTime: null }),
        applicationSchedule({ scheduleId: '4', housingComplexId: '102', complexName: '봇들마을' }),
      ],
      schedules: [{ scheduleId: 'old', type: 'APPLICATION', typeLabel: '접수 기간',
        name: '기존 접수', startAt: '2026-08-28T09:00:00', endAt: '2026-08-30T18:00:00' }],
    })} onClose={vi.fn()} />)
    const firstComplex = screen.getByRole('region', { name: '새솔마을 접수 일정' })
    const shared = screen.getByRole('region', { name: '봇들마을 · 새솔마을 접수 일정' })
    expect(within(shared).getByRole('heading', { name: '1순위' })).toBeVisible()
    expect(within(firstComplex).getByRole('heading', { name: '2순위' })).toBeVisible()
    expect(within(shared).getByText('확정')).toBeVisible()
    expect(within(firstComplex).getByText('조건부')).toBeVisible()
    expect(within(firstComplex).getByText('1순위 미달 시 진행')).toBeVisible()
    expect(within(shared).getByText('2026.09.01 09:00')).toBeVisible()
    expect(within(shared).getByText('2026.09.01 18:00')).toBeVisible()
    expect(within(firstComplex).getByText('2026.09.02')).toBeVisible()
    expect(within(firstComplex).queryByText(/00:00/)).not.toBeInTheDocument()
    expect(within(shared).getByRole('link', { name: '공고문 3쪽' }))
      .toHaveAttribute('href', 'https://example.com/schedule.pdf#page=3')
    expect(screen.getByRole('region', { name: '전체 단지 공통 접수 일정' })).toBeVisible()
    expect(within(shared).getAllByRole('listitem')).toHaveLength(1)
    expect(screen.queryByText('기존 접수')).not.toBeInTheDocument()
    expect(screen.queryByText('현재 단계')).not.toBeInTheDocument()
  })

  it('공고문 페이지가 없는 확정 일정은 페이지 없이 공고문으로 연결한다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({
      applicationSchedules: [applicationSchedule({ sourcePage: null })],
    })} onClose={vi.fn()} />)
    expect(screen.getByRole('link', { name: '공고문 보기' })).toHaveAttribute('href', 'https://example.com/schedule.pdf')
  })

  it('일정의 단지명이 없으면 공급 단지명으로 식별하고 안전하지 않은 출처는 링크로 만들지 않는다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({
      applicationSchedules: [applicationSchedule({ complexName: null, sourceUrl: 'javascript:alert(1)' })],
    })} onClose={vi.fn()} />)
    const group = screen.getByRole('region', { name: '새솔마을 접수 일정' })
    expect(within(group).getByRole('heading', { name: '1순위' })).toBeVisible()
    expect(within(group).queryByRole('link')).not.toBeInTheDocument()
  })

  it('공고중에는 접수 시작까지 남은 일수를 표시한다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({
      applicationStatus: 'BEFORE_APPLICATION', applicationStatusLabel: '공고중', dDay: 3,
    })} onClose={vi.fn()} />)
    expect(screen.getByLabelText('접수 시작까지 3일')).toHaveTextContent('접수 시작 D-3')
  })

  it('접수마감 배지와 띄어쓰기만 다른 마감 문구를 상단에 다시 적지 않는다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({
      applicationStatus: 'CLOSED', applicationStatusLabel: '접수마감', dDay: -3,
    })} onClose={vi.fn()} />)
    const context = screen.getByRole('group', { name: '공고 분류 및 접수 상태' })
    expect(within(context).getByText('접수마감')).toBeVisible()
    expect(within(context).queryByText('접수 마감')).not.toBeInTheDocument()
  })

  it('조건부 접수의 상단에 확정 디데이를 표시하지 않는다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({
      applicationStatus: 'CONDITIONAL', applicationStatusLabel: '조건부 접수', dDay: 3,
    })} onClose={vi.fn()} />)
    expect(screen.getByText('조건부 접수')).toBeVisible()
    expect(screen.queryByText('D-3')).not.toBeInTheDocument()
  })

  it('단지가 하나면 주택형 표와 대상별 상세를 처음부터 펼쳐 보인다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({ supplyRows: [supplyRow()], supplyComplexCount: 1 })} onClose={vi.fn()} />)
    const complex = screen.getByRole('article', { name: '새솔마을 단지' })
    expect(within(complex).getByRole('heading', { name: '새솔마을' })).toBeVisible()
    expect(within(complex).getByRole('table', { name: '새솔마을 주택형별 금액' })).toBeVisible()
    expect(within(complex).getByRole('button', { name: /접기/ })).toHaveAttribute('aria-expanded', 'true')
    expect(within(complex).getByRole('article', { name: '새솔마을 36A 주택형' })).toBeVisible()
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

  it('인터넷과 현장 접수처를 공고문 순서대로 따로 보이고 접수처마다 안내 문구를 붙인다', () => {
    render(<HousingAnnouncementDetailPanel detail={detail({ receptionPlaces: [
      { name: 'LH청약플러스', methodLabel: '인터넷', address: null, url: 'https://apply.lh.or.kr', phoneNumber: null, guidance: '모바일 앱으로도 신청할 수 있습니다' },
      { name: '행복주택 견본주택', methodLabel: '현장', address: '서울시 강남구 1', url: null, phoneNumber: '0212345678', guidance: '인터넷 취약계층만 현장 접수' },
    ] })} onClose={vi.fn()} />)
    const items = within(screen.getByText('LH청약플러스').closest('ul')!).getAllByRole('listitem')
    expect(items).toHaveLength(2)
    expect(within(items[0]).getByText('모바일 앱으로도 신청할 수 있습니다')).toBeVisible()
    expect(within(items[1]).getByText('행복주택 견본주택')).toBeVisible()
    expect(within(items[1]).getByText('인터넷 취약계층만 현장 접수')).toBeVisible()
    expect(within(items[0]).queryByText('인터넷 취약계층만 현장 접수')).toBeNull()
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


  it('확정 시안 B의 판단 정보와 단지·주택형 공급 단위를 구분해 표시한다', async () => {
    renderPanel()

    const panel = screen.getByRole('complementary', {
      name: '성남 행복주택 예비입주자 모집 상세 정보',
    })
    expect(within(panel).getByRole('heading', {
      name: '성남 행복주택 예비입주자 모집',
    })).toHaveFocus()
    expect(within(panel).getByRole('heading', { name: '공고 핵심 정보' })).toBeVisible()
    expect(within(panel).getByText('정정공고 안내')).toBeVisible()
    expect(within(panel).getByText('접수 일정 정정')).toBeVisible()
    expect(within(panel).getAllByText('청년').length).toBeGreaterThan(0)
    expect(within(panel).getByText('현재 단계')).toBeVisible()
    expect(within(panel).getByText('조회 0')).toBeVisible()
    expect(within(panel).queryByText(/내 정보 기준/)).not.toBeInTheDocument()
    expect(within(panel).queryByText(/경쟁률 예측/)).not.toBeInTheDocument()
    expect(within(panel).queryByRole('button', { name: /공고 저장/ })).not.toBeInTheDocument()

    const firstComplex = within(panel).getByRole('article', { name: '새솔마을 단지' })
    expect(within(firstComplex).getByText('12', { selector: 'b' })).toBeVisible()
    expect(within(firstComplex).getByText('경기 성남시 수정구')).toBeVisible()
    const table = within(firstComplex).getByRole('table', { name: '새솔마을 주택형별 금액' })
    expect(within(table).getByRole('rowheader', { name: /36.2㎡/ })).toBeVisible()
    expect(within(table).getByRole('cell', { name: '3,200만원' })).toBeVisible()
    expect(within(table).getByRole('cell', { name: '12.8만원' })).toBeVisible()
    expect(within(firstComplex).queryByRole('article', { name: '새솔마을 36A 주택형' })).not.toBeInTheDocument()

    fireEvent.click(within(firstComplex).getByRole('button', { name: /전체 대상 보기/ }))
    const firstHousingType = within(firstComplex).getByRole('article', { name: '새솔마을 36A 주택형' })
    expect(within(firstHousingType).queryByText(/평면도/)).not.toBeInTheDocument()
    expect(firstHousingType).toHaveTextContent('공급 12세대 · 예비입주자 30명')
    // 신청자격 원문은 내 조건 비교에서 다루므로 주택형 행에는 보이지 않는다.
    expect(firstHousingType).not.toHaveTextContent('무주택 세대구성원')

    await waitFor(() => {
      expect(within(panel).getByRole('button', { name: '공고문 보기' })).toBeEnabled()
    })
    expect(within(panel).getByRole('link', { name: '공고 사이트로 이동' }))
      .toHaveAttribute('href', 'https://example.com/notice')
  })

  it('단지마다 주소·주택형 표·단지 상세 버튼을 접힌 상태에서 보이고 펼친 단지만 상세를 연다', () => {
    const onOpenComplex = vi.fn()
    const row = supplyRow()
    render(<HousingAnnouncementDetailPanel detail={detail({ supplyRows: [
      row,
      supplyRow({ supplyRowId: '403', housingType: { ...row.housingType!, housingTypeId: '303', name: '51', exclusiveArea: 51.2 } }),
      detail().supplyRows[1],
    ] })} onClose={vi.fn()} onOpenComplex={onOpenComplex} />)
    const first = screen.getByRole('article', { name: '새솔마을 단지' })
    const second = screen.getByRole('article', { name: '봇들마을 단지' })
    expect(within(first).getByText('경기 성남시 수정구')).toBeVisible()
    expect(within(second).getByText('경기 성남시 분당구')).toBeVisible()
    expect(within(within(first).getByRole('table')).getAllByRole('row')).toHaveLength(3)

    const openDetail = within(first).getByRole('button', { name: '새솔마을 단지 상세 보기' })
    expect(openDetail).toHaveAttribute('data-detail-return-focus', 'complex:101')
    fireEvent.click(openDetail)
    expect(onOpenComplex).toHaveBeenCalledWith('101')

    const toggle = within(first).getByRole('button', { name: /전체 대상 보기/ })
    expect(toggle).toHaveAttribute('aria-expanded', 'false')
    fireEvent.click(toggle)
    expect(toggle).toHaveAttribute('aria-expanded', 'true')
    expect(within(first).getAllByRole('article')).toHaveLength(2)
    expect(within(second).queryByRole('article')).not.toBeInTheDocument()
    fireEvent.click(within(first).getByRole('button', { name: /접기/ }))
    expect(within(first).queryByRole('article')).not.toBeInTheDocument()
  })

  it('신청 대상을 고르면 모든 단지 표가 그 대상 금액으로 바뀌고 신청할 수 없는 단지를 알린다', () => {
    const base = supplyRow().targets[0]!
    const { rerender } = render(<HousingAnnouncementDetailPanel detail={detail({ supplyRows: [
      supplyRow({ targets: [
        { ...base, supplyTargetId: 'y', target: '청년', deposit: 30_000_000, monthlyRent: 120_000 },
        { ...base, supplyTargetId: 'n', target: '신혼부부', deposit: 50_000_000, monthlyRent: 200_000 },
      ] }),
      supplyRow({ supplyRowId: 'other', complex: { ...supplyRow().complex!, complexId: '102', name: '봇들마을' },
        targets: [{ ...base, supplyTargetId: 'n2', target: '신혼부부', deposit: 40_000_000, monthlyRent: 150_000 }] }),
    ] })} onClose={vi.fn()} onOpenComplex={vi.fn()} />)
    const chips = screen.getByRole('group', { name: '신청 대상을 고르면 그 금액으로 보여요' })
    expect(within(chips).getAllByRole('button').map((button) => button.textContent)).toEqual(['전체', '청년', '신혼부부'])
    expect(within(chips).getByRole('button', { name: '전체' })).toHaveAttribute('aria-pressed', 'true')
    const first = screen.getByRole('table', { name: '새솔마을 주택형별 금액' })
    expect(within(first).getByRole('cell', { name: '3,000만원\u2060~' })).toBeVisible()

    fireEvent.click(within(chips).getByRole('button', { name: '신혼부부' }))
    expect(within(chips).getByRole('button', { name: '신혼부부' })).toHaveAttribute('aria-pressed', 'true')
    expect(within(first).getByRole('cell', { name: '5,000만원' })).toBeVisible()
    expect(within(first).getByRole('cell', { name: '20만원' })).toBeVisible()
    expect(within(screen.getByRole('table', { name: '봇들마을 주택형별 금액' })).getByRole('cell', { name: '4,000만원' })).toBeVisible()

    fireEvent.click(within(chips).getByRole('button', { name: '청년' }))
    const unavailable = screen.getByRole('article', { name: '봇들마을 단지' })
    expect(within(unavailable).getByText('‘청년’은(는) 이 단지에 신청할 수 없어요')).toBeVisible()
    expect(within(unavailable).queryByRole('table')).not.toBeInTheDocument()
    expect(within(unavailable).getByRole('button', { name: '봇들마을 단지 상세 보기' })).toBeVisible()

    rerender(<HousingAnnouncementDetailPanel detail={detail({ announcementId: '202' })} onClose={vi.fn()} />)
    expect(screen.queryByRole('group', { name: '신청 대상을 고르면 그 금액으로 보여요' })).not.toBeInTheDocument()
  })

  it('대상을 고르면 신청할 수 있는 단지를 먼저 보이고 전체로 돌리면 공고 순서로 돌아간다', () => {
    const base = supplyRow().targets[0]!
    render(<HousingAnnouncementDetailPanel detail={detail({ supplyRows: [
      supplyRow({ targets: [{ ...base, supplyTargetId: 'n', target: '신혼부부' }] }),
      supplyRow({ supplyRowId: 'other', complex: { ...supplyRow().complex!, complexId: '102', name: '봇들마을' },
        targets: [{ ...base, supplyTargetId: 'y', target: '청년' }] }),
    ] })} onClose={vi.fn()} />)
    const names = () => screen.getAllByRole('article', { name: / 단지$/ }).map((card) => card.getAttribute('aria-label'))
    expect(names()).toEqual(['새솔마을 단지', '봇들마을 단지'])
    fireEvent.click(screen.getByRole('button', { name: '청년' }))
    expect(names()).toEqual(['봇들마을 단지', '새솔마을 단지'])
    fireEvent.click(screen.getByRole('button', { name: '전체' }))
    expect(names()).toEqual(['새솔마을 단지', '봇들마을 단지'])
  })

  it('고른 대상이 없는 주택형 행만 표에서 빼고 펼친 상세에서는 고른 대상을 강조한다', () => {
    const base = supplyRow().targets[0]!
    render(<HousingAnnouncementDetailPanel detail={detail({ supplyComplexCount: 1, supplyRows: [
      supplyRow({ targets: [
        { ...base, supplyTargetId: 'y', target: '청년' },
        { ...base, supplyTargetId: 'n', target: '신혼부부', deposit: 50_000_000 },
      ] }),
      supplyRow({ supplyRowId: 'only-newlywed', housingType: { ...supplyRow().housingType!, housingTypeId: '44', name: '44A', exclusiveArea: 44 },
        targets: [{ ...base, supplyTargetId: 'n44', target: '신혼부부', deposit: 60_000_000 }] }),
    ] })} onClose={vi.fn()} />)
    const table = screen.getByRole('table', { name: '새솔마을 주택형별 금액' })
    expect(within(table).getAllByRole('row')).toHaveLength(3)
    fireEvent.click(screen.getByRole('button', { name: '청년' }))
    expect(within(table).getAllByRole('row')).toHaveLength(2)
    expect(within(table).queryByRole('rowheader', { name: /44㎡/ })).not.toBeInTheDocument()
    expect(screen.queryByText(/이 단지에 신청할 수 없어요/)).not.toBeInTheDocument()
    const [first] = screen.getAllByRole('list', { name: '대상별 공급 조건' })
    const [young, newlywed] = within(first!).getAllByRole('listitem')
    expect(young).toHaveAttribute('data-chosen', 'true')
    expect(newlywed).not.toHaveAttribute('data-chosen')
  })

  it('새 공고를 열면 고른 신청 대상을 전체로 되돌린다', () => {
    const base = supplyRow().targets[0]!
    const twoTargets = (announcementId: string) => detail({ announcementId, supplyRows: [supplyRow({ targets: [
      { ...base, supplyTargetId: 'y', target: '청년' },
      { ...base, supplyTargetId: 'n', target: '신혼부부', deposit: 50_000_000 },
    ] })] })
    const { rerender } = render(<HousingAnnouncementDetailPanel detail={twoTargets('201')} onClose={vi.fn()} />)
    fireEvent.click(screen.getByRole('button', { name: '신혼부부' }))
    rerender(<HousingAnnouncementDetailPanel detail={twoTargets('202')} onClose={vi.fn()} />)
    expect(screen.getByRole('button', { name: '전체' })).toHaveAttribute('aria-pressed', 'true')
  })

  it('주택형이 많거나 이름이 같아도 모든 공급 행을 표에 두고 0세대와 공통 모집을 구분한다', () => {
    const rows = Array.from({ length: 12 }, (_, index) => supplyRow({
      supplyRowId: `row-${index}`, exclusiveArea: 36 + index,
      totalSupplyHouseholdCount: index,
      sharedRecruitment: index === 11 ? { id: 1, householdCount: 20 } : null,
    }))
    render(<HousingAnnouncementDetailPanel detail={detail({ supplyRows: rows })} onClose={vi.fn()} />)
    const table = screen.getByRole('table', { name: '새솔마을 주택형별 금액' })
    expect(within(table).getAllByRole('row')).toHaveLength(13)
    expect(within(table).getByRole('cell', { name: '0' })).toBeVisible()
    expect(within(table).getByRole('cell', { name: '공통' })).toBeVisible()
    expect(within(table).getByRole('rowheader', { name: /47㎡/ })).toBeVisible()
    expect(screen.getAllByRole('article', { name: '새솔마을 36A 주택형' })).toHaveLength(12)
  })

  it('API 접수 일정의 시각을 보존하고 상단 날짜 fallback을 중복하지 않는다', () => {
    render(
      <HousingAnnouncementDetailPanel
        detail={detail({
          schedules: [{
            endAt: '2026-08-28T18:00:00',
            name: '인터넷 접수',
            scheduleId: '500',
            startAt: '2026-08-28T09:00:00',
            type: 'APPLICATION',
            typeLabel: '접수',
          }, {
            endAt: '2026-08-29T18:00:00',
            name: '현장 접수',
            scheduleId: '501',
            startAt: '2026-08-29T09:00:00',
            type: 'APPLICATION',
            typeLabel: '접수',
          }],
        })}
        onClose={vi.fn()}
      />,
    )

    const schedule = screen.getByRole('heading', { name: '접수 일정' })
      .closest('section')
    expect(schedule).not.toBeNull()
    expect(within(schedule!).getByText('인터넷 접수')).toBeVisible()
    const scheduleList = within(schedule!).getByRole('list', { name: '접수 일정' })
    expect(within(scheduleList).getByText('2026.08.28 09:00')).toBeVisible()
    expect(within(scheduleList).getByText('2026.08.28 18:00')).toBeVisible()
    expect(within(scheduleList).getByText('2026.08.28 09:00'))
      .toHaveAttribute('datetime', '2026-08-28T09:00:00')
    const firstItem = within(scheduleList).getAllByRole('listitem')[0]!
    expect(within(firstItem).getByRole('heading', { name: '인터넷 접수' })).toBeVisible()
    expect(within(firstItem).getAllByRole('term').map((term) => term.textContent))
      .toEqual(['시작', '종료'])
    expect(within(firstItem).getAllByRole('definition').map((definition) =>
      definition.querySelector('time')?.dateTime))
      .toEqual(['2026-08-28T09:00:00', '2026-08-28T18:00:00'])
    expect(within(schedule!).queryByText('접수 기간')).not.toBeInTheDocument()
    expect(within(schedule!).queryByText('현재 단계')).not.toBeInTheDocument()
  })

  it('API 접수 일정이 없을 때만 상단 접수기간을 현재 단계 fallback으로 표시한다', () => {
    render(
      <HousingAnnouncementDetailPanel
        detail={detail({ schedules: [] })}
        onClose={vi.fn()}
      />,
    )

    const schedule = screen.getByRole('heading', { name: '접수 일정' })
      .closest('section')
    expect(schedule).not.toBeNull()
    expect(within(schedule!).getByText('접수 기간')).toBeVisible()
    const scheduleList = within(schedule!).getByRole('list', { name: '접수 일정' })
    expect(within(scheduleList).getByText('2026.08.28')).toBeVisible()
    expect(within(scheduleList).getByText('2026.08.30')).toBeVisible()
    expect(within(scheduleList).getByRole('heading', { name: '접수 기간' }).closest('li'))
      .toHaveAttribute('aria-current', 'step')
    expect(within(schedule!).getByText('현재 단계')).toBeVisible()
  })

  it('같은 이름의 주택형도 미연결 단지별 카드로 나누고 단지 상세 버튼 없이 주소 누락을 알린다', () => {
    render(
      <HousingAnnouncementDetailPanel
        detail={detail({
          supplyRows: [
            supplyRow({ complex: null, sourceComplexName: '가나다', supplyRowId: '401', totalSupplyHouseholdCount: null }),
            supplyRow({ complex: null, sourceComplexName: '라마바', supplyRowId: '402' }),
          ],
        })}
        onClose={vi.fn()}
        onOpenComplex={vi.fn()}
      />,
    )

    const first = screen.getByRole('article', { name: '가나다 단지' })
    expect(within(first).getByText('주소: 공고문 확인')).toBeVisible()
    expect(within(first).queryByRole('button', { name: /단지 상세 보기/ })).not.toBeInTheDocument()
    expect(within(within(first).getByRole('table')).getByRole('cell', { name: '공고문 확인' })).toBeVisible()
    const second = screen.getByRole('article', { name: '라마바 단지' })
    expect(within(within(second).getByRole('table')).getByRole('cell', { name: '12' })).toBeVisible()
    expect(within(second).queryByText('가나다')).not.toBeInTheDocument()
  })

  it('실제 평면도 링크가 있을 때만 모달을 열고 Escape 후 실행 버튼으로 포커스를 돌린다', async () => {
    renderPanel()
    const complex = screen.getByRole('article', { name: '봇들마을 단지' })
    fireEvent.click(within(complex).getByRole('button', { name: /전체 대상 보기/ }))
    const openFloorPlan = within(complex).getByRole('button', {
      name: '봇들마을 44B 평면도 보기',
    })

    openFloorPlan.focus()
    fireEvent.click(openFloorPlan)
    const dialog = screen.getByRole('dialog', { name: '44B 평면도' })
    expect(within(dialog).getByRole('img', { name: '44B 2D 평면도' }))
      .toHaveAttribute('src', 'https://example.com/44b.png')
    expect(within(dialog).queryByText(/3D 평면도/)).not.toBeInTheDocument()
    expect(within(dialog).getByRole('button', { name: '평면도 닫기' })).toHaveFocus()

    expect(fireEvent.keyDown(dialog, { key: 'Escape' })).toBe(false)
    expect(screen.queryByRole('dialog', { name: '44B 평면도' })).not.toBeInTheDocument()
    await waitFor(() => expect(openFloorPlan).toHaveFocus())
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

  it('공고로 끝나는 제목의 접근성 이름과 변경 공고 배지를 중복하지 않는다', () => {
    const { container } = render(
      <HousingAnnouncementDetailPanel
        detail={detail({ title: '성남 행복주택 모집 공고' })}
        onClose={vi.fn()}
      />,
    )

    expect(screen.getByRole('complementary', {
      name: '성남 행복주택 모집 공고 상세 정보',
    })).toBeVisible()
    expect(screen.queryByRole('complementary', {
      name: /공고 공고 상세 정보/,
    })).not.toBeInTheDocument()
    expect(container.querySelectorAll('[data-publication="changed"]')).toHaveLength(1)
  })

  it('null과 안전하지 않은 URL은 공고문 확인과 비활성 링크로 표시한다', () => {
    const unsafe = detail({
      agencyCode: null,
      agencyName: null,
      applicationEndAt: null,
      applicationStartAt: null,
      applicationStatus: null,
      applicationStatusLabel: '공고문 확인',
      attachments: [{
        attachmentId: '601',
        fileName: null,
        fileTypeLabel: '공고문',
        fileUrl: 'javascript:alert(1)',
      }],
      correctionOrCancellationReason: null,
      dDay: null,
      documentLinkUrl: 'data:text/html,unsafe',
      publicationTypeLabel: '원공고',
      receptionPlaces: [],
      regionNames: [],
      schedules: [],
      supplyComplexCount: 0,
      supplyHouseholdCount: null,
      supplyRows: [],
      targets: [],
      title: null,
      winnerAnnouncementAt: null,
    })
    render(<HousingAnnouncementDetailPanel detail={unsafe} onClose={vi.fn()} />)
    const panel = screen.getByRole('complementary', {
      name: '공고문 확인 상세 정보',
    })

    expect(within(panel).getByText('공사').parentElement).toHaveTextContent('공고문 확인')
    expect(within(panel).getByText('지역').parentElement).toHaveTextContent('공고문 확인')
    expect(within(panel).getByText('신청 대상').parentElement).toHaveTextContent('공고문 확인')
    for (const title of ['접수 일정']) {
      const section = within(panel).getByRole('heading', { name: title }).closest('section')
      expect(within(section!).getByText('공고문 확인')).toBeVisible()
    }
    expect(within(panel).getByText('0개 단지')).toBeVisible()
    const complexSection = within(panel).getByRole('heading', { name: '단지·주택형' }).closest('section')
    expect(within(complexSection!).getByText('0개 단지 · 공급 세대수: 공고문 확인')).toBeVisible()
    expect(within(complexSection!).getByText('단지 정보: 공고문 확인')).toBeVisible()
    expect(within(complexSection!).queryByText('공고문 확인')).not.toBeInTheDocument()
    const footer = within(panel).getByRole('navigation', { name: '공고문 바로가기' }).parentElement
    expect(within(footer!).queryByText('첨부파일 정보 없음')).not.toBeInTheDocument()
    expect(within(footer!).queryByText(/연결됨|링크 없음/)).not.toBeInTheDocument()
    expect(within(panel).queryByText('공고문 확인 · 공고문 확인')).not.toBeInTheDocument()
    expect(within(panel).queryByRole('link', { name: '첨부파일' })).not.toBeInTheDocument()
    expect(within(panel).queryByRole('link', { name: '공고 사이트로 이동' })).not.toBeInTheDocument()
    expect(within(panel).getByRole('button', { name: '공고문 보기' })).toBeDisabled()
    expect(within(panel).getByText('공고 사이트로 이동', { selector: '[aria-disabled="true"]' }))
      .toBeVisible()
  })

  it('여러 첨부는 공고문 보기 버튼으로 제공하고 하단 설명을 중복하지 않는다', () => {
    render(
      <HousingAnnouncementDetailPanel
        detail={detail({
          attachments: [{
            attachmentId: '602',
            fileName: '참고자료.pdf',
            fileTypeLabel: '참고자료',
            fileUrl: 'https://example.com/reference.pdf',
          }, {
            attachmentId: '601',
            fileName: '정정공고문.pdf',
            fileTypeLabel: '정정공고문',
            fileUrl: 'https://example.com/correction.pdf',
          }],
        })}
        onClose={vi.fn()}
      />,
    )

    expect(screen.getByRole('button', { name: '공고문 보기' })).toBeEnabled()
    const navigation = screen.getByRole('navigation', { name: '공고문 바로가기' })
    expect(navigation.parentElement).toHaveTextContent(/^공고문 보기공고 사이트로 이동$/)
    expect(screen.queryByText(/연결됨/)).not.toBeInTheDocument()
  })

  it('주택형 표는 면적·공급·보증금·월 임대료 열과 면적 행머리로 읽힌다', () => {
    renderPanel()
    const table = screen.getByRole('table', { name: '새솔마을 주택형별 금액' })
    expect(within(table).getAllByRole('columnheader').map((header) => header.textContent))
      .toEqual(['면적', '공급', '보증금', '월 임대료'])
    const rowHeader = within(table).getByRole('rowheader', { name: /36.2㎡/ })
    expect(rowHeader).toHaveAttribute('scope', 'row')
    expect(rowHeader).toHaveTextContent('36A')
    expect(rowHeader.closest('tr')).toHaveTextContent('36.2㎡36A123,200만원12.8만원')
  })

  it('대상마다 금액이 다르면 가장 낮은 금액부터로 보이고 대상별 상세에 원 단위 전체 금액을 보인다', () => {
    const baseRow = supplyRow()
    const baseTarget = baseRow.targets[0]!
    render(
      <HousingAnnouncementDetailPanel
        detail={detail({ supplyRows: [supplyRow({
          targets: [
            { ...baseTarget, deposit: 180_000_000, monthlyRent: 180_000 },
            { ...baseTarget, supplyTargetId: '702', target: '신혼부부', deposit: 18_000_000, monthlyRent: 0 },
          ],
        })], supplyComplexCount: 1 })}
        onClose={vi.fn()}
      />,
    )

    const table = screen.getByRole('table', { name: '새솔마을 주택형별 금액' })
    expect(within(table).getByRole('cell', { name: '1,800만원\u2060~' })).toBeVisible()
    expect(within(table).getByRole('cell', { name: '0원\u2060~' })).toBeVisible()
    const targets = screen.getByRole('list', { name: '대상별 공급 조건' })
    const [young, newlywed] = within(targets).getAllByRole('listitem')
    expect(young).toHaveTextContent('1억 8,000만원')
    expect(young).toHaveTextContent('18만원')
    expect(newlywed).toHaveTextContent('1,800만원')
    expect(newlywed).toHaveTextContent('0원')
    expect(screen.queryByText('월 18만원')).not.toBeInTheDocument()
  })

  it('비교 표의 월 임대료는 만원 소수 첫째 자리까지 반올림하고 원 단위 금액은 title에 둔다', () => {
    const baseTarget = supplyRow().targets[0]!
    render(<HousingAnnouncementDetailPanel detail={detail({ supplyRows: [supplyRow({
      targets: [{ ...baseTarget, monthlyRent: 226_670 }],
    })] })} onClose={vi.fn()} />)
    const table = screen.getByRole('table', { name: '새솔마을 주택형별 금액' })
    expect(within(table).getByRole('cell', { name: '22.7만원' })).toHaveAttribute('title', '22만 6,670원')
  })

  it('상단 공고 정보는 항목명 접두어 없이 기존 값과 접근성 설명을 유지한다', () => {
    render(
      <HousingAnnouncementDetailPanel
        detail={detail({
          applicationStatus: null,
          applicationStatusLabel: '공고문 확인',
          dDay: null,
          rentalTypeLabel: '공고문 확인',
          publicationTypeLabel: '공고문 확인',
          recruitmentTypeLabel: '공고문 확인',
          agencyCode: null,
          agencyName: null,
          regionNames: [],
        })}
        onClose={vi.fn()}
      />,
    )
    const context = screen.getByRole('group', { name: '임대유형 · 접수상태 · 공고구분 공고문 확인' })
    expect(within(context).getAllByText('공고문 확인')).toHaveLength(1)
    expect(context).not.toHaveTextContent(':')
    const intro = screen.getByRole('region', { name: '공고 요약' })
    expect(intro).not.toHaveTextContent(':')
    expect(within(intro).getByText('공사·지역')).toBeInTheDocument()
    expect(within(intro).getAllByText('공고문 확인')).toHaveLength(2)
  })

  it('좁은 패널의 표 스크롤과 문서 1열 규칙을 스타일에 고정한다', () => {
    const css = readFileSync(
      resolve(
        process.cwd(),
        'src/public-housing/announcements/HousingAnnouncementDetailPanel.module.css',
      ),
      'utf8',
    )
    const compactRule = css.slice(
      css.indexOf('@container housing-announcement-detail (max-width: 420px)'),
      css.indexOf('@container housing-announcement-detail (max-width: 330px)'),
    )

    expect(css).toContain('container: housing-announcement-detail / inline-size;')
    const primitivesCss = readFileSync(
      resolve(process.cwd(), 'src/public-housing/detail/DetailPrimitives.module.css'),
      'utf8',
    )
    const compactHeadingRule = primitivesCss.slice(
      primitivesCss.indexOf('@container (max-width: 420px)'),
    )
    expect(compactHeadingRule).toMatch(
      /\.sectionHeading[\s\S]*?display:\s*block;/,
    )
    expect(primitivesCss).toMatch(/\.tableViewport[\s\S]*?overflow-x:\s*auto;/)
    expect(primitivesCss).toMatch(/\.table\s*\{[\s\S]*?width:\s*100%;/)
    expect(compactRule).toMatch(
      /\.documents[\s\S]*?grid-template-columns:\s*minmax\(0, 1fr\);/,
    )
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
    recruitmentTypeLabel: '예비입주자 모집',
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
    supplyTypeLabel: '신규공급',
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
