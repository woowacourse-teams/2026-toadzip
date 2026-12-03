import { Fragment, useEffect, useId, useState } from 'react'
import { Link } from 'react-router'
import { ManagementError } from '../management/api'
import { useUnsavedChanges } from '../management/useUnsavedChanges'
import { forgetApply, pendingApply, rememberApply } from './supplyApplyRecovery'
import { SupplyReviewPanel, type ReviewEvidence } from './SupplyReviewPanel'
import { changedReviewTargets } from './changedReviewTargets'
import { SupplyRowDraft } from './SupplyRowDraft'
import { rebaseCorrection, resolveConflict, type CorrectionConflict } from './rebaseCorrection'
import { applySupply, loadSupplyWorkspace, previewSupply, startSupplyFromAgency, type SupplyCorrectionInput, type SupplyPreview, type SupplyWorkspace } from './supplyCorrectionApi'
import { cellsOf, housingTypeCount, leaseOf, ownCount, sharedQuotas, toSheetInput, type SheetHousingType, type SupplySheet } from './supplySheet'
import { addHousingType, cellValues, emptySheet, moveHousingType, removeHousingType, wholeTypeQuota } from './sheetEdits'
import { unconfirmedLink, useComplexLinks } from './AnnouncementComplexLinks'
import { emptyGroups, groupSupply, supplyTotals } from './supplyGroups'
import styles from './SupplyCorrection.module.css'
import { NewWindowMark } from '../shared/AdminIcon'
import { useConfirm } from '../shared/ConfirmDialog'

// 다시 조회하면 풀리는 충돌만 '최신값 비교'로 안내한다. 일정 참조 같은 규칙 위반은 서버 문구를 그대로 보여 준다.
function isStaleConflict(cause: unknown) { return cause instanceof ManagementError && cause.code === 'ADMIN_DATA_STALE' }

/** 표의 '확인할 항목'. 공개 결과에 남을 주택형에서 연결·이름·수량이 빠진 것을 알린다. */
function gaps(sheet: SupplySheet, type: SheetHousingType) {
  const cells = cellsOf(sheet, type.key)
  return [!type.housingComplexId && '단지 연결', !type.housingTypeId && !type.newHousingType && '주택형 연결', !type.name.trim() && '주택형 표기 없음',
    !cells.length && '공급대상 없음', cells.some(cell => !cellValues(sheet, cell).label.trim()) && '공급대상 이름 없음',
    cells.length > 0 && !cells.some(cell => leaseOf(sheet, cell.key)) && '임대조건 없음',
    // 주택형 모집수는 그 안 묶음의 합이라 대상별 모집 수와 함께 있으면 두 번 센다.
    wholeTypeQuota(sheet, type.key) && cells.length > 1 && cells.some(cell => ownCount(sheet, cell.key, 'WINNER') !== null) && '모집수 중복 확인',
  ].filter((gap): gap is string => Boolean(gap))
}
/** '기관 제공 정보로 공급표 시작'이 거절된 까닭. 서버 문구에는 내부 용어가 섞여 있어 운영자 문구로 바꾼다. */
function startRejection(cause: unknown) {
  if (!(cause instanceof ManagementError)) return '기관 제공 정보로 공급표를 시작하지 못했습니다. 잠시 뒤 다시 시도하세요.'
  if (cause.code === 'ADMIN_DATA_CONFLICT') return '이미 공급표가 있는 공고입니다. 최신 공급정보를 불러왔으니 아래 표에서 고치세요.'
  if (cause.code === 'ADMIN_DATA_STALE') return '보는 사이 공급정보가 바뀌었습니다. 최신 공급정보를 불러왔으니 확인한 뒤 다시 시작하세요.'
  if (cause.status === 400) return '기관이 보낸 공급정보가 없어 시작할 수 없습니다. 공고문으로 맞추려면 위 ‘PDF로 보정’을 쓰거나 직접 추가하세요.'
  return cause.message
}
function blocker(sheet: SupplySheet) {
  if (sheet.housingTypes.some(type => !type.name.trim()) || sheet.targets.some(target => !target.label.trim())) return '이름이 빈 주택형이나 공급대상이 있습니다. 표기를 먼저 채우세요.'
  if (sheet.housingTypes.some(type => type.newHousingType && (!type.newHousingType.name.trim() || !(type.newHousingType.exclusiveArea > 0)))) return '새로 만들 주택형의 이름과 전용면적을 채우세요.'
  return ''
}

