import { Icon } from '../../design-system/components/Icon.tsx'
import { floorPlanCountLabel } from './floorPlanLabel.ts'
import styles from './FloorPlanButton.module.css'

/** 평면도를 여는 글자 단추. `heading`은 절 제목 옆, `row`는 표 아래 줄, `type`은 주택형 이름 옆에 쓴다. */
export function FloorPlanButton({ placement, name, count = 1, autoFocus, onOpen }: {
  readonly placement: 'heading' | 'row' | 'type'
  /** 같은 단추가 여럿일 때 무엇의 평면도인지 붙이는 이름 */
  readonly name?: string
  /** 주택형 하나에 이어진 평면도 수 */
  readonly count?: number
  /** 이 단추를 나타나게 한 단추가 사라졌을 때 초점을 이어받는다. */
  readonly autoFocus?: boolean
  readonly onOpen: () => void
}) {
  const label = floorPlanCountLabel(count)
  return <button type="button" className={`${styles.button} ${styles[placement]}`} autoFocus={autoFocus}
    aria-label={name && `${name} ${label} 보기`} onClick={onOpen}>
    {placement === 'type' ? label : `${label} 보기`}<Icon name="right" />
  </button>
}
