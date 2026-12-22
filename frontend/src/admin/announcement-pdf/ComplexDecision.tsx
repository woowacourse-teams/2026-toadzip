import { severalLabel, type ComplexResolution, type LinkedComplex } from '../supply/supplyCorrectionApi'
import { useEffect, useRef, useState, type ReactNode } from 'react'
import { Button } from '../../design-system/components/Button'
import type { JsonWorkspace } from '../announcement-json/api'
import { AdminIcon } from '../shared/AdminIcon'
import { ComplexPicker } from '../management/ComplexPicker'
import { SeveralComplexPicker } from '../management/SeveralComplexPicker'
import { complexFacts, complexRentalOf, complexSearchRentalOf } from '../management/fields'
import { applyComplexLink, applySeveralComplexes, loadComplexLink } from './complexLookup'
import { complexFor, complexGroups, needsComplex, removalDeletes, removedType, resolutionOf, setTypesRemoved, type Review } from './review'
import { NewComplexRegistration } from './NewComplexRegistration'
import { useConfirm } from '../shared/ConfirmDialog'
import { typeSummary } from './supplyView'
import styles from './PdfCorrection.module.css'

/**
 * PDF 단지 이름마다 한 번 단지를 정한다. 기존 연결을 변경할 때도 같은 PDF 단지의 모든 주택형을 함께 옮긴다.
 * 연결 주택타입은 저장할 때 같은 이름의 주택타입에 잇거나 새로 만든다.
 */
export function ComplexDecisions({ review, workspace, only, rentalType, onChange, children }: { review: Review; workspace: JsonWorkspace; onChange: (review: Review) => void
  /** 이 주택형들(지금 보이는 단지)의 단지만 정한다. 없으면 모든 주택형이다. */
  only?: number[]
  /** 관리자가 이 화면에서 고른 공고의 공급유형. 없으면 저장된 공고 값이다. 새 단지 등록이 이 유형을 쓴다. */
  rentalType?: string
  /** 단지 목록 끝에 두는 단지 추가 */
  children?: ReactNode }) {
  const [confirm, confirmDialog] = useConfirm()
  const groups = complexGroups(review).filter(group => !only || group.indexes.some(index => only.includes(index)))
  /** 단지 삭제는 확인을 받은 뒤에만 한다. 적용 전까지는 같은 줄의 되돌리기나 Ctrl/⌘+Z로 되돌린다. */
  async function removeComplex(name: string, indexes: number[]) {
    const paired = removalDeletes(review, indexes)
    const ok = await confirm({ title: `${name} 단지를 삭제할까요?`, tone: 'danger', confirmLabel: '삭제',
      body: <p>{`이 단지의 주택형 ${indexes.length}개를 저장하지 않습니다.${paired ? ' 지금 공급정보의 같은 주택형도 저장할 때 지웁니다.' : ''} 보정 내용을 적용하기 전에는 단지 정하기의 '되돌리기'나 Ctrl/⌘+Z로 되돌릴 수 있습니다.`}</p> })
    if (ok) onChange(setTypesRemoved(review, indexes, true))
  }
  const many = groups.length > 8
  if (!groups.length && !children) return null
  return <section className={styles.complexDecisions} aria-label="PDF 단지 정하기" data-review-id="complex" tabIndex={-1}>
    <h3>단지 정하기</h3>
    {groups.length > 1 && <BatchLinks review={review} keys={groups.map(group => group.key)} onChange={onChange} />}
    {groups.map(group => {
      const kept = group.indexes.filter(index => !removedType(review, index))
      // 삭제한 단지는 저장하지 않으므로 정하지 않고, 같은 자리에서 되돌리게만 둔다.
      if (!kept.length) return <div key={group.key} className={styles.complexDecision} role="group" aria-label={`PDF 단지 ${group.name}`} data-removed="">
        <header><strong>{group.name}</strong><span>{`주택형 ${group.indexes.length}개`}</span>
          <p className={styles.decided}>{`삭제함 · 저장하지 않${removalDeletes(review, group.indexes) ? '고 지금 공급정보의 같은 주택형은 지웁니다' : '습니다'}`}</p><span />
          <div className={styles.complexActions}><Button data-design-system className={styles.quietButton} onClick={() => onChange(setTypesRemoved(review, group.indexes, false))} title={`${group.name} 단지 되돌리기`}><AdminIcon name="undo" />되돌리기</Button></div></header>
      </div>
      return <ComplexDecision compact={many} key={group.key} groupKey={group.key} name={group.name} indexes={kept} review={review} workspace={workspace} chosenRentalType={rentalType} onChange={onChange}
        onRemove={() => void removeComplex(group.name, group.indexes)} />
    })}
    {children}{confirmDialog}
  </section>
}

