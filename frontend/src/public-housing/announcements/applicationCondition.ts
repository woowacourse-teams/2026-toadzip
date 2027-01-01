import { formatHousingMoneyReadable } from '../../housing/housingMoney.ts'

export interface ConditionClause {
  /** 어떤 사람인지. '무주택자', '19~39세', '미혼' */
  readonly people: readonly string[]
  /** 소득·자산·자동차·청약저축 기준 */
  readonly limits: readonly string[]
}

/** 처음에 보일 짧은 신청 자격. 원문의 조각은 사람이나 기준 이름 가운데 한쪽에는 반드시 남는다. */
export interface EligibilitySummary {
  /** 신청할 수 있는 경우마다 한 줄 */
  readonly people: readonly string[]
  /** 경우 가운데 하나만 맞으면 되는지. 원문만으로 알 수 없으면 false */
  readonly anyCase: boolean
  /** 모든 경우에 적힌 기준의 이름. 금액과 비율은 자세한 자격에만 적는다. */
  readonly criteria: readonly string[]
  /** 일부 경우에만 적힌 기준의 이름 */
  readonly partialCriteria: readonly string[]
  /** 모든 경우에 보지 않는 기준 */
  readonly waived: readonly string[]
  /** 요약이 다 적지 못했음을 알리는 끝 문장 */
  readonly note: string
}

/** 소득이 있는지만 적은 조각. '소득 無', '소득(×)' */
const INCOME_MARK = /^소득\s*(?:([無×])|([有○])|\(([×無])\)|\(([○有])\))$/
const CLAUSE_BREAK = /\s·\s/
/** 괄호 안의 쉼표('소득 100%(1인 120%, 2인 110%)')와 금액의 쉼표는 나누는 자리가 아니다. */
const PIECE_BREAK = /,\s+(?![^(]*\))/
/** '(소득·총자산 배제)'. 자격을 완화해 보지 않는 기준이다. */
const WAIVER = /\(((?:소득|총자산|자산|자동차)(?:·(?:소득|총자산|자산|자동차))*)(?:\s(?:요건|기준))?\s배제\)/
const WAIVED = /^(.+) 기준 없음$/
/** 사람이 아니라 기준만 적은 조각. '본인·부모 소득 100% 이하', '청약저축 가입' */
const LIMIT = /^(?:(?:본인|부모|세대구성원|세대|개별|합산|월평균|영구임대|수급자 선정기준)[와과·\s]*)*(?:소득(?!\s?업무)|총자산|자산|자동차|차량|청약저축)(?:.*(?:이하|기준|충족|가입|증명|미소유|없음))?$/
/** '국가유공자 등으로 월평균소득 70% 이하'처럼 사람과 기준을 한 조각에 이어 적은 말 */
const PERSON_WITH_LIMIT = /^(.+?)(?:으로서|로서|으로|로)\s((?:세대\s)?(?:월평균\s?)?(?:소득|총자산|자산|자동차)\D*\d.*)$/
const SUPPORTER_WITH_LIMIT = /^(.*부양)(?:하는 사람으로|하며|하고)\s(수급자 선정기준 소득인정액 이하)(?:인 사람)?$/

/** 뜻이 같은 쉬운 말. 원문에 없는 조건을 더하거나 빼지 않는다. */
const PLAIN_WORDS: readonly (readonly [RegExp, string])[] = [
  [/^무주택\s?세대\s?구성원$/, '세대원 모두 무주택'],
  [/무주택\s?세대\s?구성원/g, '무주택 세대 구성원'],
  [/(?<!미)성년자/g, '성인'],
  [/생계(?:급여)?(?:\s또는\s|·)의료급여\s?수급자/g, '생계·의료급여 수급자'],
  [/주거급여수급자/g, '주거급여 수급자'],
  [/장애인등록증 교부자/g, '등록 장애인'],
  [/직계존속을/g, '부모·조부모 등을'],
  [/(\d+세 이상)(?:으로|인) 수급권자 또는 차상위계층(?:인 사람)?/g, '$1 수급권자·차상위계층'],
  [/소득\s?업무 종사(?:\s?기간)?/g, '소득 있는 일을 한 기간'],
  [/세대구성원 개별/g, '세대원마다'],
  [/자동차가액|차량/g, '자동차'],
  [/미소유/g, '없음'],
  [/^(본인 )?청약저축$/, '$1청약저축 가입'],
  [/혼인중/g, '혼인 중'],
]

