import { formatHousingMoneyReadable } from '../../housing/housingMoney.ts'

export interface ConditionClause {
  /** 누가 신청할 수 있는지. '무주택자 19~39세 미혼' */
  readonly who: string
  /** 소득·자산·차량·청약저축 같은 나머지 기준 */
  readonly limits: readonly string[]
}

/** 소득이 있는지만 적은 조각. '소득 無', '소득(×)' */
const INCOME_MARK = /^소득\s*(?:([無×])|([有○])|\(([×無])\)|\(([○有])\))$/

/** 같은 대상을 소득이 있는지로 나눠 모집할 때, 대상 이름 뒤에 붙일 말 */
export function incomeSuffix(condition: string | null) {
  for (const clause of condition?.split(/\s·\s/) ?? []) {
    const mark = INCOME_MARK.exec(clause.trim())
    if (mark) return mark[1] || mark[3] ? '(소득 없음)' : '(소득 있음)'
  }
  return ''
}

/**
 * 소득 비율이 적혀 있으면 무엇을 100%로 보는지. 통합공공임대만 기준 중위소득을 쓰고 나머지 공공임대는 도시근로자 월평균소득을 쓴다.
 */
export function incomeRatioBasis(condition: string, rentalTypeLabel: string) {
  if (!/소득[^·,]*\d+%/.test(condition)) return null
  const basis = rentalTypeLabel.includes('통합공공임대') ? '정부가 정한 기준 중위소득' : '도시근로자 가구의 월평균소득'
  return `소득 비율은 ${basis}을 100%로 본 값이에요. 가구원 수마다 금액이 달라요.`
}

/**
 * 한 문단으로 온 신청 자격을 경우마다 한 줄씩 나눈다. 원문은 경우를 ' · '로, 그 안의 기준을 쉼표로 잇는다.
 * 괄호 안의 쉼표('소득 100%(1인 120%, 2인 110%)')와 금액의 쉼표는 나누는 자리가 아니다.
 */
export function conditionClauses(condition: string): readonly ConditionClause[] {
  return condition.split(/\s·\s/).map((clause) => clause.trim())
    // '청년(소득 없음)'처럼 대상 이름에 이미 적힌 말이다.
    .filter((clause) => clause && !INCOME_MARK.test(clause))
    .map((clause) => {
      const [who, ...limits] = clause.split(/,\s+(?![^(]*\))/).map(readableAmounts)
      // 문장을 나누면 '성년자이며'처럼 잇는 말이 끝에 남는다.
      return { who: who.replace(/이며$/, ''), limits }
    })
}

/**
 * 나눈 경우 가운데 하나만 맞으면 되는지. 원문은 모두에게 걸리는 공통 조건도 ' · '로 앞에 붙이므로, 나뉘었다는 것만으로는 알 수 없다.
 * 하나만 맞으면 되는 경우들은 무주택·미혼 같은 기준을 저마다 되풀이해 적는다. 되풀이한 기준이 둘 이상일 때만 그렇다고 본다.
 */
export function anyCaseQualifies(clauses: readonly ConditionClause[]) {
  if (clauses.length < 2) return false
  const criteria = clauses.map(({ who, limits }) => new Set([who, ...limits]))
  return [...criteria[0]].filter((criterion) => criteria.every((others) => others.has(criterion))).length >= 2
}

/** '25,100만원'처럼 억을 넘긴 금액을 다른 화면과 같은 '2억 5,100만원'으로 적는다. */
function readableAmounts(text: string) {
  return text.replace(/\d{1,3}(?:,\d{3})+만\s?원/g, (amount) => {
    const value = Number(amount.replace(/\D/g, ''))
    return value >= 10_000 ? formatHousingMoneyReadable(value * 10_000) : amount
  }).replace(/소득\s?업무 종사/, '소득 있는 일을 한 기간').trim()
}
