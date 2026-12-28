import { useState } from 'react'
import { Icon } from '../../design-system/components/Icon'
import tableStyles from '../detail/HousingAmountTable.module.css'
import { commonFeesByArea } from './maintenanceLabel.ts'
import styles from './MaintenanceFees.module.css'

/** 전용면적이 이보다 많으면 이만큼만 먼저 보인다. */
const SHOWN_AREAS = 5

/** 단지의 한 달 공용관리비. 전용면적마다 다르고, 모르는 단지에는 보이지 않는다. */
export function MaintenanceFees({ housingTypes }: {
  readonly housingTypes: readonly { readonly exclusiveArea: number | null, readonly maintenanceFee: number | null }[]
}) {
  const [showsAll, setShowsAll] = useState(false)
  const commonFees = commonFeesByArea(housingTypes)
  const shown = showsAll || commonFees.length <= SHOWN_AREAS + 1 ? commonFees : commonFees.slice(0, SHOWN_AREAS)
  if (commonFees.length === 0) return null
  return (
    <section className={tableStyles.section}>
      <h3>관리비</h3>
      <table className={`${tableStyles.table} ${styles.common}`}>
        <caption className={tableStyles.visuallyHidden}>전용면적별 공용관리비</caption>
        <thead><tr><th scope="col">전용면적</th><th scope="col">공용관리비</th></tr></thead>
        <tbody>
          {shown.map(({ area, fee }) => <tr key={area} className={tableStyles.row}>
            <th scope="row">{area}</th>
            <td>약 {fee}</td>
          </tr>)}
          {shown.length < commonFees.length && <tr><td colSpan={2} className={tableStyles.moreCell}>
            <button type="button" className={tableStyles.more} onClick={() => setShowsAll(true)}>
              공용관리비 {commonFees.length - shown.length}개 더 보기<Icon name="down" size={16} />
            </button>
          </td></tr>}
        </tbody>
      </table>
      <p className={tableStyles.note}>출처 K-apt</p>
    </section>
  )
}
