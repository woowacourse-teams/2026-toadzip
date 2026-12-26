import type { ComponentPropsWithRef, ReactNode } from 'react'
import { Icon } from './Icon'
import styles from './ActionRow.module.css'

export type ActionRowProps = Omit<ComponentPropsWithRef<'button'>, 'children'> & {
  readonly children: ReactNode
  /** 제목 아래 보조 설명 */
  readonly description?: ReactNode
}

/** 다른 화면이나 창으로 이어지는 한 줄. 위아래 선과 오른쪽 화살표로 누를 수 있음을 알린다. */
export function ActionRow({ children, description, type = 'button', className, ...props }: ActionRowProps) {
  return (
    <button {...props} type={type} className={[styles.row, className].filter(Boolean).join(' ')}>
      <span className={styles.text}>
        <span className={styles.label}>{children}</span>
        {description && <span className={styles.description}>{description}</span>}
      </span>
      <Icon name="right" size={20} className={styles.arrow} />
    </button>
  )
}
