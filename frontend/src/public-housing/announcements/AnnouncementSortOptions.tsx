import type { AnnouncementSearchFilters } from '../../housing/publicHousingRepository.ts'
import styles from './AnnouncementSortOptions.module.css'

type AnnouncementSort = NonNullable<AnnouncementSearchFilters['sort']>

const OPTIONS = [
  { value: 'DEADLINE', label: '마감 임박순' },
  { value: 'LATEST', label: '최근 올라온 순' },
] as const satisfies readonly { value: AnnouncementSort; label: string }[]

/** 공고 목록의 순서를 고른다. 공고를 거르는 조건이 아니므로 필터 창이 아니라 목록 바로 위에 두고, 누르면 바로 바꾼다. */
export function AnnouncementSortOptions({ sort = 'DEADLINE', onChange }: {
  readonly sort?: AnnouncementSort
  readonly onChange: (sort: AnnouncementSort) => void
}) {
  return (
    <div className={styles.options} role="group" aria-label="공고 정렬">
      {OPTIONS.map(({ value, label }) => (
        <button key={value} className={styles.option} type="button" aria-pressed={sort === value}
          onClick={() => { if (sort !== value) onChange(value) }}>
          <span className={styles.label} data-label={label}>{label}</span>
        </button>
      ))}
    </div>
  )
}