/** 같은 대상을 소득이 있는지로 나눠 모집할 때, 대상 이름 뒤에 붙일 말 */
export function incomeSuffix(condition: string | null) {
  for (const clause of condition?.split(CLAUSE_BREAK) ?? []) {
    const mark = INCOME_MARK.exec(clause.trim())
    if (mark) return mark[1] || mark[3] ? '(소득 없음)' : '(소득 있음)'
  }
  return ''
}

/** 소득 유무 표시만 다른 자격을 같은 자격으로 보도록 그 표시를 뺀다. */
export function withoutIncomeMark(condition: string | null) {
  return condition?.split(CLAUSE_BREAK).map((clause) => clause.trim()).filter((clause) => clause && !INCOME_MARK.test(clause)).join(' · ') || null
}

/**
 * 소득 비율이 적혀 있으면 무엇을 100%로 보는지. 통합공공임대만 기준 중위소득을 쓰고 나머지 공공임대는 도시근로자 월평균소득을 쓴다.
 */
export function incomeRatioBasis(condition: string, rentalTypeLabel: string) {
  if (!/소득[^·,]*\d+%/.test(condition)) return null
  const basis = rentalTypeLabel.includes('통합공공임대') ? '정부가 정한 기준 중위소득' : '도시근로자 가구의 월평균소득'
  return `소득 비율은 ${basis}을 100%로 본 값이에요. 가구원 수마다 금액이 달라요.`
}

/** 한 문단으로 온 신청 자격을 경우마다 나누고, 경우 안에서 사람과 기준을 가른다. 원문은 경우를 ' · '로, 그 안의 조각을 쉼표로 잇는다. */
export function conditionClauses(condition: string): readonly ConditionClause[] {
  return clauseTexts(condition).map(splitClause)
}

function clauseTexts(condition: string) {
  // 소득 유무는 '청년(소득 없음)'처럼 대상 이름에 이미 적힌 말이다.
  return withoutIncomeMark(condition)?.split(CLAUSE_BREAK) ?? []
}

/** 가군·나군의 자격 문장 끝에 딸려 온 '일반 등'. 자격이 아니라 공고문의 금액 표가 그 이름 옆에 적은 말이다. */
function tableNameOf(condition: string) {
  const clauses = clauseTexts(condition)
  const name = clauses.length > 1 ? /^([^,]+)\s등$/.exec(clauses.at(-1)!)?.[1] : undefined
  return name === undefined ? null : `${name === '일반' ? '일반 신청자' : plainWords(name)} 등`
}

/**
 * 나눈 경우 가운데 하나만 맞으면 되는지. 원문은 모두에게 걸리는 공통 조건도 ' · '로 앞에 붙이므로, 나뉘었다는 것만으로는 알 수 없다.
 * 하나만 맞으면 되는 경우들은 무주택·미혼·소득 같은 기준을 저마다 되풀이해 적는다. 되풀이한 기준이 둘 이상일 때만 그렇다고 본다.
 */
function anyCaseQualifies(clauses: readonly ConditionClause[]) {
  if (clauses.length < 2) return false
  // '청약저축 가입'과 '본인 청약저축 가입'처럼 적은 말만 다른 기준도 되풀이한 것으로 본다.
  const criteria = clauses.map((clause) => new Set([...clause.people.flatMap(commonTerms), ...clause.people.map(withoutCommonTerms).filter(Boolean), ...clause.limits.flatMap(limitNames)]))
  return [...criteria[0]].filter((criterion) => criteria.every((others) => others.has(criterion))).length >= 2
}

/**
 * 그 경우에만 해당하는 사람과, 거의 모든 자격에 있는 무주택·거주지·성인을 가른다. own이 비면 common이 곧 신청할 수 있는 사람이다.
 * 원문 그대로 둔 문장이 이미 말한 것은 common이 아니라 told에 담는다.
 */
