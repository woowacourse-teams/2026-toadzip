import { useState } from 'react'
import { Button } from '../../design-system/components/Button'
import type { JsonWorkspace } from '../announcement-json/api'
import { housingTypeLabel } from '../ingest/housingTypeLabel'
import type { MatchingHousingType } from '../ingest/supplyMatchingApi'
import { targetGroupLabels, targetGroups, type TargetGroup } from '../supply/targetGroups'
import type { HousingCandidates } from './matching'
import { complexFor, complexKey, linkHousingType, savedValue, type AddedHousingType, type Review } from './review'
import { ComplexSearch } from './ComplexDecision'
import { useAddedComplex } from './useAddedComplex'
import styles from './PdfCorrection.module.css'

const newTarget = 'new'
/** 공급대상 선택값 'group:GENERAL'은 그 분류 이름('일반')으로 새 대상을 만든다는 뜻이다. */
const groupPrefix = 'group:'
const compact = (text: string) => text.replace(/\s+/g, '')

/**
 * 공고문에 없는 주택형을 직접 더하는 칸. 단지 표 아래에서 열면 그 단지에 더하고(complexName), 없으면 새 단지 이름부터 받는다.
 * 단지 주택타입을 고르면 그 이름·면적으로 더하고 그 주택타입에 잇는다. 공급대상은 이 공고의 대상이나 분류(일반·청년…) 중 고르고,
 * 둘 다 아니면 새 이름을 적는다. 모집·금액은 더한 뒤 표에서 적는다.
 */
