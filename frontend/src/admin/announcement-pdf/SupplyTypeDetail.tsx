import { useRef, useState } from 'react'
import { Button } from '../../design-system/components/Button'
import type { JsonWorkspace } from '../announcement-json/api'
import { AdminIcon } from '../shared/AdminIcon'
import { HousingTypeEditor } from './HousingTypeEditor'
import { ComplexTypesPanel } from './ComplexTypesPanel'
import type { Evidence } from './extraction'
import type { ComplexLabels, HousingCandidates } from './matching'
import { areaOnlyTypeName, complexFor, editCell, expectedHousingType, housingTypePrice, linkName, linkedHousingType, linkedHousingTypeId, pendingCell, pendingPrice, validCellValue, typeCountFromGroups, countFollowsTarget, type Cell, type Review, type ReviewFilter, type RowReview } from './review'
import { ReviewCells } from './ReviewCells'
import { fieldName, houseTypesOf, typeSummary } from './supplyView'
import styles from './PdfCorrection.module.css'

/**
 * 주택형 한 줄의 값(표기·면적·입주 예정월·모집수·연결 주택타입)과 단지 화면 가격. 표의 주택형 칸에서 열어 지금 값과 공고문 값을 견주어 고른다.
 * 대상별 수·금액은 표에서 바로 고치므로 여기에 두지 않는다.
 */