/**
 * 단지는 한 방향으로 정한다: 서버 단지 찾기 결과(공고문 주소) → 이름 검색 → 새 단지 등록. 단지 찾기가 정한 단지(LINKED)는 고르지 않아도
 * 이어져 있고, 고를 후보가 있으면(CHOOSE·CONFLICT) 그 단지들을 먼저 보이며, 주소로 찾았는데 등록된 단지가 없으면(NEW) 등록을 바로 연다.
 * 주소로 찾아보지 못해 후보 없이 고르게 한 단지(CHOOSE)는 이름 검색 결과가 없을 때 등록을 연다.
 * 정한 뒤에는 '변경'으로만 같은 단계를 다시 연다.
 */
function ComplexDecision({ compact, groupKey, name, indexes, review, workspace, chosenRentalType, onChange, onRemove }: { compact: boolean; groupKey: string; name: string; indexes: number[]; review: Review; workspace: JsonWorkspace; chosenRentalType?: string; onChange: (review: Review) => void; onRemove: () => void }) {
  const [creating, setCreating] = useState(false), [linking, setLinking] = useState(false)
  const busy = creating || linking
  const [error, setError] = useState(''), [changing, setChanging] = useState(false)
  const [selection, setSelection] = useState<{ id: number; name: string } | null>(null)
  // 단지를 정하거나 바꾸기를 시작하면 바뀐 자리로 초점을 옮긴다(누른 버튼이 사라지므로).
  const decidedLine = useRef<HTMLParagraphElement>(null), keepButton = useRef<HTMLButtonElement>(null), focusNext = useRef<'decided' | 'keep' | null>(null)
  const request = useRef<AbortController | null>(null)
  const latest = useRef(review); latest.current = review
  useEffect(() => () => request.current?.abort(), [])
  const resolution = resolutionOf(review, groupKey)
  const current = review.complexes[groupKey]
  const decided = current && (current.housingComplexId != null || current.several) ? current : undefined
  const undecided = indexes.filter(index => needsComplex(review, index))
  const types = indexes.map(index => typeSummary(review, index).name).join(' · ')
  // 기관 원천이 주소와 함께 알려 준 준비 단지. 그 이름이 공고의 단지명이고, 그 준비 단지가 이어진 단지에 연결하면 적용할 때 이름을 바꿀 수 있다.
  const agency = resolution?.agencyComplex ?? null
  const rentalType = chosenRentalType || String(workspace.detail.data.rentalType ?? '')
  function select(id: number, name: string) {
    if (decided || resolution?.candidates.some(candidate => candidate.housingComplexId === id)) { setSelection({ id, name }); setError('') }
    else void choose(id, name, false)
  }
  async function choose(id: number, complexName: string, created: boolean) {
    request.current?.abort()
    const controller = new AbortController(); request.current = controller
    setLinking(true); setError('')
    try {
      const detail = await loadComplexLink(id, controller.signal)
      if (controller.signal.aborted) return
      onChange(applyComplexLink(latest.current, groupKey, { ...detail, id, name: complexName, created }))
      setSelection(null); setChanging(false)
      focusNext.current = 'decided'
    } catch (cause) {
      if (controller.signal.aborted) return
      setError(cause instanceof Error ? cause.message : '단지를 불러오지 못했습니다.')
    }
    finally { if (!controller.signal.aborted) setLinking(false) }
  }
  useEffect(() => {
    const target = focusNext.current === 'decided' ? decidedLine.current : focusNext.current === 'keep' ? keepButton.current : null
    if (target) { target.focus(); focusNext.current = null }
  })

  const decidedCandidate = decided ? resolution?.candidates.find(item => item.housingComplexId === decided.housingComplexId) : undefined
  // 이름을 실제로 바꾸는지는 서버 미리보기 경고가 정한다(다른 공고의 단지명·관리자 수정까지 본다). 화면은 가능성만 알린다.
  const renames = Boolean(decided && agency && agency.housingComplexId === decided.housingComplexId && agency.name !== decided.housingComplexName && decidedCandidate?.renamable !== false)
  const picking = undecided.length > 0 && !compact || changing
  const linked = [...new Set(indexes.map(index => {
    const complex = complexFor(review, index)
    return complex.several ? severalLabel(complex.several) : complex.housingComplexName || complex.complexName
  }))].join(', ')
  return <div className={styles.complexDecision} role="group" aria-label={`PDF 단지 ${name}`}>
    <header>
      <strong>{name}</strong>
      <span title={types}>주택형 {indexes.length}개</span>
      <p ref={decidedLine} tabIndex={-1} className={styles.decided} title={current?.several?.map(complex => complex.name).join(', ')}>
        {undecided.length ? '연결 필요' : <><span aria-hidden="true">→ </span>{linked}</>}
      </p>
      <span title={decided?.auto ? '공고문 주소로 찾은 단지' : undefined}>
        {undecided.length ? '' : decided?.auto ? '자동 연결' : decided?.chosen ? '직접 선택' : '기존 연결'}
      </span>
      <div className={styles.complexActions}>
        {!decided && compact && <Button data-design-system className={styles.secondaryButton} disabled={busy} onClick={() => setChanging(!changing)}>{changing ? '접기' : '단지 정하기'}</Button>}
        {decided && (changing
          ? <Button ref={keepButton} data-design-system className={styles.quietButton} disabled={busy} onClick={() => { setChanging(false); setSelection(null); setError(''); focusNext.current = 'decided' }}>취소</Button>
          : <Button data-design-system className={styles.quietButton} disabled={busy} onClick={() => { setChanging(true); focusNext.current = 'keep' }} title={`${name} 단지 연결 변경`}><AdminIcon name="pencil" />변경</Button>)}
        <Button data-design-system className={styles.quietDelete} disabled={busy} onClick={onRemove} title={`${name} 단지 삭제`} aria-label={`${name} 단지 삭제`}><AdminIcon name="trash" />삭제</Button>
      </div>
    </header>
    {renames && !changing && <p className={styles.hint}>{`적용하면 '${decided!.housingComplexName}'의 이름이 공고 단지명 '${agency!.name}'(으)로 바뀔 수 있습니다. 실제로 바뀌는지는 적용 전 확인 창에서 알려 드립니다.`}</p>}
    {picking && selection && <div className={styles.linkPreview}>
      <div><strong>{linked} → {selection.name}</strong>
        <p>{`주택형 ${indexes.length}개 · ${types}`}</p>
        {resolution?.candidates.filter(item => item.housingComplexId === selection.id).map(item => <p key={item.housingComplexId}>
          공고문 주소 {resolution.address ?? '미확인'} · 후보 주소 {item.roadAddress ?? '미확인'}
          {(!resolution.address || resolution.address !== item.roadAddress) && <strong className={styles.removalNote}> · 같은 주소인지 확인하세요</strong>}
        </p>)}
        {selection.id !== decided?.housingComplexId && <p>새 단지에서 주택타입을 다시 찾습니다. 공고에는 ‘보정 내용 적용’ 후 반영됩니다.</p>}
      </div>
      <div className={styles.actions}>
        <Button data-design-system className={styles.secondaryButton} disabled={busy} onClick={() => { setSelection(null); setError('') }}>다시 선택</Button>
        <Button data-design-system disabled={busy} onClick={() => void choose(selection.id, selection.name, false)}>{linking ? '연결 중…' : decided ? '저장' : '이 단지에 연결'}</Button>
      </div>
    </div>}
    {picking && !selection && review.resolutions === null && <p className={styles.hint}>공고문 주소로 단지를 찾지 못했습니다. 이름으로 찾으세요.</p>}
    {picking && !selection && <ComplexSearch review={review} workspace={workspace} groupKey={groupKey} index={indexes[0]} rentalType={rentalType}
      resolution={resolution} decidedId={decided?.housingComplexId} several={current?.several} busy={busy} linking={linking} setCreating={setCreating}
      onSeveral={current?.complexName ? complexes => { onChange(applySeveralComplexes(review, groupKey, complexes)); setChanging(false); focusNext.current = 'decided' } : undefined}
      select={select} onCreated={complex => void choose(complex.id, complex.name, true)} />}
    {error && <p role="alert" className={styles.error}>{error}</p>}
  </div>
}

