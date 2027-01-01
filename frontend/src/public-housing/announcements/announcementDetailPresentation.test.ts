import { describe, expect, it } from 'vitest'
import type {
  AnnouncementDetail,
  RawAnnouncementDetail,
} from '../../housing/publicHousing.ts'
import {
  groupAnnouncementSupplyRows,
  toHousingAnnouncementDetailData,
} from './announcementDetailPresentation.ts'

describe('toHousingAnnouncementDetailData', () => {
  it.each([
    ['ETC', '기타 공공임대'],
    ['HAPPY_HOUSING', '행복주택'],
    ['INTEGRATED_PUBLIC_RENTAL', '통합공공임대'],
    ['NATIONAL_RENTAL', '국민임대'],
    ['PERMANENT_RENTAL', '영구임대'],
    ['PUBLIC_RENTAL_50Y', '50년 공공임대'],
    ['REDEVELOPMENT_RENTAL', '재개발임대'],
    [null, '공고문 확인'],
    ['UNRECOGNIZED', '공고문 확인'],
  ])('%s 임대유형의 표시와 누락 정책을 보존한다', (rentalType, expected) => {
    expect(toHousingAnnouncementDetailData(announcementDetail({ rentalType })).rentalTypeLabel).toBe(expected)
  })

  it('예비입주자 모집으로 분류된 공고도 바로 계약하는 집이 있으면 예비입주자만 모집한다고 하지 않는다', () => {
    const row = announcementDetail().supplyRows[0]!
    const withCounts = (supplyHouseholdCount: number, waitlistCount: number) => toHousingAnnouncementDetailData(announcementDetail({
      recruitmentType: 'WAITLIST', supplyRows: [{ ...row, targets: [{ ...row.targets[0]!, supplyHouseholdCount, waitlistCount }] }],
    }))
    expect(withCounts(30, 30)).toMatchObject({ waitlistOnly: true })
    expect(withCounts(16, 30)).toMatchObject({ waitlistOnly: false })
  })

  it('신규 모집으로 분류된 공고도 모집 수 없이 여러 대상이 함께 쓰는 예비입주자 수만 있으면 예비입주자 모집이다', () => {
    const row = announcementDetail().supplyRows[0]!
    const waitlistOnly = (sharedSupplyHouseholdCount: { count: number, targets: string[] } | null, sharedWaitlistCount: { count: number, targets: string[] } | null) =>
      toHousingAnnouncementDetailData(announcementDetail({ recruitmentType: 'NEW', supplyRows: [{ ...row, totalSupplyHouseholdCount: null, targets: ['1순위', '2순위'].map((target) => ({
        ...row.targets[0]!, target, supplyHouseholdCount: null, waitlistCount: null, sharedSupplyHouseholdCount, sharedWaitlistCount })) }] })).waitlistOnly
    const shared = { count: 69, targets: ['1순위', '2순위'] }
    expect(waitlistOnly(null, shared)).toBe(true)
    expect(waitlistOnly(shared, shared)).toBe(false)
    expect(waitlistOnly(null, null)).toBe(false)
  })

  it.each([[19, false], [15, false], [null, true]])('신규 모집 공고의 여러 대상이 예비입주자 15명을 함께 쓰고 주택형 전체가 %s이면 예비입주자만 모집하는지: %s', (total, expected) => {
    const row = announcementDetail().supplyRows[0]!
    const sharedWaitlistCount = { count: 15, targets: ['가군', '나군'] }
    const result = toHousingAnnouncementDetailData(announcementDetail({ recruitmentType: 'NEW', supplyHouseholdCount: total, supplyRows: [{ ...row, totalSupplyHouseholdCount: total,
      targets: ['가군', '나군'].map((target) => ({ ...row.targets[0]!, target, supplyHouseholdCount: null, waitlistCount: null, sharedWaitlistCount })) }] }))
    expect(result.waitlistOnly).toBe(expected)
  })

  it('공고 상세 DTO의 코드와 중첩 데이터를 시안 B 표시 모델로 변환한다', () => {
    const result = toHousingAnnouncementDetailData(announcementDetail())

    expect(result).toMatchObject({
      agencyCode: 'LH',
      agencyName: '한국토지주택공사',
      applicationStatusLabel: '접수중',
      publicationTypeLabel: '정정공고',
      rentalTypeLabel: '행복주택',
    })
    expect(result.schedules[0]).toMatchObject({
      type: 'DOCUMENT_SUBMISSION',
      typeLabel: '서류 제출',
    })
    expect(result.receptionPlaces[0]?.methodLabel).toBe('인터넷')
    expect(result.attachments[0]?.fileTypeLabel).toBe('공고문')
    expect(result).not.toHaveProperty('competition')
    expect(result).not.toHaveProperty('predictedCompetitionRate')
  })

  it('알 수 없는 코드와 null은 공고문 확인으로 바꾼다', () => {
    const source = announcementDetail()
    const result = toHousingAnnouncementDetailData(announcementDetail({
      applicationStatus: null,
      publicationType: 'NEW_CODE',
      recruitmentType: null,
      rentalType: 'NEW_CODE',
      schedules: [{ ...source.schedules[0]!, type: null }],
      attachments: [{ ...source.attachments[0]!, fileType: null }],
      receptionPlaces: [{ ...source.receptionPlaces[0]!, method: null }],
      supplyRows: [{ ...source.supplyRows[0]!, supplyType: null }],
    }))

    expect(result).toMatchObject({
      applicationStatusLabel: '공고문 확인',
      publicationTypeLabel: '공고문 확인',
      rentalTypeLabel: '공고문 확인',
    })
    expect(result.schedules[0]?.typeLabel).toBe('공고문 확인')
    expect(result.attachments[0]?.fileTypeLabel).toBe('공고문 확인')
    expect(result.receptionPlaces[0]?.methodLabel).toBe('공고문 확인')
  })
})

