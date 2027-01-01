import { Icon } from '../../design-system/components/Icon.tsx'
import { rentalTypeDescription } from '../../housing/rentalTypeLabel.ts'
import { RENTAL_TYPE_OPTIONS } from '../../housing/searchFilterOptions.ts'
import styles from './RentalTypeGuide.module.css'

/** 임대유형을 처음 보는 사람이 고르기 전에 뜻을 펼쳐 볼 수 있게 한다. */
export function RentalTypeGuide() {
  return (
    <details className={styles.guide}>
      <summary>임대유형이 어떻게 다른가요?<Icon name="down" size={16} /></summary>
      <dl>
        {RENTAL_TYPE_OPTIONS.map(([value, label]) => {
          const description = rentalTypeDescription(label)
          return description && <div key={value}><dt>{label}</dt><dd>{description}</dd></div>
        })}
      </dl>
    </details>
  )
}
