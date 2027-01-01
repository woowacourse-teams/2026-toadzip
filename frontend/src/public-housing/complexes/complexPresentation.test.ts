import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { toComplexDetail, toComplexPage } from '../../housing/publicHousingMapper.ts'
import { MINIMAL_PUBLIC_HOUSING_SNAPSHOT } from '../../test/minimalPublicHousingSnapshot.ts'
import { currentRecruitment, areaRangeLabel, recentComplexCardData, recentSnapshot, showsPastAmounts, toHousingComplexCardData } from './complexPresentation.ts'

const TODAY = new Date(2026, 11, 23)

beforeEach(() => { vi.useFakeTimers({ toFake: ['Date'], now: TODAY }) })
afterEach(() => { vi.useRealTimers() })

describe('단지 목록 표시 변환', () => {
  const complex = {
    ...toComplexPage({ items: [MINIMAL_PUBLIC_HOUSING_SNAPSHOT.complexListItems[0]], hasNext: false, nextCursor: null }).items[0]!,
    rentalType: 'HAPPY_HOUSING', exclusiveAreaMin: 36.12, exclusiveAreaMax: 44.87,
    depositMin: 10_000_000, depositMax: 20_000_000, monthlyRentMin: 100_000, monthlyRentMax: 200_000,
  }
  const announcement = { announcementId: '201', publicationType: null, applicationStatus: 'APPLYING', applicationEndAt: '2027-01-08', dDay: 16 }

  it('유형 옆에 로고가 없는 기관만 이름을 적고 면적은 따로 둔다', () => {
    expect(toHousingComplexCardData({ ...complex, agency: { code: 'ETC', name: '하남도시공사' } }, TODAY)).toMatchObject({ context: '행복주택 · 하남도시공사', area: '36~44㎡(11~14평)' })
    expect(toHousingComplexCardData(complex, TODAY).context).toBe('행복주택')
    expect(toHousingComplexCardData({ ...complex, rentalType: 'UNRECOGNIZED', agency: null }, TODAY)).toMatchObject({ context: '', area: '36~44㎡(11~14평)' })
  })

  it('여러 구를 함께 보는 목록에는 구 이름을, 구 하나만 보는 목록에는 동 이름을 앞에 붙인다', () => {
    const seocho = { ...complex, regionName: '서울특별시 서초구', neighborhoodName: '반포동' }
    expect(toHousingComplexCardData(seocho, TODAY, '서울특별시').context).toBe('서초구 · 행복주택')
    expect(toHousingComplexCardData(seocho, TODAY, '서울특별시 서초구').context).toBe('반포동 · 행복주택')
    expect(toHousingComplexCardData(seocho, TODAY, '서울특별시 서초구 반포동').context).toBe('행복주택')
    expect(toHousingComplexCardData({ ...seocho, neighborhoodName: null }, TODAY, '서울특별시 서초구').context)
      .toBe('행복주택')
  })

  it('장기전세는 월세를 모름이 아니라 없는 항목으로 다룬다', () => {
    expect(toHousingComplexCardData({ ...complex, rentalType: 'LONG_TERM_JEONSE' }, TODAY))
      .toMatchObject({ depositMin: 10_000_000, monthlyRentMin: null, monthlyRentMax: null })
  })

  it.each([
    ['접수중이면 마감일을', { applicationStatus: 'APPLYING' }, { label: '접수중', schedule: '내년 1월 8일 접수 마감', urgent: false }],
    ['오늘 끝나면 급한 날짜로', { applicationStatus: 'APPLYING', dDay: 0 }, { label: '접수중', schedule: '오늘 접수 마감', urgent: true }],
    ['접수 전이면 남은 날수로 시작일을', { applicationStatus: 'BEFORE_APPLICATION', dDay: 10 }, { label: '공고중', schedule: '내년 1월 2일 접수 시작', urgent: false }],
    ['접수 전인데 날수를 모르면 날짜 없이', { applicationStatus: 'BEFORE_APPLICATION', dDay: null }, { label: '공고중', schedule: null, urgent: false }],
  ])('%s 보인다', (_, changes, expected) => {
    expect(toHousingComplexCardData({ ...complex, representativeAnnouncement: { ...announcement, ...changes } }, TODAY).recruitment)
      .toMatchObject(expected)
  })

  it.each(['CLOSED', 'CANCELLED', null])('모집하지 않는 공고(%s)는 상태를 만들지 않는다', (applicationStatus) => {
    expect(toHousingComplexCardData({ ...complex, representativeAnnouncement: { ...announcement, applicationStatus } }, TODAY).recruitment).toBeNull()
  })
})

it.each([
  [38.2, 53.9, '38~53㎡(12~16평)'],
  [59.98, 59.98, '59㎡(18평)'],
  [null, 44.87, '44㎡(14평)'],
  [null, Number.NaN, null],
])('면적 %s~%s를 %s로 줄인다', (minimum, maximum, expected) => {
  expect(areaRangeLabel(minimum, maximum)).toBe(expected)
})

