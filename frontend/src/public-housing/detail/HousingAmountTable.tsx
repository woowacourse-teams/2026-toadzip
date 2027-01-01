import { useId, useState, type ReactNode } from 'react'
import { ExpandPanel } from '../../design-system/components/ExpandPanel'
import { Icon } from '../../design-system/components/Icon'
import { formatHousingArea } from '../../housing/housingArea'
import { formatHousingMoneyReadable, formatHousingMoneyWon } from '../../housing/housingMoney'
import { LeaseMonthlyCost } from '../budget/MonthlyCost.tsx'
import { floorPlanCountLabel } from '../floor-plans/floorPlanLabel.ts'
import type { HousingTypeFloorPlans } from '../floor-plans/useFloorPlans.tsx'
import { typeNameBesideArea } from './housingTypeName.ts'
import styles from './HousingAmountTable.module.css'

/** 면적은 ㎡와 평을 함께 보이고, 주택형 이름은 면적을 되풀이하지 않을 때('26A')만 덧붙인다. 평면도를 열 수 있으면 칸 전체가 단추다. */
export function HousingAreaLabel({ area, type, floorPlans }: {
  readonly area: number | null
  readonly type: string
  readonly floorPlans?: HousingTypeFloorPlans
}) {
  const name = typeNameBesideArea(type, area)
  const mark = floorPlans && <> <span className={styles.floorPlan}>{floorPlanCountLabel(floorPlans.count)}<Icon name="right" size={14} /><span className={styles.visuallyHidden}> 보기</span></span></>
  const label = area === null ? <>{name}{mark && <small>{mark}</small>}</> : <>
    {formatHousingArea(area)}
    <small>{`${(area * 0.3025).toFixed(1)}평`}{name && <> · {breakBeforeNote(name)}</>}{mark}</small>
  </>
  if (!floorPlans) return <span className={styles.area}>{label}</span>
  return <button type="button" className={`${styles.area} ${styles.areaButton}`} onClick={floorPlans.open}>{label}</button>
}

/** '55AH(주거약자용)'이 좁은 칸에서 낱말 가운데가 아니라 괄호 앞에서 줄을 바꾸게 한다. */
function breakBeforeNote(type: string) {
  const note = type.indexOf('(')
  return note > 0 ? <>{type.slice(0, note)}<wbr />{type.slice(note)}</> : type
}

export interface TargetAmount {
  readonly key: string
  readonly name: string
  readonly deposit: number | null
  readonly monthlyRent: number | null
  /** 위에서 고른 신청 대상 */
  readonly chosen?: boolean
  /** 이름 아래에 이어 적는 모집 수·자격 */
  readonly note?: ReactNode
}

/** 이보다 긴 이름은 휴대폰 폭에서 금액 옆에 두면 세 줄 넘게 쪼개진다. */
const LONG_NAME = 12

/** 신청 대상마다 다른 보증금과 월세를 위아래로 견주는 목록 */
export function TargetAmounts({ targets, showsRent }: { readonly targets: readonly TargetAmount[], readonly showsRent: boolean }) {
  const longNames = targets.some(({ name }) => name.length > LONG_NAME)
  return <div className={styles.targets} data-long-names={longNames || undefined} data-rentless={!showsRent || undefined}>
    <div className={styles.targetsHead} aria-hidden="true"><span>신청 대상</span><span>보증금</span>{showsRent && <span>월세</span>}</div>
    <ul aria-label="대상별 임대 조건">
      {targets.map(({ key, name, deposit, monthlyRent, chosen, note }) => <li key={key} data-chosen={chosen || undefined}>
        <strong>{name}</strong>
        <span className={styles.targetAmount}><span className={styles.visuallyHidden}>보증금 </span>{formatHousingMoneyReadable(deposit)}</span>
        {showsRent && <span className={styles.targetAmount}><span className={styles.visuallyHidden}>월세 </span>{formatHousingMoneyWon(monthlyRent)}</span>}
        <LeaseMonthlyCost lease={{ deposit, monthlyRent: showsRent ? monthlyRent : 0 }} />
        {note && <div className={styles.targetNote}>{note}</div>}
      </li>)}
    </ul>
  </div>
}

/** 표 아래에서 자세한 내용을 펼치는 단추. 접혀 있어도 내용은 그대로 두고 높이만 바꾼다. */
export function AmountDisclosure({ label, accessibleLabel, beside, children }: {
  readonly label: string
  /** 같은 단추가 여럿일 때 무엇의 자세한 내용인지 붙인 이름 */
  readonly accessibleLabel: string
  /** 같은 줄 오른쪽 끝에 놓을 단추 */
  readonly beside?: ReactNode
  readonly children: ReactNode
}) {
  const [open, setOpen] = useState(false)
  const detailId = useId()
  return <>
    <div className={styles.actions}>
      <button type="button" className={styles.more} aria-expanded={open} aria-controls={detailId}
        aria-label={`${accessibleLabel} ${open ? '접기' : '보기'}`} onClick={() => setOpen((value) => !value)}>
        {open ? '접기' : label}<Icon name="down" size={16} />
      </button>
      {beside}
    </div>
    <ExpandPanel id={detailId} open={open}>{children}</ExpandPanel>
  </>
}
