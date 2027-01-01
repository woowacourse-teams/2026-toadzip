import { useEffect, useRef, useState, type ClipboardEvent, type KeyboardEvent, type ReactNode } from 'react'
import { TargetPicker } from './TargetPicker'
import { pickedTargets } from './targetChoices'
import { fieldName, typeSummary } from './supplyView'
import { AdminIcon } from '../shared/AdminIcon'
import { housingTypeLabel } from '../ingest/housingTypeLabel'
import { useConfirm } from '../shared/ConfirmDialog'
import { MoneyInput } from '../shared/MoneyInput'
import type { QuotaKind } from '../supply/supplySheet'
import { orderedGroups, targetGroupLabels, targetGroups, toggledGroup, type TargetGroup } from '../supply/targetGroups'
import { groupCount, groupsOf, nextGroupId, type CountGroup } from './countGroups'
import type { Evidence } from './extraction'
import { firstAmount, holdsSeveralNumbers, isRent, leastDeposit, pastedLeases, type PastedLease } from './pastedLease'
import { amountUnit, type PdfNumber } from './pdfNumbers'
import { blankName, chooseCellValue, complexFor, editCell, expectedHousingType, linkedHousingType, extractedBlockReason, labelAskedAt, labelOf, linkHousingType, linkedHousingTypeId, lostSharedMember, pendingCell, pendingMoney, regroupedOwnCount, removalDeletes, removedType, rowPendingItems, sameNameMerges, setTypesRemoved, sharedRow, sheetValue, shownMoney, shownTarget, targetName, validCellValue, type AddedTarget, type Cell, type PendingItem, type Review } from './review'
import { cellText, changeTargetCell, chooseMoney, countColumn, followName, groupNumber, labelText, moneyMates, moneySummary, nameCell, regroupCells, regroupWithReserve, repeatInReserve, setGroupNumber, setMoney, setOwnCount, tableGroups, tableLines, targetCell, targetUses, type CountBox, type Line } from './supplyTableModel'
import { applySuggestedTarget, suggestedTargetFor } from './suggestedTarget'
import { copiedUnitType, pdfNumberEvent, takesPdfNumber } from './usePdfNumberPick'
import styles from './PdfCorrection.module.css'

/**
 * 표에서 열려 있는 창 하나. detail은 주택형 값, group은 수를 함께 쓰는 칸 고르기(anchor는 누른 칸의 첫 PDF 칸), target은 분류·신청 조건,
 * cell은 고른 입력칸의 안내(같은 금액을 쓰는 칸, 공고문 값·지금 값 고르기)다. addTarget은 주택형에 공급대상을 더하는 창이다.
 */
export type TablePop = { type: 'manage'; row: number } | { type: 'addTarget'; row: number } | { type: 'detail'; row: number } | { type: 'group'; kind: QuotaKind; id: string; anchor: number } | { type: 'target'; cell: number } | { type: 'cell'; key: string } | null
const moneyFields: [field: keyof PastedLease, label: string][] = [['rentalDeposit', '보증금'], ['monthlyRent', '월세'], ['convertedDeposit', '전환보증금']]
const kindLabel: Record<QuotaKind, string> = { WINNER: '모집', RESERVE: '예비' }
const countFieldOf = (kind: QuotaKind) => kind === 'WINNER' ? 'winner' : 'reserve'
const digits = (value: string) => value.replace(/\D/g, '')
const canUseExtracted = (cell: Cell) => validCellValue(cell.kind, cell.extracted.value) && !['invalid', 'unresolved', 'notApplicable'].includes(cell.extracted.state)
const differsFromNow = (cell: Cell) => cell.before !== null && JSON.stringify(cell.before) !== JSON.stringify(cell.extracted.value)
/** 주택형 이름을 이은 글(26A·26B·26C 함께)이 이름 중간에서 꺾이지 않게 가운뎃점 뒤에서만 줄을 바꾼다. */
const breakable = (text: string) => text.split('·').flatMap((part, at, parts) => at < parts.length - 1 ? [`${part}·`, <wbr key={at} />] : [part])
/** 창이 열릴 때 스크롤 영역 밖으로 나가 있으면 보이는 데까지만 옮긴다. 모듈에 두어 창이 열릴 때 한 번만 불린다. */
const reveal = (element: HTMLElement | null) => element?.scrollIntoView?.({ block: 'nearest' })
/** 좁은 화면에서 표의 스크롤 상자가 마지막 줄 안내를 잘라 내면 잘린 만큼만 아래에 자리를 낸다. 안내를 닫을 때 자리를 거두면 아래 단지가 올라와 누르던 버튼이 어긋나므로 그대로 둔다. */
const makeRoom = (element: HTMLElement | null) => {
  const box = element?.closest<HTMLElement>(`.${styles.stScroll}`)
  if (!element || !box || getComputedStyle(box).overflowY === 'visible') return
  const hidden = element.getBoundingClientRect().bottom - (box.getBoundingClientRect().top + box.clientHeight)
  if (hidden <= 0) return
  box.style.paddingBottom = `${Math.ceil(hidden + parseFloat(getComputedStyle(box).paddingBottom)) + 8}px`
  reveal(element)
}
/** Enter·아래 화살표는 같은 열의 아래 입력칸으로, Shift+Enter·위 화살표는 위로 옮긴다. 단지의 마지막 줄 다음은 아래 단지의 첫 줄이다. 한글을 조합하는 중의 Enter는 글자를 정하는 키라 옮기지 않는다. */
function moveInColumn(event: KeyboardEvent<HTMLTableElement>) {
  const input = event.target, down = event.key === 'ArrowDown' || event.key === 'Enter' && !event.shiftKey
  // Safari는 조합을 끝내는 Enter를 조합이 끝난 뒤에 보내고 keyCode 229로만 알린다.
  const composing = event.nativeEvent.isComposing || event.keyCode === 229
  if (!down && event.key !== 'ArrowUp' && event.key !== 'Enter' || composing || event.altKey || event.ctrlKey || event.metaKey) return
  if (!(input instanceof HTMLInputElement) || !input.dataset.column) return
  const column = [...document.querySelectorAll<HTMLInputElement>(`table[data-supply-grid] input[data-column="${input.dataset.column}"]`)]
  const next = column[column.indexOf(input) + (down ? 1 : -1)]
  event.preventDefault()
  next?.focus()
  next?.select()
}
/** 넓은 화면에서는 칸을 고르면 공고문 PDF를 그 값의 근거로 옮긴다. 좁은 화면은 PDF 보기로 바뀌어 입력이 가려지므로 옮기지 않는다. */
const wide = () => typeof window === 'undefined' || typeof window.matchMedia !== 'function' || window.matchMedia('(min-width: 901px)').matches