describe('currentRecruitment', () => {
  const base = toComplexDetail(MINIMAL_PUBLIC_HOUSING_SNAPSHOT.complexDetails[0]).currentAnnouncements[0]
  const upcoming = (applicationStartAt: string, dDay: number) => ({ ...base, applicationStatus: 'BEFORE_APPLICATION', applicationStartAt, dDay })

  it('접수중을 먼저, 그다음 날짜가 가까운 공고의 상태와 날짜를 고른다', () => {
    const later = upcoming('2027-01-14', 21)
    const sooner = upcoming('2027-01-04', 11)
    expect(currentRecruitment([later, sooner])).toMatchObject({ label: '공고중', schedule: '내년 1월 4일 접수 시작', countdown: { visible: 'D-11' } })
    expect(currentRecruitment([sooner, { ...base, applicationStatus: 'APPLYING', applicationEndAt: '2027-02-01', dDay: 39 }]))
      .toMatchObject({ label: '접수중', schedule: '내년 2월 1일 접수 마감' })
  })

  it('모집하지 않으면 null이다', () => {
    expect(currentRecruitment([{ ...base, applicationStatus: 'CLOSED' }])).toBeNull()
    expect(currentRecruitment([])).toBeNull()
  })
})

describe('showsPastAmounts', () => {
  const base = toComplexDetail(MINIMAL_PUBLIC_HOUSING_SNAPSHOT.complexDetails[0])
  const unknown = base.housingTypes.map((type) => ({ ...type, currentSupplyConditions: [] }))

  it('모집 중인데 이번 공고의 금액이 하나도 없을 때만 이전 임대 조건이다', () => {
    expect(showsPastAmounts({ ...base, housingTypes: unknown })).toBe(true)
    expect(showsPastAmounts(base)).toBe(false)
    expect(showsPastAmounts({ housingTypes: unknown, currentAnnouncements: [] })).toBe(false)
  })
})

describe('최근 본 단지', () => {
  const detail = toComplexDetail(MINIMAL_PUBLIC_HOUSING_SNAPSHOT.complexDetails[0])
  const seen = {
    ...detail,
    depositMin: 10_000_000, depositMax: 20_000_000, monthlyRentMin: 100_000, monthlyRentMax: 200_000,
    housingTypes: [44.87, null, 36.12].map((exclusiveArea) => ({ ...detail.housingTypes[0], exclusiveArea })),
    currentAnnouncements: [
      { ...detail.currentAnnouncements[0], applicationStatus: 'BEFORE_APPLICATION', applicationStartAt: '2027-02-01', applicationEndAt: '2027-02-05' },
      { ...detail.currentAnnouncements[0], applicationStatus: 'APPLYING', applicationStartAt: '2026-12-20', applicationEndAt: '2026-12-24' },
    ],
  }
  const recent = { complexId: '17', name: '서울가람 행복주택', address: '서울특별시 중구 세종대로 110', rentalType: 'HAPPY_HOUSING', snapshot: recentSnapshot(seen) }

  it('본 때의 금액·면적과 접수 중인 공고의 기간을 남긴다', () => {
    expect(recent.snapshot).toEqual({
      depositMin: 10_000_000, depositMax: 20_000_000, monthlyRentMin: 100_000, monthlyRentMax: 200_000,
      exclusiveAreaMin: 36.12, exclusiveAreaMax: 44.87, applicationStartAt: '2026-12-20', applicationEndAt: '2026-12-24', pastAmounts: false,
    })
  })

  it.each([
    [new Date(2026, 11, 19), { label: '공고중', schedule: '내일 접수 시작' }],
    [new Date(2026, 11, 23), { label: '접수중', schedule: '내일 접수 마감', urgent: true }],
    [new Date(2026, 11, 24), { label: null, schedule: '오늘 접수 마감', urgent: true }],
  ])('다시 보는 날(%s)에 맞춰 모집 상태를 계산한다', (now, expected) => {
    expect(recentComplexCardData(recent, now).recruitment).toMatchObject(expected)
  })

  it('지난 모집은 보이지 않고 지역·유형·면적은 그대로 둔다', () => {
    expect(recentComplexCardData(recent, new Date(2026, 11, 25))).toMatchObject({
      recruitment: null, context: '서울 중구 · 행복주택', area: '36~44㎡(11~14평)', depositMin: 10_000_000,
    })
  })

  it('금액을 남기기 전에 본 단지는 아는 것만 보인다', () => {
    expect(recentComplexCardData({ complexId: '17', name: '가람', address: null }, TODAY))
      .toEqual({ complexId: '17', name: '가람', agencyCode: null, context: '', area: null, depositMin: null, depositMax: null, monthlyRentMin: null, monthlyRentMax: null, pastAmounts: false, recruitment: null })
  })
})
