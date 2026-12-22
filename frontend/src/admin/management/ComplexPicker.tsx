import { useEffect, useRef, useState } from 'react'
import { getManagementPage } from './api'
import { complexFacts } from './fields'
import { type ManagementSummary } from './managementContract'
/** 이름과 주소가 같은 단지(같은 블록의 국민임대·행복주택 등)를 구분할 수 있게 주소 뒤에 공급유형과 세대수를 붙인다. */
function distinction(item: ManagementSummary) {
  return [item.subtitle, complexFacts(item.rental, item.complex?.totalHouseholdCount)].filter(Boolean).join(' · ')
}
const searchParams = (keyword: string, rental: string) => new URLSearchParams({ keyword, size: '20', ...(rental ? { rental } : {}) })
/** initialQuery를 주면 처음 열 때 그 이름으로 바로 검색해 후보를 보여 준다. */
/** onInitialResults는 처음 검색한 결과를 알린다. 같은 이름의 단지가 없을 때 새 단지 등록을 바로 열 수 있게 한다. */
/** fallbackQuery를 주면 처음 검색에 결과가 없을 때 그 이름으로 한 번 더 찾는다. */
/** rental을 주면 그 공급유형의 단지만 찾는다. */
export function ComplexPicker({ onSelect, disabled = false, initialQuery = '', fallbackQuery = '', rental = '', hasCandidates = false, onInitialResults }: { onSelect: (item: ManagementSummary) => void; disabled?: boolean; initialQuery?: string; fallbackQuery?: string; rental?: string
  hasCandidates?: boolean
  onInitialResults?: (items: ManagementSummary[]) => void }) {
  const [query, setQuery] = useState(initialQuery)
  const [items, setItems] = useState<ManagementSummary[] | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  // 처음 검색은 이름이 바뀔 때만 다시 한다. 알림 함수는 최신 것을 쓴다.
  const reportInitial = useRef(onInitialResults); reportInitial.current = onInitialResults
  async function search() {
    setBusy(true); setError(''); setItems(null)
    try { setItems((await getManagementPage('complexes', searchParams(query, rental))).items) }
    catch (cause) { setError(cause instanceof Error ? cause.message : '단지를 검색하지 못했습니다.') }
    finally { setBusy(false) }
  }
  useEffect(() => {
    if (!initialQuery.trim()) return
    const controller = new AbortController()
    setBusy(true)
    getManagementPage('complexes', searchParams(initialQuery, rental), controller.signal).then(async page => {
      if (page.items.length || !fallbackQuery || controller.signal.aborted) return page
      const wider = await getManagementPage('complexes', searchParams(fallbackQuery, rental), controller.signal)
      if (wider.items.length && !controller.signal.aborted) setQuery(fallbackQuery)
      return wider
    }).then(page => {
      if (controller.signal.aborted) return
      setItems(page.items); reportInitial.current?.(page.items)
    }, cause => {
      if (!controller.signal.aborted) setError(cause instanceof Error ? cause.message : '단지를 검색하지 못했습니다.')
    }).finally(() => { if (!controller.signal.aborted) setBusy(false) })
    return () => controller.abort()
  }, [initialQuery, fallbackQuery, rental])
  return <div className="complex-picker"><div className="admin-inline"><label>단지명·주소 검색<input value={query} disabled={disabled || busy} onChange={event => setQuery(event.target.value)}
    onKeyDown={event => { if (event.key === 'Enter') { event.preventDefault(); if (!busy && !disabled) void search() } }} /></label>
    <button type="button" disabled={disabled || busy} onClick={() => void search()}>{busy ? '검색 중…' : '단지 검색'}</button></div>
    {error ? <p role="alert">{error}</p> : null}{!hasCandidates && items?.length === 0 ? <p role="status">일치하는 단지가 없습니다.</p> : null}
    {items ? <ul className="complex-picker-results">{items.map(item => <li key={item.id}><div><strong>{item.name}</strong><small>{distinction(item)}</small></div>
      <button type="button" disabled={disabled} onClick={() => { onSelect(item); setItems(null) }}>선택<span className="sr-only">: {item.name}</span></button></li>)}</ul> : null}
  </div>
}
