import { getApiBaseUrl } from '../../api/apiBaseUrl.ts'
import { toHttpUrl } from '../../housing/httpUrl.ts'
import { PublicHousingContractError } from '../../housing/publicHousingContract.ts'
import { requestPublicHousingJson } from '../../housing/publicHousingRepository.ts'

/** 같은 날 공고한 지난 모집 */
export interface PastRound {
  readonly announcementDate: string
  readonly recruitCount: number
  readonly applicantCount: number
  /** 예비입주자로 뽑힌 사람 중 가장 낮은 순위와 점수. 자리가 남아 떨어뜨린 선이 없거나, 추첨으로 뽑았거나, 뽑힌 사람이 없거나, 여러 곳을 합친 회차면 null */
  readonly waitlistCutline: string | null
}

/** 신청할 곳 하나의 지난 모집. 최근 회차부터이고 한 번은 있다. */
export interface PastRecruitment {
  /** 이곳의 지난 모집이 없어 시·군·구 전체를 합쳤으면 그 이름 */
  readonly district: string | null
  readonly rounds: readonly PastRound[]
}

export interface PastResults {
  /** 같은 유형끼리만 견준다. 그 유형의 이름을 모르면 null */
  readonly programName: string | null
  /** 기관 자료의 기준일 */
  readonly dataDate: string
  readonly sourceUrl: string | null
  /** 신청할 곳 이름마다. 견줄 모집이 없는 곳은 없다. */
  readonly units: ReadonlyMap<string, PastRecruitment>
}

const DRAWN_BY_LOT = '무순위'

const PROGRAM_NAMES: Readonly<Record<string, string>> = { YOUTH: '청년', NEWLYWED: '신혼·신생아Ⅰ', NEWLYWED_JEONSE: '신혼·신생아Ⅱ', SECURE_JEONSE: '든든전세' }

/** 견줄 지난 모집이 하나도 없으면 null */
export async function fetchPastResults(announcementId: string, signal: AbortSignal, fetcher: typeof fetch = fetch): Promise<PastResults | null> {
  const payload = await requestPublicHousingJson(fetcher, `${getApiBaseUrl()}/api/v1/announcements/${encodeURIComponent(announcementId)}/past-results`, signal)
  const data = object(object(payload, '$').data, 'data')
  const districts = new Map(list(data.districts, 'districts', (item, path) => {
    const district = object(item, path)
    return [text(district.name, `${path}.name`), list(district.rounds, `${path}.rounds`, readRound)] as const
  }))
  const units = new Map<string, PastRecruitment>()
  for (const { name, district, rounds } of list(data.units, 'units', readUnit)) {
    const recruitment = rounds.length > 0 ? { district: null, rounds } : { district, rounds: districts.get(district) ?? [] }
    // 여러 시·군·구에 걸친 곳은 시·군·구마다 온다. 이곳의 모집을 시·군·구 합계보다 앞세운다.
    const known = units.get(name)
    if (recruitment.rounds.length > 0 && (known === undefined || (known.district !== null && recruitment.district === null))) units.set(name, recruitment)
  }
  if (units.size === 0) return null
  return { programName: PROGRAM_NAMES[text(data.program, 'program')] ?? null, dataDate: text(data.dataDate, 'dataDate'), sourceUrl: toHttpUrl(text(data.sourceUrl, 'sourceUrl')), units }
}

/** 신청 ÷ 모집. 미달이면 1보다 작고, 모집 수를 모르면 null */
export function competitionRate({ recruitCount, applicantCount }: PastRound) {
  return recruitCount > 0 ? applicantCount / recruitCount : null
}

/** 신청이 모집보다 적어 자리가 남은 회차 */
export function isUndersubscribed({ recruitCount, applicantCount }: PastRound) {
  return applicantCount < recruitCount
}

/** 7.5 대 1. 신청이 모집보다 적었으면 '미달' */
export function competitionLabel(round: PastRound) {
  if (isUndersubscribed(round)) return '미달'
  const rate = competitionRate(round)
  return rate === null ? '-' : `${rate.toLocaleString('ko-KR', { minimumFractionDigits: 1, maximumFractionDigits: 1 })} 대 1`
}

function readUnit(item: unknown, path: string) {
  const unit = object(item, path)
  return {
    name: text(unit.unitName, `${path}.unitName`),
    district: text(unit.districtName, `${path}.districtName`),
    rounds: list(unit.rounds, `${path}.rounds`, readRound),
  }
}

function readRound(item: unknown, path: string): PastRound {
  const round = object(item, path)
  const cutlines = list(round.results, `${path}.results`, (result, resultPath) => readCutline(object(result, resultPath).waitlist, `${resultPath}.waitlist`))
  const counts = {
    announcementDate: text(round.announcementDate, `${path}.announcementDate`),
    recruitCount: count(round.recruitCount, `${path}.recruitCount`),
    applicantCount: count(round.applicantCount, `${path}.applicantCount`),
    waitlistCutline: null,
  }
  return cutlines.length === 1 && !isUndersubscribed(counts) ? { ...counts, waitlistCutline: cutlines[0]! } : counts
}

/** 0점과 점수가 없는 것은 다르다. */
function readCutline(value: unknown, path: string) {
  if (value === undefined || value === null) return null
  const { rank, score } = object(value, path)
  const name = text(rank, `${path}.rank`)
  if (name === DRAWN_BY_LOT) return null
  return score === undefined || score === null ? name : `${name} ${count(score, `${path}.score`)}점`
}

function object(value: unknown, path: string) {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) throw new PublicHousingContractError(path)
  return value as Record<string, unknown>
}

function list<T>(value: unknown, path: string, read: (item: unknown, path: string) => T): readonly T[] {
  if (!Array.isArray(value)) throw new PublicHousingContractError(path)
  return value.map((item, index) => read(item, `${path}[${index}]`))
}

function text(value: unknown, path: string) {
  if (typeof value !== 'string' || value === '') throw new PublicHousingContractError(path)
  return value
}

function count(value: unknown, path: string) {
  if (typeof value !== 'number' || !Number.isInteger(value) || value < 0) throw new PublicHousingContractError(path)
  return value
}
