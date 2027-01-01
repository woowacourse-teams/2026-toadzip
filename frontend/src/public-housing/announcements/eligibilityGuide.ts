import { getApiBaseUrl } from '../../api/apiBaseUrl.ts'
import type { AnnouncementSupplyTarget } from '../../housing/publicHousing.ts'
import { PublicHousingContractError } from '../../housing/publicHousingContract.ts'
import { requestPublicHousingJson } from '../../housing/publicHousingRepository.ts'
import { sortByPresence, type EligibilitySummary } from './applicationCondition.ts'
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
  // 정정 전 공고를 열면 정정공고의 안내가 온다. 그 쪽수로 지금 연 공고문을 펴면 다른 내용이 나온다.
  const corrected = String(data.announcementId) !== announcementId
  const applicant = (item: unknown, path: string) => {
    const read = readApplicant(item, path)
    return corrected ? { ...read, page: null } : read
  }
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
export function shareConditions(people: readonly EligibilityApplicant[]) {
  if (people.length < 2) return { who: [], limits: [], others: [], cases: people }
  const whoOf = alignExplained(people.map(({ who }) => who))
  const othersOf = alignExplained(people.map(({ others }) => others))
  const applicants = people.map((applicant, index) => ({ ...applicant, who: whoOf[index]!, others: othersOf[index]! }))
  const [first] = applicants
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

/**
 * 모두에게 걸린 조건인데 '세대원 모두 무주택(예비부부는 …)', '… 가입해야 해요 (단, 한부모가족은 …)'처럼 몇 사람에게만 설명이 붙어 있으면,
 * 한 번만 적도록 설명이 붙은 쪽으로 맞춘다. 설명은 누구에게 하는 말인지 스스로 밝히므로 뜻이 바뀌지 않는다.
 */
function alignExplained(lists: readonly (readonly string[])[]) {
  const all = new Set(lists.flat())
  const explained = (item: string) => [...all].find((other) => other !== item && other.startsWith(item) && /^\s?\(/.test(other.slice(item.length)))
  return lists.map((list) => list.map((item) => {
    const longer = explained(item)
    return longer !== undefined && lists.every((own) => own.includes(item) || own.includes(longer)) ? longer : item
  }))
}

/** 공급표에 자격 문장이 없는 대상의 짧은 요약. 문장이 있으면 그 문장으로 만든다(applicationCondition). */
export function summarizeApplicants(applicants: readonly EligibilityApplicant[], guide: EligibilityGuide, target: string | null): EligibilitySummary {
  const { who, cases } = shareConditions(applicants)
  const [only] = applicants.length === 1 ? cases : []
  const common = only ? distinctConditions(only).filter(isCommon) : who
  const people = cases.map((item) => {
    const names = groupNames(calledNames(item, only !== undefined, target)).heads
    const shown = names.length > SUMMARY_NAMES ? `${names.slice(0, SUMMARY_NAMES).join(', ')} 등` : names.join(', ')
    const conditions = distinctConditions(item).filter((condition) => !only || !isCommon(condition)).join(', ')
    // '아래 중 하나'의 쉼표와 섞여, 조건만 맞으면 된다고 읽히지 않게 한다.
    return [shown, conditions].filter(Boolean).join(names.length > 1 ? ' 가운데 ' : ', ')
  }).filter(Boolean)
  // '1순위', '2순위'로만 나뉘거나 공통 조건뿐이면, 공통 조건이 곧 신청할 수 있는 사람이다.
  const nobody = people.every((person) => /^\d순위$/.test(person))
  const named = applicants.map((applicant) => {
    const limits = applicant.limits.map(({ name }) => name)
    const checks = [...applicant.others, ...guide.others].flatMap((item) => checkName(item) ?? [])
    return [...limits, ...checks.filter((name) => name !== '소득' || !limits.includes('월소득'))]
  })
  const criteria = sortByPresence(named)
  const unnamed = [...guide.others, ...applicants.flatMap(({ others }) => others)].some((item) => checkName(item) === null)
  return {
    people: nobody ? [common.join(', ')] : people,
    anyCase: cases.length > 1,
    criteria: [...nobody ? [] : common, ...criteria.inEvery],
    partialCriteria: criteria.inSome,
    waived: [],
    // 무주택 같은 공통 조건만 알면, 그것만 갖추면 되는 것처럼 읽히지 않게 한다.
    note: nobody && target !== null && target !== '일반' ? '자세한 대상은 공고문에서 확인해 주세요.'
      : unnamed ? '이 밖에 확인할 조건이 더 있어요.' : '빠진 조건이 있을 수 있어요.',
  }
}

/** 문장으로 온 확인 항목이 무엇을 보는지. 짧은 요약에 이름이라도 적어 누구나 된다고 읽히지 않게 한다. */
function checkName(item: string) {
  if (/청약(?:통장|종합저축|저축)/.test(item)) return '청약통장'
  if (/^거주:|거주하는/.test(item)) return '거주지역'
  return /^소득:|소득\s*기준은/.test(item) ? '소득' : null
}

/** 요약에서 한 줄에 적는 이름의 수 */
const SUMMARY_NAMES = 3

/** 거의 모든 모집에 있어 누구인지 알려 주지 못하는 조건 */
function isCommon(condition: string) {
  return condition.includes('무주택') || condition === '만 19세 이상'
}

/** '주거약자용 신혼부부 · 고령자'를 앞말과 뒷말로 나눈다. */
function splitName(name: string) {
  const at = name.indexOf(' · ')
  return at < 0 ? { head: name, tail: null } : { head: name.slice(0, at), tail: name.slice(at + 3) }
}

/**
 * 이 사람들을 부르는 이름. 경우가 하나뿐일 때 고른 대상이나 '일반공급'을 되풀이하는 이름은 뺀다.
 * 다른 이름은 그 사람만 신청한다는 뜻이라 꼭 적는다. '일반공급'과 함께 적힌 이름은 누구나 신청하는 모집에서 따로 우대하는 사람이라 모두 뺀다.
 */
export function calledNames({ names }: EligibilityApplicant, only: boolean, target: string | null) {
  const bare = (name: string) => name.replace(/\s|일반공급/g, '')
  if (only && names.some((name) => bare(name) === '')) return []
  return only ? names.filter((name) => bare(name) !== '' && bare(name) !== bare(target ?? '')) : names
}

/** 이름에 이미 적힌 말을 뺀 조건 */
export function distinctConditions({ names, who }: EligibilityApplicant) {
  const engagedOnly = names.length > 0 && names.every((name) => name.includes('예비신혼부부'))
  return who.filter((condition) => !names.includes(condition) && !(engagedOnly && condition === '부부 또는 예비부부'))
}

/** '주거약자용 신혼부부 · 고령자', '주거약자용 신혼부부 · 장애인'처럼 앞말이 같은 이름을 앞말 하나와 '주거약자용 신혼부부: 고령자, 장애인'으로 나눈다. */
export function groupNames(names: readonly string[]) {
  const parts = names.map(splitName)
  const tailsOf = (head: string) => parts.flatMap((part) => part.head === head && part.tail !== null ? [part.tail] : [])
  const heads = [...new Set(parts.map(({ head }) => head))]
  return { heads, details: heads.filter((head) => tailsOf(head).length > 0).map((head) => `${head}: ${tailsOf(head).join(', ')}`) }
}

/**
 * 공고문에는 있지만 어느 모집인지 모르는 사람들 가운데 이 대상을 고른 사람에게 알릴 이름.
 * '예비신혼부부'처럼 이어지는 대상이 있으면 그 대상에만, 이어지는 대상이 없으면 어느 대상에서나 알린다.
 */
export function unlinkedNames(guide: EligibilityGuide, target: string | null) {
  const related = (name: string, label: string) => {
    const [left, right] = [name.replace(/\s/g, ''), label.replace(/\s|\(.*\)/g, '')]
    return left.includes(right) || right.includes(left)
  }
  const labels = guide.targets.flatMap(({ supplyTargets }) => supplyTargets.map(({ label }) => label ?? ''))
  return guide.unlinked.flatMap(({ names }) => names)
    .filter((name) => target === null || related(name, target) || !labels.some((label) => related(name, label)))
}

function sameLimit(left: EligibilityLimit, right: EligibilityLimit) {
  return left.name === right.name && left.text === right.text && left.details.join('\n') === right.details.join('\n')
}

function same(left: string | null, right: string | null) {
  return (left?.trim() ?? '') === (right?.trim() ?? '')
}

function readApplicant(value: unknown, path: string): EligibilityApplicant {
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
