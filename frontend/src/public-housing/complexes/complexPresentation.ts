import type { HousingComplexCardData } from './HousingComplexCard.tsx'
import type { ComplexDetail, ComplexListItem } from '../../housing/publicHousing.ts'
import { MISSING_DATA_LABEL } from '../../housing/missingData.ts'
import { applicationNotice, daysUntil, isoDate } from '../../housing/applicationNotice.ts'
import { agencyLabelBesideLogo } from '../../housing/agencyLabel.ts'
import { hasMonthlyRent, rentalTypeLabel } from '../../housing/rentalTypeLabel.ts'
import { shortRegionName } from '../../housing/regionLabel.ts'
import type { RecentComplex, RecentComplexSnapshot } from '../navigation/recentComplexes.ts'

type Recruitment = HousingComplexCardData['recruitment']
type RecruitingAnnouncement = Pick<ComplexDetail['currentAnnouncements'][number], 'applicationStatus' | 'applicationStartAt' | 'applicationEndAt' | 'dDay'>

/** listRegion은 목록이 보이는 지역 이름이다. '서울특별시' 목록이면 단지마다 '서초구'를, '서울특별시 서초구' 목록이면 '반포동'을 덧붙인다. */
export function toHousingComplexCardData(complex: ComplexListItem, now = new Date(), listRegion?: string, pastAmounts = false): HousingComplexCardData {
  return {
    complexId: complex.complexId,
    name: complex.name ?? MISSING_DATA_LABEL,
    agencyCode: complex.agency?.code ?? null,
    context: [
      placeWithin(complex, listRegion),
      rentalTypeLabel(complex.rentalType),
      agencyLabelBesideLogo(complex.agency?.code, complex.agency?.name),
    ].filter(Boolean).join(' · '),
    area: areaRangeLabel(complex.exclusiveAreaMin, complex.exclusiveAreaMax),
    pastAmounts,
    depositMin: complex.depositMin,
    depositMax: complex.depositMax,
    ...(hasMonthlyRent(rentalTypeLabel(complex.rentalType))
      ? { monthlyRentMin: complex.monthlyRentMin, monthlyRentMax: complex.monthlyRentMax } : { monthlyRentMin: null, monthlyRentMax: null }),
    recruitment: recruitmentSummary(complex.representativeAnnouncement, now),
  }
}

function placeWithin({ regionName, neighborhoodName }: ComplexListItem, listRegion?: string) {
  if (!listRegion || !regionName) return null
  if (regionName === listRegion) return neighborhoodName
  return regionName.startsWith(`${listRegion} `) ? regionName.slice(listRegion.length).trim() : null
}

/** 38.2㎡와 53.9㎡ → '38~53㎡(12~16평)' */
export function areaRangeLabel(minimum: number | null, maximum: number | null) {
  const known = [minimum, maximum].filter((value): value is number => value !== null && Number.isFinite(value) && value >= 0)
  if (known.length === 0) return null
  const range = (values: readonly number[]) => [...new Set(values)].join('~')
  // 주택형 이름처럼 ㎡는 아래로 버리고(59.98㎡ → 59㎡), 평은 가까운 수로 맞춘다.
  return `${range(known.map(Math.floor))}㎡(${range(known.map((value) => Math.round(value * 0.3025)))}평)`
}

/** 최근 본 단지 목록에 금액과 모집 기간을 보이려고 볼 때 함께 남기는 값 */
export function recentSnapshot(detail: ComplexDetail): RecentComplexSnapshot {
  // 집을 모집하는 동안에는 목록·지도처럼 그 집들의 면적만 보인다.
  const homes = (detail.currentHomes ?? []).flatMap((current) => current.homes)
  const areas = (homes.length > 0 ? homes : detail.housingTypes).map(({ exclusiveArea }) => exclusiveArea).filter((area): area is number => area !== null)
  const announcement = detail.currentAnnouncements.find(({ applicationStatus }) => applicationStatus === 'APPLYING')
    ?? detail.currentAnnouncements[0]
  return {
    depositMin: detail.depositMin, depositMax: detail.depositMax,
    monthlyRentMin: detail.monthlyRentMin, monthlyRentMax: detail.monthlyRentMax,
    exclusiveAreaMin: areas.length > 0 ? Math.min(...areas) : null,
    exclusiveAreaMax: areas.length > 0 ? Math.max(...areas) : null,
    applicationStartAt: announcement?.applicationStartAt ?? null,
    applicationEndAt: announcement?.applicationEndAt ?? null,
    pastAmounts: showsPastAmounts(detail),
  }
}

