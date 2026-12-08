import { useEffect, useRef, useState } from 'react'
import { Button } from '../../design-system/components/Button'
import type { JsonWorkspace } from '../announcement-json/api'
import { ComplexPicker } from '../management/ComplexPicker'
import { getManagementDetail } from '../management/api'
import { isRecord } from '../management/managementContract'
import { getMatchingHousingTypes } from '../ingest/supplyMatchingApi'
import { complexGroups, decideComplex, needsComplex, resolutionOf, type Review } from './review'
import { NewComplexRegistration } from './NewComplexRegistration'
import styles from './PdfCorrection.module.css'

/**
 * PDF 단지 이름마다 한 번 단지를 정한다. 고른 단지는 그 이름의 주택형 중 지금 공급표에서 단지를 정하지 않은 주택형에 함께 연결된다.
 * 연결 주택타입은 저장할 때 같은 이름의 주택타입에 잇거나 새로 만든다.
 */
export function ComplexDecisions({ review, workspace, only, rentalType, onChange }: { review: Review; workspace: JsonWorkspace; onChange: (review: Review) => void
  /** 이 주택형들(지금 보이는 단지)의 단지만 정한다. 없으면 모든 주택형이다. */
  only?: number[]
  /** 관리자가 이 화면에서 고른 공고의 공급유형. 없으면 저장된 공고 값이다. 새 단지 등록이 이 유형을 쓴다. */
  rentalType?: string }) {
  // 정하지 않은 단지와, 이 화면에서 고르거나 단지 찾기가 정한 단지(다시 고를 수 있게)를 보인다.
  const groups = complexGroups(review).filter(group => group.indexes.some(index => (!only || only.includes(index))
    && (needsComplex(review, index) || review.complexes[group.key]?.chosen || review.complexes[group.key]?.auto)))
  if (!groups.length) return null
  return <section className={styles.complexDecisions} aria-label="PDF 단지 정하기" data-review-id="complex" tabIndex={-1}>
    <h3>단지 정하기</h3>
    {groups.map(group => <ComplexDecision key={group.key} groupKey={group.key} name={group.name} indexes={group.indexes} review={review} workspace={workspace} chosenRentalType={rentalType} onChange={onChange} />)}
  </section>
}

/**
 * 단지는 한 방향으로 정한다: 서버 단지 찾기 결과(공고문 주소) → 이름 검색 → 새 단지 등록. 단지 찾기가 정한 단지(LINKED)는 고르지 않아도
 * 이어져 있고, 고를 후보가 있으면(CHOOSE·CONFLICT) 그 단지들을 먼저 보이며, 주소로 찾았는데 등록된 단지가 없으면(NEW) 등록을 바로 연다.
 * 주소로 찾아보지 못해 후보 없이 고르게 한 단지(CHOOSE)는 이름 검색 결과가 없을 때 등록을 연다.
 * 정한 뒤에는 '다른 단지로 바꾸기'로만 같은 단계를 다시 연다.
 */