/**
 * PDF 단지 하나의 공급표. 주택형은 왼쪽 칸에 두고 공급대상마다 한 줄로 펼친다. 이름·수·금액은 그 칸에서 고치고,
 * 수를 함께 쓰는 칸은 이어진 줄끼리 한 칸으로 합쳐 보이며 그 칸의 '함께'를 눌러 함께 쓰는 칸을 고친다.
 */
export function SupplyTable({ review, name, rows, allRows, pending, open, pop, showReserve, repeatsReserve, showConverted, jeonse, onToggle, onPop, onOpenRows, onChange, onAddTargets, onEvidence, detail }: { review: Review; name: string
  /** 지금 보이는 주택형과, 이 단지의 모든 주택형(함께 쓰는 칸을 고칠 때 더할 수 있는 주택형) */
  rows: number[]; allRows: number[]; pending: PendingItem[]; open: (row: number) => boolean; pop: TablePop
  /** 예비 수 열과 전환보증금 열은 값이 있거나 운영자가 보이게 했을 때만 둔다. */
  showReserve: boolean; showConverted: boolean
  /** 예비입주자만 모집하는 공고라 예비 열을 접어 둔 표. 모집수를 고치면 예비 수도 함께 고친다. */
  repeatsReserve: boolean
  /** 월세가 없는 전세형 공고 */
  jeonse: boolean
  onToggle: (row: number) => void; onPop: (pop: TablePop) => void; onOpenRows: (rows: number[]) => void; onChange: (review: Review) => void
  /** 주택형 줄(row)에 공급대상 칸을 더한다. */
  onAddTargets: (row: number, targets: AddedTarget[]) => void
  onEvidence: (evidence: Evidence, cell?: Cell) => void; detail: (row: number) => ReactNode }) {
  const [confirm, confirmDialog] = useConfirm()
  /** 주택형 삭제는 확인을 받은 뒤에만 한다. 적용 전까지는 표 아래 되돌리기나 Ctrl/⌘+Z로 되돌린다. */
  async function removeType(row: number) {
    onPop(null)
    const paired = removalDeletes(review, [row])
    const ok = await confirm({ title: `${typeName(row)}을(를) 삭제할까요?`, tone: 'danger', confirmLabel: '삭제',
      body: <p>{`이 주택형을 저장하지 않습니다.${paired ? ' 지금 공급정보의 같은 주택형도 저장할 때 지웁니다.' : ''} 보정 내용을 적용하기 전에는 표 아래 '되돌리기'나 Ctrl/⌘+Z로 되돌릴 수 있습니다.`}</p> })
    if (ok) onChange(setTypesRemoved(review, [row], true))
  }
  const sheet = review.extraction.sheet, lines = tableLines(review, rows, open)
  const kinds: QuotaKind[] = showReserve ? ['WINNER', 'RESERVE'] : ['WINNER']
  const moneys = showConverted ? moneyFields : moneyFields.filter(([field]) => field !== 'convertedDeposit')
  const groups: Record<QuotaKind, CountGroup[]> = { WINNER: tableGroups(review, 'WINNER'), RESERVE: tableGroups(review, 'RESERVE') }
  const columns: Record<QuotaKind, CountBox[]> = { WINNER: countColumn(lines, groups.WINNER), RESERVE: countColumn(lines, groups.RESERVE) }
  /** 붙여넣거나 공고문에서 누른 수를 넣지 못했거나 대조할 것이 있으면 그 칸(key)에 알린다. */
  const [told, setTold] = useState<{ key: string; text: string } | null>(null)
  const tell = (input: HTMLInputElement, ...texts: (string | false)[]) => {
    const key = input.dataset.note!, text = texts.filter(Boolean).join(' ')
    setTold(text ? { key, text } : null)
    if (text) onPop({ type: 'cell', key })
  }
  const manwonNote = '금액 단위를 만원으로 읽었습니다. 보증금을 공고문과 대조하세요.', decreaseNote = '감액 금액이라 넣지 않았습니다.'
  /** 고치고 있는 공급대상 이름 칸에 처음 있던 이름. 칸을 떠날 때 분류를 새 이름에 맞춘다. */
  const nameBefore = useRef('')
  /** 공고문 임대조건표에서 한 줄을 복사해 금액 칸에 붙여넣으면 그 줄의 보증금·월세·전환보증금을 함께 넣는다. */
  function paste(event: ClipboardEvent<HTMLTableElement>) {
    const input = event.target, text = event.clipboardData.getData('text')
    if (!(input instanceof HTMLInputElement) || !input.hasAttribute(takesPdfNumber)) return
    const unit = Number(event.clipboardData.getData(copiedUnitType)) || amountUnit(text)
    if (!holdsSeveralNumbers(text)) return pasteAmount(event, input, text, unit)
    event.preventDefault()
    if (!input.dataset.money) return tell(input, '수가 여럿이라 넣지 않았습니다. 한 칸만 복사해 붙여넣으세요.')
    const { leases, unread, withoutDown, guessedUnit, inManwon } = pastedLeases(text, unit), [lease] = leases
    // 공고문의 대상 순서는 이 표와 다를 수 있어 여러 줄을 차례로 넣지 않는다.
    if (leases.length > 1) return tell(input, `임대조건이 ${leases.length}줄입니다. 한 줄씩 복사해 붙여넣으세요.`)
    if (!lease) return tell(input, '붙여넣은 글에서 임대조건을 읽지 못해 넣지 않았습니다.')
    if (unread) return tell(input, '읽지 못한 금액이 섞여 있어 넣지 않았습니다. 한 줄만 복사해 붙여넣으세요.')
    setLease(input, lease, guessedUnit && '금액 단위를 몰라 천원으로 읽었습니다. 보증금을 공고문과 대조하세요.', inManwon && manwonNote,
      withoutDown && '계약금이 빠진 글이라 다른 줄이 섞였을 수 있습니다. 월세를 공고문과 대조하세요.')
  }
  /** 천원·만원 표에서 복사한 보증금·전환보증금 하나는 원 단위로 바꿔 넣는다. 그 밖의 수 하나는 입력칸의 보통 붙여넣기다. */
  function pasteAmount(event: ClipboardEvent<HTMLTableElement>, input: HTMLInputElement, text: string, unit: number | null) {
    const amount = firstAmount(text), { column, money } = input.dataset
    if (!money || column === 'monthlyRent' || !amount || amount.sign !== '-' && (amount.value >= leastDeposit || unit === 1)) return
    event.preventDefault()
    if (amount.sign === '-') return tell(input, decreaseNote)
    fill(input, setMoney(review, Number(money), column!, String(amount.value * (unit ?? 1))),
      unit === null && '금액 단위를 몰라 적힌 그대로 넣었습니다. 공고문과 대조하세요.', unit === 10_000 && manwonNote)
  }
  /** 고르던 칸에서 시작한 값을 한 번에 넣는다. 브라우저의 글자 되돌리기로는 돌아가지 않으므로 Ctrl/⌘+Z가 표를 되돌리게 표시한다. */
  function fill(input: HTMLInputElement, next: Review, ...notes: (string | false)[]) {
    input.dataset.filled = ''
    onChange(next)
    tell(input, ...notes)
  }
  function setLease(input: HTMLInputElement, lease: PastedLease, ...notes: (string | false)[]) {
    const cell = Number(input.dataset.money)
    // 전세형 공고에는 월세가 없어, 그 자리의 수는 다른 금액이다.
    const fields = moneyFields.filter(([field]) => lease[field] !== null && !(jeonse && field === 'monthlyRent'))
    fill(input, fields.reduce((next, [field]) => setMoney(next, cell, field, String(lease[field])), review), ...notes,
      lease.convertedDeposit === null && cellText(targetCell(review, cell, 'convertedDeposit')) !== '' && '전환보증금은 함께 읽지 못해 그대로 두었습니다.')
  }
  /** 고르던 칸에 공고문에서 누른 수를 넣는다. 보증금 칸에서 누른 보증금은 그 줄의 월세·전환보증금도 식으로 확인되면 함께 넣는다. */
  function takePdfNumber(input: HTMLInputElement, { value, amount, lease, decrease, inManwon }: PdfNumber) {
    const { column, money, line } = input.dataset
    if (decrease) return tell(input, decreaseNote)
    if (column === 'WINNER' || column === 'RESERVE') {
      input.dataset.filled = ''
      setTold(null)
      return writeCount(column, Number(line), String(value))
    }
    if (column === 'rentalDeposit' && lease) return setLease(input, lease, inManwon && manwonNote)
    if (column === 'monthlyRent' && !isRent(value)) return tell(input, '월세로 볼 수 없는 금액이라 넣지 않았습니다.')
    const won = column === 'monthlyRent' ? value : amount
    if (won === null) return tell(input, '금액 단위를 알 수 없어 넣지 않았습니다.')
    fill(input, setMoney(review, Number(money), column!, String(won)), column !== 'monthlyRent' && inManwon && manwonNote)
  }
  const table = useRef<HTMLTableElement>(null)
  useEffect(() => {
    const element = table.current
    const take = (event: Event) => { if (event.target instanceof HTMLInputElement) takePdfNumber(event.target, (event as CustomEvent<PdfNumber>).detail) }
    element?.addEventListener(pdfNumberEvent, take)
    return () => element?.removeEventListener(pdfNumberEvent, take)
  })
  const typeName = (row: number) => typeSummary(review, row).name
  const duplicateNames = new Set<string>(), seen = new Set<string>()
  for (const row of allRows) {
    const label = typeName(row)
    if (seen.has(label)) duplicateNames.add(label)
    seen.add(label)
  }
  const typeLabel = (row: number) => {
    const { name, area } = typeSummary(review, row)
    if (!duplicateNames.has(name)) return name
    return area == null ? `${name} · 주택형 ${row + 1}` : `${name} · 전용 ${area}㎡`
  }
  // 저장할 때 같은 이름의 다른 줄과 한 주택형으로 합쳐지는 줄(저장과 같은 판정)
  const merges = sameNameMerges(review, allRows), keeps = new Set(merges.values())
  const mergesOnSave = (row: number) => merges.has(row) || keeps.has(row)
  const nameOf = (cell: number) => targetName(review, cell) || labelText(nameCell(review, cell)) || '이름 없는 대상'
  const where = (cell: number) => `${typeLabel(sheet.cells[cell].housingType)} ${nameOf(cell)}`
  const popKey = pop?.type === 'cell' ? pop.key : null
  const focusCell = (key: string, cell?: Cell | null) => { onPop({ type: 'cell', key }); if (cell?.evidence && wide()) onEvidence(cell.evidence, cell) }
  const changeLabel = (cell: number, field: string, change: (item: Cell) => Cell) => {
    const target = sheet.cells[cell].target
    onChange({ ...review, labels: review.labels.map(entry => entry.target === target ? { ...entry, cells: entry.cells.map(item => item.field === field ? change(item) : item) } : entry) })
  }
  /** 고른 칸 아래의 안내. 알릴 것이 없으면 그리지 않는다. */
  const note = (key: string, cell: Cell | null | undefined, extra: string | null, choose: (next: Cell) => void, money = false) => {
    if (popKey !== key) return null
    const blank = (value: unknown) => value === null || value === undefined || value === ''
    // 직접 더한 줄처럼 근거도 공고문 값도 지금 값도 없는 칸은 고르거나 대조할 것이 없다.
    const nothing = cell && !cell.evidence && !pendingCell(cell) && blank(cell.extracted.value) && blank(cell.before)
    const choices = cell && !cell.locked && !nothing && (pendingCell(cell) || differsFromNow(cell) || cell.reviewed), blocked = cell && !nothing ? extractedBlockReason(cell) : ''
    // '함께 바뀝니다' 같은 알림은 답하거나 고칠 때만 띄운다. 칸을 지날 때마다 떠서 아래 줄을 가리지 않게 한다.
    const info = extra && (choices || cell?.edited) ? extra : null
    const said = told?.key === key ? told.text : ''
    if (!said && !info && (nothing || !cell?.note) && !choices && !blocked) return null
    // 아직 답하지 않은 칸은 어느 선택지도 눌린 것으로 그리지 않는다. 눌려 보이면 이미 답한 것으로 읽힌다.
    const decided = cell ? !pendingCell(cell) : true
    // 확인할 칸에서는 시스템이 권하는 답(쓸 수 있으면 공고문 값, 아니면 지금 값)을 표시해 한 번에 고르게 한다.
    const recommended = cell && pendingCell(cell) ? canUseExtracted(cell) ? 'extracted' : 'keep' : null
    const show = (value: unknown) => blank(value) ? '비어 있음' : money ? shownMoney(value) : String(value)
    return <div className={styles.stNote} role="note" data-st-keep ref={makeRoom}>
      {said && <p role="alert">{said}</p>}
      {info && <p>{info}</p>}
      {!nothing && cell?.note && <p>{cell.note}</p>}
      {cell && choices && <div className={styles.stChoices} role="group" aria-label={`${cell.label} 값 고르기`}>
        <button type="button" aria-pressed={decided && cell.mode === 'extracted'} data-recommended={recommended === 'extracted' || undefined} disabled={!canUseExtracted(cell)} onClick={() => choose(chooseCellValue(cell, 'extracted'))}>{`공고문 값 ${show(cell.extracted.value)}`}{recommended === 'extracted' && <>{' '}<small>· 권장</small></>}</button>
        <button type="button" aria-pressed={decided && cell.mode === 'keep'} data-recommended={recommended === 'keep' || undefined} onClick={() => choose(chooseCellValue(cell, 'keep'))}>{cell.before === null ? '비워 두기' : `지금 값 ${show(cell.before)}`}{recommended === 'keep' && <>{' '}<small>· 권장</small></>}</button>
      </div>}
      {cell && blocked && !canUseExtracted(cell) && <p>{`공고문 값을 고를 수 없음: ${blocked}`}</p>}
      {cell?.evidence && <button type="button" className={styles.stTextButton} onClick={() => onEvidence(cell.evidence!, cell)}>{`공고문 ${cell.evidence.page}쪽에서 보기`}</button>}
    </div>
  }

  function evidenceCell(row: number) {
    return review.rows[row].cells.find(cell => cell.evidence?.path.startsWith(`housingTypes[${row}]`))
  }

  function showEvidence(row: number) {
    const cell = evidenceCell(row)
    if (cell?.evidence) onEvidence(cell.evidence, cell)
  }

  function manageCell(row: number, span: number) {
    const shown = pop?.type === 'manage' && pop.row === row, adding = pop?.type === 'addTarget' && pop.row === row
    const evidence = evidenceCell(row)?.evidence
    return <td rowSpan={span} className={styles.stManage}>
      <button type="button" data-st-keep className={styles.stMore} aria-label={`${typeName(row)} 관리`} aria-expanded={shown}
        onClick={() => onPop(shown ? null : { type: 'manage', row })}>⋯</button>
      {shown && <div className={styles.stPop} data-menu data-st-keep ref={reveal}>
        {evidence && <button type="button" onClick={() => { onPop(null); showEvidence(row) }}>PDF {evidence.page}쪽 보기</button>}
        <button type="button" onClick={() => onPop({ type: 'addTarget', row })}>공급대상 추가</button>
        <button type="button" className={styles.stDelete} aria-label={`${typeName(row)} 삭제`} onClick={() => void removeType(row)}>주택형 삭제</button>
      </div>}
      {adding && <AddTargetPop review={review} row={row} name={typeName(row)} onAdd={targets => { onPop(null); onAddTargets(row, targets) }} onCancel={() => onPop(null)} />}
    </td>
  }

  function typeCell(row: number, span: number) {
    const { area } = typeSummary(review, row), linkedArea = linkedHousingType(review, row)?.exclusiveArea, targets = review.rows[row].targets.filter(target => shownTarget(review, target)), items = rowPendingItems(pending, row)
    const checks = review.rows[row].cells.filter(cell => items.some(item => item.id === `cell:${cell.path}`))
    const actions = checks.map(cell => `${fieldName(cell)} ${blankName(cell) && cell.extracted.value == null ? '입력' : cell.state === 'invalid' ? '수정' : '확인'}`)
    if (items.some(item => item.id.startsWith('price:'))) actions.push('대표 가격 선택')
    // 공고문 표기가 그대로 맞는지만 물으면 값 창을 열지 않고 한 번에 답하게 한다.
    const askedName = checks.find(cell => cell.field === 'name' && pendingCell(cell) && canUseExtracted(cell))
    const waiting = actions.length > 0, needsComplex = items.some(item => item.id.startsWith('row:'))
    const isOpen = open(row) || targets.length <= 1, shown = pop?.type === 'detail' && pop.row === row
    return <th scope="row" rowSpan={span} className={styles.stType} data-review-id={`row:${row}`} tabIndex={-1}>
      <div className={styles.stTypeHead}>
        {targets.length > 1 && <button type="button" className={styles.stToggle} aria-expanded={isOpen} aria-label={`${typeName(row)} 대상별 줄 ${isOpen ? '접기' : '펼치기'}`} onClick={() => onToggle(row)}><AdminIcon name="chevronRight" /></button>}
        <button type="button" data-st-keep className={styles.stTypeName} aria-expanded={shown} aria-label={`${typeLabel(row)} 주택형 값`}
          onClick={() => { if (!shown && wide()) showEvidence(row); onPop(shown ? null : { type: 'detail', row }) }}>
          <strong>{typeName(row)}</strong>
        </button>
      </div>
      <small><span>{area != null ? `전용 ${area}㎡` : linkedArea != null ? `전용 ${linkedArea}㎡(단지)` : '면적 미확인'}</span>
        {!review.rows[row].existing && <span className={styles.stNew}>공고에 추가</span>}
      </small>
      {mergesOnSave(row) && <small className={styles.stQuiet}>같은 이름 줄과 저장할 때 한 주택형으로 합칩니다</small>}
      {linkSelect(row)}
      {waiting && <small><button type="button" data-st-keep className={styles.stTextButton} data-pending title={actions.join(' · ')} aria-expanded={shown}
        onClick={() => onPop(shown ? null : { type: 'detail', row })}>{actions[0]}{actions.length > 1 && ` 외 ${actions.length - 1}건`}</button></small>}
      {askedName && <small><button type="button" className={styles.stTextButton} aria-label={`${typeLabel(row)} 주택형 표기가 공고문과 같음`}
        onClick={() => onChange({ ...review, rows: review.rows.map((item, at) => at === row ? { ...item, cells: item.cells.map(cell => cell === askedName ? chooseCellValue(cell, 'extracted') : cell) } : item) })}>{`‘${askedName.extracted.value}’ 맞음`}</button></small>}
      {needsComplex && <small className={styles.stAlert}>단지를 정해야 저장됩니다</small>}
      {shown && <div className={styles.stDetail} data-st-keep ref={reveal}>{detail(row)}</div>}
    </th>
  }

  /**
   * 단지를 정한 주택형이 저장할 때 이을 단지 주택타입. 자동 연결이면 저장할 때 이을 주택타입(없으면 새로 만듦)을 보이고,
   * 다른 주택타입에 이어야 하면 그 자리에서 고른다.
   */
  function linkSelect(row: number) {
    const { candidates, cells } = review.rows[row], cell = cells.find(item => item.field === 'housingTypeId')
    if (!cell || cell.locked || !candidates.length || complexFor(review, row).housingComplexId === null) return null
    const id = linkedHousingTypeId(review.rows[row]), expected = expectedHousingType(review, row)
    const linked = linkedHousingType(review, row)
    const page = cells.find(item => item.field === 'name')?.evidence?.page
    // 선택칸에 이미 보이는 이름과 전용면적은 아래에서 되풀이하지 않는다.
    const label = linked ? housingTypeLabel(linked, candidates) : '', shown = linked ? `${linked.name} · 전용 ${linked.exclusiveArea}㎡` : ''
    const rest = [label.slice(shown.length).replace(/^ · /, ''), linked && page ? `PDF ${page}쪽` : ''].filter(Boolean).join(' · ')
    return <label className={styles.stLinkType}><span>단지 주택타입</span>
      <select aria-label={`${typeLabel(row)} 연결 주택타입`} title={label || undefined} value={id === null ? '' : String(id)} onChange={event => onChange(linkHousingType(review, row, event.target.value === '' ? null : Number(event.target.value)))}>
        <option value="">{expected ? `자동 · ${housingTypeLabel(expected, candidates)}` : '자동 · 새로 만듦'}</option>
        {id !== null && !candidates.some(type => type.id === id) && <option value={String(id)} disabled>기존 연결 유지</option>}
        {candidates.map(type => <option key={type.id} value={String(type.id)}>{housingTypeLabel(type, candidates)}</option>)}
      </select>
      {!linked && !id && <small className={styles.linkSummary}>단지에 새 주택타입 추가</small>}
      {rest && <small className={styles.linkSummary}>{rest}</small>}
    </label>
  }

  function summaryCell(line: Line) {
    const cells = line.cells, names = cells.map(nameOf), waiting = rowPendingItems(pending, line.row).some(item => /^(target|shared):/.test(item.id))
    // 접은 줄에 확인할 칸이 숨어 있으면 배지 대신 칸 색으로만 알린다. 누르면 펼쳐져 그 칸이 보인다.
    return <td className={styles.stSummary} data-pending={waiting || undefined}>{cells.length === 0 ? <span className={styles.stQuiet}>공급대상 없음</span>
      : <button type="button" className={styles.stSummaryButton} aria-label={`${typeName(line.row)} 대상별 줄 펼치기`} onClick={() => onToggle(line.row)}>{`대상 ${cells.length}개 · ${names.slice(0, 2).join(', ')}${names.length > 2 ? ` 외 ${names.length - 2}` : ''}`}</button>}
</td>
  }

  /** 같은 주택형에 이름이 같은 공급대상이 또 있으면 이 대상에만 있는 신청 조건. 없으면 두 줄이 중복으로 보인다. */
  function ownCondition(line: Line) {
    const parts = (cell: number) => { const value = labelOf(review, cell)?.cells.find(item => item.field === 'applicationCondition'), text = value && (sheetValue(value) ?? value.extracted.value); return typeof text === 'string' ? text.split(' · ') : [] }
    const twins = review.rows[line.row].targets.filter(item => item.cell !== line.cells[0] && shownTarget(review, item) && nameOf(item.cell) === nameOf(line.cells[0])).flatMap(item => parts(item.cell))
    return twins.length ? parts(line.cells[0]).filter(part => !twins.includes(part)).join(' · ') : ''
  }
  function targetTd(line: Line) {
    const cell = line.cells[0], label = nameCell(review, cell), entry = labelOf(review, cell), uses = targetUses(review, cell), key = `name:${cell}`
    const sameTarget = popKey?.startsWith('name:') && popKey !== key && sheet.cells[Number(popKey.slice(5))]?.target === sheet.cells[cell].target
    const labels = orderedGroups(entry?.groups ?? []).map(group => targetGroupLabels[group]), targetOpen = pop?.type === 'target' && pop.cell === cell
    const condition = entry?.cells.find(item => item.field === 'applicationCondition'), asks = labelAskedAt(review, cell)
    const namePending = asks && (!targetName(review, cell) || (label ? pendingCell(label) : false)), conditionPending = Boolean(asks && condition && pendingCell(condition))
    const suggestion = asks && !targetName(review, cell) && label && !label.locked ? suggestedTargetFor(review, cell) : null
    /** 권한 이름을 넣으면 함께 바뀌는 줄 수. 이름은 대상마다 하나라 그 대상을 쓰는 줄이 모두 바뀐다. */
    const named = suggestion ? sheet.cells.filter((item, at) => (suggestion.readAs ?? [sheet.cells[cell].target]).includes(item.target) && shownTarget(review, { cell: at })).length : 0
    // 분류가 이름과 같은 글이면(대학생 · 대학생) 줄마다 되풀이하지 않고, 그 줄에 마우스나 초점이 갈 때만 보인다.
    const compact = (text: string) => text.replace(/\s+/g, ''), sameAsName = !conditionPending && labels.length === 1 && compact(labels[0]) === compact(nameOf(cell))
    // 답할 신청 조건이 있으면 그 질문(공고문 조건·고르기·근거)을 창 맨 위에 둔다. 분류 칩 아래에 두면 스크롤해야 질문이 보인다.
    const askFirst = condition ? pendingCell(condition) : false
    const question = <>
        {condition && !condition.locked && (pendingCell(condition) || differsFromNow(condition) || condition.reviewed) && <>
          {pendingCell(condition) && <div className={styles.stQuote}>{condition.note && <p>{condition.note}</p>}<p>{`공고문 조건: ${condition.extracted.value === null || condition.extracted.value === '' ? '읽지 못함' : String(condition.extracted.value)}`}</p></div>}
          <div className={styles.stChoices} role="group" aria-label="신청 조건 값 고르기">
          <button type="button" aria-pressed={!pendingCell(condition) && condition.mode === 'extracted'} data-recommended={pendingCell(condition) && canUseExtracted(condition) || undefined} disabled={!canUseExtracted(condition)} onClick={() => changeLabel(cell, 'applicationCondition', item => chooseCellValue(item, 'extracted'))}>공고문 조건 쓰기{pendingCell(condition) && canUseExtracted(condition) && <>{' '}<small>· 권장</small></>}</button>
          <button type="button" aria-pressed={!pendingCell(condition) && condition.mode === 'keep'} onClick={() => changeLabel(cell, 'applicationCondition', item => chooseCellValue(item, 'keep'))}>지금 조건 유지</button></div></>}
        {condition?.evidence && <button type="button" className={styles.stTextButton} onClick={() => onEvidence(condition.evidence!, condition)}>{`공고문 ${condition.evidence.page}쪽에서 보기`}</button>}
    </>
    const remove = (!targetName(review, cell) || review.rows[line.row].targets.filter(item => shownTarget(review, item)).length > 1) &&
      <button type="button" className={styles.stTextButton} aria-label={`${typeName(line.row)} ${nameOf(cell)} 공급대상 삭제`}
        onClick={() => onChange({ ...review, removedTargets: [...review.removedTargets ?? [], cell] })}>이 줄 삭제</button>
    return <td className={styles.stTarget} data-review-id={`target:${line.row}:${line.at}`} tabIndex={-1} data-same={sameTarget || undefined}>
      <div className={styles.stTargetLine}>
        <input className={styles.stName} data-column="label" title={labelText(label) || undefined} aria-label={`${typeName(line.row)} 공급대상 ${line.at! + 1} 이름`} value={labelText(label)} placeholder="공급대상 이름" data-pending={namePending || undefined} aria-description={namePending ? '확인 필요' : undefined}
          onChange={event => changeLabel(cell, 'label', item => editCell(item, event.target.value))} onFocus={() => { nameBefore.current = labelText(label); focusCell(key, label) }}
          onBlur={() => { const next = followName(review, cell, nameBefore.current); if (next !== review) onChange(next) }} />
        {!suggestion && remove}
        <button type="button" data-st-keep className={styles.stChips} aria-expanded={targetOpen} aria-label={`${nameOf(cell)} 분류·신청 조건 고치기`} data-pending={conditionPending || undefined} aria-description={conditionPending ? '확인 필요' : undefined} data-same-name={sameAsName || undefined}
          onClick={() => onPop(targetOpen ? null : { type: 'target', cell })}>{labels.length ? <>{labels.slice(0, 2).map(item => <span key={item}>{item}</span>)}{labels.length > 2 && <span>{`외 ${labels.length - 2}`}</span>}</> : <span>분류 없음</span>}</button>
      </div>
      {!conditionPending && ownCondition(line) && <small className={styles.linkSummary}>{ownCondition(line)}</small>}
      {suggestion && <button type="button" className={styles.stTextButton} aria-label={`${typeName(line.row)} 공급대상 이름을 ${suggestion.name}(으)로 넣기`}
        onClick={() => onChange(applySuggestedTarget(review, cell, suggestion))}>{`‘${suggestion.name}’ ${named > 1 ? `${named}줄에 ` : ''}넣기`}</button>}
      {conditionPending && !suggestion && !targetOpen && condition && <>
        {canUseExtracted(condition) ? <><small className={styles.linkSummary}>{`신청 조건: ${condition.extracted.value}`}</small>
          <button type="button" className={styles.stTextButton} aria-label={`${nameOf(cell)} 신청 조건이 공고문과 같음`} onClick={() => changeLabel(cell, 'applicationCondition', item => chooseCellValue(item, 'extracted'))}>조건 맞음</button></>
          : <button type="button" data-st-keep className={styles.stTextButton} onClick={() => onPop({ type: 'target', cell })}>신청 조건 확인</button>}</>}
      {suggestion?.condition && <small className={styles.linkSummary}>{`신청 조건: ${suggestion.condition}`}</small>}
      {suggestion && remove}
      {note(key, label, uses > 1 ? `이 이름은 ${uses}줄에 쓰입니다. 고치면 모두 바뀝니다.` : null, next => changeLabel(cell, 'label', () => next))}
      {targetOpen && entry && <div className={styles.stPop} data-st-keep ref={reveal} role="dialog" aria-label={`${nameOf(cell)} 분류·신청 조건`}>
        <header><strong>{nameOf(cell)}</strong><button type="button" className={styles.stTextButton} onClick={() => onPop(null)}>닫기</button></header>
        {askFirst && question}
        <p className={styles.hint}>{uses > 1 ? `이름·분류·신청 조건은 이 대상을 쓰는 ${uses}줄에 함께 적용됩니다.` : '이 줄에만 쓰이는 대상입니다.'}</p>
        <fieldset className={styles.stGroups}><legend>분류</legend>{targetGroups.map(group => <button type="button" key={group} aria-pressed={entry.groups.includes(group)}
          onClick={() => onChange({ ...review, labels: review.labels.map(item => item.target === entry.target ? { ...item, groups: toggledGroup(item.groups, group, !item.groups.includes(group)) as TargetGroup[], groupsEdited: true } : item) })}>{targetGroupLabels[group]}</button>)}</fieldset>
        {condition && <label className={styles.stCondition}>신청 조건<textarea rows={3} value={labelText(condition)} placeholder="공고문에 적힌 신청 조건" data-pending={pendingCell(condition) || undefined}
          onChange={event => changeLabel(cell, 'applicationCondition', item => editCell(item, event.target.value))} /></label>}
        {!askFirst && question}
      </div>}
    </td>
  }

  function moneyTd(line: Line, field: string, label: string) {
    const cell = line.cells[0], item = targetCell(review, cell, field), key = `money:${cell}:${field}`
    const mates = moneyMates(review, cell, field).filter(member => member !== cell)
    const focused = popKey?.startsWith('money:') ? popKey.split(':') : null
    const shared = focused !== null && popKey !== key && focused[2] === field && moneyMates(review, Number(focused[1]), field).includes(cell)
    // 같은 판단인 금액 확인은 확인이 남은 칸 중 처음 칸에서 한 번만 묻는다.
    const asking = pendingMoney(review, cell, field)
    return <td key={field} className={styles.stMoney} data-same={shared || undefined}>
      <MoneyInput className={styles.stNumber} {...{ [takesPdfNumber]: '' }} data-column={field} data-money={cell} data-note={key} placeholder="없음" aria-label={`${where(cell)} ${label}`} value={cellText(item)} data-pending={asking || undefined} aria-invalid={item?.state === 'invalid' || undefined}
        onChange={value => onChange(setMoney(review, cell, field, value))} onFocus={() => focusCell(key, item)} />
      {note(key, item, mates.length ? `${mates.length <= 2 ? mates.map(where).join(', ') : `${where(mates[0])} 외 ${mates.length - 1}칸`}에도 이 답(공고문 값·지금 값)이 함께 적용됩니다. 직접 고치면 이 줄만 바뀝니다.` : null,
        next => onChange(chooseMoney(review, cell, field, next.mode)), true)}
    </td>
  }

  function caption(group: CountGroup, kind: QuotaKind) {
    const also = group.members.length === 1 ? groupsOf(groups[kind], group.members[0]).also : []
    if (also.length) return `함께 쓰는 ${groupNumber(review, also[0], groups[kind]).text || '?'}에도 포함`
    if (group.members.length === 1) return '이 칸만'
    const types = [...new Set(group.members.filter(member => shownTarget(review, { cell: member })).map(member => sheet.cells[member].housingType))].sort((left, right) => left - right)
    if (types.length === 1) return `대상 ${group.members.length}개 합계`
    const names = [...new Set(types.map(typeName))]
    if (names.length === 1) return `${names[0]}형 ${types.length}개 함께`
    return `${names.length > 3 ? `${names[0]} 외 ${names.length - 1}` : names.join('·')} 함께`
  }

  function writeCount(kind: QuotaKind, at: number, input: string) {
    const box = columns[kind][at]
    const write = (next: Review, members: number[]) => onChange(repeatsReserve ? repeatInReserve(next, members, input) : next)
    if (box.type === 'none' && box.cell !== null) write(setOwnCount(review, box.cell, kind, input), [box.cell])
    if (box.type === 'head') write(setGroupNumber(review, box.group, input), box.group.members)
  }

  function countTd(kind: QuotaKind, at: number) {
    const box = columns[kind][at], line = lines[at], key = `${kind}:${at}`, field = countFieldOf(kind)
    if (box.type === 'covered') return null
    const picker = (group: CountGroup, number: string, source = review) => <GroupPopover review={source} group={group} kind={kind} number={number} rows={allRows} typeName={typeLabel} nameOf={nameOf}
      regroup={repeatsReserve && kind === 'WINNER' ? regroupWithReserve : regroupCells} onChange={(next, touched) => { onChange(next); onOpenRows(touched) }} onClose={() => onPop(null)} />
    if (box.type === 'none') {
      if (box.cell === null) return <td key={key} className={styles.stCount}><span className={styles.stQuiet}>없음</span></td>
      const cell = box.cell, item = targetCell(review, cell, field), noteKey = `own:${kind}:${cell}`, live = !regroupedOwnCount(review, cell, field)
      // PDF에 수량 묶음이 없는 칸은 다른 대상을 선택할 때만 새 묶음을 기록한다.
      const input = live ? cellText(item) : ''
      const edit = { id: nextGroupId(review.regrouped), kind, quota: null, members: [cell], input: item && pendingCell(item) ? '' : input }
      const opened = pop?.type === 'group' && pop.kind === kind && pop.anchor === cell && pop.id === edit.id
      return <td key={key} className={styles.stCount} data-alone>
        <div className={styles.stCountBox}>
          <input className={styles.stNumber} {...{ [takesPdfNumber]: '' }} data-column={kind} data-line={at} data-note={noteKey} inputMode="numeric" aria-label={`${where(cell)} ${kindLabel[kind]} 수`} value={input} placeholder="없음" data-pending={live && item && pendingCell(item) || undefined}
            onChange={event => writeCount(kind, at, digits(event.target.value))} onFocus={() => focusCell(noteKey, item)} />
          <button type="button" data-st-keep className={styles.stCaption} aria-expanded={opened} aria-label={`${where(cell)} ${kindLabel[kind]} 대상 묶기`}
            onClick={() => onPop(opened ? null : { type: 'group', kind, id: edit.id, anchor: cell })}>묶기</button>
        </div>
        {opened && picker({ ...edit, edit }, edit.input, { ...review, regrouped: [...(review.regrouped ?? []), edit] })}
        {note(noteKey, live ? item : null, null, next => onChange(changeTargetCell(review, cell, field, () => next)))}
      </td>
    }
    if (box.type === 'mixed') {
      const numbers = box.groups.map(group => group ? groupNumber(review, group, groups[kind]).text || '?' : '없음')
      return <td key={key} className={styles.stCount}><button type="button" className={styles.stMixed} aria-label={`${typeName(line.row)} ${kindLabel[kind]} 수 ${numbers.length}개, 펼쳐서 보기`} onClick={() => onToggle(line.row)}>
        <strong>{numbers.join(' · ')}</strong><small>{`수 ${numbers.length}개 · 펼치기`}</small></button></td>
    }
    const { group, span } = box, number = groupNumber(review, group, groups[kind])
    const covered = lines.slice(at, at + span).flatMap(item => item.cells)
    const popHere = pop?.type === 'group' && pop.kind === kind && pop.id === group.id && (covered.includes(pop.anchor) || box.type === 'head' && !anchored(kind, group))
    const openGroup = () => onPop(popHere ? null : { type: 'group', kind, id: group.id, anchor: line.cells[0] })
    const popover = popHere && picker(group, number.text)
    if (box.type === 'link') return <td key={key} rowSpan={span} className={styles.stCount} data-shared>
      <button type="button" data-st-keep className={styles.stLink} aria-expanded={popHere} aria-label={`${kindLabel[kind]} ${number.text || '수 없음'}, ${typeName(box.headRow)} 칸과 함께 씁니다. ${kindLabel[kind]} 대상 묶기`} onClick={openGroup}>
        <small>{box.headRow === line.row ? '위 칸과 함께' : `${typeName(box.headRow)} 칸과 함께`}</small><strong>{number.text || '?'}</strong></button>{popover}</td>
    const shared = group.quota !== null && !group.edit ? review.shared.find(entry => entry.quota === group.quota) : undefined
    // 삭제한 주택형과 함께 쓰던 수는 남은 주택형이 그대로 쓰므로, 운영자가 수를 고치거나 그대로 쓰겠다고 답할 때까지 확인할 것으로 둔다.
    const lost = shared !== undefined && lostSharedMember(review, shared) && !shared.cell.reviewed
    const waiting = number.cell ? pendingCell(number.cell) || lost : groupCount(number.text) === null, noteKey = `group:${kind}:${group.id}`
    const text = caption(group, kind), alone = text === '이 칸만'
    const choose = (next: Cell) => {
      if (!number.cell) return
      if (shared) onChange({ ...review, shared: review.shared.map(entry => entry === shared ? { ...entry, cell: next } : entry) })
      else if (number.cell.field === 'count') onChange({ ...review, rows: review.rows.map((row, index) => index === line.row ? { ...row, cells: row.cells.map(item => item.path === next.path ? next : item) } : row) })
      else onChange(changeTargetCell(review, group.members[0], field, () => next))
    }
    return <td key={key} rowSpan={span} className={styles.stCount} data-shared={group.members.length > 1 || undefined} data-alone={alone || undefined}
      {...shared ? { 'data-review-id': `shared:${sharedRow(review, shared)}:${shared.quota}`, tabIndex: -1 } : {}}>
      <div className={styles.stCountBox}>
        <input className={styles.stNumber} {...{ [takesPdfNumber]: '' }} data-column={kind} data-line={at} data-note={noteKey} inputMode="numeric" aria-label={`${typeLabel(line.row)} ${group.members.length > 1 ? `함께 쓰는 ${kindLabel[kind]} 수` : `${nameOf(group.members[0])} ${kindLabel[kind]} 수`}`} value={number.text} placeholder="수 적기"
          data-pending={waiting || undefined} onChange={event => writeCount(kind, at, digits(event.target.value))} onFocus={() => focusCell(noteKey, number.cell)} />
        <button type="button" data-st-keep className={styles.stCaption} aria-expanded={popHere} aria-label={`${alone ? where(group.members[0]) : text}. ${kindLabel[kind]} 대상 묶기`} title={`${kindLabel[kind]} 대상 묶기`} onClick={openGroup}>{alone ? '묶기' : <>{breakable(text)}<AdminIcon name="chevronDown" /></>}</button>
      </div>
      {lost && number.cell && <small className={styles.stAlert}>{review.removedTargets?.length ? '삭제한 줄과 함께 쓰던 수입니다.' : '삭제한 주택형과 함께 쓰던 수입니다.'}{' '}
        <button type="button" className={styles.stTextButton} onClick={() => choose({ ...number.cell!, reviewed: true })}>이 수 그대로 쓰기</button></small>}
      {note(noteKey, number.cell, null, choose)}{popover}</td>
  }
  /** 열린 '함께 쓰는 칸' 창이 닻을 내린 칸이 지금 표에 보이는지. 줄이 바뀌어 안 보이면 수를 적는 칸에 붙인다. */
  function anchored(kind: QuotaKind, group: CountGroup) {
    return pop?.type === 'group' && columns[kind].some((box, at) => (box.type === 'head' || box.type === 'link') && box.group.id === group.id && lines.slice(at, at + box.span).some(line => line.cells.includes(pop.anchor)))
  }

  const spans = new Map<number, number>()
  lines.forEach(line => spans.set(line.row, (spans.get(line.row) ?? 0) + 1))
  return <div className={styles.stScroll} data-reserve={showReserve || undefined} data-converted={showConverted || undefined}><table ref={table} className={styles.st} data-supply-grid aria-label={`${name} 공급표`} onKeyDown={moveInColumn} onPaste={paste}
    onChange={event => { setTold(null); if (event.target instanceof HTMLElement) delete event.target.dataset.filled }}>
    <colgroup><col className={styles.stColType} /><col />{kinds.map(kind => <col key={kind} className={styles.stColCount} />)}{moneys.map(([field]) => <col key={field} className={field === 'monthlyRent' ? styles.stColRent : styles.stColMoney} />)}<col className={styles.stColManage} /></colgroup>
    <thead><tr><th scope="col">주택형</th><th scope="col">공급대상</th>{kinds.map(kind => <th scope="col" key={kind}>{kindLabel[kind]}</th>)}{moneys.map(([field, label]) => <th scope="col" key={field}>{label}</th>)}<th scope="col">관리</th></tr></thead>
    <tbody>{lines.map((line, at) => <tr key={`${line.row}:${line.at ?? 'all'}`} data-first={lines[at - 1]?.row !== line.row || undefined}
      onClick={event => {
        if (wide() && event.target instanceof Element && !event.target.closest('button,input,select,textarea,a,label,[data-st-keep]')) showEvidence(line.row)
      }}>
      {lines[at - 1]?.row !== line.row && typeCell(line.row, spans.get(line.row)!)}
      {line.at === null ? summaryCell(line) : targetTd(line)}
      {kinds.map(kind => countTd(kind, at))}
      {moneys.map(([field, label]) => line.at === null ? <td key={field} className={styles.stMoney}><span className={styles.stQuiet}>{moneySummary(review, line.row, field)}</span></td> : moneyTd(line, field, label))}
      {lines[at - 1]?.row !== line.row && manageCell(line.row, spans.get(line.row)!)}
    </tr>)}</tbody>
  </table>{confirmDialog}</div>
}

