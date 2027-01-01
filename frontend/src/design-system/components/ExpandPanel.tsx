import type { ReactNode } from 'react'
import styles from './ExpandPanel.module.css'

/** 단추로 펼치고 접는 내용. 단추는 쓰는 곳에서 `aria-expanded`와 `aria-controls`로 잇는다. */
export function ExpandPanel({ id, open, children }: { readonly id: string, readonly open: boolean, readonly children: ReactNode }) {
  return <div id={id} className={styles.panel} data-open={open || undefined} inert={!open}>
    <div>{children}</div>
  </div>
}