export function ComplexSearch({ review, workspace, groupKey, index, rentalType, resolution, decidedId, several, busy, linking, setCreating, select, onSeveral, onCreated }: {
  review: Review; workspace: JsonWorkspace; groupKey: string; index: number; rentalType: string; resolution?: ComplexResolution; decidedId?: number | null
  busy: boolean; linking: boolean; setCreating: (creating: boolean) => void; select: (id: number, name: string) => void
  onCreated: (complex: { id: number; name: string }) => void
  /** 지금 이 이름에 이은 단지 여러 곳 */
  several?: LinkedComplex[]
  /** 이 이름을 단지 여러 곳에 잇는다. 공고에 단지명이 없으면 함께 부르는 이름도 없어 고를 수 없다. */
  onSeveral?: (complexes: LinkedComplex[]) => void
}) {
  const [mode, setMode] = useState<'search' | 'several' | 'register' | null>(several ? 'several' : null)
  // 공고문 단지 개요. 단지 찾기가 짝지은 개요(주소가 같은 개요)를, 결과가 없으면 이름이 같은 개요나 하나뿐인 개요를 쓴다.
  const overviews = review.extraction.complexes
  const overview = (resolution?.address ? overviews.find(item => item.address === resolution.address) : undefined)
    ?? overviews.find(item => item.name === groupKey) ?? (!groupKey && overviews.length === 1 ? overviews[0] : undefined)
  const agency = resolution?.agencyComplex, searchRental = complexSearchRentalOf(rentalType)
  const address = resolution?.address ?? overview?.address ?? agency?.roadAddress ?? null
  const candidates = resolution && (decidedId == null || resolution.outcome !== 'LINKED') ? resolution.candidates : []

  // 등록된 단지가 없다고 나온 단지는 누르지 않아도 등록을 연다.
  const registrationOpen = mode === 'register' || (mode === null && decidedId == null && resolution?.outcome === 'NEW')
  const severalOpen = mode === 'several' && Boolean(onSeveral)
  return <>
      {decidedId == null && !several && resolution?.reason && <p className={styles.hint}>{resolution.reason}</p>}

      <div className={styles.modeRow}>
        <div className={styles.filters} role="group" aria-label="단지 연결 방법">
          <Button data-design-system disabled={busy} aria-pressed={!registrationOpen && !severalOpen} onClick={() => { if (registrationOpen || severalOpen) setMode('search') }}>기존 단지 검색</Button>
          {onSeveral && <Button data-design-system disabled={busy} aria-pressed={severalOpen} onClick={() => setMode('several')}>여러 단지에 연결</Button>}
          <Button data-design-system disabled={busy} aria-pressed={registrationOpen} onClick={() => setMode('register')}>새 단지 등록</Button>
        </div>
        {!registrationOpen && <span>{address ?? (decidedId != null ? '' : '주소 미확인')}</span>}
      </div>
      {severalOpen && <SeveralComplexPicker initial={several} initialQuery={groupKey} rental={searchRental} disabled={busy} onConfirm={onSeveral!} />}
      {!registrationOpen && !severalOpen && candidates.length > 0 && <div className={styles.pending} data-tone="info" role="group" aria-label="단지 찾기 후보">
        <p><strong>단지 찾기 후보</strong> · 하나를 고르세요</p>
        <ul className={styles.existingComplexes}>{candidates.map(item => <li key={item.housingComplexId}>
          <span>{[item.name, item.roadAddress, complexFacts(item.supplyType, item.totalHouseholdCount)].filter(Boolean).join(' · ')}</span>
          {item.housingComplexId === decidedId
            ? <span className={styles.hint}>연결됨</span>
            : <Button data-design-system className={styles.secondaryButton} disabled={busy} onClick={() => select(item.housingComplexId, item.name)}>{`${item.name}에 연결`}</Button>}</li>)}</ul>
      </div>}
      <div hidden={registrationOpen || severalOpen}>
        <ComplexPicker hasCandidates={candidates.length > 0} disabled={busy} rental={searchRental} initialQuery={groupKey || resolution?.name || ''}
          onSelect={item => select(item.id, item.name)}
          onInitialResults={items => { if (!items.length && !candidates.length && decidedId == null) setMode(current => current ?? 'register') }} />
      </div>
      {/* 검색과 등록을 오갈 때 입력을 유지하되, 처음 열기 전에는 주소 조회를 시작하지 않는다. */}
      {(registrationOpen || mode === 'search') && <div hidden={!registrationOpen}>
        {index === review.rows.length && <p className={styles.hint}>새 단지는 즉시 등록됩니다. 단지 추가를 취소해도 등록한 단지는 남습니다.</p>}
        <NewComplexRegistration linking={linking} onCreatingChange={setCreating} index={index} defaultName={agency?.name ?? (resolution?.name || groupKey || overview?.name || '')} defaultAddress={address ?? ''}
          defaultHouseholds={resolution?.totalHouseholdCount ?? overview?.totalHouseholdCount ?? null} defaultParking={overview?.parkingCount ?? null}
          rentalType={complexRentalOf(rentalType)} agencyCode={String(workspace.detail.data.agencyCode ?? '')} onCreated={onCreated}
          onSelectExisting={complex => select(complex.id, complex.name)} />
      </div>}
  </>
}

