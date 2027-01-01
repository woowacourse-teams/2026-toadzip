import { useRef, type PointerEvent } from 'react'
import { Icon } from '../../design-system/components/Icon'
import styles from './RegionBoundaryControl.module.css'

interface Props {
  /** header는 목록 제목 옆, collapsed는 목록을 접었을 때 지역을 알리고 목록을 다시 여는 자리다. */
  readonly presentation: 'header' | 'collapsed'
  readonly name: string
  /** 좁은 자리에서는 가장 좁은 지역 이름만 보인다. */
  readonly shortName: string
  readonly complexCount: number | null
  readonly status: 'idle' | 'loading' | 'ready' | 'error'
  readonly canRecenter: boolean
  readonly listExpanded: boolean
  /** 접힌 막대를 밀어 올려 목록을 편다. 목록을 끌어내려 접는 모바일에서 쓴다. */
  readonly swipeable?: boolean
  readonly onOpenList: () => void
  readonly onRecenter: () => void
  readonly onClear: () => void
  readonly onRetry: () => void
}

const SWIPE_UP_PX = 24

export function RegionBoundaryControl({ presentation, name, shortName, complexCount, status, canRecenter, listExpanded, swipeable = false, onOpenList, onRecenter, onClear, onRetry }: Props) {
  const collapsed = presentation === 'collapsed'
  const swipeFrom = useRef<number | null>(null)
  const swipe = swipeable && collapsed ? {
    onPointerDown: (event: PointerEvent) => { swipeFrom.current = event.isPrimary ? event.clientY : null },
    onPointerMove: (event: PointerEvent) => {
      if (swipeFrom.current === null || swipeFrom.current - event.clientY < SWIPE_UP_PX) return
      swipeFrom.current = null
      onOpenList()
    },
    onPointerUp: () => { swipeFrom.current = null },
    onPointerCancel: () => { swipeFrom.current = null },
  } : null
  return <div className={collapsed ? styles.collapsed : styles.headerAction}
    role={collapsed ? 'region' : undefined} aria-label={collapsed ? '검색 지역 표시' : undefined}
    data-map-bottom-card={collapsed || undefined} data-swipeable={swipe ? '' : undefined} {...swipe}>
    <div className={styles.row}>
      {collapsed && <button type="button" className={styles.reopen}
        id="region-complex-list-trigger" title={name} aria-label={`${name} 단지 목록 보기`}
        aria-expanded={listExpanded} aria-controls="complex-results-panel" onClick={onOpenList}>
        <strong>{shortName}{complexCount !== null && <span>{complexCount.toLocaleString('ko-KR')}곳</span>}</strong><Icon name="down" size={20} />
      </button>}
      <div className={styles.actions}>
        {canRecenter && <button type="button" onClick={onRecenter}>지도 맞추기</button>}
        <button type="button" onClick={onClear}>지역 해제</button>
      </div>
    </div>
    {status === 'error' && <div className={styles.feedback} role="alert">
      <span>지역 경계를 불러오지 못했어요.</span><button type="button" onClick={onRetry}>다시 시도</button>
    </div>}
  </div>
}