export function splitPeople({ people }: ConditionClause) {
  const told = people.filter(tellsCommonTerms).flatMap(commonTerms)
  return { own: people.map(withoutCommonTerms).filter(Boolean).join(', '), common: people.flatMap(commonTerms).filter((name) => !told.includes(name)), told }
}

/** 누가 신청할 수 있는지와 함께 보는 기준의 이름만 남긴다. 사람을 가르지 못하는 무주택·거주지·성인은 기준 쪽으로 옮긴다. */
export function summarizeCondition(condition: string): EligibilitySummary {
  const clauses = conditionClauses(condition)
  const cases = clauses.map((clause) => ({
    ...splitPeople(clause),
    limits: clause.limits.flatMap(limitNames),
    waived: clause.limits.flatMap((limit) => WAIVED.exec(limit)?.[1].split('·') ?? []),
  }))
  const described = cases.some(({ own }) => own)
  // '일반공급 신혼부부 요건과 주거약자 요건을 모두 갖춘 자'는 앞 경우의 기준을 물려받는다. 기준이 없는 경우로 세지 않는다.
  const stated = cases.filter(({ own }) => !/요건.*갖춘/.test(own))
  const counted = stated.length > 0 ? stated : cases
  // 일부 경우의 문장만 말한 것은 나머지 경우에만 있는 기준으로 읽히지 않게 그대로 센다.
  const told = counted.flatMap((each) => each.told).filter((name) => counted.every((other) => other.told.includes(name)))
  const criteria = sortByPresence(sameHomelessName(counted.map((each) => described ? [...each.common, ...each.told.filter((name) => !told.includes(name)), ...each.limits] : each.limits)))
  return {
    anyCase: anyCaseQualifies(clauses),
    people: [...new Set(cases.map(({ own, common }) => described ? own : common.join(', ')).filter(Boolean))],
    criteria: criteria.inEvery, partialCriteria: criteria.inSome,
    waived: sortByPresence(cases.map(({ waived }) => waived)).inEvery,
    note: '빠진 조건이 있을 수 있어요.',
  }
}

/**
 * '가군'이 누구인지. 공고문의 금액 표가 적은 이름이 있으면 그 이름을, 없으면 맨 앞에 적힌 사람을 적는다.
 * '가군(생계·의료급여수급자 등)'처럼 이름에 이미 적혀 있으면 null
 */
export function codeNameMeaning(name: string, condition: string) {
  if (name.includes('(')) return null
  const { people: [first, ...others] } = summarizeCondition(condition)
  return tableNameOf(condition) ?? (first === undefined ? null : `${first}${others.length > 0 ? ' 등' : ''}`)
}

function splitClause(clause: string): ConditionClause {
  const pieces = clause.replace(WAIVER, ', $1 기준 없음').split(PIECE_BREAK).flatMap((text) => {
    // 문장을 나누면 '성년자이며', '성년자로'처럼 잇는 말이 끝에 남는다.
    const piece = text.trim().replace(/이며$|(?<=자)로$/, '')
    const joined = PERSON_WITH_LIMIT.exec(piece)
    if (joined) return [joined[1], joined[2]]
    const supporter = SUPPORTER_WITH_LIMIT.exec(piece)
    return supporter ? [`${supporter[1]}하는 사람`, supporter[2]] : [piece]
  })
  const people = pieces.filter((piece) => !LIMIT.test(piece)).map(plainWords)
  const limits = pieces.filter((piece) => LIMIT.test(piece)).map(plainWords)
  // 사람을 적지 않고 기준만 적은 경우는 첫 기준이 그 경우를 가리킨다.
  return people.length > 0 ? { people, limits } : { people: limits.slice(0, 1), limits: limits.slice(1) }
}

function plainWords(text: string) {
  return PLAIN_WORDS.reduce((plain, [pattern, word]) => plain.replace(pattern, word), readableAmounts(text))
}

/** '25,100만원'처럼 억을 넘긴 금액을 다른 화면과 같은 '2억 5,100만원'으로 적는다. */
function readableAmounts(text: string) {
  return text.replace(/\d{1,3}(?:,\d{3})+만\s?원/g, (amount) => {
    const value = Number(amount.replace(/\D/g, ''))
    return value >= 10_000 ? formatHousingMoneyReadable(value * 10_000) : amount
  })
}

