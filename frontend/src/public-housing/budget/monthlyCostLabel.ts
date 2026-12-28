import { depositLabel, formatHousingMoneyReadable, formatHousingMoneyWon } from '../../housing/housingMoney.ts'
import type { Budget, MonthlyCost, RaisedCost } from '../../housing/monthlyCost.ts'

/** 월 부담 한 줄. 견주는 자리의 금액은 언제나 한 달 금액이고, 한 번에 드는 부족한 보증금은 그 자리에 두지 않는다. */
export interface MonthlyCostLabel {
  readonly name: string
  /** 한 달 금액. 금리를 몰라 셈할 수 없으면 null */
  readonly amount: string | null
  /** 어떻게 나온 값인지. 줄마다 나눠 적는다. */
  readonly basis: readonly (readonly string[])[]
}

/** 표의 보증금은 만원 아래를 버리므로, 표에서는 부족한 보증금도 같은 자리까지만 적어 빼 봐도 맞게 한다. */
export function monthlyCostLabel(cost: MonthlyCost, { rounded = false }: { readonly rounded?: boolean } = {}): MonthlyCostLabel {
  const shortage = `부족한 보증금 ${rounded ? depositLabel(cost.loan) : formatHousingMoneyReadable(cost.loan)}`
  if (cost.interest === null || cost.total === null) return { name: shortage, amount: null, basis: [] }
  return { name: '예상 월 부담', amount: formatHousingMoneyWon(cost.total), basis: [costBasis(cost, cost.interest, shortage)] }
}

/** 표에서 보증금을 공고의 최대 금액까지 올렸을 때의 줄. 표에 없는 보증금과 월세를 함께 적는다. */
export function raisedCostLabel({ deposit, monthlyRent, cost }: RaisedCost): MonthlyCostLabel {
  const name = '보증금 최대 전환 시'
  const raisedDeposit = `보증금 ${depositLabel(deposit)}`
  const rent = `월세 ${formatHousingMoneyWon(monthlyRent)}`
  const { name: shortage, amount, basis } = monthlyCostLabel(cost, { rounded: true })
  if (amount === null) return { name, amount: rent, basis: [[raisedDeposit, shortage]] }
  return { name, amount, basis: cost.loan === 0 ? [[raisedDeposit, rent, ...basis.flat()]] : [[raisedDeposit, rent], ...basis] }
}

function costBasis({ loan, total }: MonthlyCost, interest: number, shortage: string) {
  if (loan === 0) return [total === 0 ? '월세·이자 없음' : '이자 없음']
  // 월세가 없으면 월 이자가 곧 월 부담이라 같은 금액을 두 번 적지 않는다.
  if (interest === total) return [`${shortage}의 월 이자`]
  return [shortage, `월 이자 ${formatHousingMoneyWon(interest)}`]
}

export function targetBasis(targets: readonly string[]) {
  if (targets.length === 0) return []
  return [targets.length > 2 ? `${targets[0]} 외 ${targets.length - 1}개 대상 기준` : `${targets.join(' · ')} 기준`]
}

/** 무엇을 더한 값인지. 월세가 없는 장기전세는 이자뿐이다. */
export function costFormula(paysRent: boolean) {
  return paysRent ? '월세 + 부족한 보증금의 월 이자' : '부족한 보증금의 월 이자'
}

export function budgetLabel({ cash, loanRate }: Budget) {
  return `보증금에 쓸 자금 ${formatHousingMoneyReadable(cash)} · ${loanRate === null ? '금리 미입력' : `연 ${loanRate}%`}`
}
