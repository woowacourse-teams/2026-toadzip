import type { NotificationInterestRepository } from '../../notifications/interest/notificationInterestRepository'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router'
import { act, fireEvent, render as renderUi, screen, waitFor, within, type RenderOptions } from '@testing-library/react'
import type { ReactElement } from 'react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  HousingComplexDetailPanel,
  type HousingComplexDetailData,
} from './HousingComplexDetailPanel'
import { NotificationInterestProvider } from '../../notifications/interest/NotificationInterest'
import type { FindComplexFloorPlans } from '../../housing/complexFloorPlans'
import { saveBudget } from '../budget/useBudget'
import { ComplexFloorPlansContext, createComplexFloorPlanStore } from '../floor-plans/ComplexFloorPlansContext'
import { floorPlan } from '../floor-plans/floorPlanTestSupport'

// 상세 맨 아래 의견 링크가 라우터 안에서만 그려지므로 모든 렌더를 라우터로 감싼다.
const render = ((ui: ReactElement, options?: RenderOptions) =>
  renderUi(ui, { wrapper: MemoryRouter, ...options })) as typeof renderUi


const BASE_DETAIL: HousingComplexDetailData = {
  complexId: '17',
  name: '서울가람 행복주택',
  rentalTypeLabel: '행복주택',
  agencyName: '한국토지주택공사',
  regionName: '서울특별시 중구',
  roadAddress: '서울특별시 중구 세종대로 110',
  completionDate: '2020-01-01',
  buildingTypeLabel: '아파트',
  hasElevator: true,
  heatingTypeLabel: '개별난방',
  corridorTypeLabel: '계단식',
  moveOutCountLastYear: 7,
  totalHouseholdCount: 100,
  totalParkingCount: 80,
  images: [
    'https://example.com/complex.png',
    'javascript:alert(1)',
  ],
  housingTypes: [
    {
      housingTypeId: '101',
      name: '36A',
      exclusiveArea: 36.12,
      supplyArea: null,
      isDuplex: false,
      maintenanceFee: null,
      basicRentalCondition: null,
      currentSupplyConditions: [
        {
          target: '청년',
          deposit: 50_000_000,
          monthlyRent: 200_000,
          convertibleDeposit: null,
        },
      ],
    },
    {
      housingTypeId: '102',
      name: '44B',
      exclusiveArea: 44.87,
      supplyArea: 60.12,
      isDuplex: true,
      maintenanceFee: null,
      basicRentalCondition: null,
      currentSupplyConditions: [],
    },
  ],
  currentAnnouncements: [
    {
      announcementId: '201',
      title: '행복주택 입주자 모집 공고',
      publicationTypeLabel: '원공고',
      applicationStatus: 'APPLYING',
      targets: ['청년'],
      applicationStartAt: '2026-08-20',
      applicationEndAt: '2026-08-27',
      dDay: 0,
    },
  ],
}

function renderPanel(detail: HousingComplexDetailData = BASE_DETAIL) {
  const onClose = vi.fn()
  const onOpenAnnouncement = vi.fn()
  const result = render(
    <HousingComplexDetailPanel
      detail={detail}
      onClose={onClose}
      onOpenAnnouncement={onOpenAnnouncement}
    />,
  )
  const panel = screen.getByRole('complementary', {
    name: `${detail.name} 단지 상세 정보`,
  })

  return { ...result, onClose, onOpenAnnouncement, panel }
}

function detailWith(changes: Partial<HousingComplexDetailData>): HousingComplexDetailData {
  return { ...BASE_DETAIL, ...changes }
}

function amountRows(panel: HTMLElement) {
  return within(within(panel).getByRole('table', { name: '주택형별 임대 조건' })).getAllByRole('row').slice(1)
    .map((row) => [...row.children].map((cell) => cell.textContent))
}

function factValue(panel: HTMLElement, term: string) {
  return within(panel).queryByText(term, { selector: 'dt' })?.nextElementSibling?.textContent ?? null
}

