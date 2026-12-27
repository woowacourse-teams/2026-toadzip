import { useState } from 'react'
import { Icon } from '../../design-system/components/Icon'
import { formatHousingArea } from '../../housing/housingArea'
import type { AnnouncementHome } from '../../housing/publicHousing.ts'
import { conversionNote, homeName, homeNote } from '../../housing/recruitedHome'
import { AmountCell } from './AmountCell'
import { AmountDisclosure, TargetAmounts } from './HousingAmountTable'
import styles from './HousingAmountTable.module.css'

/** 한 건물에 집이 많으면 이만큼만 먼저 보인다. 다음 건물과 아래 내용이 멀어지지 않게 한다. */
const FIRST_HOMES = 5

export interface HomeAmount {
  readonly key: string
  readonly home: AnnouncementHome
  /** 견줄 금액. 여럿이면 가장 낮은 금액을 보인다. */
  readonly amounts: readonly { readonly deposit: number | null, readonly monthlyRent: number | null }[]
}

/** 한 건물에서 모집하는 집마다 면적과 금액을 견주는 표 */
export function HomeAmountTable({ caption, homes }: { readonly caption: string, readonly homes: readonly HomeAmount[] }) {
  const [showsAll, setShowsAll] = useState(false)
  const shown = showsAll || homes.length <= FIRST_HOMES + 1 ? homes : homes.slice(0, FIRST_HOMES)
  return <table className={`${styles.table} ${styles.homes}`}>
    <caption className={styles.visuallyHidden}>{caption}</caption>
    <thead><tr><th scope="col">집</th><th scope="col">보증금</th><th scope="col">월세</th></tr></thead>
    <tbody>
      {shown.map(({ key, home, amounts }) => {
        const note = homeNote(home)
        return <tr key={key} className={styles.row}>
          <th scope="row">
            <span className={styles.area}>
              {homeName(home)}
              <small>{areaLabel(home.exclusiveArea)}</small>
              {note && <small>{note}</small>}
            </span>
          </th>
          <td><AmountCell kind="deposit" values={amounts.map(({ deposit }) => deposit)} /></td>
          <td><AmountCell kind="rent" values={amounts.map(({ monthlyRent }) => monthlyRent)} /></td>
        </tr>
      })}
      {shown.length < homes.length && <tr><td colSpan={3} className={styles.moreCell}>
        <button type="button" className={styles.more} onClick={() => setShowsAll(true)}>
          집 {(homes.length - shown.length).toLocaleString('ko-KR')}채 더 보기<Icon name="down" size={16} />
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
  const explained = homes.filter(({ leases }) => leases.length > 1 || leases.some((lease) => conversionNote(lease) !== null))
  if (explained.length === 0) return null
  const label = explained.some(({ leases }) => leases.length > 1) ? '대상별 금액과 보증금 전환' : '보증금 전환'
  return <AmountDisclosure label={label} accessibleLabel={`${buildingName} ${label}`}>
    {explained.map((home) => <article key={`${home.buildingDong ?? ''}-${home.unitNumber}`} className={styles.housingType}
      aria-label={`${buildingName} ${homeName(home)}`}>
      <h4>{homeName(home)}</h4>
      <TargetAmounts showsRent targets={home.leases.map((lease) => ({
        key: lease.supplyTargetId, name: lease.target ?? '대상 구분 없음', deposit: lease.deposit, monthlyRent: lease.monthlyRent,
        chosen: chosen !== null && lease.target === chosen, note: conversionNote(lease),
      }))} />
    </article>)}
  </AmountDisclosure>
}

function areaLabel(area: number | null) {
  return area === null ? '면적은 공고문에서 확인' : `${formatHousingArea(area)} · ${(area * 0.3025).toFixed(1)}평`
}
