import { Button } from '../../design-system/components/Button'
import styles from './EmptyMapNotice.module.css'

/** 고른 조건에 맞는 단지가 보이는 지도에 하나도 없을 때, 비어 있는 까닭과 되돌리는 방법을 조건 바로 아래에서 알린다. */
export function EmptyMapNotice({ excludesUnknownAmounts, onClearFilters }: {
  /** 가격으로 거르는 중이면 금액을 모르는 단지도 빠진다 */
  readonly excludesUnknownAmounts: boolean
  readonly onClearFilters: () => void
}) {
  return <div className={styles.notice} role="status">
    <div>
      <strong>이 지도에는 조건에 맞는 단지가 없어요</strong>
      <p>지도를 옮기거나 조건을 줄여 보세요.{excludesUnknownAmounts && ' 금액을 모르는 단지는 뺐어요.'}</p>
    </div>
    <Button size="sm" variant="secondary" onClick={onClearFilters}>조건 지우기</Button>
  </div>
}
