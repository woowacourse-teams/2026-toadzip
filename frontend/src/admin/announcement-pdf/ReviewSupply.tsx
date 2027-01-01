import { useEffect, useMemo, useState, type ReactNode } from 'react'
import { Button } from '../../design-system/components/Button'
import type { JsonWorkspace } from '../announcement-json/api'
import { AdminIcon } from '../shared/AdminIcon'
import { AddHousingTypeForm } from './AddHousingTypeForm'
import { ComplexDecisions } from './ComplexDecision'
import { countGroups, groupCount } from './countGroups'
import { type Evidence } from './extraction'
import { type ComplexLabels, type HousingCandidates } from './matching'
import { reviewChecks } from './reviewChecks'
import { areaOnlyNote, assembledSheet, chooseCellValue, addTargets, complexFor, complexGroups, keepsMissing, missingTypes, readsTypes, otherComplexes, pendingCell, pendingItems, pendingJumpTarget, removedType, rowOfReviewId, rowPendingItems, savesNoSupply, setMissingKept, setTypesRemoved, shownTarget, type Cell, type PendingItem, type Review, type ReviewFilter } from './review'
import { SourceRowsPanel } from './SourceRowsPanel'
import { SupplyTable, type TablePop } from './SupplyTable'
import { cellText, countTotal, reserveRepeatsWinner } from './supplyTableModel'
import { SupplyTypeDetail } from './SupplyTypeDetail'
import { rowMatches, typeSummary } from './supplyView'
import { missingSupply } from './typeSupply'
import styles from './PdfCorrection.module.css'