const LIMIT_NAMES: readonly (readonly [RegExp, string])[] = [[/소득/, '소득'], [/자산/, '자산'], [/자동차/, '자동차'], [/청약저축/, '청약저축']]

function limitNames(limit: string) {
  return WAIVED.test(limit) ? [] : LIMIT_NAMES.filter(([pattern]) => pattern.test(limit)).map(([, name]) => name)
}

const REGION = /^(\S+ 거주)\s/
const ADULT = /(?:^|\s)성인인?(?=\s|$)/
const HOMELESS_HOUSEHOLD = /^.*(?:모두|전원) 무주택$|(?:(?<=[자족])인\s)?무주택 세대 구성원(?:인|으로)?/
/** '혼인세대 구성원 모두 무주택'. 예비신혼부부는 지금 함께 사는 세대가 아니라 결혼해서 꾸릴 세대를 본다. */
const HOMELESS_FUTURE_HOUSEHOLD = /^(?:혼인|구성될).*(?:모두|전원) 무주택$/
const HOMELESS_SELF = /^본인 무주택$|무주택자인?/
/** 공통 조건을 문장으로 이어 적은 말. '무주택 세대 구성원이며', '무주택 세대 구성원(…)으로', '성인 또는 …'에서 낱말만 지우면 뜻을 알 수 없다. */
const COMMON_IN_SENTENCE = /무주택 세대 구성원(?!(?:인|으로)?(?:\s|$))|무주택자(?!인?(?:\s|$))|성인 또는/

/** 거의 모든 자격에 있어 사람을 가르지 못하는 말의 이름 */
function commonTerms(person: string) {
  return [REGION.exec(person)?.[1], ADULT.test(person) && '성인', HOMELESS_FUTURE_HOUSEHOLD.test(person) ? '결혼해서 꾸릴 세대 모두 무주택' : HOMELESS_HOUSEHOLD.test(person) && '세대원 모두 무주택',
    HOMELESS_SELF.test(person) && '본인 무주택'].filter((name): name is string => Boolean(name))
}

/** 공통 조건을 떼지 않고 원문 그대로 둘 문장인지 */
function tellsCommonTerms(person: string) {
  return COMMON_IN_SENTENCE.test(person)
    // '…성년 무주택 세대 구성원으로 …에 거주'처럼 앞뒤에 다른 말이 있으면 '으로'가 둘을 잇고 있다.
    || /\S\s무주택 세대 구성원으로\s/.test(person.replace(REGION, '').replace(ADULT, ' '))
}

function withoutCommonTerms(person: string) {
  if (tellsCommonTerms(person)) return person
  return [REGION, HOMELESS_HOUSEHOLD, HOMELESS_SELF, ADULT].reduce((rest, pattern) => rest.replace(pattern, ' '), person).replace(/\s+/g, ' ').trim()
}

const CRITERIA_ORDER = ['성인', '세대원 모두 무주택', '결혼해서 꾸릴 세대 모두 무주택', '본인 무주택', '무주택', '소득', '월소득', '총자산', '자산', '자동차', '청약저축', '청약통장', '거주지역']

/** 경우마다 적힌 이름을 모든 경우에 있는 것과 일부에만 있는 것으로 나눈다. */
export function sortByPresence(cases: readonly (readonly string[])[]) {
  const names = [...new Set(cases.flat())].sort((left, right) => CRITERIA_ORDER.indexOf(left) - CRITERIA_ORDER.indexOf(right))
  const inEvery = names.filter((name) => cases.every((others) => others.includes(name)))
  return { inEvery, inSome: names.filter((name) => !inEvery.includes(name)) }
}

/** 경우마다 무주택을 보는 범위가 다르면 한쪽 범위로 읽히지 않게 이름만 남긴다. */
function sameHomelessName(cases: readonly (readonly string[])[]) {
  const scopes = new Set(cases.flat().filter((name) => name.endsWith('무주택')))
  return scopes.size > 1 ? cases.map((own) => own.map((name) => name.endsWith('무주택') ? '무주택' : name)) : cases
}
