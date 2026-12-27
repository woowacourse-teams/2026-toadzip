import { Fragment, useState, type ReactNode } from 'react'
import { Link } from 'react-router'
import { ComplexPicker } from '../management/ComplexPicker'
import { ManagementError } from '../management/api'
import { fromHomeList, linkAnnouncementComplex, type AnnouncementComplex, type SupplyWorkspace } from './supplyCorrectionApi'
import styles from './SupplyCorrection.module.css'
import { useConfirm } from '../shared/ConfirmDialog'

/** 관리자가 확인하기 전 연결만 표시한다. 관리자가 확인한 연결(ADMIN)은 예외가 아니므로 표시하지 않는다. */
const unconfirmedLabels = { AUTO: '자동 연결 · 확인 전', MIGRATED: '기존 연결 이관 · 확인 전' } as const

/** 이은 단지가 한 곳이면 그 이름, 여러 곳이면 건물 수다. 잇지 않았으면 null이다. */
const linkedName = (complex: AnnouncementComplex) => complex.housingComplexName ?? (complex.buildingCount ? `건물 ${complex.buildingCount.toLocaleString()}곳` : null)

export const unlinkedComplex = (complex: AnnouncementComplex) => linkedName(complex) === null

/** 등록 단지와 이어졌지만 관리자가 아직 확인하지 않은 연결(자동 연결·기존 연결 이관)인지. 표 위 개수·배지·'연결 맞음' 버튼이 함께 쓴다. */
export function unconfirmedLink(complex: AnnouncementComplex): complex is AnnouncementComplex & { linkMethod: keyof typeof unconfirmedLabels } {
  return complex.linkMethod === 'AUTO' || complex.linkMethod === 'MIGRATED'
}

/**
 * 공고문의 단지(공고 단지)마다 연결한 등록 단지를 바꾸거나 맞다고 확인한다. 공급표의 단지 묶음 머리 행(`head`)과 표 밖 안내(`notices`)를 돌려준다.
 * 바꾸면 그 공고 단지의 주택형도 새 단지의 같은 전용면적 주택형으로 옮긴다. 편집 중인 공급정보가 있으면 덮지 않도록 막는다.
 * 확인창(`dialog`)은 편집 form 밖에 둔다.
 */
export function useComplexLinks({ id, workspace, disabled, onLinked, onBusyChange }: {
  id: string; workspace: SupplyWorkspace | null; disabled: boolean; onLinked: (workspace: SupplyWorkspace, notice: string) => void; onBusyChange: (busy: boolean) => void
}) {
  const [changing, setChanging] = useState<number | null>(null)
  const [busy, setBusy] = useState(false), [error, setError] = useState('')
  const [confirm, dialog] = useConfirm()
  async function link(target: AnnouncementComplex, housingComplexId: number, housingComplexName: string) {
    if (!workspace) return
    const moving = target.housingComplexId !== housingComplexId
    if (moving && !(await confirm({ title: `'${target.name}'을(를) '${housingComplexName}'에 연결할까요?`,
      body: `이 공고 단지의 주택형 ${target.rowCount}개도 새 단지의 같은 전용면적 주택형으로 옮깁니다.`, confirmLabel: '연결' }))) return
    setBusy(true); onBusyChange(true); setError('')
    try {
      const next = await linkAnnouncementComplex(id, target.id, { snapshotToken: workspace.snapshotToken, housingComplexId })
      setChanging(null)
      onLinked(next, moving ? `'${target.name}'을(를) '${housingComplexName}'에 연결하고 주택형을 옮겼습니다.` : `'${target.name}'의 연결을 확인했습니다.`)
    } catch (cause) {
      setError(cause instanceof ManagementError && cause.code === 'ADMIN_DATA_STALE' ? '그사이 공급정보가 바뀌었습니다. 공급정보를 다시 불러온 뒤 연결하세요.'
        : cause instanceof Error ? cause.message : '연결하지 못했습니다.')
    } finally { setBusy(false); onBusyChange(false) }
  }
  /** 단지 묶음 머리 행. columns는 표의 열 수, warning은 머리 아래 경고 한 줄이다. */
  function head(target: AnnouncementComplex, columns: number, warning: ReactNode) {
    return <Fragment key={`head:${target.id}`}><tr className={styles.groupHead}><th scope="rowgroup" colSpan={columns} id={`complex-head-${target.id}`} tabIndex={-1}><div className={styles.groupHeadLine}>
      <span className={styles.groupName}>{target.name}{(target.roadAddress || !fromHomeList(target)) && <small className={`${styles.hint} ${styles.complexAddress}`}>{target.roadAddress ?? '주소 미확인'}</small>}</span>
      <span className={styles.groupLink}>→ {linkedName(target) ?? <span className={styles.linkBadge} data-plain>미연결</span>}{fromHomeList(target) && ` · 집 ${target.homeCount!.toLocaleString()}채`}
        {unconfirmedLink(target) && <span className={styles.linkBadge}>{unconfirmedLabels[target.linkMethod]}</span>}</span>
      {fromHomeList(target) ? <Link to={`/admin/announcements/${id}?section=homes`}>주택목록에서 수정</Link> : <div className={styles.rowActions}>
        {unconfirmedLink(target) && <button type="button" disabled={disabled || busy} aria-label={`${target.name} 연결 맞음`}
          onClick={() => void link(target, target.housingComplexId!, target.housingComplexName ?? '')}>연결 맞음</button>}
        <button type="button" disabled={disabled || busy} aria-expanded={changing === target.id} aria-label={`${target.name} 단지 바꾸기`}
          onClick={() => setChanging(changing === target.id ? null : target.id)}>{changing === target.id ? '닫기' : '단지 바꾸기'}</button>
      </div>}</div></th></tr>
    {changing === target.id && <tr><td colSpan={columns} className={styles.expandedCell}><div role="group" aria-label={`${target.name} 연결 단지 찾기`}>
      <p className={styles.hint}>{`고른 단지에 연결하고 주택형 ${target.rowCount}개를 그 단지의 같은 전용면적 주택형으로 옮깁니다.`}</p>
      <ComplexPicker disabled={disabled || busy} initialQuery={target.housingComplexName ?? target.name} onSelect={item => void link(target, item.id, item.name)} />
    </div></td></tr>}
    {warning && <tr><td colSpan={columns} className={styles.groupWarning}>{warning}</td></tr>}</Fragment>
  }
  const notices = <>
    {disabled && workspace && workspace.announcementComplexes.length > 0 && <p className={styles.hint}>편집 중인 공급정보를 저장하거나 취소한 뒤 연결을 바꿀 수 있습니다.</p>}
    {error && <p role="alert" className="registration-error">{error}</p>}
  </>
  return { head, notices, dialog }
}
