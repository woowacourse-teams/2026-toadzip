import { Fragment, useState } from 'react'
import { Icon } from '../../design-system/components/Icon'
import { formatAreaWithPyeong } from '../../housing/housingArea'
import type { AnnouncementHome, AnnouncementHomeLease } from '../../housing/publicHousing.ts'
import { conversionLabel, homeName, homeNote, leaseConversions } from '../../housing/recruitedHome'
import { LeaseMonthlyCost, MonthlyCostRow } from '../budget/MonthlyCost'
import { AmountCell } from './AmountCell'
import { AmountDisclosure, TargetAmounts } from './HousingAmountTable'
import styles from './HousingAmountTable.module.css'

/** 한 건물에 집이 많으면 이만큼만 먼저 보인다. 다음 건물과 아래 내용이 멀어지지 않게 한다. */
const FIRST_HOMES = 5

export interface HomeAmount {
  readonly key: string
  readonly home: AnnouncementHome
  /** 견줄 임대 조건. 여럿이면 가장 낮은 금액을 보인다. */
  readonly leases: readonly AnnouncementHomeLease[]
}

/** 한 건물에서 모집하는 집마다 면적과 금액을 견주는 표 */
export function HomeAmountTable({ caption, homes, targetSettled }: {
  readonly caption: string
  readonly homes: readonly HomeAmount[]
  /** 신청 대상을 이미 골랐거나 하나뿐인지 */
  readonly targetSettled: boolean
}) {
  const [showsAll, setShowsAll] = useState(false)
  const shown = showsAll || homes.length <= FIRST_HOMES + 1 ? homes : homes.slice(0, FIRST_HOMES)
  return <table className={`${styles.table} ${styles.homes}`}>
    <caption className={styles.visuallyHidden}>{caption}</caption>
    <thead><tr><th scope="col">호수</th><th scope="col">보증금</th><th scope="col">월세</th></tr></thead>
    <tbody>
      {shown.map(({ key, home, leases }) => {
        const note = homeNote(home)
        return <Fragment key={key}>
          <tr className={styles.row}>
            <th scope="row">
              <span className={styles.area}>
                {homeName(home)}
                <small>{areaLabel(home.exclusiveArea)}</small>
                {note && <small>{note}</small>}
              </span>
            </th>
            <td><AmountCell kind="deposit" values={leases.map(({ deposit }) => deposit)} /></td>
            <td><AmountCell kind="rent" values={leases.map(({ monthlyRent }) => monthlyRent)} /></td>
          </tr>
          <MonthlyCostRow name={homeName(home)} columns={3} targetSettled={targetSettled}
            leases={leases.map((lease) => ({ ...lease, raised: leaseConversions(lease).find(({ kind }) => kind === 'most') }))} />
        </Fragment>
      })}
      {shown.length < homes.length && <tr><td colSpan={3} className={styles.moreCell}>
        <button type="button" className={styles.more} onClick={() => setShowsAll(true)}>
          {(homes.length - shown.length).toLocaleString('ko-KR')}호 더 보기<Icon name="down" size={16} />
        </button>
      </td></tr>}
    </tbody>
  </table>
}

/** 신청 대상마다 다른 금액과 보증금을 바꿨을 때의 월세. 표에 보인 금액이 전부면 두지 않는다. */
export function HomeLeaseDisclosure({ buildingName, homes, chosen = null }: {
  readonly buildingName: string
  readonly homes: readonly AnnouncementHome[]
  /** 위에서 고른 신청 대상 */
  readonly chosen?: string | null
}) {
  const explained = homes.filter(({ leases }) => leases.length > 1 || leases.some((lease) => leaseConversions(lease).length > 0))
  if (explained.length === 0) return null
  const label = explained.some(({ leases }) => leases.length > 1) ? '대상별 임대 조건·보증금 전환' : '보증금 전환'
  return <AmountDisclosure label={label} accessibleLabel={`${buildingName} ${label}`}>
    {explained.map((home) => <article key={`${home.buildingDong ?? ''}-${home.unitNumber}`} className={styles.housingType}
      aria-label={`${buildingName} ${homeName(home)}`}>
      <h4>{homeName(home)}</h4>
      <TargetAmounts showsRent targets={home.leases.map((lease) => ({
        key: lease.supplyTargetId, name: lease.target ?? '대상 구분 없음', deposit: lease.deposit, monthlyRent: lease.monthlyRent,
        chosen: chosen !== null && lease.target === chosen,
        note: leaseConversions(lease).map((conversion) => <div key={conversion.kind} className={styles.conversion}>
          {conversionLabel(conversion)}
          <LeaseMonthlyCost lease={conversion} />
        </div>),
      }))} />
    </article>)}
  </AmountDisclosure>
}

function areaLabel(area: number | null) {
  return area === null ? '전용면적은 공고문에서 확인' : formatAreaWithPyeong(area)
}
