import { Fragment, useState, type ReactNode } from 'react'
import { ComplexPicker } from '../management/ComplexPicker'
import { SeveralComplexPicker } from '../management/SeveralComplexPicker'
import { ManagementError } from '../management/api'
import { linkAnnouncementComplex, severalComplexes, severalLabel, type AnnouncementComplex, type LinkedComplex, type SupplyWorkspace } from './supplyCorrectionApi'
import styles from './SupplyCorrection.module.css'
import { useConfirm } from '../shared/ConfirmDialog'

/** 관리자가 확인하기 전 연결만 표시한다. 관리자가 확인한 연결(ADMIN)은 예외가 아니므로 표시하지 않는다. */
const unconfirmedLabels = { AUTO: '자동 연결 · 확인 전', MIGRATED: '기존 연결 이관 · 확인 전' } as const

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
  // 연결 단지 찾기를 여러 곳 고르기로 열었는지. 이미 여러 곳에 이은 공고 단지는 그대로 연다.
  const [several, setSeveral] = useState(false)
  const [busy, setBusy] = useState(false), [error, setError] = useState('')
  const [confirm, dialog] = useConfirm()
  async function link(target: AnnouncementComplex, chosen: LinkedComplex[]) {
    if (!workspace) return
    const housingComplexName = chosen.length > 1 ? severalLabel(chosen) : chosen[0].name
    const linked = severalComplexes(target)?.map(complex => complex.id) ?? (target.housingComplexId === null ? [] : [target.housingComplexId])
    const moving = linked.length !== chosen.length || chosen.some(complex => !linked.includes(complex.id))
    if (moving && !(await confirm({ title: `'${target.name}'을(를) '${housingComplexName}'에 연결할까요?`,
      body: chosen.length > 1 ? `이 공고 단지의 주택형 ${target.rowCount}개는 단지의 주택형에 잇지 않습니다. 모집수와 금액은 단지마다 나누지 않고 '${target.name}'(으)로 보입니다.`
        : `이 공고 단지의 주택형 ${target.rowCount}개도 새 단지의 같은 전용면적 주택형으로 옮깁니다.`, confirmLabel: '연결' }))) return
    setBusy(true); onBusyChange(true); setError('')
    try {
      const next = await linkAnnouncementComplex(id, target.id, { snapshotToken: workspace.snapshotToken,
        ...chosen.length > 1 ? { housingComplexIds: chosen.map(complex => complex.id) } : { housingComplexId: chosen[0].id } })
      setChanging(null)
      onLinked(next, moving ? `'${target.name}'을(를) '${housingComplexName}'에 연결${chosen.length > 1 ? '했습니다' : '하고 주택형을 옮겼습니다'}.` : `'${target.name}'의 연결을 확인했습니다.`)
    } catch (cause) {
      setError(cause instanceof ManagementError && cause.code === 'ADMIN_DATA_STALE' ? '그사이 공급정보가 바뀌었습니다. 공급정보를 다시 불러온 뒤 연결하세요.'
        : cause instanceof Error ? cause.message : '연결하지 못했습니다.')
    } finally { setBusy(false); onBusyChange(false) }
  }
  /** 단지 묶음 머리 행. columns는 표의 열 수, warning은 머리 아래 경고 한 줄이다. */
  function head(target: AnnouncementComplex, columns: number, warning: ReactNode) {
    const many = severalComplexes(target), linked = many ? severalLabel(many) : target.housingComplexName
    return <Fragment key={`head:${target.id}`}><tr className={styles.groupHead}><th scope="rowgroup" colSpan={columns} id={`complex-head-${target.id}`} tabIndex={-1}><div className={styles.groupHeadLine}>
      <span className={styles.groupName}>{target.name}<small className={`${styles.hint} ${styles.complexAddress}`}>{target.roadAddress ?? '주소 미확인'}</small></span>
      <span className={styles.groupLink} title={many?.map(complex => complex.name).join(', ')}>→ {linked ?? <span className={styles.linkBadge} data-plain>미연결</span>}
        {unconfirmedLink(target) && <span className={styles.linkBadge}>{unconfirmedLabels[target.linkMethod]}</span>}</span>
      <div className={styles.rowActions}>
        {unconfirmedLink(target) && <button type="button" disabled={disabled || busy} aria-label={`${target.name} 연결 맞음`}
          onClick={() => void link(target, many ?? [{ id: target.housingComplexId!, name: target.housingComplexName ?? '' }])}>연결 맞음</button>}
        <button type="button" disabled={disabled || busy} aria-expanded={changing === target.id} aria-label={`${target.name} 단지 바꾸기`}
          onClick={() => { setChanging(changing === target.id ? null : target.id); setSeveral(Boolean(many)) }}>{changing === target.id ? '닫기' : '단지 바꾸기'}</button>
      </div></div></th></tr>
    {changing === target.id && <tr><td colSpan={columns} className={styles.expandedCell}><div role="group" aria-label={`${target.name} 연결 단지 찾기`}>
      <div className={styles.rowActions}><button type="button" disabled={disabled || busy} aria-pressed={!several} onClick={() => setSeveral(false)}>한 단지에 연결</button>
        <button type="button" disabled={disabled || busy} aria-pressed={several} onClick={() => setSeveral(true)}>여러 단지에 연결</button></div>
      {several ? <SeveralComplexPicker disabled={disabled || busy} initial={many ?? (target.housingComplexId === null ? [] : [{ id: target.housingComplexId, name: target.housingComplexName ?? '' }])}
        initialQuery={target.name} onConfirm={complexes => void link(target, complexes)} />
        : <><p className={styles.hint}>{`고른 단지에 연결하고 주택형 ${target.rowCount}개를 그 단지의 같은 전용면적 주택형으로 옮깁니다.`}</p>
          <ComplexPicker disabled={disabled || busy} initialQuery={target.housingComplexName ?? target.name} onSelect={item => void link(target, [{ id: item.id, name: item.name }])} /></>}
    </div></td></tr>}
    {warning && <tr><td colSpan={columns} className={styles.groupWarning}>{warning}</td></tr>}</Fragment>
  }
  const notices = <>
    {disabled && workspace && workspace.announcementComplexes.length > 0 && <p className={styles.hint}>편집 중인 공급정보를 저장하거나 취소한 뒤 연결을 바꿀 수 있습니다.</p>}
    {error && <p role="alert" className="registration-error">{error}</p>}
  </>
  return { head, notices, dialog }
}