/** 주택형 아래에서 공급대상을 고른다. 다른 주택형을 펼치는 것만으로는 모집 수가 바뀌지 않는다. */
function GroupPopover({ review, group, kind, number, rows, typeName, nameOf, regroup, onChange, onClose }: { review: Review; group: CountGroup; kind: QuotaKind; number: string; rows: number[]
  typeName: (row: number) => string; nameOf: (cell: number) => string; regroup: typeof regroupCells; onChange: (review: Review, touched: number[]) => void; onClose: () => void }) {
  const [added, setAdded] = useState<number[]>([])
  const sheet = review.extraction.sheet, rowOf = (cell: number) => sheet.cells[cell].housingType
  const read = group.quota === null ? [] : sheet.quotas[group.quota].members
  const names = new Set(group.members.map(cell => typeSummary(review, rowOf(cell)).name))
  const sameName = rows.filter(row => names.has(typeSummary(review, row).name))
  const shown = [...new Set([...group.members, ...read].map(rowOf).concat(added, sameName))].filter(row => !removedType(review, row)).sort((left, right) => left - right)
  const groups = tableGroups(review, kind)
  const deciding = group.members.filter(cell => groupsOf(groups, cell).own?.id === group.id)
  const change = (cells: number[], on: boolean) => onChange(regroup(review, group, cells, on), [...new Set(cells.map(rowOf))])
  const others = rows.filter(row => !shown.includes(row) && review.rows[row].targets.length > 0)
  const title = `${kindLabel[kind]} 대상 묶기`
  const count = groupCount(number)
  return <div className={styles.stPop} data-side="left" data-st-keep ref={reveal} role="dialog" aria-label={title}>
    <header><strong>{title}</strong><button type="button" className={styles.stTextButton} onClick={onClose}>닫기</button></header>
    <p className={styles.groupTotal} aria-live="polite">
      <span>대상 {group.members.filter(cell => shownTarget(review, { cell })).length}개 선택</span>
      <strong>{count === null ? (number ? '수량 확인 필요' : '수량 미입력') : `합계 ${count.toLocaleString('ko-KR')}세대`}</strong>
    </p>
    <p className={styles.hint}>{count === null ? '선택한 대상의 합계를 표에 입력하세요.' : '선택한 대상의 개별 수 대신 이 합계를 한 번만 셉니다.'}</p>
    <div className={styles.stMatrix}>{shown.map(row => {
      const cells = review.rows[row].targets.filter(target => shownTarget(review, target)).map(target => target.cell), inside = cells.filter(cell => group.members.includes(cell))
      const all = inside.length === cells.length, canClear = deciding.some(cell => !cells.includes(cell))
      return <div key={row} role="group" aria-label={typeName(row)}>
        <header><strong>{typeName(row)}</strong>
          {cells.length > 1 && (!all || canClear) && <button type="button" className={styles.stTextButton}
            onClick={() => change(cells, !all)}>{all ? '전체 해제' : '전체 선택'}</button>}
        </header>
        {cells.map(cell => {
          const last = deciding.length === 1 && deciding[0] === cell
          return <label key={cell}>
            <input type="checkbox" autoFocus={added.at(-1) === row && cell === cells[0]} checked={group.members.includes(cell)} disabled={last}
              onChange={event => change([cell], event.target.checked)} />
            {nameOf(cell)}
            {last && <small>최소 1개</small>}
          </label>
        })}
      </div>
    })}</div>
    {others.length > 0 && <select className={styles.stAddRow} aria-label="다른 주택형 추가" value="" onChange={event => {
      const value = event.target.value
      if (value !== '') setAdded(current => [...current, Number(value)])
    }}>
      <option value="">다른 주택형 추가</option>{others.map(row => <option key={row} value={row}>{typeName(row)}</option>)}</select>}
  </div>
}