export function SupplyCorrectionWorkbench({ id, sourceUrl, onChanged, onBusyChange, onDirtyChange }: {
  id: string; sourceUrl: string; onChanged: () => void; onBusyChange: (value: boolean) => void; onDirtyChange: (value: boolean) => void
}) {
  const [workspace, setWorkspace] = useState<SupplyWorkspace | null>(null)
  const [sheet, setSheet] = useState<SupplySheet>(emptySheet)
  const [reason, setReason] = useState(''); const [url, setUrl] = useState(sourceUrl); const [page, setPage] = useState('')
  const [busy, setBusy] = useState(false); const [error, setError] = useState(''); const [notice, setNotice] = useState('')
  const [attempt, setAttempt] = useState(0); const [stale, setStale] = useState(false)
  const [conflicts, setConflicts] = useState<CorrectionConflict[]>([])
  const [preview, setPreview] = useState<{ input: SupplyCorrectionInput; result: SupplyPreview } | null>(null)
  const [uncertain, setUncertain] = useState(false)
  const [expanded, setExpanded] = useState<string | null>(null)
  const [reviewDirty, setReviewDirty] = useState(false)
  const [appliedWarnings, setAppliedWarnings] = useState<string[]>([])
  const [applied, setApplied] = useState<{ changeId: number; evidence: ReviewEvidence; changed: string[] } | null>(null)
  const sheetDirty = workspace !== null && (JSON.stringify(sheet) !== JSON.stringify(workspace.sheet) || conflicts.length > 0)
  const blockerId = useId()
  const [confirm, confirmDialog] = useConfirm()
  const links = useComplexLinks({ id, workspace, disabled: sheetDirty || busy || uncertain, onBusyChange: setBusy,
    onLinked: (next, message) => { setWorkspace(next); setSheet(next.sheet); setPreview(null); setNotice(message); onChanged() } })
  const previewBlocker = stale ? '저장하는 사이 등록값이나 원천이 바뀌어 저장하지 않았습니다. 내 입력은 그대로 있으니 ‘입력을 유지하고 최신값 비교’로 맞춘 뒤 다시 저장하세요.'
    : conflicts.length > 0 ? `겹치는 변경 ${conflicts.length}개에서 사용할 값을 먼저 고르세요.`
      : !sheetDirty ? '아직 변경한 공급정보가 없습니다.' : blocker(sheet)
  const dirty = sheetDirty || reviewDirty || uncertain || reason.length > 0 || page.length > 0 || url !== sourceUrl
  useUnsavedChanges(dirty)
  useEffect(() => { onBusyChange(busy); return () => onBusyChange(false) }, [busy, onBusyChange])
  useEffect(() => { onDirtyChange(dirty); return () => onDirtyChange(false) }, [dirty, onDirtyChange])
  useEffect(() => {
    const controller = new AbortController(); setError('')
    void loadSupplyWorkspace(id, controller.signal).then(value => {
      if (!controller.signal.aborted) {
        setWorkspace(value); setSheet(value.sheet)
        const pending = pendingApply(id)
        if (pending) {
          setPreview(pending); setSheet(pending.result.after); setReason(pending.input.reason); setUrl(pending.input.sourceUrl)
          setPage(pending.input.sourcePage ?? ''); setUncertain(true)
          setNotice('응답을 확인하지 못한 적용 작업이 있습니다. 같은 작업으로 결과를 먼저 확인하세요.')
        }
      }
    }).catch(cause => { if (!controller.signal.aborted) setError(cause instanceof Error ? cause.message : '공급정보를 불러오지 못했습니다.') })
    return () => controller.abort()
  }, [id, attempt])
  function edit(next: SupplySheet) { setSheet(next); setPreview(null); setNotice('') }
  async function inspect() {
    if (!workspace || busy || uncertain || previewBlocker || !reason.trim() || !url.trim()) return
    setBusy(true); setError(''); setNotice('')
    const input: SupplyCorrectionInput = { operationId: crypto.randomUUID(), snapshotToken: workspace.snapshotToken, reason: reason.trim(),
      sourceUrl: url.trim(), sourcePage: page.trim() || null, sheet: toSheetInput(sheet) }
    try {
      const result = await previewSupply(id, input)
      const checked = { input, result }; setPreview(checked); setStale(false)
      await apply(checked)
    }
    catch (cause) { setError(cause instanceof Error ? cause.message : '공급정보를 확인하지 못했습니다.'); setStale(isStaleConflict(cause)) }
    finally { setBusy(false) }
  }
  async function apply(checked = preview) {
    if (!checked) return
    const preview = checked
    setBusy(true); setError('')
    try { rememberApply(id, preview) }
    catch { setError('재확인할 작업을 이 탭에 보관하지 못해 적용하지 않았습니다. 브라우저 저장 공간을 확인하세요.'); setBusy(false); return }
    try {
      const result = await applySupply(id, preview.input, preview.result.confirmationToken)
      forgetApply(id)
      const changed = changedReviewTargets(preview.result.before, result.workspace.sheet)
      setWorkspace(result.workspace); setSheet(result.workspace.sheet); setAppliedWarnings(preview.result.warnings); setPreview(null)
      setApplied({ changeId: result.changeId, changed, evidence: { note: preview.input.reason, sourceUrl: preview.input.sourceUrl, sourcePage: preview.input.sourcePage } })
      setReason(''); setPage(''); setStale(false); setUncertain(false); setExpanded(null); onChanged()
      setNotice(result.alreadyApplied ? '이미 적용한 작업입니다. 현재 저장값을 불러왔습니다.' : '공급정보를 저장했습니다.')
    } catch (cause) {
      const rejected = cause instanceof ManagementError && cause.status >= 400 && cause.status < 500
      if (rejected) forgetApply(id)
      setUncertain(!rejected)
      setError(rejected ? cause.message : '적용 결과를 확인하지 못했습니다. 중복 생성을 막기 위해 입력을 잠갔습니다. 같은 작업으로 결과를 다시 확인하세요.')
      setStale(isStaleConflict(cause))
    }
    finally { setBusy(false) }
  }
  /** 공고문 PDF가 없는 공고에서 기관이 보낸 공급정보를 그대로 공급표로 만들고 확정한다. 거절되면 최신 작업실을 다시 불러온다. */
  async function startFromAgency() {
    if (!workspace?.stagingToken || busy || uncertain || sheetDirty) return
    if (!(await confirm({ title: '기관이 보낸 공급정보로 공급표를 만들고 확정할까요?',
      body: '확정하면 사용자 화면의 ‘공고문 확인 전 정보’ 표시가 사라집니다. 공고문과 다른 값은 확정한 뒤 공급표에서 고칠 수 있습니다.', confirmLabel: '확정' }))) return
    setBusy(true); setError(''); setNotice('')
    try {
      const next = await startSupplyFromAgency(id, { snapshotToken: workspace.snapshotToken, stagingToken: workspace.stagingToken })
      setWorkspace(next); setSheet(next.sheet); setPreview(null); setExpanded(null); onChanged()
      setNotice('기관 제공 정보로 공급표를 만들었습니다. 공고문과 다른 값이 있으면 아래 표에서 고치세요.')
    } catch (cause) {
      const message = startRejection(cause)
      if (cause instanceof ManagementError && cause.status === 409) {
        try { const latest = await loadSupplyWorkspace(id); setWorkspace(latest); setSheet(latest.sheet); setPreview(null); onChanged() }
        catch { setError(`${message} 최신 공급정보를 불러오지 못했으니 다시 불러오세요.`); return }
      }
      setError(message)
    }
    finally { setBusy(false) }
  }
  async function refreshKeepingDraft() {
    if (!workspace) return
    setBusy(true); setError('')
    try {
      const latest = await loadSupplyWorkspace(id)
      const merged = rebaseCorrection(workspace.sheet, sheet, latest.sheet)
      setSheet(merged.sheet); setConflicts(merged.conflicts); setWorkspace(latest); setPreview(null); setStale(false)
      setNotice('내가 수정하지 않은 항목은 최신값으로 갱신했습니다. 겹치는 변경은 값을 선택한 뒤 다시 저장하세요.')
    } catch (cause) { setError(cause instanceof Error ? cause.message : '최신값을 불러오지 못했습니다.') }
    finally { setBusy(false) }
  }
  if (!workspace) return <div>{error ? <div role="alert" className="admin-alert"><p>{error}</p><button type="button" onClick={() => setAttempt(value => value + 1)}>다시 불러오기</button></div> : <p role="status">공급정보와 원천을 불러오는 중…</p>}</div>
  const types = [...sheet.housingTypes].sort((a, b) => a.displayOrder - b.displayOrder)
  const complexes = workspace.announcementComplexes
  const groups = groupSupply(sheet, complexes, workspace.sourceReference)
  // 아직 공고문으로 확인한 공급표가 없으면 모든 단지가 비어 있는 것이 당연하므로 경고하지 않는다.
  const empty = workspace.supplyConfirmed ? emptyGroups(groups) : []
  const totals = supplyTotals(workspace.sheet, workspace.sourceReference)
  // 긴 표를 끝까지 내리지 않아도 처리할 곳이 있는지 알 수 있게 표 위에 모아 알린다.
  const unlinked = complexes.filter(complex => complex.housingComplexId === null).length
  const flagged = types.filter(type => gaps(sheet, type).length > 0).length
  const unconfirmed = complexes.filter(unconfirmedLink).length
  const firstUnlinked = complexes.find(complex => complex.housingComplexId === null)
  const firstUnconfirmed = complexes.find(unconfirmedLink)
  const firstFlagged = groups.flatMap(group => group.types).find(type => gaps(sheet, type).length > 0)
  // 각 항목은 표에서 그 종류의 첫 위치로 가는 버튼이다.
  const todo = [empty.length > 0 && { text: `주택형이 없는 공고 단지 ${empty.length}곳`, target: `complex-head-${empty[0].complex?.id}` },
    unlinked > 0 && { text: `등록 단지와 연결하지 않은 공고 단지 ${unlinked}곳`, target: `complex-head-${firstUnlinked?.id}` },
    unconfirmed > 0 && { text: `연결을 확인하지 않은 공고 단지 ${unconfirmed}곳`, target: `complex-head-${firstUnconfirmed?.id}` },
    flagged > 0 && { text: `확인할 항목이 있는 주택형 ${flagged}개`, target: `type-row-${firstFlagged?.key}` }].filter(item => item !== false)
  function jumpTo(target: string) { const element = document.getElementById(target); element?.scrollIntoView?.({ block: 'center' }); element?.focus() }
  function addType() {
    const complex = complexes[0]
    const added = addHousingType(sheet, complex ? { announcementComplexId: complex.id, complexName: complex.name,
      housingComplexId: complex.housingComplexId, housingComplexName: complex.housingComplexName } : {})
    edit(added.sheet); setExpanded(added.key)
  }
  async function removeType(type: SheetHousingType) {
    if (type.id !== null && !(await confirm({ title: `'${type.name || '이름 없는 주택형'}'을(를) 공급표에서 지울까요?`,
      body: '이 주택형의 공급대상·수량·임대조건도 함께 지웁니다. 저장하면 되돌릴 수 없고 변경 이력에만 남습니다.', confirmLabel: '지우기', tone: 'danger' }))) return
    edit(removeHousingType(sheet, type.key)); if (expanded === type.key) setExpanded(null)
  }
  return <section className={styles.workspace} aria-label="공급정보 편집">
    <div className={styles.toolbar}><p>공고 단지별 주택형의 모집수와 임대조건을 확인하세요. 공고문으로 다시 맞추려면 위 ‘PDF로 보정’을 쓰세요.</p><div className={styles.actions}>
      <button type="button" disabled={busy || uncertain} onClick={addType}>직접 추가</button>
    </div></div>
    {notice && <p role="status">{notice}</p>}
    {!workspace.supplyConfirmed && <section className={styles.unconfirmed} aria-label="공고문 확인 전 공급정보">
      <p><strong>아직 공고문으로 확인한 공급표가 없습니다.</strong> 사용자 화면에는 기관(LH·GH)이 보낸 공급정보를 ‘공고문 확인 전 정보’로 보여 줍니다. 위 ‘PDF로 보정’을 쓰거나 직접 추가해 저장하면 공급표가 확정됩니다.</p>
      {workspace.stagingToken && <>
        <p className={styles.hint}>공고문 PDF가 없는 공고라 기관이 보낸 공급정보를 그대로 공급표로 시작할 수 있습니다.</p>
        <div className={styles.actions}><button type="button" disabled={busy || uncertain || sheetDirty} onClick={() => void startFromAgency()}>기관 제공 정보로 공급표 시작</button></div>
        {sheetDirty && <p className={styles.hint}>편집 중인 공급정보를 저장하거나 취소한 뒤 시작할 수 있습니다.</p>}
      </>}
    </section>}
    {workspace.warnings.length > 0 && <ul aria-label="공급정보 확인 안내">{workspace.warnings.map((warning, index) => <li key={index}>{warning}</li>)}</ul>}
    {todo.length > 0 && <p role="status" className={styles.groupWarning}>확인할 곳: {todo.map((item, index) => <Fragment key={item.target}>{index > 0 && ' · '}<button type="button" className={styles.todoLink} onClick={() => jumpTo(item.target)}>{item.text}</button></Fragment>)}. 아래 표에서 표시가 붙은 곳을 확인하세요.</p>}
    {links.notices}
    <form onSubmit={event => { event.preventDefault(); void inspect() }}>
      <fieldset disabled={busy || uncertain} className={styles.editor}><legend className={styles.srOnly}>공고별 공급정보 편집</legend>
        <div className={styles.tableScroll}><table aria-label="공급정보 표"><thead><tr><th scope="col">주택형</th><th scope="col">모집수</th><th scope="col">임대조건</th><th scope="col">확인할 항목</th><th scope="col">편집</th></tr></thead><tbody>
          {!types.length && !complexes.length && <tr><td colSpan={5}><div className={styles.empty}><strong>등록된 공급정보가 없습니다.</strong><p>위 ‘PDF로 보정’을 쓰거나 직접 추가해 첫 주택형을 만드세요.</p></div></td></tr>}
          {groups.map(group => <Fragment key={group.complex?.id ?? 'unassigned'}>
            {group.complex ? links.head(group.complex, 5, workspace.supplyConfirmed && group.types.length === 0 && <>{group.sourceCount > 0
              ? `LH·GH 원천에는 이 단지 줄이 ${group.sourceCount}개 있는데 공급표에는 이 단지의 주택형이 없습니다. 다른 단지에 잘못 붙은 행이 있으면 그 행의 ‘편집’에서 단지를 고치고, 이 공고에서 모집하지 않는 단지면 그대로 두세요.`
              : '공급표에 이 단지의 주택형이 없습니다. 다른 단지에 잘못 붙은 행이 있으면 그 행의 ‘편집’에서 단지를 고치고, 이 공고에서 모집하지 않는 단지면 그대로 두세요.'}</>)
              : <tr className={styles.groupHead}><th scope="rowgroup" colSpan={5}><span className={styles.groupName}>단지 미지정
                <small className={`${styles.hint} ${styles.complexAddress}`}>공고 단지에 속하지 않은 주택형입니다. ‘편집’에서 공고 단지를 고르세요.</small></span></th></tr>}
            {group.types.map(type => {
              const cells = cellsOf(sheet, type.key)
              const across = sharedQuotas(sheet, type.key).filter(item => item.acrossTypes && item.quota.kind === 'WINNER')
              const count = housingTypeCount(sheet, type.key)
              const unknownCount = count === null && across.length === 0
              const typeGaps = gaps(sheet, type)
              const name = `${type.housingComplexName || type.complexName || '새 주택형'} ${type.name}`.trim()
              return <Fragment key={type.key}><tr>
                <th scope="row" id={`type-row-${type.key}`} tabIndex={-1}>{type.name || '미입력'}{!group.complex && <small className={`${styles.hint} ${styles.complexAddress}`}>{type.housingComplexName || type.complexName || '단지명 없음'}</small>}</th>
                <td>{[count ?? (across.length ? null : '미확인'), ...across.map(item => `함께 ${item.quota.count}`)].filter(item => item !== null).join(' · ')}</td>
                <td>{cells.filter(cell => leaseOf(sheet, cell.key)).length ? `${cells.filter(cell => leaseOf(sheet, cell.key)).length}개` : '없음'}</td><td>{typeGaps.length > 0 && <span className={styles.gaps}>{typeGaps.map(gap => <span key={gap}>{gap}</span>)}</span>}{unknownCount && '모집수 미확인'}{typeGaps.length === 0 && !unknownCount && '—'}</td>
                <td><div className={styles.rowActions}><button type="button" aria-label={`${name} 편집`} aria-expanded={expanded === type.key} onClick={() => setExpanded(expanded === type.key ? null : type.key)}>{expanded === type.key ? '닫기' : '편집'}</button>
                  <button type="button" aria-label={`${name} 지우기`} onClick={() => void removeType(type)}>지우기</button></div></td>
              </tr>{expanded === type.key && <tr><td colSpan={5} className={styles.expandedCell}><SupplyRowDraft sheet={sheet} typeKey={type.key} complexes={complexes}
                first={group.types[0] === type} last={group.types.at(-1) === type} onChange={edit} onRemove={() => void removeType(type)}
                onMove={delta => edit(moveHousingType(sheet, type.key, delta, group.types.map(item => item.key)))} /></td></tr>}</Fragment>
            })}
          </Fragment>)}
        </tbody></table></div>
        {sheetDirty && <>
        <fieldset className={styles.evidence}><legend>공식 근거와 변경 이유</legend>
          <label>보정 이유<textarea required maxLength={2000} rows={3} value={reason} onChange={event => { setReason(event.target.value); setPreview(null) }} /></label>
          <label>공식 근거 URL<input required type="url" maxLength={2048} value={url} onChange={event => { setUrl(event.target.value); setPreview(null) }} /></label>
          <label>페이지·표 위치 (알 때만)<input maxLength={100} value={page} onChange={event => { setPage(event.target.value); setPreview(null) }} /></label>
        </fieldset>
        {conflicts.length > 0 && <section><h3>겹치는 변경을 선택하세요</h3>{conflicts.map(conflict => <div key={conflict.id} className={styles.conflict}>
          <p>{conflict.scope} · {conflict.field}</p>
          <p>현재 저장값: {conflict.current} / 내 입력: {conflict.mine}</p>
          <button type="button" onClick={() => { setConflicts(current => current.filter(item => item !== conflict)) }}>{conflict.missing ? '이 항목 입력 버리기' : '현재 저장값 사용'}</button>
          {conflict.keepMine && <button type="button" onClick={() => { setSheet(current => resolveConflict(current, conflict, true)); setConflicts(current => current.filter(item => item !== conflict)) }}>{conflict.missing ? '내 입력으로 다시 만들기' : '내 입력 사용'}</button>}
        </div>)}</section>}
        </>}
        <div className={styles.actions}><button className="admin-primary" type="submit" disabled={!!previewBlocker} aria-describedby={previewBlocker ? blockerId : undefined}>{busy ? '저장 중…' : '공급정보 저장'}</button>
          {sheetDirty && <button type="button" onClick={async () => { if (await confirm({ title: '저장하지 않은 공급정보 변경을 버릴까요?', body: '고친 공급표와 근거 입력이 저장된 값으로 돌아갑니다.', confirmLabel: '버리기' })) { setSheet(workspace.sheet); setReason(''); setPage(''); setUrl(sourceUrl); setConflicts([]); setPreview(null); setExpanded(null); setNotice('') } }}>변경 취소</button>}
          {stale && <button type="button" onClick={() => void refreshKeepingDraft()}>입력을 유지하고 최신값 비교</button>}</div>
        {previewBlocker && <p id={blockerId} role={stale ? 'alert' : undefined} className={stale ? styles.stale : styles.hint}>{previewBlocker}</p>}
      </fieldset>
    </form>
    {workspace.sourceReference.length > 0 && <details className={styles.row}><summary>LH·GH 원천 참고 {workspace.sourceReference.length}개{totals && <small>원천 합계 {totals.source}세대 · 공급표 합계 {totals.sheet}세대{totals.unknown > 0 && ` (모집수 미확인 주택형 ${totals.unknown}개 제외)`}</small>}</summary><div className={styles.reviewBody}>
      <p className={styles.hint}>기관이 보낸 공급 원본입니다. 공고문과 주택형 구분·면적이 달라 줄 단위로는 맞지 않을 수 있습니다. 저장하지 않습니다.</p>
      <div className={styles.tableScroll}><table aria-label="LH·GH 원천 참고 표"><thead><tr><th scope="col">단지</th><th scope="col">주택형</th><th scope="col">전용면적 (㎡)</th><th scope="col">공급 세대수</th></tr></thead><tbody>
        {workspace.sourceReference.map((item, index) => <tr key={index}><th scope="row">{item.complexLabel || '미확인'}</th><td>{item.typeName || '미확인'}</td><td>{item.exclusiveArea ?? '미확인'}</td><td>{item.householdCount ?? '미확인'}</td></tr>)}
      </tbody></table></div></div></details>}
    {/* 다시 조회하면 풀리는 충돌은 저장 버튼 아래 안내 하나로만 알린다. */}
    {error && !stale && <p role="alert" className="registration-error">{error}</p>}
    {uncertain && <button type="button" className="admin-primary" disabled={busy} onClick={() => void apply()}>같은 작업으로 적용 결과 확인</button>}
    {appliedWarnings.length > 0 && <details><summary>저장 후 확인할 항목 {appliedWarnings.length}개</summary><ul>{appliedWarnings.map((warning, index) => <li key={index}>{warning}</li>)}</ul></details>}
    <SupplyReviewPanel key={applied ? `applied:${applied.changeId}` : 'review'} id={id} workspace={workspace} sourceUrl={sourceUrl} disabled={sheetDirty || busy || uncertain}
      onBusyChange={setBusy} onDirtyChange={setReviewDirty} evidence={applied?.evidence ?? null} pending={applied?.changed ?? []} />
    <nav className={styles.actions} aria-label="공급정보 확인"><Link to={`/admin/announcements/${id}?section=history`}>출처·수정 이력</Link><span className={styles.hint}>탭 아래 ‘수정 이력’을 펼쳐 이 공고의 수정 이력을 볼 수 있습니다.</span><Link to={`/explore?announcementId=${id}`} target="_blank" rel="noreferrer">사용자 공고 화면 확인<NewWindowMark /></Link></nav>
    {confirmDialog}{links.dialog}
  </section>
}
