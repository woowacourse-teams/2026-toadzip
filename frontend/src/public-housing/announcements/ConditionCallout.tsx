import type { ReactNode } from 'react'
import buttonStyles from '../../design-system/components/Button.module.css'
import styles from './ConditionCallout.module.css'

/** 내 조건 비교로 이끄는 상자. 공고 목록과 상세에서 같은 모양으로 눈에 띄게 한다. */
export function ConditionCallout({ title, description, action, onClick }: {
  readonly title: ReactNode
  readonly description?: ReactNode
  /** 단추에 적는 말. 상자 어디를 눌러도 같은 일을 한다. */
  readonly action: string
  readonly onClick: () => void
}) {
  return (
    <button type="button" className={styles.callout} onClick={onClick}>
      <span className={styles.symbol} aria-hidden="true"><img src="/logo-bok-search.svg" alt="" width={24} height={24} draggable={false} /></span>
      <span className={styles.text}>
        <strong>{title}</strong>
        {description && <span>{description}</span>}
      </span>
      <span className={`${styles.action} ${buttonStyles.root} ${buttonStyles.sm}`} aria-hidden="true">{action}</span>
    </button>
  )
}
