import type { AnnouncementSupplyTarget } from '../../housing/publicHousing.ts'
import type { HousingAnnouncementSupplyComplexGroup } from './announcementDetailPresentation.ts'
import { withoutIncomeMark } from './applicationCondition.ts'

/** 대상을 나누지 않는 모집에 원천이 적는 이름 */
export const EVERY_TARGET = '전체'

/** 공고에서 신청 대상을 읽지 못한 모집. 대상을 나눠 뽑는지조차 모른다. */
export function hasUnknownTarget(target: AnnouncementSupplyTarget) {
  return target.target?.trim() === EVERY_TARGET && !target.applicationCondition?.trim()
}

/** 단지 대부분의 신청 대상을 공고에서 읽지 못했는지 */
export function hasUnreadTargets(groups: readonly HousingAnnouncementSupplyComplexGroup[]) {
  return groups.filter((group) => group.rows.every((row) => row.targets.every(hasUnknownTarget))).length * 2 > groups.length
}

/** 신청 자격을 읽지 못해 내 조건과 비교할 수 없는 공고인지 */
export function isEligibilityUnread(groups: readonly HousingAnnouncementSupplyComplexGroup[]) {
  return groups.length === 0 || (hasUnreadTargets(groups) && sharedCondition(groups) === null)
}

/** 주택목록에는 대상 이름만 있고 자격이 없다. 자격을 적은 대상이 없으면 이름이 있어도 내 조건과 비교할 수 없다. */
export function isComparisonUnavailable(groups: readonly HousingAnnouncementSupplyComplexGroup[]) {
  const rows = groups.flatMap((group) => group.rows)
  return isEligibilityUnread(groups)
    || (rows.some(({ homes }) => homes?.length) && rows.every(({ targets }) => targets.every(({ applicationCondition }) => !applicationCondition?.trim())))
}

/** 모든 주택형과 대상의 자격이 같으면 그 문장. 하나라도 다르거나 없으면 null */
export function sharedCondition(groups: readonly HousingAnnouncementSupplyComplexGroup[]) {
  const conditions = new Set(groups.flatMap((group) => group.rows.flatMap((row) => row.targets.map((target) => target.applicationCondition?.trim() || null))))
  return conditions.size === 1 ? [...conditions][0] ?? null : null
}

/** 신청 자격 문장. unread는 공고에서 읽지 못한 것, varied는 주택형마다 다르거나 일부만 읽은 것이다. */
export type TargetEligibility = { readonly condition: string } | 'unread' | 'varied'

/** 그 이름으로 뽑는 모든 모집. 이름이 null이면 모든 대상 */
export function targetsNamed(groups: readonly HousingAnnouncementSupplyComplexGroup[], name: string | null) {
  return groups.flatMap((group) => group.rows.flatMap((row) => row.targets.filter(({ target }) => name === null || target?.trim() === name)))
}

/** 그 이름으로 뽑는 모든 주택형의 신청 자격. 이름이 null이면 모든 대상을 함께 본다. */
export function targetEligibility(groups: readonly HousingAnnouncementSupplyComplexGroup[], name: string | null): TargetEligibility {
  const conditions = new Set(targetsNamed(groups, name).map(({ applicationCondition }) => withoutIncomeMark(applicationCondition)))
  if (conditions.size > 1) return 'varied'
  const [condition] = conditions
  return condition ? { condition } : 'unread'
}

/** '가군', '나군(일반 등)'처럼 공고문이 금액을 나누려고 붙인 이름인지. 같은 사람도 소득에 따라 다른 군에 들어간다. */
export function isCodeName(name: string) {
  return /^[가-힣]군(?:\s*\(.*\))?$/.test(name)
}
