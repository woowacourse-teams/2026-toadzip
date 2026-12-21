import { useState } from 'react'
import { Button } from '../../design-system/components/Button'
import type { JsonWorkspace } from '../announcement-json/api'
import { complexKey, savedValue, type AddedHousingType, type Review } from './review'
import styles from './PdfCorrection.module.css'

const newTarget = 'new'

/**
 * 공고문에 없는 주택형을 직접 더하는 칸. 단지 표 아래에서 열면 그 단지에 더하고(complexName), 없으면 새 단지 이름부터 받는다.
 * 공급대상은 이 공고의 대상 중 고르거나 새 이름을 적는다. 모집·금액은 더한 뒤 표에서 적는다.
 */
export function AddHousingTypeForm({ review, workspace, complexName, onAdd, onCancel }: { review: Review; workspace: JsonWorkspace
  /** 더할 단지의 PDF 단지 이름. undefined면 새 단지라 이름을 받는다. */
  complexName?: string | null
  /** 더할 주택형들. 지금 공급정보 주택형을 여럿 고르면 한 번에 더한다. */
  onAdd: (added: AddedHousingType[]) => void; onCancel: () => void }) {
  const askComplex = complexName === undefined
  const [values, setValues] = useState({ complex: '', name: '', area: '', target: review.extraction.sheet.targets.length ? '0' : newTarget, targetName: '' })
  const [picked, setPicked] = useState<string[]>([])
  // PDF 공급표에서 짝을 찾지 못해 저장하면 지워질 지금 공급정보 주택형. 골라서 이 단지에 이으면 지우지 않고 그 주택형을 고친다.
  const paired = new Set(review.rows.flatMap(row => row.existing ? [row.existing.key] : []))
  const unpaired = workspace.supply.sheet.housingTypes.filter(type => !paired.has(type.key))
  const placeOf = (type: (typeof unpaired)[number]) => type.complexName || type.housingComplexName || '단지 이름 없음'
  const [error, setError] = useState('')
  const targets = review.extraction.sheet.targets.map((target, at) => {
    const label = review.labels[at]?.cells.find(cell => cell.field === 'label')
    const name = label ? savedValue(label) : target.label
    return { at, name: typeof name === 'string' && name.trim() ? name.trim() : target.label || `이름 없는 대상 ${at + 1}` }
  }).filter((target, index, all) => all.findIndex(item => item.name === target.name) === index)
  // 새 단지 이름 후보: 공고문 단지 개요와 이 공고의 공고 단지 가운데 아직 공급표에 없는 이름
  const used = new Set(review.extraction.sheet.housingTypes.map(type => complexKey(type.complexName)))
  const suggestions = askComplex ? [...new Set([...review.extraction.complexes.map(item => item.name), ...workspace.supply.announcementComplexes.map(item => item.name)]
    .map(name => name.trim()))].filter(name => name && !used.has(name)) : []
  const set = (field: keyof typeof values) => (event: { target: { value: string } }) => setValues(current => ({ ...current, [field]: event.target.value }))
  const submit = () => {
    if (values.target === newTarget && !values.targetName.trim()) return setError('새 공급대상 이름을 적으세요.')
    const target = values.target === newTarget ? values.targetName.trim() : Number(values.target)
    if (picked.length) {
      const chosen = unpaired.filter(type => picked.includes(type.key))
      const complex = askComplex ? values.complex.trim() || placeOf(chosen[0]) : complexName
      // 새 공급대상은 첫 줄이 만들고, 다음 줄부터는 그 대상(마지막 순번)을 쓴다.
      return onAdd(chosen.map((type, at) => ({ complexName: complex, name: type.name, exclusiveArea: type.exclusiveArea ?? null, existing: type.key,
        target: typeof target === 'string' && at > 0 ? review.extraction.sheet.targets.length : target })))
    }
    const area = values.area.trim() === '' ? null : Number(values.area)
    if (askComplex && !values.complex.trim()) return setError('단지 이름을 적으세요.')
    if (!values.name.trim()) return setError('주택형 이름을 적으세요.')
    if (area !== null && !(Number.isFinite(area) && area > 0)) return setError('전용면적은 0보다 큰 숫자로 적으세요.')
    onAdd([{ complexName: askComplex ? values.complex.trim() : complexName, name: values.name.trim(), exclusiveArea: area, target }])
  }
  return <fieldset className={styles.addType} aria-label={askComplex ? '단지 추가' : '주택형 추가'}>
    <legend>{askComplex ? '단지 추가' : '주택형 추가'}</legend>
    {askComplex && <label>단지 이름<input value={values.complex} maxLength={255} placeholder="공고문 단지 이름" onChange={set('complex')} /></label>}
    {suggestions.length > 0 && <div className={styles.addTypeSuggestions} role="group" aria-label="공고문 단지 이름 후보"><span>공고문 단지</span>
      {suggestions.map(name => <Button key={name} data-design-system className={styles.quietButton} aria-pressed={values.complex.trim() === name}
        onClick={() => setValues(current => ({ ...current, complex: name }))}>{name}</Button>)}</div>}
    {unpaired.length > 0 && <fieldset className={styles.addTypeSuggestions} aria-label="지금 공급정보의 주택형에 잇기"><legend>지금 공급정보 주택형에 잇기</legend>
      {unpaired.map(type => <label key={type.key}><input type="checkbox" checked={picked.includes(type.key)}
        onChange={event => setPicked(current => event.target.checked ? [...current, type.key] : current.filter(key => key !== type.key))} />
        {[placeOf(type), type.name, type.exclusiveArea != null ? `전용 ${type.exclusiveArea}㎡` : ''].filter(Boolean).join(' · ')}</label>)}</fieldset>}
    {!picked.length && <><label>주택형 이름<input value={values.name} maxLength={100} placeholder="예: 59A" onChange={set('name')} /></label>
    <label>전용면적 (㎡)<input value={values.area} inputMode="decimal" placeholder="모르면 비워 두기" onChange={set('area')} /></label>
    </>}
    <label>공급대상<select value={values.target} onChange={set('target')}>
      {targets.map(target => <option key={target.at} value={String(target.at)}>{target.name}</option>)}
      <option value={newTarget}>새 공급대상</option></select></label>
    {values.target === newTarget && <label>새 공급대상 이름<input value={values.targetName} maxLength={100} placeholder="예: 일반" onChange={set('targetName')} /></label>}
    {error && <p role="alert" className={styles.error}>{error}</p>}
    <div className={styles.actions}>
      <Button data-design-system className={styles.secondaryButton} onClick={submit}>{picked.length ? `주택형 ${picked.length}개 추가` : askComplex ? '단지 추가' : '주택형 추가'}</Button>
      <Button data-design-system className={styles.quietButton} onClick={onCancel}>취소</Button>
    </div>
    <p className={styles.hint}>{picked.length ? '고른 주택형은 지우지 않고 이 단지에 이어 저장합니다. ' : ''}{askComplex ? '더한 단지는 단지 정하기에서 등록 단지를 고른 뒤 저장됩니다. ' : ''}모집·예비 수와 금액은 더한 뒤 표에서 적습니다.</p>
  </fieldset>
}
