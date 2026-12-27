import type { AnnouncementSupplyTarget } from '../../housing/publicHousing.ts'
import type { HousingAnnouncementSupplyComplexGroup } from './announcementDetailPresentation.ts'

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
