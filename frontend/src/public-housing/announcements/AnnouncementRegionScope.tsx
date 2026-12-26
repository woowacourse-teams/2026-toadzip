import { Icon } from '../../design-system/components/Icon'
import styles from './AnnouncementRegionScope.module.css'

/** 지금 보는 공고가 어느 지역 것인지 알리고 바꾸는 줄. 지도에서 지역을 골랐으면 그 지역의 단지 목록으로도 잇는다. */
export function AnnouncementRegionScope({ regions, selected, onSelect, complexes }: {
  readonly regions: readonly { readonly code: string; readonly name: string }[]
  /** 전국이면 null */
  readonly selected: string | null
  readonly onSelect: (code: string | null) => void
  readonly complexes: { readonly regionName: string; readonly count: number | null; readonly onOpen: () => void } | null
}) {
  return <div className={styles.scope}>
    <div className={styles.choices} role="group" aria-label="공고 지역">
      {[{ code: null, name: '전국' }, ...regions].map(({ code, name }) => <button key={code ?? 'all'} type="button"
        aria-pressed={selected === code} onClick={() => { if (selected !== code) onSelect(code) }}>{name}</button>)}
    </div>
    {complexes && <button type="button" className={styles.complexes} aria-label={`${complexes.regionName} 단지 목록 보기`} onClick={complexes.onOpen}>
      단지{complexes.count !== null && ` ${complexes.count.toLocaleString('ko-KR')}곳`} 보기<Icon name="right" size={16} />
    </button>}
  </div>
}