/** 줄이 이만큼 이하인 공급표는 처음부터 모두 펼친다. 넘으면 확인할 것이 있는 주택형만 펼친다. */
const openAllUnder = 12
/** 이동 요청이 여는 창. 주택형 값(표기·면적·모집수·연결 주택타입)과 단지 화면 가격은 주택형 값 창에 있다. */
function popOfJump(id: string): TablePop {
  const match = /^cell:housingTypes\[(\d+)\]\.(?!cells\[)|^price:(\d+)$/.exec(id)
  return match ? { type: 'detail', row: Number(match[1] ?? match[2]) } : null
}

/** 단지가 이보다 많으면 화면 밖 단지를 그리지 않는다. 백 곳이 넘으면 누를 때마다 몇 초씩 멈춘다. */
const lazyOver = 8
export function ReviewSupply({ review, workspace, housing, complexes, filter, empty, onChange, onSave = onChange, saveDisabled, onEvidence, warnings = [], jump = null, onJump, rentalType, waitlistOnly = false, jeonse = false, onRentalType, onRetryLookup, onRegistering }: { warnings?: string[]
  /** 예비입주자만 모집하는 공고인지. 이런 공고는 예비자 수가 곧 모집수이고, 공급표에 모집하는 주택형만 적는다. */
  waitlistOnly?: boolean
  /** 월세가 없는 전세형 공고인지 */
  jeonse?: boolean
  /** 관리자가 고른 공고의 공급유형(미확정 공고 공개). 단지 정하기의 같은 주소 단지와 새 단지 등록이 쓴다. */
  rentalType?: string
  /** 저장된 공급유형이 없는 공고에서 단지를 찾을 공급유형을 고른다. 있으면 단지 정하기 위에 보인다. */
  onRentalType?: (rentalType: string) => void
  /** 서버 단지 찾기가 실패했을 때 다시 찾는다. */
  onRetryLookup?: () => void
  /** 여러 단지를 등록하기 시작하고 끝날 때 알린다. */
  onRegistering?: (registering: boolean) => void
  onSave?: (review: Review) => void
  saveDisabled?: boolean
  /** 검토 항목(data-review-id)으로 이동한다. 단지 정하기 안내가 쓴다. */
  onJump?: (target: string) => void
  /** 페이지가 옮기려는 검토 항목. 그 항목이 든 주택형을 펼치고 주택형 값 창을 연다. nonce가 커질 때마다 새 요청이다. */
  jump?: { id: string; nonce: number } | null
  review: Review; workspace: JsonWorkspace; housing: HousingCandidates; complexes: ComplexLabels; filter: ReviewFilter; empty: string; onChange: (review: Review) => void; onEvidence: (evidence: Evidence, cell?: Cell) => void }) {
  const [noticesChoice, setNoticesOpen] = useState({ open: false, nonce: 0 })
  // 열려 있는 직접 더하기 칸. 단지 묶음 키면 그 단지에 주택형을, 'complex'면 새 단지를 더한다.
  // 저장할 주택형이 하나도 없으면 할 일이 직접 더하는 것뿐이라 처음부터 연다.
  const [adding, setAdding] = useState<string | null>(() => savesNoSupply(review, workspace) ? 'complex' : null)
  const pending = pendingItems(review, workspace), sheet = review.extraction.sheet
  const groups = complexGroups(review), small = review.rows.reduce((total, row) => total + Math.max(1, row.targets.length), 0) <= openAllUnder
  const waiting = (index: number) => rowPendingItems(pending, index).length > 0
  // 처음 펼친 주택형은 확인을 마쳐도 접지 않는다. 답하는 동안 줄이 사라지면 어디를 고쳤는지 놓친다.
  const [ui, setUi] = useState(() => ({ toggled: Object.fromEntries(review.rows.map((_, index) => [index, small || waiting(index)])) as Record<number, boolean>, pop: null as TablePop, popGroup: null as string | null, nonce: 0, reserve: false, converted: false }))
  // 이동 요청은 상태에 옮겨 적지 않고 그리는 순간에 반영한다. 페이지가 같은 렌더에서 그 항목을 찾아 화면을 옮기기 때문이다.
  const fresh = jump !== null && jump.nonce > ui.nonce, jumpRow = fresh ? rowOfReviewId(jump.id) : null
  const open = (row: number) => jumpRow === row || (ui.toggled[row] ?? (small || waiting(row)))
  const pop = fresh ? popOfJump(jump.id) : ui.pop
  const popGroup = fresh ? groups.find(group => jumpRow !== null && group.indexes.includes(jumpRow))?.key ?? null : ui.popGroup
  type Ui = typeof ui
  const commit = (change: (state: Ui) => Ui) => setUi(state => change(fresh ? { ...state, nonce: jump.nonce, pop, popGroup, toggled: jumpRow === null ? state.toggled : { ...state.toggled, [jumpRow]: true } } : state))
  // 창이 바뀔 때마다(칸 창에서 분류 창으로 등) 그 창을 연 요소를 새로 기억하도록 창의 내용으로 효과를 다시 건다.
  const jumpNonce = jump?.nonce ?? 0, popId = pop === null ? null : JSON.stringify(pop)
  useEffect(() => {
    if (popId === null) return
    // 창 밖을 누르거나 Esc를 누르면 닫는다. 창을 연 버튼과 창 안은 data-st-keep으로 표시해 둔다.
    // Esc로 닫으면 창을 연 칸·버튼으로 초점을 돌려준다. 그대로 두면 사라진 창 안에 있던 초점이 문서 처음으로 간다.
    const opener = document.activeElement instanceof HTMLElement ? document.activeElement : null
    const closing = (state: Ui): Ui => ({ ...state, pop: null, nonce: Math.max(state.nonce, jumpNonce) })
    const outside = (event: MouseEvent) => {
      if (event.target instanceof Element && event.target.closest('[data-st-keep]')) return
      // 제목을 편집하는 도중 PDF를 확대하거나 스크롤해도 입력을 잃지 않는다.
      if (document.querySelector('[data-st-keep] [data-editing=true]')) return
      setUi(closing)
    }
    const escape = (event: KeyboardEvent) => { if (event.key === 'Escape') { setUi(closing); if (opener?.isConnected) opener.focus() } }
    document.addEventListener('mousedown', outside); document.addEventListener('keydown', escape)
    return () => { document.removeEventListener('mousedown', outside); document.removeEventListener('keydown', escape) }
  }, [popId, jumpNonce])
  const hasReserve = countGroups(sheet, review.regrouped, 'RESERVE').length > 0
    || review.rows.some(row => row.targets.some(target => { const cell = target.cells.find(item => item.field === 'reserve'); return cell !== undefined && (cellText(cell) !== '' || cell.before !== null || pendingCell(cell)) }))
  const differs = hasReserve && !(waitlistOnly && reserveRepeatsWinner(review)), showReserve = differs || ui.reserve, repeatsReserve = waitlistOnly && !showReserve
  // 한 번 보인 예비 열은 두 수가 다시 같아져도 두어, 적는 도중에 칸이 사라지지 않게 한다.
  if (waitlistOnly && differs && !ui.reserve) setUi(state => ({ ...state, reserve: true }))
  // 전환보증금은 적지 않는 공고가 많다. 값이 하나도 없으면 열을 두지 않아 표가 좁은 화면에도 들어가게 한다.
  const showConverted = ui.converted || review.rows.some(row => row.targets.some(target => { const cell = target.cells.find(item => item.field === 'convertedDeposit'); return cell !== undefined && (cellText(cell) !== '' || cell.before !== null || pendingCell(cell)) }))
  const visible = (index: number) => filter === 'pending' ? waiting(index) : rowMatches(review, index, filter)
  const anyVisible = groups.some(group => group.indexes.some(index => !removedType(review, index) && visible(index)))
  const shownChecks = reviewChecks(review, warnings, filter === 'all', waitlistOnly)
  const names = review.rows.flatMap((row, index) => removedType(review, index) ? [] :
    row.cells.filter(cell => cell.field === 'name' && pendingCell(cell) && cell.note === areaOnlyNote && !cell.edited))
  const emptySupply = savesNoSupply(review, workspace), noTypes = review.rows.every((_, index) => removedType(review, index))
  // PDF에 없는 주택형은 단지마다가 아니라 공고 전체에서 한 번 알리고, 주택형마다 그대로 둘지 고른다(기본은 지움).
  // 이 PDF에 없는 단지의 주택형은 그 단지 안내에서 고르므로, 주택형 안내에는 이 PDF 단지에서 빠진 주택형만 보인다.
  const others = otherComplexes(review, workspace), removing = others.filter(group => group.remove).length
  const missing = missingTypes(review, workspace), keeping = missing.filter(type => keepsMissing(review, type.key)).length
  const keepType = (key: string, keep: boolean) => onChange(setMissingKept(review, key, keep))
  /** 더한 주택형은 표 맨 아래에 붙으므로, 그 줄의 빈 칸으로 옮겨 바로 채우게 한다. */
  const showAdded = (next: Review) => { onChange(next); setAdding(null); onJump?.(`target:${review.rows.length}:0`) }
  const noticesOpen = jump?.id === 'notices' && jump.nonce > noticesChoice.nonce || noticesChoice.open
  const notices: { key: string; label: string; tone: 'info' | 'warning'; body: ReactNode }[] = [
    ...shownChecks.length ? [{ key: 'checks', label: `검산 확인 ${shownChecks.length}건`, tone: 'warning' as const, body: <div className={`${styles.pending} ${styles.checks}`} role="note" aria-label="검산 결과">
      <ul>{shownChecks.map(check => <li key={check.key}>
        <span>{check.message}</span>
        {check.target && <button type="button" className={styles.stTextButton} onClick={() => onJump?.(check.target!)}>해당 칸 보기</button>}
        <button type="button" className={styles.stTextButton} onClick={() => onChange({ ...review, acknowledgedChecks: [...review.acknowledgedChecks ?? [], check.key] })}>확인했음</button>
      </li>)}</ul></div> }] : [],
    ...others.length ? [{ key: 'others', label: `이 PDF에 없는 단지 ${others.length}곳 ${removing === 0 ? '그대로 둠' : removing === others.length ? '삭제' : `중 ${removing}곳 삭제`}`, tone: removing ? 'warning' as const : 'info' as const,
      // 그대로 두기로 한 단지는 경고가 아니라 결정 상태라 경고 선·색을 쓰지 않는다.
      body: <div className={styles.pending} data-tone={removing ? 'warning' : 'info'} role="group" aria-label="이 PDF에 없는 단지">
        <p><strong>이 PDF에 없는 단지</strong> 다른 공고문 PDF에 실린 단지일 수 있습니다. 그대로 두면 지금 공급정보를 유지하고, 지우기를 고르면 저장할 때 그 단지의 주택형을 모두 지웁니다.</p>
        <ul className={styles.otherComplexes}>{others.map(group => <li key={group.key}><label><input type="checkbox" checked={group.remove}
          onChange={event => onChange({ ...review, removeComplexes: { ...review.removeComplexes, [group.key]: event.target.checked } })} />{`${group.name} 주택형 ${group.types.length}개 지우기`}</label>
          <span>{group.types.map(type => type.name).join(', ')}</span></li>)}</ul></div> }] : [],
    ...missing.length ? [{ key: 'removed', label: `PDF에 없는 주택형 ${missing.length}개 ${keeping === 0 ? '삭제' : keeping === missing.length ? '그대로 둠' : `중 ${missing.length - keeping}개 삭제`}`,
      tone: keeping === missing.length ? 'info' as const : 'warning' as const, body: <div className={styles.pending} data-tone={keeping === missing.length ? 'info' : 'warning'} role="group" aria-label="PDF에 없는 주택형">
      <p><strong>PDF에 없는 주택형</strong> {readsTypes(review.extraction) ? '지금 공급정보에는 있지만 이 PDF 공급표에는 없어 저장하면 지웁니다. 남길 주택형은 그대로 두기를 고르세요.'
        : '이 PDF에서 주택형을 읽지 못해 그대로 둡니다. 지울 주택형만 그대로 두기를 해제하세요.'}</p>
      <ul className={styles.otherComplexes}>{missing.map(type => <li key={type.key}><label><input type="checkbox" checked={keepsMissing(review, type.key)}
        onChange={event => keepType(type.key, event.target.checked)} />{`${type.complexName || '단지 이름 없음'} · ${type.name} 그대로 두기`}</label></li>)}</ul></div> }] : [],
  ]
  return <>
    {/* 탭 이름과 같아 화면에서는 숨기고, 보조기술의 구역 제목으로만 남긴다. */}
    <h2 className={styles.srOnly}>공급정보</h2>
    {/* 안내(검산·지울 주택형)는 한 줄 요약으로 접어 표가 화면 위쪽에 남게 한다. */}
    {notices.length > 0 && <div className={styles.noticeStrip} role="group" aria-label="공급정보 안내" data-review-id="notices" tabIndex={-1}>
      <div className={styles.noticeSummary}><Button data-design-system className={styles.quietButton} aria-expanded={noticesOpen} aria-controls="supply-notices" onClick={() => setNoticesOpen({ open: !noticesOpen, nonce: jumpNonce })}>{noticesOpen ? '안내 접기' : '안내 펼치기'}</Button>
        <ul aria-label="안내 요약">{notices.map(notice => <li key={notice.key} data-tone={notice.tone}>{notice.label}</li>)}</ul></div>
      <div id="supply-notices" className={styles.noticeBody} hidden={!noticesOpen}>{notices.map(notice => <div key={notice.key}>{notice.body}</div>)}</div>
    </div>}
    {names.length > 1 && <details className={styles.pending}>
      <summary>{`면적만 적힌 주택형명 ${names.length}개 함께 확인`}</summary>
      <ul>{names.map(cell => <li key={cell.path}>{String(cell.extracted.value)} {cell.evidence && <button type="button" className={styles.stTextButton} onClick={() => onEvidence(cell.evidence!, cell)}>PDF {cell.evidence.page}쪽</button>}</li>)}</ul>
      <Button data-design-system onClick={() => onChange({ ...review, rows: review.rows.map(row => ({ ...row,
        cells: row.cells.map(cell => names.includes(cell) ? chooseCellValue(cell, 'extracted') : cell) })) })}>표시한 이름 모두 PDF 추출값 사용</Button>
    </details>}
    {noTypes && !emptySupply && <p role="status" className={styles.hint}>이 PDF에서 읽은 주택형이 없어 지금 공급정보를 그대로 둡니다. 일정과 접수처만 적용할 수 있습니다.</p>}
    {emptySupply && <p role="alert" className={styles.warningNote}>저장할 주택형이 없습니다. PDF 공급표에서 단지·주택형·전용면적을 확인해 직접 추가하세요.</p>}
    <SourceRowsPanel review={review} onChange={onChange} onEvidence={onEvidence} />
    {/* 여러 단지의 연결 상태와 저장 전에 정할 단지는 어느 필터에서도 숨기지 않는다. */}
    <ComplexDecisions review={review} workspace={workspace} rentalType={rentalType} onRentalType={onRentalType} onRetryLookup={onRetryLookup} onRegistering={onRegistering} onChange={onChange}>
      {adding === 'complex' ? <AddHousingTypeForm review={review} workspace={workspace} rentalType={rentalType || undefined} housing={housing} onAdd={showAdded} onCancel={() => setAdding(null)} />
        : <div className={styles.typeEdits}><Button data-design-system className={styles.quietButton} onClick={() => setAdding('complex')}><AdminIcon name="plus" />{noTypes ? '단지와 주택형 직접 입력' : '단지 추가'}</Button></div>}
    </ComplexDecisions>
    {groups.map(group => {
      const kept = group.indexes.filter(index => !removedType(review, index)), dropped = group.indexes.filter(index => removedType(review, index))
      // 삭제한 단지는 표를 두지 않는다. 되돌리기는 단지 정하기의 그 단지 줄에 있다.
      if (!kept.length) return null
      const rows = kept.filter(visible)
      if (!rows.length) return null
      const complex = complexFor(review, kept[0]), saved = complex.housingComplexId === null ? null : complex.housingComplexName ?? complexes[complex.housingComplexId] ?? null
      const total = countTotal(review, kept, 'WINNER'), reserve = showReserve ? countTotal(review, kept, 'RESERVE') : null
      const foldable = rows.filter(row => review.rows[row].targets.filter(target => shownTarget(review, target)).length > 1), closed = foldable.some(row => !open(row))
      return <section key={group.key} className={styles.stComplex} data-lazy={groups.length > lazyOver && !(pop !== null && popGroup === group.key) || undefined} aria-label={`${group.name} 공급정보`}>
        <header><div><h3>{group.name}</h3>
          <p>{[complex.housingComplexId === null ? '단지를 아직 정하지 않았습니다' : saved && saved !== group.name ? `${saved}에 저장` : '', `주택형 ${kept.length}개`, `모집 합 ${total ?? '미확인'}`, ...showReserve ? [`예비 합 ${reserve ?? '없음'}`] : []].filter(Boolean).join(' · ')}</p></div>
          <div className={styles.actions}>
            {!showReserve && <Button data-design-system className={styles.quietButton} onClick={() => commit(state => ({ ...state, reserve: true }))}>예비 모집 칸 보이기</Button>}
            {!showConverted && <Button data-design-system className={styles.quietButton} onClick={() => commit(state => ({ ...state, converted: true }))}>전환보증금 칸 보이기</Button>}
            {foldable.length > 0 && <Button data-design-system className={styles.quietButton} onClick={() => commit(state => ({ ...state, pop: null, toggled: { ...state.toggled, ...Object.fromEntries(foldable.map(row => [row, closed])) } }))}>{closed ? '모두 펼치기' : '모두 접기'}</Button>}
          </div></header>
        <SupplyTable review={review} name={group.name} rows={rows} allRows={kept} pending={pending} open={open} pop={pop} showReserve={showReserve} repeatsReserve={repeatsReserve} showConverted={showConverted} jeonse={jeonse}
          onToggle={row => commit(state => ({ ...state, pop: null, toggled: { ...state.toggled, [row]: !open(row) } }))} onPop={next => commit(state => ({ ...state, pop: next, popGroup: group.key }))}
          onOpenRows={touched => commit(state => ({ ...state, toggled: { ...state.toggled, ...Object.fromEntries(touched.map(row => [row, true])) } }))} onChange={onChange} onEvidence={onEvidence}
          onAddTargets={(row, targets) => { onChange(addTargets(review, workspace, row, targets)); commit(state => ({ ...state, toggled: { ...state.toggled, [row]: true } })) }}
          detail={(row): ReactNode => <SupplyTypeDetail key={complexFor(review, row).housingComplexId} onSave={onSave} saveDisabled={saveDisabled} review={review} index={row} workspace={workspace} housing={housing} complexes={complexes} filter={filter}
            onChange={onChange} onEvidence={onEvidence} onJump={onJump} onClose={() => commit(state => ({ ...state, pop: null }))} />} />
        <div className={styles.typeEdits}>
          {dropped.length > 0 && <><span>삭제한 주택형</span><ul aria-label={`${group.name} 삭제한 주택형`}>{dropped.map(index => <li key={index}>{typeSummary(review, index).name}{' '}
            <button type="button" className={styles.stTextButton} aria-label={`${typeSummary(review, index).name} 되돌리기`} onClick={() => onChange(setTypesRemoved(review, [index], false))}>되돌리기</button></li>)}</ul></>}
          {adding !== group.key && <Button data-design-system className={styles.quietButton} onClick={() => setAdding(group.key)}>주택형 추가</Button>}
        </div>
        {adding === group.key && <AddHousingTypeForm review={review} workspace={workspace} complexName={sheet.housingTypes[group.indexes[0]].complexName}
          housing={housing} onAdd={showAdded} onCancel={() => setAdding(null)} />}
      </section>
    })}
    {review.rows.length > 0 && anyVisible && <p className={styles.hint}>이름과 숫자는 그 칸을 눌러 바로 고칩니다. 숫자 칸을 고른 채 공고문의 숫자를 눌러도 들어갑니다. 공동 모집은 한 칸에 합계를 적고 ‘묶기’에서 함께 모집하는 대상을 선택하세요.</p>}
    {!noTypes && !anyVisible && <p className={styles.hint}>{empty}</p>}
  </>
}

/**
 * 공급정보 탭 위에 고정되는 상태 줄. 확인할 곳이 몇 개 남았는지와 어느 주택형인지 알리고, 다음 확인할 칸으로 옮긴다.
 * 확인할 것이 없으면 그대로 반영된다는 것만 알린다.
 */
export function SupplyStatus({ review, workspace, jeonse, pending, onNext }: { review: Review; jeonse: boolean; workspace: JsonWorkspace; pending: PendingItem[]; onNext: () => void }) {
  const left = pending.filter(item => item.section === 'supply'), sheet = review.extraction.sheet
  const empty = (review.regrouped ?? []).filter(edit => edit.members.length > 0 && groupCount(edit.input) === null).length
  const edited = (review.regrouped?.length ?? 0) > 0 || (review.removedTypes?.length ?? 0) > 0 || (review.keepTypes?.length ?? 0) > 0 || (review.dropTypes?.length ?? 0) > 0 || review.rows.some(row => [...row.cells, ...row.targets.flatMap(target => target.cells)].some(cell => cell.edited)) || review.shared.some(entry => entry.cell.edited) || review.labels.some(entry => entry.cells.some(cell => cell.edited) || entry.groupsEdited)
  const noTypes = review.rows.every((_, index) => removedType(review, index))
  const complexes = new Set(left.filter(item => item.id.startsWith('row:')).map(item => pendingJumpTarget(item.id, review))).size, onlyComplexes = left.every(item => item.id.startsWith('row:'))
  // 확인할 것을 모두 마쳐야 저장할 공급표를 만들 수 있다. 빈 값은 저장을 막지 않으므로 마친 뒤에 알린다.
  const missing = useMemo(() => { try { return left.length || noTypes ? [] : missingSupply(assembledSheet(review, workspace), jeonse) } catch { return [] } }, [left.length, noTypes, review, workspace, jeonse])
  const headline = noTypes ? (savesNoSupply(review, workspace) ? '공급정보 직접 입력 필요' : '지금 공급정보 유지') : left.length ? `확인할 것 ${left.length}개` : missing.length ? '빈 값이 있습니다' : edited ? '직접 고친 값이 있습니다' : '확인할 것 없음'
  const detail = noTypes ? '' : left.length ? (empty ? `빈 모집수 ${empty}개 포함` : onlyComplexes ? `단지 ${complexes}곳을 정하세요.` : '주황색 칸을 확인하세요.')
    : missing.length ? missing.join(' / ')
    : edited ? '수정한 값도 함께 반영합니다.' : `주택형 ${review.rows.length}줄 · 대상별 칸 ${sheet.cells.length}개`
  return <div className={styles.supplyStatus} role="status" data-tone={left.length || missing.length ? 'pending' : 'done'}>
    <p><strong>{headline}</strong><span>{detail}</span></p>
    {left.length > 0 && <Button data-design-system className={styles.secondaryButton} onClick={onNext}>다음 확인할 칸</Button>}
  </div>
}
