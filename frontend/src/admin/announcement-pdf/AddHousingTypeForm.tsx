import { useState } from 'react'
import { Button } from '../../design-system/components/Button'
import type { JsonWorkspace } from '../announcement-json/api'
import { housingTypeLabel } from '../ingest/housingTypeLabel'
import type { MatchingHousingType } from '../ingest/supplyMatchingApi'
import type { HousingCandidates } from './matching'
import { complexFor, complexKey, expectedHousingType, linkedHousingTypeId, linkHousingType, removedType, type AddedHousingType, type Review } from './review'
import { TargetPicker } from './TargetPicker'
import { initialTargets, pickedTargets } from './targetChoices'
import { ComplexSearch } from './ComplexDecision'
import { useAddedComplex } from './useAddedComplex'
import styles from './PdfCorrection.module.css'

/**
 * 공고문에 없는 주택형을 직접 더하는 칸. 단지 표 아래에서 열면 그 단지에 더하고(complexName), 없으면 새 단지 이름부터 받는다.
 * 단지 주택타입을 고르면(여러 개 가능) 고른 것마다 그 이름·면적으로 더하고 그 주택타입에 잇는다. 공급대상은 이 공고의 대상이나 분류(일반·청년…) 중 여러 개를 고르고,
 * 둘 다 아니면 새 이름을 적는다. 고른 대상마다 이 주택형의 칸을 만든다. 모집·금액은 더한 뒤 표에서 적는다.
 */
