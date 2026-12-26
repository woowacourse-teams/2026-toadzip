import { getApiBaseUrl } from '../../api/apiBaseUrl.ts'
import type { AnnouncementSupplyTarget } from '../../housing/publicHousing.ts'
import { PublicHousingContractError } from '../../housing/publicHousingContract.ts'
import { requestPublicHousingJson } from '../../housing/publicHousingRepository.ts'
import { hasUnknownTarget } from './supplyEligibility.ts'

/** 소득·총자산·자동차 상한. text만 읽어도 뜻이 통하고 details는 자세히 볼 때 보인다. */
export interface EligibilityLimit {
  readonly name: string
  readonly text: string
  readonly details: readonly string[]
}

/** 같은 조건으로 신청하는 사람들. names 중 하나에만 해당하면 되고 who는 모두 갖춰야 한다. */
export interface EligibilityApplicant {
  readonly names: readonly string[]
  readonly who: readonly string[]
  readonly limits: readonly EligibilityLimit[]
  readonly others: readonly string[]
  /** 조건이 적힌 공고문 쪽 */
  readonly page: number | null
  /** 신청 대상의 이름만 알고 누가 해당하는지는 정리하지 못했으면 true */
  readonly unresolved: boolean
}

/** 로그인하지 않아도 보는 신청자격 안내. 판정 결과는 아니다. */
export interface EligibilityGuide {
  readonly targets: readonly {
    /** 공급표의 대상을 가리키는 이름과 조건. 비어 있으면 어느 대상인지 정하지 않은 안내다. */
    readonly supplyTargets: readonly { readonly label: string, readonly applicationCondition: string | null }[]
    readonly applicants: readonly EligibilityApplicant[]
  }[]
  /** 공고문에는 있지만 공급표의 어느 대상인지 모르는 사람들 */
  readonly unlinked: readonly EligibilityApplicant[]
  /** 공고 전체에 걸린 확인 항목 */
  readonly others: readonly string[]
}

/** 정리한 신청자격이 없는 공고면 null */
export async function fetchEligibilityGuide(announcementId: string, signal: AbortSignal, fetcher: typeof fetch = fetch): Promise<EligibilityGuide | null> {
  const payload = await requestPublicHousingJson(fetcher,
    `${getApiBaseUrl()}/api/v2/announcements/${encodeURIComponent(announcementId)}/eligibility-guide`, signal)
  const data = object(object(payload, '$').data, 'data')
  if (data.availability !== 'AVAILABLE') return null
  return {
    targets: list(data.targets, 'targets', (item, path) => {
      const target = object(item, path)
      return {
        supplyTargets: list(target.supplyTargets, `${path}.supplyTargets`, (key, keyPath) => {
          const { label, applicationCondition } = object(key, keyPath)
          return { label: text(label, keyPath), applicationCondition: typeof applicationCondition === 'string' ? applicationCondition : null }
        }),
        applicants: list(target.applicants, `${path}.applicants`, applicant),
      }
    }),
    unlinked: list(data.unlinked, 'unlinked', applicant),
    others: list(data.others, 'others', text),
  }
}

/**
 * 그 모집 대상들에 신청할 수 있는 사람들. 대상마다 사람들이 다르거나 안내에 없는 대상이 섞여 있으면 null이다.
 * 하나로 뭉쳐 보이면 신청할 수 없는 사람을 된다고 적게 된다. 대상을 정하지 않은 안내도 같은 까닭으로, 대상을 나누지 않는 모집에만 쓴다.
 */
export function applicantsFor(guide: EligibilityGuide, targets: readonly AnnouncementSupplyTarget[]): readonly EligibilityApplicant[] | null {
  const everyone = guide.targets.length === 1 && guide.targets[0].supplyTargets.length === 0 ? guide.targets[0] : undefined
  const matched = new Set(targets.map((supply) => guide.targets.find(({ supplyTargets }) => supplyTargets.some((key) =>
    same(key.label, supply.target) && same(key.applicationCondition, supply.applicationCondition)))
    ?? (hasUnknownTarget(supply) ? everyone : undefined)))
  const [only] = matched
  return matched.size === 1 && only ? only.applicants : null
}

/** 여러 사람들에게 똑같이 걸린 조건은 한 번만 적도록 앞으로 뺀다. 사람들이 하나면 뺄 것이 없다. */
export function shareConditions(applicants: readonly EligibilityApplicant[]) {
  const [first] = applicants
  if (applicants.length < 2) return { who: [], limits: [], others: [], cases: applicants }
  const who = first.who.filter((condition) => applicants.every((other) => other.who.includes(condition)))
  const limits = first.limits.filter((limit) => applicants.every((other) => other.limits.some((item) => sameLimit(item, limit))))
  const others = first.others.filter((item) => applicants.every((other) => other.others.includes(item)))
  return {
    who,
    limits,
    others,
    cases: applicants.map((applicant) => ({
      ...applicant,
      who: applicant.who.filter((condition) => !who.includes(condition)),
      limits: applicant.limits.filter((limit) => !limits.some((item) => sameLimit(item, limit))),
      others: applicant.others.filter((item) => !others.includes(item)),
    })),
  }
}

function sameLimit(left: EligibilityLimit, right: EligibilityLimit) {
  return left.name === right.name && left.text === right.text && left.details.join('\n') === right.details.join('\n')
}

function same(left: string | null, right: string | null) {
  return (left?.trim() ?? '') === (right?.trim() ?? '')
}

function applicant(value: unknown, path: string): EligibilityApplicant {
  const { names, who, limits, others, page, unresolved } = object(value, path)
  // 빠진 값을 false로 읽으면 누가 해당하는지 모르는 대상이 누구나 신청할 수 있는 것처럼 보인다.
  if (typeof unresolved !== 'boolean') throw new PublicHousingContractError(`${path}.unresolved`)
  return {
    names: list(names, `${path}.names`, text),
    who: list(who, `${path}.who`, text),
    limits: list(limits, `${path}.limits`, (item, limitPath) => {
      const limit = object(item, limitPath)
      return { name: text(limit.name, limitPath), text: text(limit.text, limitPath), details: list(limit.details, `${limitPath}.details`, text) }
    }),
    others: list(others, `${path}.others`, text),
    page: typeof page === 'number' ? page : null,
    unresolved,
  }
}

function object(value: unknown, path: string): Record<string, unknown> {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) throw new PublicHousingContractError(path)
  return value as Record<string, unknown>
}

function list<Item>(value: unknown, path: string, read: (item: unknown, path: string) => Item): readonly Item[] {
  if (!Array.isArray(value)) throw new PublicHousingContractError(path)
  return value.map((item, index) => read(item, `${path}[${index}]`))
}

function text(value: unknown, path: string) {
  if (typeof value !== 'string') throw new PublicHousingContractError(path)
  return value
}
