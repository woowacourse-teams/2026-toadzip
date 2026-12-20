import { useState } from 'react'
import { Button } from '../../design-system/components/Button'
import { savedValue, type AddedHousingType, type Review } from './review'
import styles from './PdfCorrection.module.css'

const newTarget = 'new'

/**
 * 공고문에 없는 주택형을 직접 더하는 칸. 단지 표 아래에서 열면 그 단지에 더하고(complexName), 없으면 새 단지 이름부터 받는다.
 * 공급대상은 이 공고의 대상 중 고르거나 새 이름을 적는다. 모집·금액은 더한 뒤 표에서 적는다.
 */
export function AddHousingTypeForm({ review, complexName, onAdd, onCancel }: { review: Review
  /** 더할 단지의 PDF 단지 이름. undefined면 새 단지라 이름을 받는다. */
  complexName?: string | null
  onAdd: (added: AddedHousingType) => void; onCancel: () => void }) {
  const askComplex = complexName === undefined
  const [values, setValues] = useState({ complex: '', name: '', area: '', target: review.extraction.sheet.targets.length ? '0' : newTarget, targetName: '' })
  const [error, setError] = useState('')
  const targets = review.extraction.sheet.targets.map((target, at) => {
    const label = review.labels[at]?.cells.find(cell => cell.field === 'label')
    const name = label ? savedValue(label) : target.label
    return { at, name: typeof name === 'string' && name.trim() ? name.trim() : target.label || `이름 없는 대상 ${at + 1}` }
  }).filter((target, index, all) => all.findIndex(item => item.name === target.name) === index)
  const set = (field: keyof typeof values) => (event: { target: { value: string } }) => setValues(current => ({ ...current, [field]: event.target.value }))
  const submit = () => {
    const area = values.area.trim() === '' ? null : Number(values.area)
    if (askComplex && !values.complex.trim()) return setError('단지 이름을 적으세요.')
    if (!values.name.trim()) return setError('주택형 이름을 적으세요.')
    if (area !== null && !(Number.isFinite(area) && area > 0)) return setError('전용면적은 0보다 큰 숫자로 적으세요.')
    if (values.target === newTarget && !values.targetName.trim()) return setError('새 공급대상 이름을 적으세요.')
    onAdd({ complexName: askComplex ? values.complex.trim() : complexName, name: values.name.trim(), exclusiveArea: area,
      target: values.target === newTarget ? values.targetName.trim() : Number(values.target) })
  }
  return <fieldset className={styles.addType} aria-label={askComplex ? '단지 추가' : '주택형 추가'}>
    <legend>{askComplex ? '단지 추가' : '주택형 추가'}</legend>
    {askComplex && <label>단지 이름<input value={values.complex} maxLength={255} placeholder="공고문 단지 이름" onChange={set('complex')} /></label>}
    <label>주택형 이름<input value={values.name} maxLength={100} placeholder="예: 59A" onChange={set('name')} /></label>
    <label>전용면적 (㎡)<input value={values.area} inputMode="decimal" placeholder="모르면 비워 두기" onChange={set('area')} /></label>
    <label>공급대상<select value={values.target} onChange={set('target')}>
      {targets.map(target => <option key={target.at} value={String(target.at)}>{target.name}</option>)}
      <option value={newTarget}>새 공급대상</option></select></label>
    {values.target === newTarget && <label>새 공급대상 이름<input value={values.targetName} maxLength={100} placeholder="예: 일반" onChange={set('targetName')} /></label>}
    {error && <p role="alert" className={styles.error}>{error}</p>}
    <div className={styles.actions}>
      <Button data-design-system className={styles.secondaryButton} onClick={submit}>{askComplex ? '단지 추가' : '주택형 추가'}</Button>
      <Button data-design-system className={styles.quietButton} onClick={onCancel}>취소</Button>
    </div>
    <p className={styles.hint}>{askComplex ? '더한 단지는 단지 정하기에서 등록 단지를 고른 뒤 저장됩니다. ' : ''}모집·예비 수와 금액은 더한 뒤 표에서 적습니다.</p>
  </fieldset>
}
