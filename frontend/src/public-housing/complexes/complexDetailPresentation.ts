import { rentalTypeLabel } from '../../housing/rentalTypeLabel.ts'
import type { HousingComplexDetailData } from './HousingComplexDetailPanel.tsx'
import type { ComplexDetail } from '../../housing/publicHousing.ts'

/** 금액을 가져온 날짜(한국 시간). 예: '2026년 9월 30일' */
export function formatRentalConditionDate(value: string | null): string | null {
  if (value === null) return null
  const date = new Date(value)
  if (!Number.isFinite(date.getTime())) return null
  return new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', dateStyle: 'long' }).format(date)
}

/** 단지에 지금 모집이 있는지. 접수 중인 공고가 하나라도 있으면 접수중으로 본다. */
export function complexRecruitment(announcements: readonly { readonly applicationStatus: string | null }[]) {
  if (announcements.some(({ applicationStatus }) => applicationStatus === 'APPLYING')) return { label: '접수중', tone: 'applying' } as const
  if (announcements.some(({ applicationStatus }) => applicationStatus === 'BEFORE_APPLICATION')) return { label: '공고중', tone: 'upcoming' } as const
  return { label: '모집 없음', tone: 'closed' } as const
}

export function toHousingComplexDetailData(
  detail: ComplexDetail,
): HousingComplexDetailData {
  return {
    agencyCode: detail.agency?.code ?? null,
    agencyName: detail.agency?.name ?? '',
    buildingTypeLabel: buildingTypeLabel(detail.buildingType),
    completionDate: detail.completionDate,
    complexId: detail.complexId,
    corridorTypeLabel: corridorTypeLabel(detail.corridorType),
    currentAnnouncements: detail.currentAnnouncements.map((announcement) => ({
      ...announcement,
      publicationTypeLabel: publicationTypeLabel(announcement.publicationType),
    })),
    currentHomes: detail.currentHomes ?? [],
    hasElevator: detail.hasElevator,
    heatingTypeLabel: heatingTypeLabel(detail.heatingType),
    housingTypes: detail.housingTypes,
    images: detail.images,
    maintenance: detail.maintenance,
    moveOutCountLastYear: detail.moveOutCountLastYear,
    name: detail.name ?? '',
    regionName: detail.address?.regionName ?? '',
    rentalTypeLabel: rentalTypeLabel(detail.rentalType) ?? '',
    roadAddress: detail.address?.roadAddress ?? '',
    totalHouseholdCount: detail.totalHouseholdCount,
    totalParkingCount: detail.totalParkingCount,
  }
}

function buildingTypeLabel(value: string | null) {
  return codeLabel(value, {
    APARTMENT: '아파트',
    ETC: '기타',
    OFFICETEL: '오피스텔',
  }, '')
}

function heatingTypeLabel(value: string | null) {
  return codeLabel(value, {
    CENTRAL: '중앙난방',
    DISTRICT: '지역난방',
    ETC: '기타',
    INDIVIDUAL: '개별난방',
  }, '')
}

function corridorTypeLabel(value: string | null) {
  return codeLabel(value, {
    CORRIDOR: '복도식',
    MIXED: '혼합식',
    STAIR: '계단식',
    UNKNOWN: '',
  }, '')
}

function publicationTypeLabel(value: string | null) {
  return codeLabel(value, {
    CORRECTION: '정정공고',
    ORIGINAL: '원공고',
  }, '')
}

function codeLabel(
  value: string | null,
  labels: Readonly<Record<string, string>>,
  fallback: string,
) {
  if (value === null) {
    return fallback
  }
  return labels[value] ?? fallback
}
