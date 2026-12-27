import type { ReactNode } from 'react'
import { buttonClassName } from '../../design-system/components/buttonClassName'
import styles from './ConditionCallout.module.css'

/** 내 조건 비교로 이끄는 상자. 공고 목록과 상세에서 같은 모양으로 눈에 띄게 한다. */
export function ConditionCallout({ title, description, action, quiet = false, onClick }: {
  readonly title: ReactNode
  readonly description?: ReactNode
  /** 단추에 적는 말. 상자 어디를 눌러도 같은 일을 한다. */
  readonly action: string
  /** 같은 화면의 다른 상자가 먼저 눌려야 할 때 주색을 뺀다 */
  readonly quiet?: boolean
  readonly onClick: () => void
}) {
  return (
    <button type="button" className={styles.callout} data-quiet={quiet || undefined} onClick={onClick}>
      <span className={styles.symbol} aria-hidden="true"><img src="/logo-bok-search.svg" alt="" width={24} height={24} draggable={false} /></span>
      <span className={styles.text}>
        <strong>{title}</strong>
        {description && <span>{description}</span>}
      </span>
      <span className={buttonClassName({ size: 'sm', variant: quiet ? 'secondary' : 'primary' }, styles.action)} aria-hidden="true">{action}</span>
    </button>
  )
}
