import { housingTypeLabel } from '../ingest/housingTypeLabel'
import { savedValue, validCellValue, type Cell, type RowReview } from './review'
import styles from './PdfCorrection.module.css'

/** 비교표의 기존 값·PDF 추출값은 그대로 두고 반영값만 편집한다. */
export function HousingTypeEditor({ cell, candidates, name, onChange }: {
  cell: Cell; candidates: RowReview['candidates']; name: string; onChange: (value: string) => void
}) {
  if (cell.field === 'name') return <strong className={styles.resultValue}>{name}</strong>
  const value = cell.input ?? String(savedValue(cell) ?? '')
  if (cell.kind === 'housingType') return <select aria-label={cell.label} value={value} onChange={event => onChange(event.target.value)}>
    <option value="">자동 연결</option>
    {value && !candidates.some(type => String(type.id) === value) && <option value={value} disabled>기존 연결 유지</option>}
    {candidates.map(type => <option key={type.id} value={type.id}>{housingTypeLabel(type, candidates)}</option>)}
  </select>
  return <input aria-label={cell.label} value={value} type={cell.kind === 'month' ? 'month' : 'text'}
    inputMode={cell.kind === 'area' ? 'decimal' : cell.kind === 'count' ? 'numeric' : undefined}
    aria-invalid={cell.mode === 'manual' && !validCellValue(cell.kind, cell.value) || undefined}
    onChange={event => onChange(event.target.value)} />
}