export function SupplyTypeDetail({ review: current, index, workspace, housing, complexes, filter, onChange, onEvidence, onJump, onSave, saveDisabled, onClose }: { review: Review; index: number; workspace: JsonWorkspace
  housing: HousingCandidates; complexes: ComplexLabels; filter: ReviewFilter; onChange: (review: Review) => void; onEvidence: (evidence: Evidence, cell?: Cell) => void
  onJump?: (target: string) => void; onSave: (review: Review) => void; saveDisabled?: boolean; onClose: () => void }) {
  // 주택타입 패널은 편집 상태를 갖지 않아 닫았다 열어도 고른 값이 그대로다.
  const [draft, setDraft] = useState<RowReview | null>(null)
  const title = useRef<HTMLButtonElement>(null)
  const withRow = (next: RowReview): Review => ({ ...current, rows: current.rows.map((item, at) => at === index ? { ...item, cells: next.cells, priceTarget: next.priceTarget } : item) })
  const review = draft ? withRow(draft) : current
  const [panelOpen, setPanelOpen] = useState(false)
  const row = review.rows[index], source = review.extraction.sheet.housingTypes[index], complex = complexFor(review, index), complexId = complex.housingComplexId
  const expected = expectedHousingType(review, index), houses = houseTypesOf(review, index), regrouped = typeCountFromGroups(review, index)
  const update = (next: RowReview) => draft ? setDraft(next) : onChange(withRow(next))
  // 표에서 모집 묶음을 다시 묶은 주택형은 그 묶음이 수를 정하고, 공급대상이 하나인 주택형은 표의 모집 칸이 같은 수라 주택형 모집수를 묻지 않는다.
  const shownCells = regrouped || countFollowsTarget(review, index) ? row.cells.filter(cell => cell.field !== 'count') : row.cells
  const pending = shownCells.filter(pendingCell)
  const first = pending[0]
  const priceFirst = !first && pendingPrice(review, index)
  const destination = complexId === null ? '단지 미정' : complex.housingComplexName ?? complexes[complexId] ?? '이름 없는 단지'
  const changeCells = (cells: Cell[]) => {
    const next = row.cells.map(cell => cells.find(item => item.path === cell.path) ?? cell)
    update({ ...row, cells: next, ...(linkedHousingTypeId({ ...row, cells: next }) !== linkedHousingTypeId(row) ? { priceTarget: undefined } : {}) })
  }
  const link = (typeId: number) => update({ ...row, priceTarget: undefined, cells: row.cells.map(cell => cell.field === 'housingTypeId' ? editCell(cell, String(typeId)) : cell) })
  const nameCell = row.cells.find(cell => cell.field === 'name')!
  const name = nameCell.input ?? typeSummary(review, index).name
  const invalid = shownCells.find(cell => cell.mode === 'manual' && !validCellValue(cell.kind, cell.value))
  function cancel() {
    setDraft(null)
    requestAnimationFrame(() => title.current?.focus({ preventScroll: true }))
  }
  function save() {
    if (saveDisabled || invalid) return
    onSave(review)
    onClose()
  }
  return <section className={styles.typeDetail} aria-label={`주택형 ${index + 1} 값`} data-editing={draft ? true : undefined}
    onKeyDown={event => {
      if (draft && event.key === 'Escape') {
        event.stopPropagation()
        if (!event.nativeEvent.isComposing) cancel()
      }
    }}>
    <header>
      {draft ? <input className={styles.typeNameInput} aria-label="주택형명" value={name} autoFocus
        onFocus={event => event.target.select()} aria-invalid={invalid === nameCell || undefined}
        onChange={event => changeCells([editCell(nameCell, event.target.value)])}
        onKeyDown={event => {
          if (event.key === 'Enter' && !event.nativeEvent.isComposing) { event.preventDefault(); save() }
        }} /> : <h3>
        <button type="button" ref={title} className={styles.typeName} aria-label={`${name} 주택형명 수정`}
          onClick={() => setDraft(row)}><span>{name}</span><AdminIcon name="pencil" /></button>
      </h3>}
      {!draft && <Button data-design-system className={styles.quietButton} aria-expanded={panelOpen} onClick={() => setPanelOpen(open => !open)}>{panelOpen ? '단지 주택타입 닫기' : '단지 주택타입 보기'}</Button>}
      <Button data-design-system className={styles.typeClose} aria-label="닫기" onClick={onClose}><AdminIcon name="close" /></Button>
    </header>
    <div className={styles.typeBody}>
    {first && <div className={styles.checkReason}>
      <strong>{fieldName(first)} 확인</strong>
      <span>{first.state === 'invalid' ? '입력 형식을 확인하세요.' : first.note || '기존 값과 PDF 추출값 중 반영할 값을 선택하세요.'}</span>
      {first.evidence && <Button data-design-system className={styles.quietButton} onClick={() => onEvidence(first.evidence!, first)}>PDF {first.evidence.page}쪽 대조</Button>}
    </div>}
    {priceFirst && <HousingTypePrice review={review} index={index} update={update} />}
    <p className={styles.hint}>{complexId === null ? <>단지가 미정입니다. {onJump && <Button data-design-system className={styles.quietButton} onClick={() => onJump('complex')}>단지 정하기로 이동</Button>}</>
      : `${destination} · ${row.existing ? '공고에 등록된 주택형' : '공고에 추가'}`}</p>
    {/* 공고문은 주택형(신청형) 하나로 모집하고, 단지에는 그 아래 주택타입을 따로 둔다. 모집수·임대조건은 이 주택형 한 줄에 둔다. */}
    {houses.length > 0 && <p>{`함께 모집하는 단지 주택타입: ${houses.map(house => house.area === null ? house.name : `${house.name}(전용 ${house.area}㎡)`).join(', ')}`}</p>}
    {source.constructedHouseholdCount != null && <p className={styles.hint}>{`공고문 건설호수 ${String(source.constructedHouseholdCount)}세대`}</p>}
    {/* 연결 주택타입을 비워 두면 저장할 때 같은 이름의 주택타입에 잇고, 없으면 그 이름으로 새로 만든다. */}
    {linkedHousingTypeId(row) === null && complexId !== null && <p className={styles.hint}>{expected
      ? `연결 주택타입: 저장하면 '${expected.name}'(전용 ${expected.exclusiveArea}㎡)에 연결합니다.`
      : linkName(review, index) ? `연결 주택타입: 이 단지에 '${linkName(review, index)}' 주택타입이 없어 저장하면 새로 만듭니다.`
        : '연결 주택타입: 주택형 표기를 정하면 연결할 주택타입을 알려 줍니다.'}</p>}
    {expected && areaOnlyTypeName(linkName(review, index)) && expected.name !== linkName(review, index) && <p className={styles.hint}>공고에는 PDF 표기를 쓰고, 같은 면적으로 연결한 단지에는 기존 주택타입 이름을 유지합니다.</p>}
    {regrouped && <p className={styles.hint}>모집수는 표에서 다시 묶은 수를 따릅니다.</p>}
    <ReviewCells renderResult={draft ? cell => <HousingTypeEditor cell={cell} candidates={row.candidates} name={name}
      onChange={value => changeCells([editCell(cell, value)])} /> : undefined}
      explainedPath={first?.path} housingTypes={row.candidates} otherHousingTypes={Object.values(housing).flat()} cells={first ? [...pending, ...shownCells.filter(cell => !pendingCell(cell))] : shownCells} scope={`주택형 ${index + 1}`} filter={filter} onChange={changeCells} onEvidence={onEvidence} />
    {/* 저장하면 단지 화면 가격이 바뀔 수 있으므로 어느 필터에서 저장해도 관리자가 고른 값을 보이게 한다. */}
    {!priceFirst && <HousingTypePrice review={review} index={index} update={update} />}
    {panelOpen && !draft && <ComplexTypesPanel complexName={destination} complexId={complexId} review={review} workspace={workspace}
      types={complexId === null ? [] : housing[complexId] ?? row.candidates} rowIndex={index} linkedId={linkedHousingTypeId(row) ?? expected?.id ?? null} onLink={link} onClose={() => setPanelOpen(false)} />}
    </div>
    <footer>
      {invalid && <span role="alert">{fieldName(invalid)} 입력값을 확인하세요.</span>}
      {draft && <Button data-design-system className={styles.secondaryButton} onClick={cancel}>취소</Button>}
      <Button data-design-system disabled={saveDisabled || !!invalid} onClick={save}>저장</Button>
    </footer>
  </section>
}

