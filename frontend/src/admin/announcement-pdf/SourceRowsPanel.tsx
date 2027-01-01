import { useMemo } from 'react'
import { Button } from '../../design-system/components/Button'
import type { Evidence } from './extraction'
import { complexKey, shownMoney, type Cell, type Review } from './review'
import { fillSourceRows, sourceRows, type SourceRow } from './sourceRows'
import styles from './PdfCorrection.module.css'

/** 추출이 비운 값을 공고문 표 줄에서 찾아 한 번에 채운다. 채우기 전에는 어느 칸도 바꾸지 않는다. */
export function SourceRowsPanel({ review, onChange, onEvidence }: { review: Review; onChange: (review: Review) => void; onEvidence: (evidence: Evidence, cell?: Cell) => void }) {
  const found = useMemo(() => sourceRows(review), [review])
  if (!found.length) return null
  const countOf = (item: SourceRow, kind: 'WINNER' | 'RESERVE') => item.counts.find(count => count.kind === kind)?.value ?? null
  const counts = ([['주택형', item => item.name], ['전용면적', item => item.exclusiveArea], ['모집수', item => countOf(item, 'WINNER')], ['예비수', item => countOf(item, 'RESERVE')], ['보증금', item => item.deposit]] satisfies [string, (item: SourceRow) => unknown][])
    .map(([label, valueOf]) => [label, found.filter(item => valueOf(item) !== null).length] as const).filter(([, count]) => count > 0)
  const complexOf = (item: SourceRow) => complexKey(review.extraction.sheet.housingTypes[item.index].complexName) || '단지 이름 없음'
  const values = (item: SourceRow) => [item.name, item.exclusiveArea === null ? null : `${item.exclusiveArea}㎡`, ...item.counts.map(count => `${count.kind === 'WINNER' ? '모집' : '예비'} ${count.value}`), item.deposit && `보증금 ${shownMoney(item.deposit.value)}원`].filter(Boolean).join(' · ')
  return <section className={styles.batchLinks} aria-label="공고문 표에서 찾은 빈 값">
    <header><strong>{`비어 있는 값을 공고문 표에서 찾았습니다 · ${counts.map(([label, count]) => `${label} ${count}개`).join(' · ')}`}</strong>
      <Button data-design-system onClick={() => onChange(fillSourceRows(review, found))}>모두 채우기</Button></header>
    <details><summary>찾은 값 보기</summary>
      <ul tabIndex={0} aria-label="공고문 표에서 찾은 값">{found.map(item => <li key={item.index}><div>
        <span>{complexOf(item)}</span><span>{values(item)}</span>
        <button type="button" className={styles.stTextButton} onClick={() => onEvidence({ path: `housingTypes[${item.index}]`, page: item.page, quote: item.quote })}>{`PDF ${item.page}쪽`}</button></div></li>)}</ul></details>
  </section>
}
