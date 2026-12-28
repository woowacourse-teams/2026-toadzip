import { useState } from 'react'
import { Icon } from '../../design-system/components/Icon'
import { formatHousingMoneyWon } from '../../housing/housingMoney'
import type { ComplexMaintenance } from '../../housing/publicHousing.ts'
import tableStyles from '../detail/HousingAmountTable.module.css'
import { commonFeesByArea, feeMonths, usageBreakdown } from './maintenanceLabel.ts'
import styles from './MaintenanceFees.module.css'

/** 전용면적이 이보다 많으면 이만큼만 먼저 보인다. */
const SHOWN_AREAS = 5

/** 단지의 한 달 관리비. 전용면적마다 다른 공용관리비와 세대 평균인 개별사용료는 기준이 달라 더하지 않고 나눠 보인다. */
export function MaintenanceFees({ maintenance, housingTypes }: {
  readonly maintenance: ComplexMaintenance
  readonly housingTypes: readonly { readonly exclusiveArea: number | null, readonly maintenanceFee: number | null }[]
}) {
  const [showsAll, setShowsAll] = useState(false)
  const commonFees = commonFeesByArea(housingTypes)
  const shown = showsAll || commonFees.length <= SHOWN_AREAS + 1 ? commonFees : commonFees.slice(0, SHOWN_AREAS)
  const usage = maintenance.averageUsageFee
  if (commonFees.length === 0 && usage === null) return null
  return (
    <section className={tableStyles.section}>
      <h3>관리비</h3>
      {commonFees.length > 0 && <table className={`${tableStyles.table} ${styles.common}`}>
        <caption className={tableStyles.visuallyHidden}>전용면적별 공용관리비</caption>
        <thead><tr><th scope="col">전용면적</th><th scope="col">공용관리비</th></tr></thead>
        <tbody>
          {shown.map(({ area, fee }) => <tr key={area} className={tableStyles.row}>
            <th scope="row">{area}</th>
            <td>{fee}</td>
          </tr>)}
          {shown.length < commonFees.length && <tr><td colSpan={2} className={tableStyles.moreCell}>
            <button type="button" className={tableStyles.more} onClick={() => setShowsAll(true)}>
              공용관리비 {commonFees.length - shown.length}개 더 보기<Icon name="down" size={16} />
            </button>
          </td></tr>}
        </tbody>
      </table>}
      {usage && <dl className={styles.usage}>
        <dt>개별사용료 <span>세대 평균</span></dt>
        <dd>{formatHousingMoneyWon(usage.total)}</dd>
        <dd className={styles.breakdown}>{usageBreakdown(usage)}</dd>
      </dl>}
      <p className={tableStyles.note}>{feeMonths([maintenance.month])} K-apt 기준. 단지 전체 금액을 나눈 어림값이에요.</p>
    </section>
  )
}
