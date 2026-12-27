import { useEffect, useId, useLayoutEffect, useMemo } from 'react'
import { Button } from '../../design-system/components/Button'
import { RequestError } from '../../design-system/components/RequestError'
import { useConditions } from '../../user/conditions/ConditionsContext'
import { questionCountText } from '../../user/conditions/conditionDraft'
import { formatDots, formatMonthDay } from '../../user/conditions/conditionFormat'
import { InfoIcon } from '../../user/conditions/conditionIcons'
import type { AnnouncementRef, EvidenceRef } from '../../user/conditions/conditionsModel'
import { hasLoginHandoff, markNudgeShown, nudgeShownThisVisit, nudgeSnoozed } from '../../user/conditions/conditionStorage'
import { claimSave } from './claimSave'
import { comparisonAnswer, groupTypes } from './comparisonPresentation'
import { ComparisonResult } from './ComparisonResult'
import { ConditionCallout } from './ConditionCallout'
import { isCodeName } from './supplyEligibility'
import { useConditionComparison } from './useConditionComparison'
import styles from './EligibilityComparisonSection.module.css'

export interface EligibilitySectionDetail {
  readonly announcementId: string
  readonly title: string | null
  readonly rentalTypeLabel: string
  readonly applicationStatus: string | null
  readonly targets: readonly string[]
}

export interface EvidenceTarget {
  readonly evidence: EvidenceRef
  readonly label: string
}

export function EligibilityComparisonSection({ detail, unread = false, onOpenEvidence, onBrowseMatched, onLeadingChange }: {
  readonly detail: EligibilitySectionDetail
  /** 공고에서 신청 자격을 읽지 못함 */
  readonly unread?: boolean
  readonly onOpenEvidence: (target: EvidenceTarget) => void
  /** 내 조건에 맞는 공고만 남긴 목록으로 보낸다 */
  readonly onBrowseMatched?: () => void
  /** 이 구역에 먼저 할 일(비교하기, 입력하기)이 있는지 알린다. 있으면 화면의 다른 버튼이 주색을 양보한다. */
  readonly onLeadingChange?: (leading: boolean) => void
}) {
  const conditions = useConditions()
  const headingId = useId()
  const ref = useMemo<AnnouncementRef>(() => ({
    announcementId: detail.announcementId, title: detail.title, rentalType: detail.rentalTypeLabel,
    applicationStatus: detail.applicationStatus, targets: detail.targets,
  }), [detail.announcementId, detail.title, detail.rentalTypeLabel, detail.applicationStatus, detail.targets])
  const { status, view, loadedRevision, retry } = useConditionComparison(conditions.mode === 'member' ? ref : null)
  const { mode, hasProfile, lastSave, openInput, openNudge } = conditions
  const ended = detail.applicationStatus === 'CLOSED' || detail.applicationStatus === 'CANCELLED'
  const comparable = view?.availability === 'AVAILABLE' && !ended

  // 비교할 수 있는 공고를 처음 연 미입력 회원에게 이번 방문 동안 한 번만 권한다.
  useEffect(() => {
    if (mode !== 'member' || hasProfile || !comparable) return
    // 로그인하며 넘겨받은 입력을 저장하는 중이면 묻지 않는다.
    if (hasLoginHandoff() || nudgeShownThisVisit() || nudgeSnoozed() || document.querySelector('dialog[open]')) return
    markNudgeShown()
    openNudge('detail', { announcementId: detail.announcementId })
  }, [comparable, detail.announcementId, hasProfile, mode, openNudge])

  const compared = mode === 'member' && hasProfile
  const uncompared = mode === 'guest' || mode === 'member' && !compared
  const notComparable = view ? view.availability !== 'AVAILABLE' : unread
  const types = compared && view?.availability === 'AVAILABLE' && view.freshness === 'CURRENT' ? view.types : null
  const groups = useMemo(() => types && groupTypes(types), [types])
  const leading = uncompared ? !ended && !notComparable : groups !== null && comparisonAnswer(groups).state === 'NEED'
  useLayoutEffect(() => onLeadingChange?.(leading), [leading, onLeadingChange])

  // 비교할 수 없는 공고에서 다른 공고를 찾으려고 입력했다면, 저장한 뒤 맞는 공고 목록으로 바로 잇는다.
  useEffect(() => {
    if (!onBrowseMatched || !hasProfile || lastSave?.origin !== 'list' || lastSave.announcementId !== detail.announcementId || !claimSave(lastSave)) return
    onBrowseMatched()
  }, [detail.announcementId, hasProfile, lastSave, onBrowseMatched])

  if (mode === 'disabled') return null
  if (!compared && ended) return null

  if (uncompared) {
    // 아직 입력하지 않은 사람에게는 빈 판정 대신 무엇을 알 수 있는지만 보인다.
    return <section className={styles.section} aria-label="내 조건과 비교">
      {notComparable
        ? <NotComparable onAction={() => openInput({ mode: 'full', step: 1, origin: 'list' }, { announcementId: detail.announcementId, resume: true })} />
        : <Invite detail={detail} />}
    </section>
  }

  let body: React.ReactNode
  let edit: React.ReactNode = null
  if (mode === 'error') {
    body = <RequestError title="내 조건을 불러오지 못했어요" onRetry={conditions.retryProfile ?? retry} />
  } else if (status === 'error') {
    body = <RequestError title="신청자격 판정을 불러오지 못했어요" onRetry={retry} />
  } else if (!view) {
    body = <p role="status">현재 정보의 신청자격 판정을 불러오고 있어요.</p>
  } else if (view.availability === 'NOT_STRUCTURED') {
    return <section className={styles.section} aria-label="내 조건과 비교"><NotComparable onAction={onBrowseMatched} /></section>
  } else if (detail.applicationStatus === 'CLOSED' && view.availability === 'AVAILABLE' && view.freshness === 'NOT_AVAILABLE') {
    body = <Unavailable text="접수가 끝난 공고라 비교하지 않아요." onAction={onBrowseMatched} />
  } else if (view.availability === 'CANCELLED' || view.availability === 'NOT_PUBLISHED' || view.freshness === 'NOT_AVAILABLE') {
    body = <p>{view.availability === 'CANCELLED' ? '취소된 모집이에요.' : '현재 신청자격 판정 대상이 아니에요.'} 신청 일정과 공고문을 확인해 주세요.</p>
  } else if (view.freshness === 'RECHECKING') {
    body = <div role="status"><strong>현재 정보로 다시 확인하고 있어요.</strong><p>현재 정보와 공고 기준으로 판정 중이에요. 이전 판정은 표시하지 않아요.</p></div>
  } else {
    const saved = conditions.stored?.savedAt ? `${formatMonthDay(conditions.stored.savedAt)}에 저장한 내 조건을` : '내 조건을'
    edit = <Button size="sm" variant="secondary" onClick={() => openInput({ mode: 'full', step: 1, origin: 'detail' }, { announcementId: detail.announcementId })}>내 조건 수정</Button>
    body = <>
      {view.scopeNote && <p className={styles.note}>{view.scopeNote}</p>}
      <p className={styles.note}><InfoIcon size={15} /><span>{saved} 공고 기준일({formatDots(view.referenceDate)})로 비교했어요.</span></p>
    </>
  }
  return <section className={styles.section} aria-labelledby={headingId}>
    <div className={styles.head}>
      <h3 id={headingId}>내 조건과 비교</h3>
      {edit}
    </div>
    <ComparisonResult key={detail.announcementId} announcementId={detail.announcementId} groups={groups} unconfirmed={view?.unconfirmedTypes ?? NONE_UNCONFIRMED} revision={loadedRevision}
      onOpenEvidence={onOpenEvidence} onBrowseMatched={onBrowseMatched} />
    {body}
  </section>
}