/** 주택타입 기본 임대조건(사용자 화면의 단지 가격·필터에 쓰는 값)을 이 공고의 어느 대상 금액으로 갱신할지 보여 주고 고르게 한다. */
function HousingTypePrice({ review, index, update }: { review: Review; index: number; update: (row: RowReview) => void }) {
  // 화면과 저장이 같은 주택타입을 보도록 저장 기준(연결 주택타입 칸 → 같은 이름 주택타입)으로 고른다.
  const row = review.rows[index], type = linkedHousingType(review, index), price = housingTypePrice(review, index, type)
  if (!price.options.length || complexFor(review, index).housingComplexId === null) return null
  const won = (value: number | null | undefined) => typeof value === 'number' ? `${value.toLocaleString('ko-KR')}원` : '미확인'
  // 지금 값이 없거나(금액이 모두 비었거나 새로 만들 주택타입) 모르면 값을 적지 않는다.
  const hasCurrent = Boolean(type) && (typeof type?.basicDeposit === 'number' || typeof type?.basicMonthlyRent === 'number')
  const current = price.unknown ? '확인하지 못함' : hasCurrent ? `보증금 ${won(type?.basicDeposit)} · 월 ${won(type?.basicMonthlyRent)}` : '없음'
  const chosen = price.chosen === null ? null : price.options[price.chosen]
  const unchanged = chosen !== null && chosen.deposit === type?.basicDeposit && chosen.monthlyRent === type?.basicMonthlyRent
  const chosenName = chosen === null ? '' : price.same ? '모든 대상' : chosen.label
  return <section className={styles.rowPart} aria-label={`주택형 ${index + 1} 단지 화면에 보일 가격`} data-review-id={`price:${index}`} tabIndex={-1}>
    <h4>단지 화면에 보일 가격</h4>
    <p className={styles.hint}>지금 보이는 값: {current}</p>
    {price.confirm && <div className={styles.pending}><p><strong>확인 필요</strong> 지금 보이는 값은 이전 공고문 보정에서 정한 값입니다. 이번 공고문 값으로 바꾸려면 아래에서 대상을 고르세요.</p><Button data-design-system className={styles.secondaryButton} onClick={() => update({ ...row, priceTarget: null })}>{`주택형 ${index + 1} 지금 값 유지`}</Button></div>}
    {/* 금액이 모두 같아도 관리자가 지금 값을 유지할 수 있게 고르는 칸을 둔다. */}
    <label>주택형 {index + 1} 가격으로 쓸 대상<select value={chosen === null ? '' : String(chosen.index)} onChange={event => update({ ...row, priceTarget: event.target.value === '' ? null : Number(event.target.value) })}>
      <option value="">{price.unknown ? '지금 값 유지' : `지금 값 유지 · ${current}`}</option>
      {(price.same ? price.options.slice(0, 1) : price.options).map(option => <option key={option.index} value={option.index}>{price.same ? '모든 대상' : option.label} · 보증금 {won(option.deposit)} · 월 {won(option.monthlyRent)}</option>)}
    </select></label>
    <p>{chosen === null ? (price.unknown ? '이 주택타입의 지금 보이는 값을 불러오지 못해, 고르지 않으면 지금 값을 유지합니다.' : price.same || price.confirm ? '' : '대상별 금액이 다릅니다. 선택하지 않으면 지금 값을 유지합니다.')
      : unchanged ? `'${chosenName}' 금액으로 정했습니다. 지금 값과 같습니다.` : `'${chosenName}' 금액으로 정했습니다. 저장하면 보증금 ${won(chosen.deposit)} · 월 ${won(chosen.monthlyRent)}으로 바뀝니다. 더 최근 공고에서 정한 값은 그대로 둡니다.`}</p>
  </section>
}