/** 주택형 한 줄에 공급대상 칸을 더하는 창. 그 줄에 이미 있는 대상은 고를 수 없다. */
function AddTargetPop({ review, row, name, onAdd, onCancel }: { review: Review; row: number; name: string; onAdd: (targets: AddedTarget[]) => void; onCancel: () => void }) {
  const excluded = review.rows[row].targets.filter(target => shownTarget(review, target)).map(target => review.extraction.sheet.cells[target.cell].target)
  // 이미 대상이 있는 주택형에 더하는 것이라 미리 고르지 않는다.
  const [values, setValues] = useState<string[]>([])
  const [targetName, setTargetName] = useState(''), [error, setError] = useState('')
  const submit = () => {
    const targets = pickedTargets(values, targetName)
    if (typeof targets === 'string') return setError(targets)
    onAdd(targets)
  }
  return <div className={`${styles.stPop} ${styles.stAddTarget}`} data-st-keep ref={reveal} role="group" aria-label={`${name} 공급대상 추가`}>
    <TargetPicker review={review} excluded={excluded} values={values} name={targetName} onChange={next => { setValues(next); setError('') }} onName={setTargetName} />
    {error && <p role="alert" className={styles.error}>{error}</p>}
    <div className={styles.actions}>
      <button type="button" className={styles.stTextButton} onClick={submit}>추가</button>
      <button type="button" className={styles.stTextButton} onClick={onCancel}>취소</button>
    </div>
  </div>
}
