import { Button } from '../../design-system/components/Button'
import { fromProfile, missingFields } from '../../user/conditions/conditionDraft'
import { useConditions } from '../../user/conditions/ConditionsContext'
import styles from './UndecidedExcluded.module.css'

/** 내 조건에 맞는 공고만 받을 때 빠지는 공고. 켜는 자리마다 같은 말로 알리고, 빈 조건이 있으면 채우러 가게 한다. */
export function UndecidedExcluded({ chosen = false }: { readonly chosen?: boolean }) {
  const { stored, openInput } = useConditions()
  const missing = stored ? missingFields(fromProfile(stored.profile)) : []
  return <div className={styles.root}>
    <p>{!chosen && '내 조건에 맞는 공고만 받으면 '}신청자격을 판단할 수 없는 공고는 제외돼요</p>
    {missing.length > 0 && <Button variant="secondary" size="md"
      onClick={() => openInput({ mode: 'partial', fields: missing, origin: 'mypage' }, {})}>빈 항목 {missing.length}개 입력하기</Button>}
  </div>
}