export function AddHousingTypeForm({ review, workspace, housing, complexName, rentalType = String(workspace.detail.data.rentalType ?? ''), onAdd, onCancel }: { review: Review; workspace: JsonWorkspace; housing: HousingCandidates
  /** 더할 단지의 PDF 단지 이름. undefined면 새 단지라 이름을 받는다. */
  complexName?: string | null; rentalType?: string
  /** 더할 주택형들. 지금 공급정보 주택형을 여럿 고르면 한 번에 더한다. */
  onAdd: (next: Review) => void; onCancel: () => void }) {
  const askComplex = complexName === undefined
  const [chosenTargets, setChosenTargets] = useState(() => initialTargets(review))
  const [picked, setPicked] = useState<string[]>([])
  const [typeIds, setTypeIds] = useState<number[]>([])
  // PDF 공급표에서 짝을 찾지 못해 저장하면 지워질 지금 공급정보 주택형. 골라서 이 단지에 이으면 지우지 않고 그 주택형을 고친다.
  const paired = new Set(review.rows.flatMap(row => row.existing ? [row.existing.key] : []))
  const unpaired = workspace.supply.sheet.housingTypes.filter(type => !paired.has(type.key))
  const placeOf = (type: (typeof unpaired)[number]) => type.complexName || type.housingComplexName || '단지 이름 없음'
  // 이은 주택형은 지금 공급대상·모집 수·금액을 그대로 가져오므로, 지금 공급대상이 없는 주택형을 고른 때만 묻는다.
  const hasTargets = (type: (typeof unpaired)[number]) => workspace.supply.sheet.cells.some(cell => cell.housingType === type.key)
  const askTargets = !picked.length || unpaired.some(type => picked.includes(type.key) && !hasTargets(type))
  const [error, setError] = useState('')
  // 새 단지 이름 후보: 공고문 단지 개요와 이 공고의 공고 단지 가운데 아직 공급표에 없는 이름
  const used = new Set(review.extraction.sheet.housingTypes.map(type => complexKey(type.complexName)))
  const suggestions = askComplex ? [...new Set([...review.extraction.complexes.map(item => item.name), ...workspace.supply.announcementComplexes.map(item => item.name)]
    .map(name => name.trim()))].filter(name => name && !used.has(name)) : []
  // 후보가 하나뿐이면 그 단지를 더하려는 것이므로 채워 둔다.
  const [values, setValues] = useState({ complex: suggestions.length === 1 ? suggestions[0] : '', name: '', area: '', targetName: '' })
  const key = askComplex && !used.has(values.complex.trim()) ? values.complex.trim() : ''
  const lookup = useAddedComplex(review, workspace, key, rentalType)
  const busy = lookup.creating || lookup.linking
  // 등록된 단지를 찾는 동안 더하면 연결 없이 더해져, 이미 있는 단지를 새로 등록하는 칸이 열린다.
  const searching = key !== '' && lookup.results === undefined
  // 고를 수 있는 단지 주택타입: 새 단지는 연결한 단지의 주택타입, 단지 표에서는 그 단지를 정한 주택형의 후보다.
  const complexAt = askComplex ? -1 : review.rows.findIndex((_, at) => complexKey(review.extraction.sheet.housingTypes[at].complexName) === complexKey(complexName ?? null))
  const complexId = complexAt < 0 ? null : complexFor(review, complexAt).housingComplexId
  const types: MatchingHousingType[] = askComplex ? lookup.link?.housingTypes ?? []
    : complexId === null ? [] : review.rows.find((row, at) => row.candidates.length && complexFor(review, at).housingComplexId === complexId)?.candidates ?? housing[complexId] ?? []
  const chosenTypes = types.filter(item => typeIds.includes(item.id))
  // 이 단지 표에 이미 있는 주택타입. 다시 고를 수는 있지만 빠진 것을 찾기 쉽게 표시한다.
  const inTable = new Set(review.rows.flatMap((row, at) => removedType(review, at) ? [] : linkedHousingTypeId(row) ?? expectedHousingType(review, at)?.id ?? []))
  const setComplex = (complex: string) => { setValues(current => ({ ...current, complex })); setError('') }
  const set = (field: keyof typeof values) => (event: { target: { value: string } }) => setValues(current => ({ ...current, [field]: event.target.value }))
  const add = (items: AddedHousingType[]) => onAdd(items.reduce((next, { housingTypeId }, at) =>
    housingTypeId === undefined ? next : linkHousingType(next, review.rows.length + at, housingTypeId), lookup.add(items, housing)))
  const submit = () => {
    const targets = askTargets ? pickedTargets(chosenTargets, values.targetName) : []
    if (typeof targets === 'string') return setError(targets)
    if (picked.length) {
      const chosen = unpaired.filter(type => picked.includes(type.key))
      const complex = askComplex ? values.complex.trim() || placeOf(chosen[0]) : complexName
      return add(chosen.map(type => ({ complexName: complex, name: type.name, exclusiveArea: type.exclusiveArea ?? null, existing: type.key, targets: hasTargets(type) ? [] : targets })))
    }
    if (askComplex && !values.complex.trim()) return setError('단지 이름을 적으세요.')
    if (chosenTypes.length) return add(chosenTypes.map(type => ({ complexName: askComplex ? values.complex.trim() : complexName, name: type.name, exclusiveArea: type.exclusiveArea, targets, housingTypeId: type.id })))
    const area = values.area.trim() === '' ? null : Number(values.area)
    if (!values.name.trim()) return setError('주택형 이름을 적으세요.')
    if (area !== null && !(Number.isFinite(area) && area > 0)) return setError('전용면적은 0보다 큰 숫자로 적으세요.')
    add([{ complexName: askComplex ? values.complex.trim() : complexName, name: values.name.trim(), exclusiveArea: area, targets }])
  }
  return <fieldset className={styles.addType} aria-label={askComplex ? '단지 추가' : '주택형 추가'}>
    <legend>{askComplex ? '단지 추가' : '주택형 추가'}</legend>
    {askComplex && <label>단지 이름<input value={values.complex} maxLength={255} placeholder="공고문 단지 이름" disabled={busy} onChange={event => setComplex(event.target.value)} /></label>}
    {suggestions.length > 0 && <div className={styles.addTypeSuggestions} role="group" aria-label="공고문 단지 이름 후보"><span>공고문 단지</span>
      {suggestions.map(name => <Button key={name} data-design-system className={styles.quietButton} aria-pressed={values.complex.trim() === name}
        disabled={busy} onClick={() => setComplex(name)}>{name}</Button>)}</div>}
    {key && <div className={styles.complexDecision} key={JSON.stringify([key, rentalType])}>
      {lookup.link ? <div className={styles.actions}>
        <strong>{lookup.link.name}에 연결됨</strong>
        <Button data-design-system className={styles.quietButton} onClick={lookup.clear}>변경</Button>
      </div> : lookup.results === undefined ? <p role="status">단지 찾는 중…</p> : <>
        {lookup.results === null && <p className={styles.hint}>공고문 주소로 단지를 찾지 못했습니다. 이름으로 찾으세요.</p>}
        {lookup.registered ? <div className={styles.actions}>
          <span>{lookup.registered.name} 등록 완료</span>
          <Button data-design-system disabled={busy} onClick={() => {
            if (lookup.registered) void lookup.choose(lookup.registered.id, lookup.registered.name, true)
          }}>{busy ? '연결 중…' : '연결 다시 시도'}</Button>
        </div> : <ComplexSearch review={review} workspace={workspace} groupKey={key} index={review.rows.length} rentalType={rentalType}
          resolution={lookup.resolution} busy={busy} linking={lookup.linking} setCreating={lookup.setCreating}
          select={lookup.choose} onCreated={complex => void lookup.choose(complex.id, complex.name, true)} />}
        {lookup.error && <p role="alert" className={styles.error}>{lookup.error}</p>}
      </>}
    </div>}
    {unpaired.length > 0 && <fieldset className={styles.addTypeSuggestions} aria-label="지금 공급정보의 주택형에 잇기"><legend>지금 공급정보 주택형에 잇기</legend>
      {unpaired.map(type => <label key={type.key}><input type="checkbox" checked={picked.includes(type.key)}
        onChange={event => setPicked(current => event.target.checked ? [...current, type.key] : current.filter(key => key !== type.key))} />
        {[placeOf(type), type.name, type.exclusiveArea != null ? `전용 ${type.exclusiveArea}㎡` : ''].filter(Boolean).join(' · ')}</label>)}</fieldset>}
    {!picked.length && types.length > 0 && <fieldset className={styles.addTypeSuggestions} aria-label="단지 주택타입"><legend>단지 주택타입</legend>
      {types.map(item => <label key={item.id}><input type="checkbox" checked={typeIds.includes(item.id)}
        onChange={event => setTypeIds(current => event.target.checked ? [...current, item.id] : current.filter(id => id !== item.id))} />
        {`${housingTypeLabel(item, types)}${inTable.has(item.id) ? ' (표에 있음)' : ''}`}</label>)}</fieldset>}
    {!picked.length && !chosenTypes.length && <><label>주택형 이름<input value={values.name} maxLength={100} placeholder="예: 59A" onChange={set('name')} /></label>
    <label>전용면적 (㎡)<input value={values.area} inputMode="decimal" placeholder="새 주택타입이면 필수" onChange={set('area')} /></label>
    </>}
    {askTargets && <TargetPicker review={review} values={chosenTargets} name={values.targetName} onChange={next => { setChosenTargets(next); setError('') }}
      onName={targetName => setValues(current => ({ ...current, targetName }))} />}
    {error && <p role="alert" className={styles.error}>{error}</p>}
    <div className={styles.actions}>
      <Button data-design-system className={styles.secondaryButton} disabled={busy || searching || Boolean(lookup.registered && !lookup.link)} onClick={submit}>{picked.length || chosenTypes.length > 1 ? `주택형 ${picked.length || chosenTypes.length}개 추가` : askComplex ? '단지 추가' : '주택형 추가'}</Button>
      <Button data-design-system className={styles.quietButton} disabled={lookup.creating} onClick={onCancel}>취소</Button>
    </div>
    <p className={styles.hint}>{picked.length ? '고른 주택형은 지금 공급대상·모집 수·금액을 그대로 가져옵니다. ' : chosenTypes.length ? '고른 단지 주택타입에 이어 저장합니다. ' : ''}{askComplex && !lookup.link ? '연결하지 않고 추가하면 단지 정하기에서 등록 단지를 골라야 합니다. ' : ''}{picked.length ? '바뀐 값은 더한 뒤 표에서 고칩니다.' : '모집·예비 수와 금액은 더한 뒤 표에서 적습니다.'}</p>
  </fieldset>
}
