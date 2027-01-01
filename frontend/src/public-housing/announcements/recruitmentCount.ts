import type { AnnouncementSupplyTarget } from '../../housing/publicHousing.ts'
import type { HousingAnnouncementDetailSupplyRow } from './HousingAnnouncementDetailPanel.tsx'

export interface RecruitmentCount {
  readonly count: number
  /** 다른 주택형이나 신청 대상과 함께 쓰는 수 */
  readonly shared: boolean
}

/** 주택형 한 줄의 모집 수. 고른 대상만 넘기면 그 대상의 수를, 주택형 전체 수를 모르면 대상별 수를 더해 돌려준다. */
export function recruitmentCount(
  row: Pick<HousingAnnouncementDetailSupplyRow, 'sharedRecruitment' | 'totalSupplyHouseholdCount' | 'targets'>,
  targets: readonly AnnouncementSupplyTarget[],
): RecruitmentCount | null {
  if (row.sharedRecruitment) {
    return row.sharedRecruitment.householdCount === null ? null : { count: row.sharedRecruitment.householdCount, shared: true }
  }
  const everyTarget = targets.length === row.targets.length
  if (everyTarget && row.totalSupplyHouseholdCount !== null) return { count: row.totalSupplyHouseholdCount, shared: false }
  let own: number | null = null
  // 여러 대상이 함께 쓰는 수는 대상마다 같은 값이 실려 있어 한 번만 더한다.
  const shared = new Map<string, number>()
  for (const target of targets) {
    const group = target.sharedWaitlistCount ?? target.sharedSupplyHouseholdCount
    if (group) shared.set([...group.targets].sort().join('|'), group.count)
    const count = group ? null : target.waitlistCount ?? target.supplyHouseholdCount
    if (count !== null) own = (own ?? 0) + count
  }
  if (own === null && shared.size === 0) return null
  return {
    count: (own ?? 0) + [...shared.values()].reduce((sum, count) => sum + count, 0),
    shared: !everyTarget && shared.size > 0,
  }
}

type CountedRow = Pick<HousingAnnouncementDetailSupplyRow, 'sharedRecruitment' | 'totalSupplyHouseholdCount' | 'targets'>

/**
 * 단지 하나의 모집 수. 여러 주택형을 묶어 뽑는 수는 한 번만 더하고, 하나라도 모르면 적게 보이지 않게 null로 둔다.
 * shown은 고른 대상에 맞는 줄, all은 그 단지의 모든 줄이다.
 */
export function complexRecruitmentCount(
  shown: readonly { readonly row: CountedRow, readonly targets: readonly AnnouncementSupplyTarget[] }[],
  all: readonly CountedRow[],
): RecruitmentCount | null {
  const pools = new Set<number>()
  let count = 0
  let shared = false
  for (const { row, targets } of shown) {
    const pool = row.sharedRecruitment?.id
    if (pool !== undefined) {
      // 고르지 않은 대상이나 빠진 주택형과도 함께 뽑으면 고른 대상만의 수가 아니다.
      shared ||= targets.length < row.targets.length
        || all.some((other) => other.sharedRecruitment?.id === pool && !shown.some((picked) => picked.row === other))
      if (pools.has(pool)) continue
      pools.add(pool)
    }
    const own = recruitmentCount(row, targets)
    if (own === null) return null
    if (pool === undefined) shared ||= own.shared
    count += own.count
  }
  return shown.length === 0 ? null : { count, shared }
}

/** 원천이 예비입주자 모집으로 분류했어도 모집 수와 예비입주자 수가 다르면, 바로 계약하는 집을 함께 모집하는 공고다. */
export function recruitsBeyondWaitlist(rows: readonly { readonly targets: readonly AnnouncementSupplyTarget[] }[]) {
  return rows.some((row) => row.targets.some(({ supplyHouseholdCount, waitlistCount }) =>
    supplyHouseholdCount !== null && waitlistCount !== null && supplyHouseholdCount !== waitlistCount))
}

/** 원천이 신규 모집으로 분류했어도 대상마다 모집 수와 예비입주자 수가 똑같으면 예비입주자만 뽑는 공고다. */
export function recruitsOnlyWaitlist(rows: readonly { readonly targets: readonly AnnouncementSupplyTarget[] }[]) {
  const targets = rows.flatMap((row) => row.targets)
  return targets.length > 0 && targets.every(({ supplyHouseholdCount, waitlistCount }) =>
    waitlistCount !== null && (supplyHouseholdCount === null || supplyHouseholdCount === waitlistCount))
}

/**
 * 새 집과 예비입주자를 함께 뽑는 공고의 전체 수를 둘로 나눈다. 예비입주자까지 더한 수를 공급 세대로 읽지 않게 한다.
 * 공급표를 더한 수가 전체 수와 다르면 짐작하지 않고 null로 둔다.
 */
export function splitRecruitment(rows: readonly CountedRow[], total: number | null) {
  const countOf = (some: readonly CountedRow[]) => complexRecruitmentCount(some.map((row) => ({ row, targets: row.targets })), some)?.count ?? null
  const waitlist = countOf(rows.filter((row) => recruitsOnlyWaitlist([row])))
  const supply = countOf(rows.filter((row) => !recruitsOnlyWaitlist([row])))
  return waitlist !== null && supply !== null && waitlist > 0 && supply > 0 && waitlist + supply === total ? { supply, waitlist } : null
}

/**
 * 모집 수는 하나도 없고 예비입주자 수만 적힌 공급표인지. 여러 대상이 함께 쓰는 수도 본다.
 * 주택형 전체 수가 예비입주자 수와 다르면 예비입주자만 뽑는 것이 아니다.
 */
export function countsOnlyWaitlist(rows: readonly CountedRow[]) {
  const targets = rows.flatMap((row) => row.targets)
  return rows.every(({ totalSupplyHouseholdCount: total, targets: own }) =>
    total === null || total === recruitmentCount({ targets: own, totalSupplyHouseholdCount: null }, own)?.count)
    && targets.every(({ supplyHouseholdCount, sharedSupplyHouseholdCount }) => supplyHouseholdCount === null && sharedSupplyHouseholdCount == null)
    && targets.some(({ waitlistCount, sharedWaitlistCount }) => waitlistCount !== null || sharedWaitlistCount != null)
}