const SUPPLY = { target: '청년', deposit: 50_000_000, monthlyRent: 200_000, convertibleDeposit: null, postedDate: null }
const BASIC = { deposit: 42_000_000, monthlyRent: 185_500, source: 'MYHOME', sourceUrl: 'https://www.myhome.go.kr/rental/101', collectedAt: '2026-10-09T18:30:00Z' }

// 의견 창 대신 넘겨받은 대상을 그대로 보여 주는 자리. 상세가 어떤 대상을 붙였는지 확인한다.
function FeedbackTargetProbe() {
  return <output data-testid="feedback-target">{JSON.stringify((useLocation().state as { feedbackTarget?: unknown } | null)?.feedbackTarget ?? null)}</output>
}

describe('HousingComplexDetailPanel', () => {
  // 올해가 아닌 날짜에는 '작년'이나 '내년'이 붙으므로 오늘을 고정한다.
  beforeEach(() => { vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-12-01T03:00:00Z') }) })
  afterEach(() => { vi.useRealTimers(); act(() => saveBudget(null)) })

  it('글자 버튼은 이 단지의 종류·ID·이름을 붙여 의견 창으로 넘긴다', () => {
    render(<Routes>
      <Route path="/" element={<HousingComplexDetailPanel detail={BASE_DETAIL} onClose={vi.fn()} />} />
      <Route path="/feedback" element={<FeedbackTargetProbe />} />
    </Routes>)
    fireEvent.click(screen.getByRole('link', { name: '정보가 다르면 알려 주세요' }))
    expect(JSON.parse(screen.getByTestId('feedback-target').textContent ?? 'null'))
      .toEqual({ resource: 'COMPLEX', id: 17, name: '서울가람 행복주택' })
  })

  it('유형·기관·모집 상태, 이름, 주소를 머리글에 모은다', () => {
    const { panel } = renderPanel(detailWith({ agencyCode: 'LH', name: '서울역 센트럴자이(만리2구역)' }))
    const header = within(panel.querySelector('header')!)
    expect(header.getByRole('img', { name: 'LH' })).toBeVisible()
    expect(header.getByText('행복주택')).toBeVisible()
    expect(header.getByText('접수중')).toBeVisible()
    expect(header.getByRole('heading', { level: 2 })).toHaveTextContent('서울역 센트럴자이만리2구역')
    expect(header.getByText('서울 중구 세종대로 110')).toBeVisible()
  })

  it('모집 공고, 주택형, 단지 정보 순서로 보인다', () => {
    const { panel } = renderPanel()
    const content = within(panel).getByRole('region', { name: '서울가람 행복주택 단지 상세 내용' })
    const order = ['행복주택 입주자 모집 공고', '주택형', '단지 정보', '정보가 다른가요?'].map((text) => content.textContent!.indexOf(text))
    expect(order.every((position) => position >= 0)).toBe(true)
    expect(order).toEqual([...order].sort((left, right) => left - right))
  })

  it.each([
    [{ applicationStatus: 'APPLYING', dDay: 0 }, '오늘 접수 마감'],
    [{ applicationStatus: 'APPLYING', dDay: 14 }, '8월 27일 접수 마감'],
    [{ applicationStatus: 'BEFORE_APPLICATION', dDay: 3 }, '8월 20일 접수 시작'],
  ])('모집 공고 줄은 접수 시기를 먼저 말하고 누르면 공고를 연다', (changes, headline) => {
    const { onOpenAnnouncement, panel } = renderPanel(detailWith({ currentAnnouncements: [{ ...BASE_DETAIL.currentAnnouncements[0], ...changes }] }))
    fireEvent.click(within(panel).getByRole('button', { name: `${headline}, 행복주택 입주자 모집 공고 공고 보기` }))
    expect(onOpenAnnouncement).toHaveBeenCalledExactlyOnceWith('201')
  })

  it('공고가 여럿이면 줄마다 제 공고를 열고, 아래 단추는 첫 공고를 연다', () => {
    const { onOpenAnnouncement, panel } = renderPanel(detailWith({ currentAnnouncements: [
      BASE_DETAIL.currentAnnouncements[0],
      { ...BASE_DETAIL.currentAnnouncements[0], announcementId: '202', title: '신혼부부 예비입주자 모집 공고', publicationTypeLabel: '정정공고' },
    ] }))
    const second = within(panel).getByRole('button', { name: /신혼부부 예비입주자 모집 공고/ })
    expect(second).toHaveTextContent('정정공고')
    expect(within(panel).getAllByText('정정공고')).toHaveLength(1)
    fireEvent.click(second)
    fireEvent.click(within(panel).getByRole('button', { name: '모집 공고 보기' }))
    expect(onOpenAnnouncement.mock.calls).toEqual([['202'], ['201']])
  })

  it('공고문을 확인하기 전인 공고에만 금액을 확인하고 있다고 알린다', () => {
    const { panel } = renderPanel(detailWith({ currentAnnouncements: [
      { ...BASE_DETAIL.currentAnnouncements[0], supplyConfirmed: false },
      { ...BASE_DETAIL.currentAnnouncements[0], announcementId: '202', title: '확정 공고', supplyConfirmed: true },
    ] }))
    expect(within(panel).getByRole('button', { name: /행복주택 입주자 모집 공고/ })).toHaveTextContent('이번 공고 임대 조건 확인 중')
    expect(within(panel).getByRole('button', { name: /확정 공고/ })).not.toHaveTextContent('확인 중')
  })

  it('모집하지 않는 단지는 공고 자리를 비우지 않고 알림 받기를 남긴다', () => {
    const { panel } = renderPanel(detailWith({ currentAnnouncements: [] }))
    expect(within(panel).queryByRole('region', { name: '모집 공고' })).not.toBeInTheDocument()
    expect(within(panel).queryByRole('button', { name: '모집 공고 보기' })).not.toBeInTheDocument()
    expect(within(panel).getByText('모집 없음')).toBeVisible()
  })

  it('이번에 모집하는 주택형을 먼저 보이고, 이번 공고에 금액이 없는 주택형은 모집에서 빠졌다고 하지 않고 이전 임대 조건으로 따로 묶는다', () => {
    const [first, second] = BASE_DETAIL.housingTypes
    const { panel } = renderPanel(detailWith({ housingTypes: [
      { ...first, currentSupplyConditions: [], basicRentalCondition: BASIC },
      { ...second, currentSupplyConditions: [SUPPLY] },
    ] }))
    expect(amountRows(panel)).toEqual([
      [expect.stringMatching(/^44.87㎡/), '5,000만원', '200,000원'],
      ['이전 임대 조건이번 공고에 임대 조건이 없는 주택형이에요.'],
      [expect.stringMatching(/^36.12㎡/), '4,200만원', '185,500원'],
    ])
    expect(panel).toHaveTextContent('공급 주택형은 이번 공고 기준')
    expect(panel).toHaveTextContent('이전 임대 조건은 마이홈포털, 2026년 10월 10일 기준이에요.')
    expect(within(panel).getByRole('link', { name: /마이홈포털/ })).toHaveAttribute('href', BASIC.sourceUrl)
  })

  it('모집 중이지만 이번 공고의 금액을 하나도 모르면 모든 주택형을 이전 임대 조건으로 보인다', () => {
    const past = BASE_DETAIL.housingTypes.map((type) => ({ ...type, currentSupplyConditions: [], basicRentalCondition: BASIC }))
    const { panel } = renderPanel(detailWith({ housingTypes: past }))
    expect(amountRows(panel)[0]).toEqual(['이전 임대 조건이번 임대 조건은 공고문에서 확인해 주세요.'])
    expect(amountRows(panel)).toHaveLength(1 + past.length)
    expect(panel).toHaveTextContent('이전 임대 조건은 마이홈포털, 2026년 10월 10일 기준이에요.')
  })

  it('모집하지 않는 단지의 금액에는 이전 임대 조건이라고 적지 않는다', () => {
    const past = BASE_DETAIL.housingTypes.map((type) => ({ ...type, currentSupplyConditions: [], basicRentalCondition: BASIC }))
    expect(renderPanel(detailWith({ housingTypes: past, currentAnnouncements: [] })).panel).not.toHaveTextContent('이전 임대 조건')
  })

  it('이번에 모집하는 주택형과 면적이 같은 이전 임대 조건에는 공고가 타입을 나누지 않았을 수 있다고 알린다', () => {
    const [first, second] = BASE_DETAIL.housingTypes
    const { panel } = renderPanel(detailWith({ housingTypes: [
      { ...first, currentSupplyConditions: [SUPPLY] },
      { ...second, exclusiveArea: first.exclusiveArea, currentSupplyConditions: [], basicRentalCondition: BASIC },
    ] }))
    expect(panel).toHaveTextContent('같은 면적의 주택형은 공고문에서 구분되지 않을 수 있어요.')
  })

  it('이전 임대 조건이 많으면 몇 줄만 먼저 보이고 눌러서 모두 본다', () => {
    const [first, second] = BASE_DETAIL.housingTypes
    const { panel } = renderPanel(detailWith({ housingTypes: [
      { ...first, currentSupplyConditions: [SUPPLY] },
      ...Array.from({ length: 9 }, (_, index) => ({ ...second, housingTypeId: `past-${index}`, currentSupplyConditions: [], basicRentalCondition: BASIC })),
    ] }))
    expect(amountRows(panel).filter((cells) => cells.length === 3)).toHaveLength(1 + 5)
    fireEvent.click(within(panel).getByRole('button', { name: '이전 임대 조건 4개 더 보기' }))
    expect(amountRows(panel).filter((cells) => cells.length === 3)).toHaveLength(1 + 9)
    expect(within(panel).queryByRole('button', { name: /더 보기/ })).not.toBeInTheDocument()
  })

  it('공고 두 건이 같은 대상에 같은 금액을 내면 한 번만 보인다', () => {
    const { panel } = renderPanel(detailWith({ housingTypes: [
      { ...BASE_DETAIL.housingTypes[0], currentSupplyConditions: [SUPPLY, { ...SUPPLY }, { ...SUPPLY, target: '다른 대상' }] },
    ] }))
    expect(within(panel).getByRole('list', { name: '대상별 임대 조건', hidden: true }).children).toHaveLength(2)
  })

  it('현재 공급 조건이 있으면 빠진 금액을 평소 금액으로 채우지 않는다', () => {
    const { panel } = renderPanel(detailWith({ housingTypes: [{
      ...BASE_DETAIL.housingTypes[0], basicRentalCondition: BASIC, currentSupplyConditions: [{ ...SUPPLY, deposit: null }],
    }] }))
    expect(amountRows(panel)[0].slice(1)).toEqual(['공고문 확인', '200,000원'])
    expect(panel).not.toHaveTextContent('4,200만원')
    expect(panel).not.toHaveTextContent('마이홈포털')
  })

  it('대상마다 금액이 다르면 가장 낮은 금액임을 알리고 대상별 금액은 짝을 지어 보인다', () => {
    const { panel } = renderPanel(detailWith({ housingTypes: [{ ...BASE_DETAIL.housingTypes[0], currentSupplyConditions: [
      SUPPLY, { ...SUPPLY, target: '대학생', deposit: 40_000_000, monthlyRent: 220_000, convertibleDeposit: 18_000_000 },
    ] }] }))
    expect(amountRows(panel)[0].slice(1)).toEqual(['4,000만원', '200,000원'])
    expect(panel).toHaveTextContent('신청 대상별 최저 금액')
    fireEvent.click(within(panel).getByRole('button', { name: '대상별 임대 조건·주택형 정보 보기' }))
    expect(within(within(panel).getByRole('list', { name: '대상별 임대 조건' })).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      '청년보증금 5,000만원월세 200,000원',
      '대학생보증금 4,000만원월세 220,000원전환 가능 보증금 1,800만원',
    ])
  })

  it('공고가 끝난 뒤 공고문에서 옮긴 금액은 출처를 공고문으로 적는다', () => {
    const { panel } = renderPanel(detailWith({ currentAnnouncements: [], housingTypes: [{
      ...BASE_DETAIL.housingTypes[0], currentSupplyConditions: [],
      basicRentalCondition: { ...BASIC, source: 'ANNOUNCEMENT', sourceUrl: null, collectedAt: '2026-10-20T15:00:00Z' },
    }] }))
    expect(panel).toHaveTextContent('공고문, 2026년 10월 21일 기준이에요. 공고에 따라 달라질 수 있어요.')
  })

  it.each([null, 'javascript:alert(1)'])('출처 주소 %s는 링크로 만들지 않고 잘못된 날짜는 뺀다', (sourceUrl) => {
    const { panel } = renderPanel(detailWith({ housingTypes: [{
      ...BASE_DETAIL.housingTypes[0], currentSupplyConditions: [], basicRentalCondition: { ...BASIC, sourceUrl, collectedAt: 'invalid' },
    }] }))
    expect(panel).toHaveTextContent('마이홈포털 기준이에요.')
    expect(within(panel).queryByRole('link', { name: /마이홈포털/ })).not.toBeInTheDocument()
  })

  it('금액을 하나도 모르면 빈 칸 대신 확인된 임대 조건이 없다고 말한다', () => {
    const { panel } = renderPanel(detailWith({ housingTypes: BASE_DETAIL.housingTypes.map((type) => ({ ...type, currentSupplyConditions: [] })) }))
    expect(within(panel).queryByRole('columnheader', { name: '보증금' })).not.toBeInTheDocument()
    expect(panel).toHaveTextContent('확인된 임대 조건이 없어요.')
  })

  it('매입임대 건물은 이번 공급 호수마다 금액을 보이고, 주택형의 예전 금액은 이전 임대 조건으로 나눈다', () => {
    const lease = (target: string, deposit: number, monthlyRent: number) => ({ supplyTargetId: target, target, deposit, monthlyRent,
      maxConvertedDeposit: null, minConvertedMonthlyRent: null, noDepositMonthlyRent: null })
    const home = (unitNumber: string, exclusiveArea: number, deposit: number) => ({ complexId: '17', buildingDong: '101', unitNumber, unitTypeName: null, exclusiveArea,
      roomCount: null, floorLabel: null, elevatorInstalled: null, genderLimit: null, leases: [lease('1순위', deposit, 100_000), lease('2순위', deposit * 2, 150_000)] })
    const past = { ...BASE_DETAIL.housingTypes[1], basicRentalCondition: BASIC }
    const { panel } = renderPanel(detailWith({ rentalTypeLabel: '매입임대', housingTypes: [past], currentHomes: [{ announcementId: '201', groups: [], homes: [home('201', 19.8, 1_000_000), home('302', 30, 2_000_000)] }] }))

    const homes = within(within(panel).getByRole('table', { name: '호수별 임대 조건' })).getAllByRole('row').slice(1).map((row) => [...row.children].map((cell) => cell.textContent))
    expect(homes).toEqual([['101동 201호19.8㎡ · 6.0평', '100만원', '100,000원'], ['101동 302호30㎡ · 9.1평', '200만원', '100,000원']])
    expect(within(panel).getByRole('table', { name: '주택형별 임대 조건' })).toHaveTextContent('이전 임대 조건이번 공급 호수의 임대 조건과 달라요.')
    expect(within(panel).getByRole('article', { name: '서울가람 행복주택 101동 302호' })).toHaveTextContent('2순위보증금 400만원월세 150,000원')

    // 이번 집과 이전 임대 조건이 함께 있어도 입력하는 줄은 하나고, 값은 두 표에 모두 붙는다.
    act(() => saveBudget({ cash: 2_000_000, loanRate: 6 }))
    expect(within(panel).getAllByRole('button', { name: /월 부담 계산/ })).toHaveLength(1)
    expect(within(panel).getAllByRole('row', { name: /예상 월 부담/ }).map((row) => row.textContent)).toEqual([
      expect.stringContaining('100,000원1순위 기준 · 이자 없음'), expect.stringContaining('100,000원1순위 기준 · 이자 없음'), expect.stringContaining('385,500원')])
  })

  it('공급 호수의 금액이 아직 없으면 월 부담을 계산하는 줄을 이전 임대 조건 위에 둔다', () => {
    const undecided = { complexId: '17', buildingDong: '101', unitNumber: '201', unitTypeName: null, exclusiveArea: 19.8, roomCount: null, floorLabel: null, elevatorInstalled: null, genderLimit: null,
      leases: [{ supplyTargetId: 't', target: '1순위', deposit: null, monthlyRent: null, maxConvertedDeposit: null, minConvertedMonthlyRent: null, noDepositMonthlyRent: null }] }
    const past = { ...BASE_DETAIL.housingTypes[1], basicRentalCondition: BASIC }
    const { panel } = renderPanel(detailWith({ rentalTypeLabel: '매입임대', housingTypes: [past], currentHomes: [{ announcementId: '201', groups: [], homes: [undecided] }] }))
    const bar = within(panel).getByRole('button', { name: /월 부담 계산/ })
    expect(bar.closest('section')).toContainElement(within(panel).getByRole('table', { name: '주택형별 임대 조건' }))
  })

  it('주택군으로 신청하는 건물은 신청 단위와 금액의 기준을 표 앞에 적고, 공고에서 고른 대상의 금액을 이어서 보인다', () => {
    const lease = (target: string, deposit: number) => ({ supplyTargetId: target, target, deposit, monthlyRent: 100_000,
      maxConvertedDeposit: null, minConvertedMonthlyRent: null, noDepositMonthlyRent: null })
    let detail = detailWith({ rentalTypeLabel: '매입임대', housingTypes: [], currentHomes: [{ announcementId: '201', groups: [{ name: '익산시', waitlistCount: 16 }], homes: [{ complexId: '17', buildingDong: null,
      unitNumber: '301', unitTypeName: null, exclusiveArea: 20, roomCount: null, floorLabel: null, elevatorInstalled: null, genderLimit: null, leases: [lease('1순위', 1_000_000), lease('2순위', 2_000_000)] }] }] })
    const shown = (chosenTarget: { announcementId: string, target: string | null } | null) => {
      const { unmount } = render(<HousingComplexDetailPanel detail={detail} onClose={vi.fn()} chosenTarget={chosenTarget} />)
      const table = screen.getByRole('table', { name: '호수별 임대 조건' })
      const text = [table.previousElementSibling!.textContent, within(table).getAllByRole('cell')[0].textContent]
      unmount()
      return text
    }
    const unit = '모집단위 익산시 · 호수별 신청 불가예비입주자 16명 · '
    const lowest = [`${unit}신청 대상별 최저 금액`, '100만원']
    expect(shown(null)).toEqual(lowest)
    expect(shown({ announcementId: '201', target: '2순위' })).toEqual([`${unit}2순위 기준`, '200만원'])
    expect(shown({ announcementId: '999', target: '2순위' })).toEqual(lowest)
    expect(shown({ announcementId: '201', target: '3순위' })).toEqual(lowest)
    detail = { ...detail, currentHomes: detail.currentHomes!.map((current) => ({ ...current, groups: [{ name: '익산시', waitlistCount: null }] })) }
    expect(shown(null)[0]).toContain('모집 규모는 공고문에서 확인')
  })

  it('장기전세는 월세 칸을 두지 않는다', () => {
    const { panel } = renderPanel(detailWith({ rentalTypeLabel: '장기전세' }))
    expect(within(panel).getAllByRole('columnheader').map((header) => header.textContent)).toEqual(['전용면적', '보증금'])
    expect(panel).not.toHaveTextContent('월세 200,000원')
  })

  it.each(['1111-11-11', '9999-12-31'])('빈칸을 채우려고 넣은 준공일 %s은 보이지 않는다', (completionDate) => {
    const { panel } = renderPanel(detailWith({ completionDate }))
    expect(factValue(panel, '준공')).toBeNull()
  })

  it('몇 년 뒤 준공할 단지의 준공 예정은 그대로 보인다', () => {
    const year = new Date().getFullYear() + 5
    const { panel } = renderPanel(detailWith({ completionDate: `${year}-12-31` }))
    expect(factValue(panel, '준공')).toBe(`${year}년 12월`)
  })

  it('아는 단지 정보만 보이고 0과 없음은 값으로 다룬다', () => {
    const { panel } = renderPanel(detailWith({
      buildingTypeLabel: '', corridorTypeLabel: '', heatingTypeLabel: '', completionDate: null,
      hasElevator: false, moveOutCountLastYear: 0, totalHouseholdCount: 100, totalParkingCount: null,
    }))
    expect(['총 세대수', '엘리베이터', '최근 1년 퇴거'].map((term) => factValue(panel, term))).toEqual(['100세대', '없음', '0세대'])
    expect(['준공', '주차', '난방', '구조'].map((term) => factValue(panel, term))).toEqual([null, null, null, null])
  })

  it.each([
    [80, 100, '80대 (세대당 0.8대)'],
    [140, 1, '140대'],
    [80, null, '80대'],
    [0, 998, null],
  ])('주차 %s대, %s세대이면 말이 되는 비율만 붙인다', (totalParkingCount, totalHouseholdCount, expected) => {
    expect(factValue(renderPanel(detailWith({ totalParkingCount, totalHouseholdCount })).panel, '주차')).toBe(expected)
  })

  it('안전한 주소의 사진만 보인다', () => {
    const { panel } = renderPanel()
    expect(within(panel).getByRole('img', { name: '서울가람 행복주택 단지 사진' })).toHaveAttribute('src', 'https://example.com/complex.png')
    expect(panel.innerHTML).not.toContain('javascript:')
  })

  it('회원 단지 알림 클릭은 단지 ID를 저장하고 신청 완료를 안내한다', async () => {
    localStorage.clear()
    const record = vi.fn<NotificationInterestRepository['record']>().mockImplementation(async event => ({ ...event, outcome: 'ACTIVATED', occurredAt: '2026-10-09T00:00:00Z', settingsRevision: 1, currentTarget: { active: true, expiresAt: '2027-04-07T00:00:00Z', noticeVersion: 'notification-2026-10-09-v1', requestedAt: '2026-10-09T00:00:00Z' } }))
    render(
      <NotificationInterestProvider repository={{ record, loadStatus: async () => ({ userId: '1', settingsRevision: 0, targets: [] }) }}>
        <HousingComplexDetailPanel detail={BASE_DETAIL} onClose={vi.fn()} />
      </NotificationInterestProvider>,
    )
    await waitFor(() => expect(screen.getByRole('button', { name: '서울가람 행복주택 알림 받기' })).toBeEnabled())
    fireEvent.click(screen.getByRole('button', { name: '서울가람 행복주택 알림 받기' }))
    expect(record).not.toHaveBeenCalled()
    fireEvent.click(await screen.findByRole('button', { name: '신청하기' }))
    expect(await screen.findByRole('dialog', { name: '알림을 설정했어요' })).toBeVisible()
    expect(record).toHaveBeenCalledWith(expect.objectContaining({
      eventType: 'CONFIRMED', source: 'COMPLEX_DETAIL', targetType: 'COMPLEX', targetId: '17',
    }))
  })

  it('닫기 버튼을 실제 버튼으로 제공한다', () => {
    const { onClose, panel } = renderPanel()
    const closeButton = within(panel).getByRole('button', { name: '단지 상세 닫기' })

    closeButton.focus()
    expect(closeButton).toHaveFocus()
    fireEvent.click(closeButton)
    expect(onClose).toHaveBeenCalledTimes(1)
  })

  it('상세 내부에서 Escape를 누르면 닫는다', () => {
    const { onClose, panel } = renderPanel()

    fireEvent.keyDown(panel, { key: 'Escape' })

    expect(onClose).toHaveBeenCalledTimes(1)
  })

  it('마운트와 단지 ID 교체 때 스크롤 없이 상세 제목으로 focus를 이동한다', () => {
    const focus = vi.spyOn(HTMLHeadingElement.prototype, 'focus')
    const { rerender } = renderPanel()
    const firstHeading = screen.getByRole('heading', { name: BASE_DETAIL.name })

    expect(firstHeading).toHaveFocus()

    const nextDetail = detailWith({
      complexId: '18',
      name: '새로 선택한 국민임대',
    })
    rerender(
      <HousingComplexDetailPanel
        detail={nextDetail}
        onClose={vi.fn()}
      />,
    )

    expect(screen.getByRole('heading', { name: nextDetail.name })).toHaveFocus()
    expect(focus).toHaveBeenCalledTimes(2)
    expect(focus.mock.calls).toEqual([[{ preventScroll: true }], [{ preventScroll: true }]])
    focus.mockRestore()
  })

  describe('평면도', () => {
    const renderWith = (find: FindComplexFloorPlans, detail = BASE_DETAIL) => render(
      <ComplexFloorPlansContext value={createComplexFloorPlanStore(find)}>
        <HousingComplexDetailPanel detail={detail} onClose={vi.fn()} onOpenAnnouncement={vi.fn()} />
      </ComplexFloorPlansContext>,
    )
    const amounts = () => screen.getByRole('table', { name: '주택형별 임대 조건' })

    it('제목 옆에서는 단지의 평면도를, 면적에서는 그 주택형의 평면도를 연다', async () => {
      renderWith(async () => [floorPlan('36A', { housingTypeIds: ['101'] }), floorPlan('44B', { housingTypeIds: ['102'] })])

      fireEvent.click(await screen.findByRole('button', { name: '평면도 보기' }))
      expect(screen.getByRole('dialog', { name: '36A 평면도' })).toHaveAccessibleDescription(/서울가람 행복주택$/)
      fireEvent.click(screen.getByRole('button', { name: '평면도 닫기' }))

      fireEvent.click(within(amounts()).getByRole('button', { name: /44\.87㎡.*평면도/ }))
      expect(screen.getByRole('dialog', { name: '44B 평면도' })).toBeInTheDocument()
    })

    it('어느 평면도인지 확인되지 않은 주택형은 누를 수 없고, 단지의 평면도로만 연다', async () => {
      renderWith(async () => [floorPlan('22평')])

      expect(await screen.findByRole('button', { name: '평면도 보기' })).toBeInTheDocument()
      expect(within(amounts()).queryByRole('button')).toBeNull()
    })

    it('주택형을 모르는 단지에서도 평면도를 연다', async () => {
      renderWith(async () => [floorPlan('26A')], detailWith({ housingTypes: [] }))

      fireEvent.click(await screen.findByRole('button', { name: '평면도 보기' }))

      expect(screen.getByRole('dialog', { name: '26A 평면도' })).toBeInTheDocument()
    })

    it('평면도가 있는지 확인하지 못하면 알리고 다시 확인하게 한다', async () => {
      const find = vi.fn<FindComplexFloorPlans>().mockRejectedValueOnce(new Error('연결 끊김')).mockResolvedValue([floorPlan('36A')])
      renderWith(find)

      expect(await screen.findByText(/평면도 제공 여부를 확인하지 못했어요/)).toBeInTheDocument()
      fireEvent.click(screen.getByRole('button', { name: '다시 확인' }))

      expect(await screen.findByRole('button', { name: '평면도 보기' })).toHaveFocus()
      expect(screen.queryByText(/평면도 제공 여부|평면도 확인 중/)).toBeNull()
    })
  })

  it('관리비는 면적마다 공용관리비를 보이고 출처를 밝힌다', () => {
    const { panel } = renderPanel(detailWith({
      housingTypes: BASE_DETAIL.housingTypes.map((type, index) => ({ ...type, maintenanceFee: [75_100, 94_200][index]! })),
    }))

    const fees = within(panel).getByRole('table', { name: '전용면적별 공용관리비' })
    expect(within(fees).getAllByRole('row').slice(1).map((row) => row.textContent)).toEqual(['36㎡약 75,100원', '44㎡약 94,200원'])
    expect(within(panel).getByText('출처 K-apt')).toBeVisible()
  })

  it('관리비를 모르는 단지에는 관리비를 두지 않는다', () => {
    const { panel } = renderPanel()
    expect(within(panel).queryByRole('heading', { name: '관리비' })).not.toBeInTheDocument()
  })
})

vi.mock('../../privacy/usePrivacy', () => {
  const notices = [{ key: 'NOTIFICATION_NOTICE', version: 'notification-2026-10-09-v1' }]
  return { usePrivacyNotices: () => ({ notices, error: false, retry: vi.fn() }) }
})
