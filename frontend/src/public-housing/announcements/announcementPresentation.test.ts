import { describe, expect, it } from 'vitest'
import type {
  AnnouncementListItem,
  RawAnnouncementListItem,
} from '../../housing/publicHousing.ts'
import { toHousingAnnouncementCardData } from './announcementPresentation.ts'

describe('toHousingAnnouncementCardData', () => {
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
      agencyLabel: 'LH',
      announcementId: '201',
      publishedAt: '2026-08-20',
      applicationEndAt: '2026-08-30',
      applicationStartAt: '2026-08-28',
      applicationStatus: 'APPLYING',
      dDay: 2,
      recruitmentTypeLabel: '예비',
      regionNames: ['서울특별시 중구'],
      rentalTypeLabel: '행복주택',
      supplyHouseholdCount: 0,
      supplyConfirmed: true,
      title: '행복주택 모집 공고',
      viewCount: 0,
    })
    expect(result).not.toHaveProperty('supplyComplexCount')
    expect(result).not.toHaveProperty('predictedCompetitionRate')
  })

  it.each([
    ['NEW', '신규'],
    ['WAITLIST', '예비'],
    ['ETC', '기타 모집'],
  ])('%s 모집유형을 카드용 짧은 라벨로 변환한다', (recruitmentType, label) => {
    const result = toHousingAnnouncementCardData(announcement({ recruitmentType }))

    expect(result.recruitmentTypeLabel).toBe(label)
  })

  it('알 수 없는 코드와 null은 raw code 대신 null로 전달한다', () => {
    const result = toHousingAnnouncementCardData(announcement({
      agency: null,
      recruitmentType: 'NEW_CODE',
      rentalType: null,
    }))

    expect(result).toMatchObject({
      agencyLabel: null,
      recruitmentTypeLabel: null,
      rentalTypeLabel: null,
    })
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
