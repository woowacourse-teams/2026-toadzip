import { useId, useRef, useState, type FormEvent, type ReactNode } from 'react'
import { Button } from '../../design-system/components/Button'
import { Icon } from '../../design-system/components/Icon'
import { IconButton } from '../../design-system/components/IconButton'
import { formatHousingMoneyReadable } from '../../housing/housingMoney.ts'
import type { Budget } from '../../housing/monthlyCost.ts'
import { ConditionModal } from '../../user/conditions/ConditionModal.tsx'
import chipStyles from '../detail/ChoiceChips.module.css'
import styles from './BudgetDialog.module.css'
import { HIGHEST_RATE, MOST_CASH, saveBudget } from './useBudget.ts'

const MAN = 10_000
/** 창이 닫히는 데 걸리는 시간 */
const LEAVING_MS = 180
/** 금액을 빨리 넣는 칩(만원) */
const ADDITIONS = [100, 500, 1000]

/** 보증금에 쓸 자금과 대출 금리를 넣는 창. 계산하기를 눌러야 금액 표에 쓰인다. */
export function BudgetDialog({ budget, formula, onCalculate, onClose }: {
  readonly budget: Budget | null
  /** 무엇을 더한 값인지 */
  readonly formula: string
  /** 넣은 값이 표에 쓰이기 직전 */
  readonly onCalculate: () => void
  readonly onClose: () => void
}) {
  const titleId = useId()
  const titleRef = useRef<HTMLHeadingElement>(null)
  const cashRef = useRef<HTMLInputElement>(null)
  const rateRef = useRef<HTMLInputElement>(null)
  const [cash, setCash] = useState(() => budget ? String(budget.cash / MAN) : '')
  const [rate, setRate] = useState(() => budget?.loanRate?.toString() ?? '')
  const [submitted, setSubmitted] = useState(false)
  const cashError = cashProblem(cash)
  const rateError = rateProblem(rate)

  function submit(event: FormEvent) {
    event.preventDefault()
    setSubmitted(true)
    if (cashError) return cashRef.current?.focus()
    if (rateError) return rateRef.current?.focus()
    close({ cash: Number(cash) * MAN, loanRate: rate === '' ? null : Number(rate) })
  }

  /** 창이 걷힌 뒤에 값을 바꿔, 표의 금액이 바뀌는 모습이 창에 가려지지 않게 한다. */
  function close(next: Budget | null) {
    onClose()
    window.setTimeout(() => { if (next) onCalculate(); saveBudget(next) }, LEAVING_MS)
  }

  return <ConditionModal variant="sheet" labelledBy={titleId} focusRef={titleRef} onCancel={onClose}>
    <form className={styles.content} noValidate onSubmit={submit}>
      <div className={styles.heading}>
        <h2 id={titleId} ref={titleRef} tabIndex={-1}>월 부담 계산</h2>
        <IconButton label="월 부담 계산 닫기" onClick={onClose}><Icon name="close" size={24} /></IconButton>
      </div>
      <Field label="보증금에 쓸 자금" unit="만원" error={submitted ? cashError : null} hint={Number(cash) >= MAN && !cashError ? formatHousingMoneyReadable(Number(cash) * MAN) : null}>
        {(props) => <input {...props} ref={cashRef} inputMode="numeric" placeholder="예) 2000" value={cash}
          onChange={(event) => setCash(withoutCommas(event.target.value))} />}
      </Field>
      <div className={`${chipStyles.chips} ${styles.additions}`}>
        {ADDITIONS.map((amount) => <button key={amount} type="button" aria-label={`${amount.toLocaleString('ko-KR')}만원 더하기`}
          onClick={() => setCash((current) => cashProblem(current || '0') === MAN_ONLY ? current : String(Number(current) + amount))}>+{amount.toLocaleString('ko-KR')}만</button>)}
      </div>
      <Field label="대출 금리" optional unit="연 %" error={submitted ? rateError : null} hint="금리를 비우면 부족한 보증금까지만 계산해요.">
        {(props) => <input {...props} ref={rateRef} inputMode="decimal" placeholder="예) 4.0" value={rate}
          onChange={(event) => setRate(event.target.value.trim().replace(',', '.'))} />}
      </Field>
      <p className={styles.basis}>{formula} · 관리비 제외<br />입력값은 이 브라우저에만 저장돼요.</p>
      <div className={styles.actions}>
        <Button type="submit" size="lg">계산하기</Button>
        {budget && <button type="button" className={styles.clear} onClick={() => close(null)}>입력값 지우기</button>}
      </div>
    </form>
  </ConditionModal>
}

interface FieldInputProps {
  readonly id: string
  readonly className: string
  readonly autoComplete: 'off'
  readonly 'aria-describedby': string
  readonly 'aria-invalid': boolean
}

function Field({ label, optional = false, unit, hint, error, children }: {
  readonly label: string
  readonly optional?: boolean
  readonly unit: string
  readonly hint: string | null
  readonly error: string | null
  readonly children: (props: FieldInputProps) => ReactNode
}) {
  const id = useId()
  return <div className={styles.field}>
    <label htmlFor={id}>{label}{optional && <small> 선택</small>}</label>
    <div className={styles.control}>
      {children({ id, className: styles.input, autoComplete: 'off', 'aria-describedby': `${id}-unit ${id}-note`, 'aria-invalid': error !== null })}
      <span id={`${id}-unit`} className={styles.unit}>{unit}</span>
    </div>
    <p id={`${id}-note`} className={styles.fieldNote} data-error={error !== null || undefined} role={error !== null ? 'alert' : undefined}>{error ?? hint}</p>
  </div>
}

const MAN_ONLY = '만원 단위 숫자로 입력해 주세요.'

/** 쉼표와 앞의 0만 지운다. 1500.5나 5억에서 글자를 지우면 다른 금액이 되므로 남겨 두고 알린다. */
function withoutCommas(text: string) {
  return text.replace(/[,\s]/g, '').replace(/^0+(?=\d)/, '')
}

function cashProblem(cash: string) {
  if (cash === '') return '0 이상의 금액을 입력해 주세요.'
  if (!/^\d+$/.test(cash)) return MAN_ONLY
  return Number(cash) * MAN > MOST_CASH ? `${formatHousingMoneyReadable(MOST_CASH)} 이하로 입력해 주세요.` : null
}

/** 금리는 비워도 된다. */
function rateProblem(rate: string) {
  if (rate === '') return null
  if (!/^(\d+\.?\d*|\.\d+)$/.test(rate)) return '0 이상의 금리를 입력해 주세요.'
  return Number(rate) > HIGHEST_RATE ? `${HIGHEST_RATE} 이하의 금리를 입력해 주세요.` : null
}
