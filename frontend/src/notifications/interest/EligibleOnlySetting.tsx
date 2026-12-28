import { useRef, useState } from 'react'
import { ActionRow } from '../../design-system/components/ActionRow'
import { Switch } from '../../design-system/components/Switch'
import { useConditions } from '../../user/conditions/ConditionsContext'
import { useNotificationInterests } from './NotificationInterestContext'
import type { NotificationTarget } from './notificationInterestRepository'
import { UndecidedExcluded } from './UndecidedExcluded'
import styles from './EligibleOnlySetting.module.css'

/** 받고 있는 지역 알림을 내 조건에 맞는 공고만으로 좁히는 스위치. 저장한 내 조건이 있어야 켤 수 있다. */
export function EligibleOnlySetting({ target }: { readonly target: NotificationTarget }) {
  const interests = useNotificationInterests()
  const { mode, hasProfile } = useConditions()
  const control = useRef<HTMLButtonElement>(null)
  const checked = target.eligibleOnly === true
  // 켜 둔 채 조건을 지우면 알림이 오지 않으므로 끌 수는 있게 남긴다.
  if (!interests || !checked && !(mode === 'member' && hasProfile)) return null
  return <div className={styles.setting}>
    <label className={styles.control}>
      내 조건에 맞는 공고만
      <Switch ref={control} label={`${target.name} 내 조건에 맞는 공고만 받기`} checked={checked} disabled={interests.scopeBlocked}
        onChange={(next) => { if (control.current) interests.changeEligibleOnly(target, next, control.current) }} />
    </label>
    {mode === 'member' && !hasProfile && <p className={styles.paused}>내 조건을 다시 입력할 때까지 알림이 중단돼요</p>}
  </div>
}

/** 지역 목록 위에 한 번만 보이는 안내. 줄마다 두면 스위치를 켤 때 아래 줄이 밀려 다른 지역을 누르게 된다. */
export function EligibleOnlyGuide() {
  const { mode, hasProfile, openInput } = useConditions()
  // 조건을 넣고 돌아오면 입구가 사라져 이미 켜진 줄 안다. 이어서 할 일을 남긴다.
  const [entered, setEntered] = useState(false)
  if (mode !== 'member') return null
  if (!hasProfile) return <ActionRow className={styles.entry} onClick={() => {
    setEntered(true)
    openInput({ mode: 'full', step: 1, origin: 'mypage' }, { resume: true })
  }}>
    내 조건에 맞는 공고만 알림 받기
  </ActionRow>
  return <div className={styles.guide}>
    {entered && <p className={styles.next} role="status">내 조건에 맞는 공고만 받을 지역을 켜 주세요</p>}
    <UndecidedExcluded />
  </div>
}
