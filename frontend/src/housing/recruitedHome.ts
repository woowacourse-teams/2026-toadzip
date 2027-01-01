import type { AnnouncementHome, AnnouncementHomeLease, AnnouncementSupplyComplex, AnnouncementSupplyTarget } from './publicHousing.ts'
import { formatHousingMoneyReadable, formatHousingMoneyWon } from './housingMoney.ts'

/** 집 이름. 동이 있는 건물만 동을 앞에 붙인다. */
export function homeName({ buildingDong, unitNumber }: Pick<AnnouncementHome, 'buildingDong' | 'unitNumber'>) {
  return buildingDong ? `${buildingDong}동 ${unitNumber}호` : `${unitNumber}호`
}

/** 집마다가 아니라 여러 집을 묶은 모집(주택군)에 신청하는 공고의 안내. 묶음이 없으면 null */
export function recruitmentUnitNote(names: readonly string[]) {
  if (names.length === 0) return null
  return names.length === 1 ? `모집단위 ${names[0]} · 호수별 신청 불가` : `모집단위 ${names.join(', ')} 중 1곳에만 신청할 수 있어요.`
}

/** 집을 고를 때 견주는 층·방 수·성별 제한. 목록에 없는 값은 뺀다. */
export function homeNote({ floorLabel, roomCount, genderLimit }: AnnouncementHome) {
  return [floorLabel, roomCount && `방 ${roomCount}개`, genderLimit].filter(Boolean).join(' · ')
}

/** 보증금을 올리거나 없앴을 때의 임대 조건 */
export interface LeaseConversion {
  readonly kind: 'most' | 'none'
  readonly deposit: number
  readonly monthlyRent: number
}

/** 공고에 적힌 전환 조건만 돌려준다. 그 사이의 금액은 공고에 없으므로 셈하지 않는다. */
export function leaseConversions({ maxConvertedDeposit, minConvertedMonthlyRent, noDepositMonthlyRent }: AnnouncementHomeLease): readonly LeaseConversion[] {
  return [
    ...(maxConvertedDeposit !== null && minConvertedMonthlyRent !== null ? [{ kind: 'most', deposit: maxConvertedDeposit, monthlyRent: minConvertedMonthlyRent } as const] : []),
    ...(noDepositMonthlyRent !== null ? [{ kind: 'none', deposit: 0, monthlyRent: noDepositMonthlyRent } as const] : []),
  ]
}

export function conversionLabel({ kind, deposit, monthlyRent }: LeaseConversion) {
  return `${kind === 'most' ? `최대 보증금 ${formatHousingMoneyReadable(deposit)}` : '보증금 0원'} · 월세 ${formatHousingMoneyWon(monthlyRent)}`
}

interface RowWithHomes {
  readonly supplyRowId: string
  readonly complex: AnnouncementSupplyComplex | null
  readonly complexes?: readonly AnnouncementSupplyComplex[]
  readonly homes?: readonly AnnouncementHome[]
  readonly targets: readonly AnnouncementSupplyTarget[]
}

/**
 * 집마다 면적과 금액이 다른 모집(매입임대)을 집 한 채가 한 줄인 공급 행으로 나눈다. 모집 수는 집마다 정해지지 않으므로 비운다.
 * 집이 없는 행은 그대로 한 줄이다.
 */
export function rowsByHome<Row extends RowWithHomes>(row: Row): readonly (Row & { readonly home?: AnnouncementHome })[] {
  if (!row.homes?.length) return [row]
  const buildings = new Map((row.complexes ?? []).map((complex) => [complex.complexId, complex]))
  return row.homes.map((home, index) => ({
    ...row,
    supplyRowId: `${row.supplyRowId}:${index}`,
    complex: buildings.get(home.complexId) ?? null,
    exclusiveArea: home.exclusiveArea,
    displayHousingTypeName: homeName(home),
    totalSupplyHouseholdCount: null,
    targets: row.targets.map((target) => {
      const lease = home.leases.find(({ supplyTargetId }) => supplyTargetId === target.supplyTargetId)
      return { ...target, deposit: lease?.deposit ?? null, monthlyRent: lease?.monthlyRent ?? null,
        supplyHouseholdCount: null, waitlistCount: null, sharedSupplyHouseholdCount: null, sharedWaitlistCount: null }
    }),
    home,
  }))
}