function ComplexDecision({ groupKey, name, indexes, review, workspace, chosenRentalType, onChange }: { groupKey: string; name: string; indexes: number[]; review: Review; workspace: JsonWorkspace; chosenRentalType?: string; onChange: (review: Review) => void }) {
  const [busy, setBusy] = useState(false), [error, setError] = useState(''), [registering, setRegistering] = useState(false), [changing, setChanging] = useState(false)
  // 단지를 정하거나 바꾸기를 시작하면 바뀐 자리로 초점을 옮긴다(누른 버튼이 사라지므로).
  const decidedLine = useRef<HTMLParagraphElement>(null), keepButton = useRef<HTMLButtonElement>(null), focusNext = useRef<'decided' | 'keep' | null>(null)
  const request = useRef<AbortController | null>(null)
  const latest = useRef(review); latest.current = review
  useEffect(() => () => request.current?.abort(), [])
  const resolution = resolutionOf(review, groupKey)
  // 공고문 단지 개요. 단지 찾기가 짝지은 개요(주소가 같은 개요)를, 결과가 없으면 이름이 같은 개요나 하나뿐인 개요를 쓴다.
  const overviews = review.extraction.complexes
  const overview = (resolution?.address ? overviews.find(item => item.address === resolution.address) : undefined)
    ?? overviews.find(item => item.name === groupKey) ?? (!groupKey && overviews.length === 1 ? overviews[0] : undefined)
  const current = review.complexes[groupKey]
  const decided = current?.housingComplexId != null && (current.chosen || current.auto) ? current : undefined
  const undecided = indexes.filter(index => needsComplex(review, index))
  const types = indexes.map(index => review.extraction.sheet.housingTypes[index].name ?? `주택형 ${index + 1}`).join(' · ')
  // 기관 원천이 주소와 함께 알려 준 준비 단지. 그 이름이 공고의 단지명이고, 그 준비 단지가 이어진 단지에 연결하면 적용할 때 이름을 바꿀 수 있다.
  const agency = resolution?.agencyComplex ?? null
  const rentalType = chosenRentalType || String(workspace.detail.data.rentalType ?? '')
  const address = resolution?.address ?? overview?.address ?? agency?.roadAddress ?? null
  const candidates = resolution && resolution.outcome !== 'LINKED' ? resolution.candidates : []

  async function choose(id: number, complexName: string, created: boolean) {
    request.current?.abort()
    const controller = new AbortController(); request.current = controller
    setBusy(true); setError('')
    try {
      const [detail, housingTypes] = await Promise.all([getManagementDetail('complexes', String(id), controller.signal), getMatchingHousingTypes(id, controller.signal)])
      if (controller.signal.aborted) return
      const pnu = isRecord(detail.data.address) && typeof detail.data.address.pnu === 'string' ? detail.data.address.pnu : ''
      const now = latest.current.complexes[groupKey]
      onChange(decideComplex(latest.current, groupKey, { ...now, housingComplexId: id, housingComplexName: complexName, supplyPnu: pnu || null,
        category: created ? 'NEW_SUPPLY' : now.category ?? 'RESUPPLY', chosen: true, auto: false }, housingTypes))
      setRegistering(false); setChanging(false)
      focusNext.current = 'decided'
    } catch (cause) {
      if (controller.signal.aborted) return
      setError(cause instanceof Error ? cause.message : '단지를 불러오지 못했습니다.')
    }
    finally { if (!controller.signal.aborted) setBusy(false) }
  }
  useEffect(() => {
    const target = focusNext.current === 'decided' ? decidedLine.current : focusNext.current === 'keep' ? keepButton.current : null
    if (target) { target.focus(); focusNext.current = null }
  })

  const decidedCandidate = decided ? resolution?.candidates.find(item => item.housingComplexId === decided.housingComplexId) : undefined
  // 이름을 실제로 바꾸는지는 서버 미리보기 경고가 정한다(다른 공고의 단지명·관리자 수정까지 본다). 화면은 가능성만 알린다.
  const renames = Boolean(decided && agency && agency.housingComplexId === decided.housingComplexId && agency.name !== decided.housingComplexName && decidedCandidate?.renamable !== false)
  const picking = !decided || changing
  // 등록된 단지가 없다고 나온 단지는 누르지 않아도 등록을 연다.
  const registrationOpen = registering || (!decided && resolution?.outcome === 'NEW')
  return <div className={styles.complexDecision} role="group" aria-label={`PDF 단지 ${name}`} data-decided={decided ? true : undefined}>
    <header><strong>{name}</strong><span>{address ?? '주소 미확인'} · 주택형 {indexes.length}개 ({types})</span></header>
    {decided && <div className={styles.decidedRow}>
      <p ref={decidedLine} tabIndex={-1} className={styles.decided}>{`연결 단지: ${decided.housingComplexName}${decided.auto ? ' · 공고문 주소로 찾아 연결했습니다.' : ''}`}</p>
      {changing
        ? <Button ref={keepButton} data-design-system className={styles.quietButton} disabled={busy} onClick={() => { setChanging(false); setRegistering(false); focusNext.current = 'decided' }}>지금 단지 유지</Button>
        : <Button data-design-system className={styles.quietButton} disabled={busy} onClick={() => { setChanging(true); focusNext.current = 'keep' }}>다른 단지로 바꾸기</Button>}
    </div>}
    {renames && !changing && <p className={styles.hint}>{`적용하면 '${decided!.housingComplexName}'의 이름이 공고 단지명 '${agency!.name}'(으)로 바뀔 수 있습니다. 실제로 바뀌는지는 적용 전 확인 창에서 알려 드립니다.`}</p>}
    {picking && <>
      {!decided && <p className={styles.hint}>{`${resolution?.reason ? `${resolution.reason} ` : ''}기존 단지를 고르거나, 없으면 새 단지로 등록하세요. 고른 단지는 주택형 ${undecided.length}개에 함께 연결됩니다.`}</p>}
      {review.resolutions === null && <p className={styles.hint}>공고문 주소로 단지를 찾지 못했습니다. 이름으로 찾으세요.</p>}
      {/* 등록 폼은 고른 주소의 등록 단지를 따로 보이므로, 등록하는 동안에는 이 목록을 숨겨 같은 버튼이 두 번 나오지 않게 한다. */}
      {!registrationOpen && candidates.length > 0 && <div className={styles.pending} data-tone="info" role="group" aria-label="단지 찾기 후보">
        <p><strong>단지 찾기 후보</strong> · 하나를 고르세요</p>
        <ul className={styles.existingComplexes}>{candidates.map(item => <li key={item.housingComplexId}>
          <span>{item.name}{item.roadAddress ? ` · ${item.roadAddress}` : ''}</span>
          {item.housingComplexId === decided?.housingComplexId
            ? <span className={styles.hint}>연결됨</span>
            : <Button data-design-system className={styles.secondaryButton} disabled={busy} onClick={() => void choose(item.housingComplexId, item.name, false)}>{`${item.name}에 연결`}</Button>}</li>)}</ul>
      </div>}
      <ComplexPicker disabled={busy} initialQuery={groupKey || resolution?.name || ''}
        onSelect={item => void choose(item.id, item.name, false)}
        onInitialResults={items => { if (!items.length && !candidates.length && !decided) setRegistering(true) }} />
      {registrationOpen
        ? <NewComplexRegistration index={indexes[0]} defaultName={agency?.name ?? (resolution?.name || groupKey || overview?.name || '')} defaultAddress={address ?? ''}
          defaultHouseholds={resolution?.totalHouseholdCount ?? overview?.totalHouseholdCount ?? null} defaultParking={overview?.parkingCount ?? null}
          rentalType={rentalType} agencyCode={String(workspace.detail.data.agencyCode ?? '')} onCreated={complex => void choose(complex.id, complex.name, true)}
          onSelectExisting={complex => void choose(complex.id, complex.name, false)} />
        : <Button data-design-system className={styles.secondaryButton} disabled={busy} onClick={() => setRegistering(true)}>찾는 단지가 없으면 새 단지 등록</Button>}
    </>}
    {error && <p role="alert" className={styles.error}>{error}</p>}
  </div>
}
