import { targetGroupLabels } from '../supply/targetGroups'
import type { Review } from './review'
import { groupPrefix, newTarget, targetChoices } from './targetChoices'
import styles from './PdfCorrection.module.css'

/**
 * 공급대상 여러 개 고르기. 이 공고의 대상, 이 공고에 없는 분류(그 이름으로 새 대상), 직접 입력 중 고른다.
 * 한 주택형을 여러 대상이 모집하면 한 번에 모두 고른다.
 */
export function TargetPicker({ review, excluded, values, name, onChange, onName }: { review: Review; excluded?: number[]; values: string[]; name: string
  onChange: (values: string[]) => void; onName: (name: string) => void }) {
  const { targets, newGroups } = targetChoices(review, excluded)
  const toggle = (value: string) => (event: { target: { checked: boolean } }) => onChange(event.target.checked ? [...values, value] : values.filter(item => item !== value))
  // 이 공고에 대상이 하나도 없으면 모두 새 대상이라 표시하지 않는다.
  const option = (value: string, label: string) => <label key={value}><input type="checkbox" checked={values.includes(value)} onChange={toggle(value)} />{label}</label>
  return <fieldset className={styles.addTypeSuggestions} aria-label="공급대상">
    <legend>공급대상 (여러 개 고를 수 있음)</legend>
    {targets.map(target => option(String(target.at), target.name))}
    {newGroups.map(group => option(`${groupPrefix}${group}`, review.extraction.sheet.targets.length ? `${targetGroupLabels[group]} (새 대상)` : targetGroupLabels[group]))}
    {option(newTarget, '직접 입력')}
    {values.includes(newTarget) && <label>새 공급대상 이름<input value={name} maxLength={100} placeholder="예: 신혼부부·한부모가족" onChange={event => onName(event.target.value)} /></label>}
  </fieldset>
}
