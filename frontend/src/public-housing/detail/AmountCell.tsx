import { useState } from 'react'
import { depositLabel, formatHousingMoneyReadable, formatHousingMoneyWon } from '../../housing/housingMoney'
import { MISSING_DATA_LABEL } from '../../housing/missingData'
import styles from './AmountCell.module.css'

/** 표 한 칸에 드는 금액. 보증금은 만원 아래를 버리고 월세는 원 단위까지 보인다. 정확한 금액은 title로 남긴다. */
export function AmountCell({ kind, values }: {
  readonly kind: 'deposit' | 'rent'
  /** 여럿이면 가장 낮은 금액을 보인다. */
  readonly values: readonly (number | null)[]
}) {
  const known = values.filter((value): value is number => value !== null && Number.isFinite(value) && value >= 0)
  const lowest = known.length === 0 ? null : Math.min(...known)
  const label = lowest === null ? MISSING_DATA_LABEL : kind === 'deposit' ? depositLabel(lowest) : formatHousingMoneyWon(lowest)
  if (lowest === null) return <span className={styles.missing}>{label}</span>
  return <AmountText label={label} title={formatHousingMoneyReadable(lowest)} />
}

/** 표의 큰 금액. 값이 바뀌면 새로 그려 잠깐 짚어 준다. 처음 열 때는 움직이지 않는다. */
export function AmountText({ label, title }: { readonly label: string, readonly title?: string }) {
  const [shown, setShown] = useState({ label, changed: false })
  if (shown.label !== label) setShown({ label, changed: true })
  return <span key={label} className={styles.amount} data-changed={shown.changed || undefined} title={title}>{label}</span>
}