/** 서버 단지 찾기가 이름을 비교하는 기준. 공백과 이름 끝에 각주로 붙은 별표를 뺀다. */
const sameName = (one: string, other: string) => comparedName(one) === comparedName(other)
const comparedName = (name: string) => name.replace(/\s/g, '').replace(/\*+$/, '')

/** 공고문 주소와 도로명 주소가 일치하는 후보, 공고문에 주소가 없으면 이름이 같은 후보 중 운영자가 선택한 단지만 묶는다. 충돌하면 개별 검토한다. */
function BatchLinks({ review, keys, onChange }: { review: Review; keys: string[]; onChange: (value: Review) => void }) {
  const [busy, setBusy] = useState(false), [error, setError] = useState('')
  const [selected, setSelected] = useState<Record<string, number>>({})
  const request = useRef<AbortController | null>(null)
  useEffect(() => () => request.current?.abort(), [review])
  const choices = keys.flatMap(key => {
    const resolution = resolutionOf(review, key)
    if (review.complexes[key]?.housingComplexId != null || review.complexes[key]?.several || resolution?.outcome !== 'CHOOSE') return []
    const candidates = resolution.candidates.filter(candidate => resolution.address ? candidate.roadAddress === resolution.address : sameName(candidate.name, key))
    if (!candidates.length || !review.rows.some((_, index) =>
      review.extraction.sheet.housingTypes[index].complexName?.trim() === key && !removedType(review, index))) return []
    return [{ key, address: resolution.address, candidates }]
  })
  if (choices.length < 2) return null
  const single = choices.filter(choice => choice.candidates.length === 1)
  const links = choices.flatMap(({ key, candidates }) => {
    const candidate = candidates.find(item => selected[key] === item.housingComplexId)
    return candidate ? [{ key, ...candidate }] : []
  })
  const duplicate = new Set(links.map(link => link.housingComplexId)).size !== links.length
  async function connect() {
    const controller = new AbortController()
    request.current = controller
    setBusy(true); setError('')
    let next = review
    try {
      for (const { key, housingComplexId, name } of links) {
        const detail = await loadComplexLink(housingComplexId, controller.signal)
        if (controller.signal.aborted) return
        next = applyComplexLink(next, key, { ...detail, id: housingComplexId, name, created: false })
      }
      onChange(next)
    } catch {
      if (!controller.signal.aborted) setError('단지 정보를 불러오지 못해 일괄 연결하지 않았습니다. 다시 시도하세요.')
    } finally {
      setBusy(false)
      if (controller.signal.aborted) setError('검토표가 바뀌어 일괄 연결을 중단했습니다.')
    }
  }
  return <details className={styles.pending}>
    <summary>{choices.some(choice => choice.address) ? '주소가' : '이름이'} 일치하는 단지 {choices.length}곳 일괄 연결</summary>
    {single.length > 1 && <Button data-design-system className={styles.secondaryButton} disabled={busy} onClick={() => setSelected({ ...selected, ...Object.fromEntries(single.map(({ key, candidates }) => [key, candidates[0].housingComplexId])) })}>
      {`후보가 하나인 ${single.length}곳 모두 고르기`}</Button>}
    <ul>{choices.map(({ key, address, candidates }) => <li key={key}><label>{[key, address].filter(Boolean).join(' · ')}
      <select disabled={busy} value={links.find(link => link.key === key)?.housingComplexId ?? ''}
        onChange={event => setSelected({ ...selected, [key]: Number(event.target.value) })}>
        <option value="">연결 보류</option>
        {candidates.map(candidate => <option key={candidate.housingComplexId} value={candidate.housingComplexId}>
          {[candidate.name, address ? null : candidate.roadAddress, complexFacts(candidate.supplyType, candidate.totalHouseholdCount)].filter(Boolean).join(' · ')}
        </option>)}
      </select></label></li>)}</ul>
    {duplicate && <p role="alert">같은 단지를 두 번 선택했습니다. 각각 확인하세요.</p>}
    <Button data-design-system disabled={busy || !links.length || duplicate} onClick={() => void connect()}>{busy ? '연결 중…' : `선택한 ${links.length}곳 연결`}</Button>
    {error && <p role="alert">{error}</p>}
  </details>
}
