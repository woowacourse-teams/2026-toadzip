/** 보증금에 쓸 수 있는 돈(원)과 모자란 보증금을 빌릴 때의 연 금리(%). 금리를 모르면 null */
export interface Budget {
  readonly cash: number
  readonly loanRate: number | null
}

export interface LeaseAmount {
  readonly deposit: number | null
  readonly monthlyRent: number | null
}

export interface MonthlyCost {
  /** 가진 돈으로 모자란 보증금 */
  readonly loan: number
  /** 한 달 이자. 빌릴 돈이 있는데 금리를 모르면 null */
  readonly interest: number | null
  /** 월세와 이자를 더한 값. 이자를 모르면 null */
  readonly total: number | null
}

/** 견줄 임대 조건 하나. 신청 대상마다 금액이 다르면 대상마다 하나씩이다. */
export interface CostLease extends LeaseAmount {
  readonly target?: string | null
  /** 같은 대상이 보증금을 공고의 최대 금액까지 올렸을 때의 조건 */
  readonly raised?: LeaseAmount | null
}

/** 보증금을 공고의 최대 금액까지 올렸을 때의 보증금·월세와 월 부담 */
export interface RaisedCost {
  readonly deposit: number
  readonly monthlyRent: number
  readonly cost: MonthlyCost
}

export interface LowestCost {
  readonly cost: MonthlyCost
  /** 같은 대상의 보증금 최대 전환 조건과 그 월 부담 */
  readonly raised: RaisedCost | null
  /** 이 값이 나오는 대상. 여러 대상이 모두 같은 값이거나 대상을 모르면 비어 있다. */
  readonly targets: readonly string[]
}

/** 월세가 없는 유형(장기전세)은 월세를 모르는 것이 아니라 0원이다. */
export function leaseAmounts(leases: readonly CostLease[], paysRent: boolean): readonly CostLease[] {
  return leases.map(({ target, deposit, monthlyRent }) => ({ target, deposit, monthlyRent: paysRent ? monthlyRent : 0 }))
}

export function isCalculable({ deposit, monthlyRent }: LeaseAmount) {
  return deposit !== null && monthlyRent !== null
}

/** 관리비를 모르는 단지가 더 싸 보이지 않게 관리비는 더하지 않는다. 보증금이나 월세를 모르면 계산하지 않는다. */
export function monthlyCost({ deposit, monthlyRent }: LeaseAmount, { cash, loanRate }: Budget): MonthlyCost | null {
  if (deposit === null || monthlyRent === null) return null
  const loan = Math.max(0, deposit - cash)
  if (loan === 0) return { loan, interest: 0, total: monthlyRent }
  if (loanRate === null) return { loan, interest: null, total: null }
  const interest = Math.round(loan * loanRate / 100 / 12)
  return { loan, interest, total: monthlyRent + interest }
}

/**
 * 신청 대상마다 금액이 다르면 한 달에 드는 돈이 가장 적은 대상의 값. 금리를 몰라 견줄 수 없으면 빌릴 돈, 그다음 월세가 가장 적은 대상이다.
 * 금리를 비워도 가진 돈으로 보증금이 되는 대상은 값이 나오므로 그쪽을 먼저 본다.
 * 최대 전환은 따로 견주지 않고 고른 대상의 것을 쓴다. 다른 대상의 값과 나란히 두면 보증금을 올려 더 비싸진 것처럼 보인다.
 */
export function lowestMonthlyCost(leases: readonly CostLease[], budget: Budget): LowestCost | null {
  const costs = leases.flatMap((lease) => leaseCost(lease, budget) ?? [])
  if (costs.length === 0) return null
  const lowest = costs.reduce((low, one) => compareLeases(one, low) < 0 ? one : low)
  const same = costs.filter((one) => compareLeases(one, lowest) === 0)
  const names = new Set(same.flatMap(({ target }) => target?.trim() || []))
  return { cost: lowest.cost, raised: lowest.raised, targets: same.length < leases.length || leases.length === 1 ? [...names] : [] }
}

function leaseCost(lease: CostLease, budget: Budget) {
  const cost = monthlyCost(lease, budget)
  const raised = lease.raised && monthlyCost(lease.raised, budget)
  return cost && { target: lease.target, monthlyRent: lease.monthlyRent, cost, raised: raised ? { deposit: lease.raised!.deposit!, monthlyRent: lease.raised!.monthlyRent!, cost: raised } : null }
}

type LeaseCost = NonNullable<ReturnType<typeof leaseCost>>

function compareLeases(left: LeaseCost, right: LeaseCost) {
  return compareCosts(left.cost, right.cost) || compare(left.monthlyRent, right.monthlyRent)
    || compareCosts(left.raised?.cost, right.raised?.cost) || compare(left.raised?.monthlyRent, right.raised?.monthlyRent)
}

function compareCosts(left: MonthlyCost | undefined, right: MonthlyCost | undefined) {
  return compare(left?.total, right?.total) || compare(left?.loan, right?.loan)
}

/** 모르는 값은 가장 큰 값으로 본다. */
function compare(left: number | null | undefined, right: number | null | undefined) {
  if (left == null || right == null) return Number(left == null) - Number(right == null)
  return left - right
}
