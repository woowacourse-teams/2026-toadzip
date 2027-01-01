import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type {
  AnnouncementListItem,
  RawAnnouncementListItem,
} from '../../housing/publicHousing.ts'
import { toHousingAnnouncementCardData } from './announcementPresentation.ts'

describe('toHousingAnnouncementCardData', () => {
  // 해가 바뀌면 날짜 앞에 '내년', '작년'이 붙으므로 오늘을 고정한다.
  beforeEach(() => { vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-08-28T03:00:00Z') }) })
  afterEach(() => { vi.useRealTimers() })

  it.each([
    ['ETC', '기타 공공임대'],
    ['HAPPY_HOUSING', '행복주택'],
    ['INTEGRATED_PUBLIC_RENTAL', '통합공공임대'],
    ['NATIONAL_RENTAL', '국민임대'],
    ['PERMANENT_RENTAL', '영구임대'],
    ['PUBLIC_RENTAL', '분양전환 공공임대'],
    ['PUBLIC_RENTAL_50Y', '50년 공공임대'],
    ['REDEVELOPMENT_RENTAL', '재개발임대'],
    [null, null],
    ['UNRECOGNIZED', null],
  ])('%s 임대유형의 표시와 누락 정책을 보존한다', (rentalType, expected) => {
    expect(toHousingAnnouncementCardData(announcement({ rentalType })).rentalTypeLabel).toBe(expected)
  })

  it('공고 목록의 확정 표시 필드만 카드 모델로 변환한다', () => {
    const result = toHousingAnnouncementCardData(announcement())

    expect(result).toEqual({
      announcementId: '201',
      title: '행복주택 모집 공고',
      corrected: false,
      agencyCode: 'LH',
      status: { label: '접수중', tone: 'applying', countdown: { visible: 'D-2', accessible: '접수 마감까지 2일' } },
      rentalTypeLabel: '행복주택',
      recruitmentLabel: '모집 0명',
      regionLabel: '서울 중구',
      applicationPeriod: '8월 28일 ~ 30일',
      winnerAnnouncement: null,
      publishedAt: '2026-08-20',
      viewCount: 0,
    })
  })

  it.each([
    ['WAITLIST', 170, '예비입주자 170명'],
    ['NEW', 17, '공급 17세대'],
    ['WAITLIST', null, '예비입주자'],
    ['NEW', null, '신규 모집'],
    ['ETC', null, null],
    ['NEW_CODE', null, null],
  ])('%s 모집의 수가 %s이면 %s로 보인다', (recruitmentType, supplyHouseholdCount, expected) => {
    expect(toHousingAnnouncementCardData(announcement({ title: '행복주택 예비입주자 모집', recruitmentType, supplyHouseholdCount })).recruitmentLabel).toBe(expected)
  })

  it('매입임대는 모집 수를 모르면 신규 모집으로 분류돼도 새 집을 모집한다고 단정하지 않는다', () => {
    expect(toHousingAnnouncementCardData(announcement({ rentalType: 'PURCHASED_RENTAL', recruitmentType: 'NEW', supplyHouseholdCount: null })).recruitmentLabel).toBeNull()
  })

  it.each([
    ['NEW', 17, '예비입주자 17명'],
    ['WAITLIST', 0, '공급 17세대'],
    ['NEW', 13, '공급 4세대 · 예비입주자 13명'],
    ['NEW', null, '공급 17세대'],
  ])('원천이 %s로 나눠도 17명 가운데 공급표로 확인한 예비입주자가 %s명이면 %s로 보인다', (recruitmentType, waitlistCount, expected) => {
    expect(toHousingAnnouncementCardData(announcement({ title: '입주자 모집', recruitmentType, waitlistCount, supplyHouseholdCount: 17 })).recruitmentLabel).toBe(expected)
  })

  it('원천이 예비입주자 모집이라 해도 공고 이름이 예비라고 하지 않으면 대기 순번이라고 단정하지 않는다', () => {
    const labelOf = (supplyHouseholdCount: number | null) => toHousingAnnouncementCardData(
      announcement({ title: '국민(매입)임대주택 입주자 모집 공고', recruitmentType: 'WAITLIST', supplyHouseholdCount })).recruitmentLabel
    expect(labelOf(27)).toBe('모집 27명')
    expect(labelOf(null)).toBeNull()
  })

  it('이름 앞뒤의 표기를 떼고 정정공고는 표지로 알린다', () => {
    const result = toHousingAnnouncementCardData(announcement({ title: '[정정공고]익산한스빌 예비입주자 모집(2026.12.09)' }))
    expect(result).toMatchObject({ title: '익산한스빌 예비입주자 모집', corrected: true })
  })

  it('지역과 임대유형을 모르면 비우고 이름이 없을 때만 공고문 확인으로 알린다', () => {
    expect(toHousingAnnouncementCardData(announcement({ regionNames: [], rentalType: null, title: ' ' })))
      .toMatchObject({ regionLabel: null, rentalTypeLabel: null, title: '공고문 확인' })
  })

  it.each([
    ['2026-08-28', '2026-08-30', '8월 28일 ~ 30일'],
    ['2026-08-29', '2026-08-29', '8월 29일 하루'],
    ['2026-08-29T10:00:00', '2026-08-29T16:00:00', '8월 29일 하루 · 오전 10시 ~ 오후 4시'],
    [null, '2026-08-30', '8월 30일까지'],
    ['2026-08-28', null, '8월 28일부터'],
    ['2027-01-05', '2027-01-08', '내년 1월 5일 ~ 8일'],
    [null, null, null],
  ])('접수가 %s에 시작해 %s에 끝나면 접수 기간을 %s로 적는다', (applicationStartAt, applicationEndAt, expected) => {
    expect(toHousingAnnouncementCardData(announcement({ applicationStartAt, applicationEndAt })).applicationPeriod).toBe(expected)
  })

  it.each([
    ['APPLYING', 2, { label: '접수중', tone: 'applying', countdown: 'D-2' }],
    ['BEFORE_APPLICATION', 5, { label: '공고중', tone: 'upcoming', countdown: 'D-5' }],
    ['CLOSED', -3, { label: '접수 마감', tone: 'closed', countdown: undefined }],
    ['CANCELLED', null, undefined],
  ])('%s 공고의 배지에는 상태와 남은 날을 함께 담는다', (applicationStatus, dDay, expected) => {
    const status = toHousingAnnouncementCardData(announcement({ applicationStatus, dDay })).status
    expect(status ? { ...status, countdown: status.countdown?.visible } : undefined).toEqual(expected)
  })

  it('당첨 발표일은 접수가 끝난 공고에만 보인다', () => {
    const winnerAnnouncementAt = '2027-02-24'
    expect(toHousingAnnouncementCardData(announcement({ applicationStatus: 'CLOSED', winnerAnnouncementAt })).winnerAnnouncement).toBe('내년 2월 24일')
    expect(toHousingAnnouncementCardData(announcement({ applicationStatus: 'APPLYING', winnerAnnouncementAt })).winnerAnnouncement).toBeNull()
  })
})

describe('toHousingAnnouncementCardData의 달력 일정', () => {
  // 해가 바뀌면 날짜 앞에 '내년', '작년'이 붙으므로 오늘을 고정한다.
  beforeEach(() => { vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-08-28T03:00:00Z') }) })
  afterEach(() => { vi.useRealTimers() })

  const schedules = (...events: Parameters<typeof toHousingAnnouncementCardData>[1] & object) => toHousingAnnouncementCardData(announcement(), events).schedules

  it('목록에서는 일정을 두지 않고, 달력에서는 고른 날짜의 일정을 이름과 기간으로 적는다', () => {
    expect(toHousingAnnouncementCardData(announcement()).schedules).toBeUndefined()
    expect(schedules(
      { kind: 'APPLICATION', name: '접수', startAt: '2026-08-28T10:00:00', endAt: '2026-08-30T17:00:00' },
      { kind: 'WINNER_ANNOUNCEMENT', name: '예비입주자 발표', startAt: '2027-04-30T14:00:00', endAt: '2027-04-30T14:00:00' },
    )).toEqual([
      { name: '접수 기간', period: '8월 28일 오전 10시 ~ 30일 오후 5시' },
      { name: '예비입주자 발표', period: expect.stringMatching(/4월 30일 오후 2시$/) },
    ])
  })

  it('하루만 받는 접수는 그날 하루라고 밝힌다', () => {
    expect(schedules({ kind: 'APPLICATION', name: '봉동 접수', startAt: '2026-08-29T00:00:00', endAt: '2026-08-29T00:00:00' }))
      .toEqual([{ name: '봉동 접수', period: '8월 29일 하루' }])
  })
})

function announcement(
  changes: Partial<AnnouncementListItem> = {},
): AnnouncementListItem {
  const raw = {} as RawAnnouncementListItem
  return {
    actualCompetitionRate: null,
    agency: { code: 'LH', name: '한국토지주택공사' },
    announcementId: '201',
    applicationEndAt: '2026-08-30',
    applicationStartAt: '2026-08-28',
    applicationStatus: 'APPLYING',
    calendarEvents: [],
    dDay: 2,
    predictedCompetitionRate: null,
    publicationType: 'ORIGINAL',
    publishedAt: '2026-08-20',
    raw,
    recruitmentType: 'WAITLIST',
    regionNames: ['서울특별시 중구'],
    rentalType: 'HAPPY_HOUSING',
    supplyComplexCount: 1,
    supplyHouseholdCount: 0,
    thumbnailImageUrl: null,
    supplyConfirmed: true,
    title: '행복주택 모집 공고',
    viewCount: 0,
    ...changes,
  }
}
