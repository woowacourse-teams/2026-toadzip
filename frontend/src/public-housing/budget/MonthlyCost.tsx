import { Fragment, useEffect, useRef, useState } from 'react'
import { Icon } from '../../design-system/components/Icon'
import { lowestMonthlyCost, type CostLease, type LeaseAmount } from '../../housing/monthlyCost.ts'
import { AmountText } from '../detail/AmountCell.tsx'
import tableStyles from '../detail/HousingAmountTable.module.css'
import { BudgetDialog } from './BudgetDialog.tsx'
import styles from './MonthlyCost.module.css'
import { budgetLabel, costFormula, monthlyCostLabel, raisedCostLabel, targetBasis, type MonthlyCostLabel } from './monthlyCostLabel.ts'
import { useBudget } from './useBudget.ts'

/** 금액 표 위에서 보증금에 쓸 자금과 금리를 넣거나 고치는 줄 */
export function MonthlyCostBar({ paysRent }: { readonly paysRent: boolean }) {
  const budget = useBudget()
  const [editing, setEditing] = useState(false)
  const formula = costFormula(paysRent)
  const barRef = useRef<HTMLDivElement>(null)
  const calculatedRef = useRef(false)
  useEffect(() => {
    if (calculatedRef.current && budget && barRef.current) showFirstCost(barRef.current)
    calculatedRef.current = false
  }, [budget])
  return <div ref={barRef} className={`${styles.budget} ph-no-capture`}>
    <button type="button" className={styles.bar} aria-haspopup="dialog" onClick={() => setEditing(true)}>
      <span className={styles.barText}>
        <strong>월 부담 계산</strong>
        <span>{budget ? budgetLabel(budget) : formula}</span>
      </span>
      <span className={styles.edit}>{budget ? '수정' : '계산하기'}<Icon name="right" size={16} /></span>
    </button>
    {budget && <p className={styles.formula}>{budget.loanRate === null ? '금리를 넣으면 월 이자까지 계산해요.' : `${formula} · 관리비 제외`}</p>}
    {editing && <BudgetDialog budget={budget} formula={formula} onCalculate={() => { calculatedRef.current = true }} onClose={() => setEditing(false)} />}
  </div>
}

/** 계산한 첫 값이 화면 밖이면 보일 만큼만 내린다. */
function showFirstCost(bar: HTMLElement) {
  const first = [...document.querySelectorAll('[data-monthly-cost]')].find((cost) => bar.compareDocumentPosition(cost) & Node.DOCUMENT_POSITION_FOLLOWING)
  const calm = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
  first?.scrollIntoView?.({ block: 'nearest', behavior: calm ? 'auto' : 'smooth' })
}

/** 금액 표에서 집·주택형 한 줄 아래에 붙는 월 부담. 신청 대상마다 다르면 가장 낮은 대상의 값이다. */
export function MonthlyCostRow({ name, columns, leases, targetSettled = false }: {
  /** 어느 줄의 월 부담인지 화면 낭독기에 알리는 이름 */
  readonly name: string
  readonly columns: number
  readonly leases: readonly CostLease[]
  /** 위에서 신청 대상을 골랐거나 공고의 대상이 하나뿐이라, 줄마다 누구의 값인지 되풀이하지 않아도 되는지 */
  readonly targetSettled?: boolean
}) {
  const budget = useBudget()
  // 값을 처음 넣어 줄이 생길 때만 나타나는 움직임을 준다. 이미 넣고 들어온 화면은 움직이지 않는다.
  const [startedEmpty] = useState(budget === null)
  const lowest = budget && lowestMonthlyCost(leases, budget)
  if (!lowest) return null
  const { cost, raised, targets } = lowest
  const target = targetSettled && leases.length === 1 ? [] : targetBasis(targets)
  return <tr className={`${tableStyles.costRow} ph-no-capture`}>
    <td colSpan={columns}>
      <div className={styles.costs} data-monthly-cost data-appearing={startedEmpty || undefined}>
        <CostLine rowName={name} label={withTarget(monthlyCostLabel(cost, { rounded: true }), target)} />
        {raised && <CostLine rowName={name} label={raisedCostLabel(raised)} raised />}
      </div>
    </td>
  </tr>
}

function withTarget(label: MonthlyCostLabel, target: readonly string[]): MonthlyCostLabel {
  if (target.length === 0) return label
  const [first = [], ...rest] = label.basis
  return { ...label, basis: [[...target, ...first], ...rest] }
}

function CostLine({ rowName, label: { name, amount, basis }, raised = false }: {
  readonly rowName: string
  readonly label: MonthlyCostLabel
  /** 보증금을 올린 값인지 */
  readonly raised?: boolean
}) {
  return <div className={styles.cost} data-raised={raised || undefined}>
    <span className={styles.name}><span className={tableStyles.visuallyHidden}>{rowName} </span>{name}</span>
    {amount !== null && <AmountText label={amount} />}
    <Basis lines={basis} />
  </div>
}

/** 펼친 내용에서 임대 조건 하나의 월 부담 */
export function LeaseMonthlyCost({ lease }: { readonly lease: LeaseAmount }) {
  const budget = useBudget()
  const lowest = budget && lowestMonthlyCost([lease], budget)
  if (!lowest) return null
  const { name, amount, basis } = monthlyCostLabel(lowest.cost)
  return <div className={`${styles.leaseCost} ph-no-capture`}>
    <span className={styles.name}>{name}</span>{amount !== null && <> <strong>{amount}</strong></>}
    <Basis lines={basis} />
  </div>
}

/** 좁은 화면에서 이름과 금액이 갈라지지 않고 가운뎃점 뒤에서만 줄을 바꾼다. */
function Basis({ lines }: { readonly lines: MonthlyCostLabel['basis'] }) {
  return lines.map((parts) => <small key={parts.join()} className={styles.basis}>
    {parts.map((part, index) => <Fragment key={part}>{index > 0 && ' '}<span className={styles.part}>{part}{index < parts.length - 1 && ' ·'}</span></Fragment>)}
  </small>)
}