const NONE_UNCONFIRMED: readonly string[] = []

/** 비교할 수 없는 공고. 된다고 말하지 않고, 이 공고를 읽는 데 방해되지 않게 한 줄로 알린다. */
function NotComparable({ onAction }: { readonly onAction?: () => void }) {
  return <>
    <div className={styles.head}><h3>내 조건과 비교</h3></div>
    <Unavailable text="자격을 아직 정리하지 못해 비교할 수 없는 공고예요. 신청 자격은 공고문에서 확인해 주세요." onAction={onAction} />
  </>
}

function Unavailable({ text, onAction }: { readonly text: string; readonly onAction?: () => void }) {
  return <>
    <p className={styles.soon}>{text}</p>
    {onAction && <button type="button" className={styles.textButton} onClick={onAction}>나에게 맞는 다른 공고 찾기</button>}
  </>
}

function Invite({ detail }: { readonly detail: EligibilitySectionDetail }) {
  const { memberDraft, mode, openInput, restartInput } = useConditions()
  const draft = mode === 'member' ? memberDraft : null
  const done = draft !== null && draft.step > 3
  return <div>
    <ConditionCallout action={done ? '저장하기' : draft ? '이어서' : '비교하기'}
      title={done ? '저장하고 내 조건과 비교하기' : draft ? '쓰던 내 조건 이어서 입력하기' : '나도 신청할 수 있을까?'}
      description={done ? '입력은 끝났고 저장만 남았어요' : draft ? '입력하던 내용이 남아 있어요' : inviteText(detail.targets)}
      onClick={() => openInput({ mode: 'full', step: 1, origin: 'detail' }, { announcementId: detail.announcementId, resume: true })} />
    {draft && <button type="button" className={styles.textButton} onClick={() => restartInput('detail', detail.announcementId)}>처음부터 다시 입력</button>}
  </div>
}

/** 무엇을 하면 무엇을 알게 되는지 함께 말한다. '가군'처럼 이름만으로 뜻을 모르는 구분은 유형으로 세지 않는다. */
function inviteText(targets: readonly string[]) {
  const named = targets.length > 1 && !targets.some((target) => isCodeName(target.trim()) || ['전체', '일반'].includes(target.trim()))
  // 공고에 적힌 대상과 비교하는 유형의 수가 달라 몇 개인지는 적지 않는다.
  return named ? `질문 ${questionCountText()}에 답하면 내게 맞는 유형을 찾아 드려요` : '나이·소득·자산을 넣으면 공고 기준과 비교해 알려 드려요'
}