export function AddHousingTypeForm({ review, workspace, housing, complexName, rentalType = String(workspace.detail.data.rentalType ?? ''), onAdd, onCancel }: { review: Review; workspace: JsonWorkspace; housing: HousingCandidates
  /** 더할 단지의 PDF 단지 이름. undefined면 새 단지라 이름을 받는다. */
  complexName?: string | null; rentalType?: string
  /** 더할 주택형들. 지금 공급정보 주택형을 여럿 고르면 한 번에 더한다. */
  onAdd: (next: Review) => void; onCancel: () => void }) {
  const askComplex = complexName === undefined
  const targets = review.extraction.sheet.targets.map((target, at) => {
    const label = review.labels[at]?.cells.find(cell => cell.field === 'label')
    const name = label ? savedValue(label) : target.label
    return { at, name: typeof name === 'string' && name.trim() ? name.trim() : target.label || `이름 없는 대상 ${at + 1}` }
  }).filter((target, index, all) => all.findIndex(item => item.name === target.name) === index)
  // 이 공고에 없는 분류는 그 이름으로 새 대상을 만들 수 있게 둔다. 대상이 없는 공고는 '일반'을, 있으면 '일반' 대상이나 첫 대상을 먼저 고른다.
  const newGroups = targetGroups.filter(group => !targets.some(target => compact(target.name) === compact(targetGroupLabels[group])))
  const general = targets.find(target => compact(target.name) === '일반')
  const initialTarget = general ? String(general.at) : targets.length ? String(targets[0].at) : `${groupPrefix}GENERAL`
  const [values, setValues] = useState({ complex: '', name: '', area: '', type: '', target: initialTarget, targetName: '' })
  const [picked, setPicked] = useState<string[]>([])
  // PDF 공급표에서 짝을 찾지 못해 저장하면 지워질 지금 공급정보 주택형. 골라서 이 단지에 이으면 지우지 않고 그 주택형을 고친다.
  const paired = new Set(review.rows.flatMap(row => row.existing ? [row.existing.key] : []))
  const unpaired = workspace.supply.sheet.housingTypes.filter(type => !paired.has(type.key))
  const placeOf = (type: (typeof unpaired)[number]) => type.complexName || type.housingComplexName || '단지 이름 없음'
  const [error, setError] = useState('')
  // 새 단지 이름 후보: 공고문 단지 개요와 이 공고의 공고 단지 가운데 아직 공급표에 없는 이름
  const used = new Set(review.extraction.sheet.housingTypes.map(type => complexKey(type.complexName)))
  const suggestions = askComplex ? [...new Set([...review.extraction.complexes.map(item => item.name), ...workspace.supply.announcementComplexes.map(item => item.name)]
    .map(name => name.trim()))].filter(name => name && !used.has(name)) : []
  const key = askComplex && !used.has(values.complex.trim()) ? values.complex.trim() : ''
  const lookup = useAddedComplex(review, workspace, key, rentalType)
  const busy = lookup.creating || lookup.linking
  // 고를 수 있는 단지 주택타입: 새 단지는 연결한 단지의 주택타입, 단지 표에서는 그 단지를 정한 주택형의 후보다.
  const complexAt = askComplex ? -1 : review.rows.findIndex((_, at) => complexKey(review.extraction.sheet.housingTypes[at].complexName) === complexKey(complexName ?? null))
  const complexId = complexAt < 0 ? null : complexFor(review, complexAt).housingComplexId
  const types: MatchingHousingType[] = askComplex ? lookup.link?.housingTypes ?? []
    : complexId === null ? [] : review.rows.find((row, at) => row.candidates.length && complexFor(review, at).housingComplexId === complexId)?.candidates ?? housing[complexId] ?? []
  const type = types.find(item => String(item.id) === values.type)
  const setComplex = (complex: string) => { setValues(current => ({ ...current, complex })); setError('') }
  const set = (field: keyof typeof values) => (event: { target: { value: string } }) => setValues(current => ({ ...current, [field]: event.target.value }))
  const add = (items: AddedHousingType[], typeId?: number) => {
    const next = lookup.add(items, housing)
    onAdd(typeId === undefined ? next : linkHousingType(next, next.rows.length - 1, typeId))
  }
  const submit = () => {
    if (values.target === newTarget && !values.targetName.trim()) return setError('새 공급대상 이름을 적으세요.')
    const target = values.target === newTarget ? values.targetName.trim()
      : values.target.startsWith(groupPrefix) ? targetGroupLabels[values.target.slice(groupPrefix.length) as TargetGroup] : Number(values.target)
    if (picked.length) {
      const chosen = unpaired.filter(type => picked.includes(type.key))
      const complex = askComplex ? values.complex.trim() || placeOf(chosen[0]) : complexName
      // 새 공급대상은 첫 줄이 만들고, 다음 줄부터는 그 대상(마지막 순번)을 쓴다.
      return add(chosen.map((type, at) => ({ complexName: complex, name: type.name, exclusiveArea: type.exclusiveArea ?? null, existing: type.key,
        target: typeof target === 'string' && at > 0 ? review.extraction.sheet.targets.length : target })))
    }
    if (askComplex && !values.complex.trim()) return setError('단지 이름을 적으세요.')
    if (type) return add([{ complexName: askComplex ? values.complex.trim() : complexName, name: type.name, exclusiveArea: type.exclusiveArea, target }], type.id)
    const area = values.area.trim() === '' ? null : Number(values.area)
    if (!values.name.trim()) return setError('주택형 이름을 적으세요.')
    if (area !== null && !(Number.isFinite(area) && area > 0)) return setError('전용면적은 0보다 큰 숫자로 적으세요.')
    add([{ complexName: askComplex ? values.complex.trim() : complexName, name: values.name.trim(), exclusiveArea: area, target }])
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
    {!picked.length && types.length > 0 && <label>단지 주택타입<select value={type ? values.type : ''} onChange={set('type')}>
      <option value="">직접 입력</option>
      {types.map(item => <option key={item.id} value={String(item.id)}>{housingTypeLabel(item, types)}</option>)}</select></label>}
    {!picked.length && !type && <><label>주택형 이름<input value={values.name} maxLength={100} placeholder="예: 59A" onChange={set('name')} /></label>
    <label>전용면적 (㎡)<input value={values.area} inputMode="decimal" placeholder="모르면 비워 두기" onChange={set('area')} /></label>
    </>}
    <label>공급대상<select value={values.target} onChange={set('target')}>
      {targets.length > 0 && <optgroup label="이 공고의 공급대상">{targets.map(target => <option key={target.at} value={String(target.at)}>{target.name}</option>)}</optgroup>}
      <optgroup label="새 공급대상">{newGroups.map(group => <option key={group} value={`${groupPrefix}${group}`}>{targetGroupLabels[group]}</option>)}
        <option value={newTarget}>직접 입력</option></optgroup></select></label>
    {values.target === newTarget && <label>새 공급대상 이름<input value={values.targetName} maxLength={100} placeholder="예: 일반" onChange={set('targetName')} /></label>}
    {error && <p role="alert" className={styles.error}>{error}</p>}
    <div className={styles.actions}>
      <Button data-design-system className={styles.secondaryButton} disabled={busy || Boolean(lookup.registered && !lookup.link)} onClick={submit}>{picked.length ? `주택형 ${picked.length}개 추가` : askComplex ? '단지 추가' : '주택형 추가'}</Button>
      <Button data-design-system className={styles.quietButton} disabled={lookup.creating} onClick={onCancel}>취소</Button>
    </div>
    <p className={styles.hint}>{picked.length ? '고른 주택형은 지우지 않고 이 단지에 이어 저장합니다. ' : type ? '고른 단지 주택타입에 이어 저장합니다. ' : ''}{askComplex && !lookup.link ? '연결하지 않고 추가하면 단지 정하기에서 등록 단지를 골라야 합니다. ' : ''}모집·예비 수와 금액은 더한 뒤 표에서 적습니다.</p>
  </fieldset>
}
