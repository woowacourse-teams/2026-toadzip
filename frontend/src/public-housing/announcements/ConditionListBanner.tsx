import { ActionRow } from '../../design-system/components/ActionRow'
import { useConditions } from '../../user/conditions/ConditionsContext'
import { questionCountText } from '../../user/conditions/conditionDraft'
import type { ListConditionResult } from '../../user/conditions/conditionsModel'
import type { AnnouncementListItem } from '../../housing/publicHousing'
import { questionsFor } from './comparisonPresentation'
import { ConditionCallout } from './ConditionCallout'
import styles from './ConditionListBanner.module.css'

/** 공고 목록 맨 위에서 내 조건에 맞는 공고만 보도록 잇는 줄 */
export function ConditionListBanner({ items, results, loading = false, error = false, hasMore = false, onRetry, filtering, onToggleFilter, quiet = false }: {
  readonly items: readonly AnnouncementListItem[]
  readonly results: ReadonlyMap<string, ListConditionResult>
  /** 불러온 공고를 내 조건과 비교하는 중 */
  readonly loading?: boolean
  readonly error?: boolean
  /** 아직 불러오지 않은 공고가 남아 있음. 이때 센 수는 전체가 아니다. */
  readonly hasMore?: boolean
  readonly onRetry?: () => void
  readonly filtering: boolean
  readonly onToggleFilter: () => void
  /** 옆에 공고 상세가 열려 있어 그쪽 비교 상자가 먼저 보여야 함 */
  readonly quiet?: boolean
}) {
  const { mode, hasProfile, memberDraft, openInput, openNudge, stored } = useConditions()
  // 무엇을 보일지 정해지기 전에도 자리를 둔다. 나중에 끼어들면 첫 공고가 밀린다.
  if (mode === 'loading') return <div className={styles.banner} />
  if (mode === 'disabled' || mode === 'error') return null

  if (mode !== 'member' || !hasProfile) {
    if (mode === 'member' && memberDraft) {
      return <div className={styles.banner}><ConditionCallout quiet={quiet} title="쓰던 내 조건 이어서 입력하기" action="이어서"
        description={memberDraft.step > 3 ? '입력은 끝났고 저장만 남았어요' : '입력하던 내용이 남아 있어요'}
        onClick={() => openInput({ mode: 'full', step: 1, origin: 'list' }, { resume: true })} /></div>
    }
    return <div className={styles.banner}><ConditionCallout quiet={quiet} title="나에게 맞는 공고 찾기" action="찾기"
      description={`질문 ${questionCountText()}에 답하고 맞는 공고만 보세요`} onClick={() => openNudge('list')} /></div>
  }

  if (error) return <div className={styles.banner}><ActionRow description="눌러서 다시 비교해 주세요" onClick={onRetry}>내 조건과 비교하지 못했어요</ActionRow></div>
  if (loading) return <div className={styles.banner}><p className={styles.status} role="status">내 조건과 비교하고 있어요</p></div>

  const matched = items.filter((item) => results.get(item.announcementId)?.eligibleInRegion).length
  const missing = [...new Set([...results.values()].flatMap((item) => item.missingInputs))]
  const editConditions = () => openInput(missing.length
    ? { mode: 'partial', fields: missing, origin: 'list' }
    : { mode: 'full', step: 1, origin: 'list' }, {})
  const editLabel = missing.length ? `내 조건 ${questionsFor(missing, stored?.profile).length}개 더 입력` : '내 조건 수정'

  if (filtering) {
    // 숨긴 공고에는 입력이 더 필요한 공고와 비교할 수 없는 공고도 있어 '맞지 않는 공고'라고 하지 않는다.
    const hidden = items.length - matched
    return <div className={styles.banner}><div className={styles.filtering}>
      <p>{hidden > 0 ? `내 조건에 맞는 공고만 보고 있어요 · ${hidden}건 숨김` : '모두 내 조건에 맞는 공고예요'}</p>
      <div className={styles.links}>
        <button type="button" onClick={editConditions}>{editLabel}</button>
        <button type="button" onClick={onToggleFilter}>모든 공고 보기</button>
      </div>
    </div></div>
  }
  if (matched > 0) {
    return <div className={styles.banner}><ConditionCallout quiet={quiet} title={<>내 조건에 맞는 공고 {matched}건</>} action="보기"
      description={hasMore ? `지금까지 불러온 공고 ${items.length}건에서 찾았어요` : undefined}
      onClick={onToggleFilter} /></div>
  }
  return <div className={styles.banner}><ActionRow description={editLabel} onClick={editConditions}>
    {hasMore ? '불러온 공고 중에는 내 조건에 맞는 공고가 없어요' : '내 조건에 맞는 공고가 없어요'}
  </ActionRow></div>
}