describe('groupAnnouncementSupplyRows', () => {
  it('A/B가 공유하는 모집170은 각 행에 나눠 적지 않고 미확정을 유지한다', () => {
    const source = announcementDetail()
    const original = source.supplyRows[0]!
    const detail = announcementDetail({ supplyRows: ['26A', '26B'].map((name, index) => ({
      ...original, supplyRowId: String(index + 1), sourceHousingTypeName: name,
      totalSupplyHouseholdCount: null, sharedRecruitment: { id: 7, householdCount: 170 },
    })) })
    const data = toHousingAnnouncementDetailData(detail)
    const groups = groupAnnouncementSupplyRows(data.supplyRows)
    expect(groups).toHaveLength(1)
    expect(data.supplyRows.map(row => row.totalSupplyHouseholdCount)).toEqual([null, null])
    expect(data.supplyRows.map(row => row.sourceHousingTypeName)).toEqual(['26A', '26B'])
  })
  it('같은 단지의 행을 하나로 묶는다', () => {
    const data = toHousingAnnouncementDetailData(announcementDetail())
    const secondRow = {
      ...data.supplyRows[0]!,
      supplyRowId: '402',
      totalSupplyHouseholdCount: 0,
    }

    const groups = groupAnnouncementSupplyRows([data.supplyRows[0]!, secondRow])

    expect(groups).toHaveLength(1)
    expect(groups[0]).toMatchObject({
      complexId: '101',
      name: '새솔마을',
    })
    expect(groups[0]?.rows).toHaveLength(2)
  })

  it('관리자가 보정한 공급행도 단지명은 연결된 단지 이름으로 보여 준다', () => {
    const data = toHousingAnnouncementDetailData(announcementDetail())
    const row = { ...data.supplyRows[0]!, corrected: true, sourceComplexName: '공고 표기 새솔' }

    expect(groupAnnouncementSupplyRows([row])[0]?.name).toBe('새솔마을')
  })
})

function announcementDetail(
  changes: Partial<AnnouncementDetail> = {},
): AnnouncementDetail {
  return {
    agency: { code: 'LH', name: '한국토지주택공사' },
    announcementId: '201',
    applicationEndAt: '2026-08-30',
    applicationStartAt: '2026-08-28',
    applicationStatus: 'APPLYING',
    attachments: [{
      attachmentId: '601',
      fileName: '공고문.pdf',
      fileType: 'ANNOUNCEMENT',
      fileUrl: 'https://example.com/notice.pdf',
    }],
    competition: { actualRate: 2.4, predictedRate: 3.1 },
    supplyConfirmed: true,
    correctionOrCancellationReason: '접수 일정 정정',
    dDay: 2,
    documentLinkUrl: 'https://example.com/notice',
    publicationType: 'CORRECTION',
    publishedAt: '2026-08-20',
    raw: {} as RawAnnouncementDetail,
    receptionPlaces: [{
      address: null,
      method: 'ONLINE',
      name: 'LH청약플러스',
      phoneNumber: null,
      url: 'https://example.com/apply',
    }],
    recruitmentType: 'WAITLIST',
    regionNames: ['경기 성남시'],
    rentalType: 'HAPPY_HOUSING',
    schedules: [{
      endAt: '2026-09-02T18:00:00',
      name: null,
      scheduleId: '501',
      startAt: '2026-09-01T09:00:00',
      type: 'DOCUMENT_SUBMISSION',
    }],
    supplyComplexCount: 1,
    supplyHouseholdCount: 12,
    supplyRows: [{
      complex: {
        address: '경기 성남시 수정구',
        complexId: '101',
        name: '새솔마을',
        overviewImageUrl: null,
        totalHouseholdCount: 100,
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
      supplyType: 'NEW',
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
    }],
    targets: ['청년'],
    title: '성남 행복주택 예비입주자 모집',
    viewCount: 0,
    winnerAnnouncementAt: '2026-09-10',
    ...changes,
  }
}