/** 최근 본 단지. 본 때 남긴 모집 기간을 오늘과 견주어 지난 모집은 보이지 않는다. */
export function recentComplexCardData(recent: RecentComplex, now = new Date()): HousingComplexCardData {
  const snapshot = recent.snapshot
  return {
    complexId: recent.complexId,
    name: recent.name,
    agencyCode: recent.agencyCode ?? null,
    context: [
      recent.address && shortRegionName(recent.address).split(' ').slice(0, 2).join(' '),
      rentalTypeLabel(recent.rentalType ?? null),
    ].filter(Boolean).join(' · '),
    area: snapshot ? areaRangeLabel(snapshot.exclusiveAreaMin, snapshot.exclusiveAreaMax) : null,
    pastAmounts: snapshot?.pastAmounts === true,
    depositMin: snapshot?.depositMin ?? null,
    depositMax: snapshot?.depositMax ?? null,
    ...(snapshot && hasMonthlyRent(rentalTypeLabel(recent.rentalType ?? null))
      ? { monthlyRentMin: snapshot.monthlyRentMin, monthlyRentMax: snapshot.monthlyRentMax } : { monthlyRentMin: null, monthlyRentMax: null }),
    recruitment: snapshot ? recruitmentOn(snapshot.applicationStartAt, snapshot.applicationEndAt, now) : null,
  }
}

/** 모집하고 있지만 이번 공고의 금액은 아직 모르는 단지. 이때 보이는 금액은 예전에 모은 값이다. */
export function showsPastAmounts({ currentAnnouncements, housingTypes, currentHomes = [] }: {
  readonly currentAnnouncements: readonly RecruitingAnnouncement[]
  readonly housingTypes: readonly { readonly currentSupplyConditions: readonly unknown[] }[]
  /** 집마다 금액이 다른 매입임대에서 지금 모집하는 집 */
  readonly currentHomes?: readonly unknown[]
}) {
  return currentRecruitment(currentAnnouncements) !== null && currentHomes.length === 0
    && housingTypes.every(({ currentSupplyConditions }) => currentSupplyConditions.length === 0)
}

/** 단지 상세에 실린 공고 가운데 접수중을 먼저, 그다음 날짜가 가까운 공고의 상태. 모집하지 않으면 null */
export function currentRecruitment(announcements: readonly RecruitingAnnouncement[]) {
  const nearest = (status: 'APPLYING' | 'BEFORE_APPLICATION') => {
    const announcement = announcements.filter(({ applicationStatus }) => applicationStatus === status)
      .toSorted((left, right) => (left.dDay ?? Infinity) - (right.dDay ?? Infinity))[0]
    return announcement && applicationNotice(status, status === 'APPLYING' ? announcement.applicationEndAt : announcement.applicationStartAt, announcement.dDay)
  }
  return nearest('APPLYING') ?? nearest('BEFORE_APPLICATION') ?? null
}

function recruitmentSummary(announcement: ComplexListItem['representativeAnnouncement'], now: Date): Recruitment {
  if (announcement?.applicationStatus === 'APPLYING') return applicationNotice('APPLYING', announcement.applicationEndAt, announcement.dDay)
  if (announcement?.applicationStatus !== 'BEFORE_APPLICATION') return null
  // 목록에는 접수 시작일이 따로 없어 남은 날수로 계산한다.
  const days = announcement.dDay
  return applicationNotice('BEFORE_APPLICATION',
    days === null ? null : isoDate(new Date(now.getFullYear(), now.getMonth(), now.getDate() + days)), days)
}

function recruitmentOn(startAt: string | null, endAt: string | null, now: Date): Recruitment {
  const today = isoDate(now)
  if (startAt && today < startAt) return applicationNotice('BEFORE_APPLICATION', startAt, daysUntil(startAt, today))
  if (!endAt || today > endAt) return null
  const applying = applicationNotice('APPLYING', endAt, daysUntil(endAt, today))
  // 마감 시각은 남겨 두지 않아, 마지막 날에는 아직 접수중인지 알 수 없다.
  return today === endAt ? { ...applying, label: null } : applying
}
