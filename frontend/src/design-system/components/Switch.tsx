import type { ComponentPropsWithRef } from 'react'
import styles from './Switch.module.css'

export type SwitchProps = Omit<ComponentPropsWithRef<'button'>, 'onChange' | 'onClick' | 'role' | 'type' | 'children' | 'aria-checked' | 'aria-label'> & {
  /** 스위치만 보이므로 무엇을 켜고 끄는지 읽어 줄 이름. */
  label: string
  checked: boolean
  onChange: (checked: boolean) => void
}

/** 바로 적용되는 켜짐·꺼짐 설정. 눌러서 한 번 실행하는 일은 Button을 쓴다. */
export function Switch({ label, checked, onChange, className, ...props }: SwitchProps) {
  return (
    <button
      {...props}
      // 관리자 기본 버튼 규칙(높이·여백·테두리)을 받으면 알약 모양이 둥근 사각형으로 늘어나므로 공용 부품으로 표시한다.
      data-design-system=""
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={label}
      className={className ? `${styles.root} ${className}` : styles.root}
      onClick={() => onChange(!checked)}
    >
      <span className={styles.thumb} aria-hidden="true" />
    </button>
  )
}
