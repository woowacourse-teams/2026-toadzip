import { useState } from 'react'
import { inNameOrder, type LinkedComplex } from '../supply/supplyCorrectionApi'
import { ComplexPicker } from './ComplexPicker'

/**
 * 공고가 이름 하나로 함께 모집하는 단지들(SH '마곡지구')을 고른다. 어느 단지에 어떤 집이 있는지 공고에 없으므로 그 이름의 주택형은 단지 주택형에
 * 잇지 않는다. 한 곳이면 '기존 단지 검색'으로 잇는다.
 */
export function SeveralComplexPicker({ initial = [], initialQuery, rental, disabled = false, onConfirm }: {
  initial?: LinkedComplex[]; initialQuery: string; rental?: string; disabled?: boolean; onConfirm: (complexes: LinkedComplex[]) => void
}) {
  const [chosen, setChosen] = useState<LinkedComplex[]>(initial)
  return <div role="group" aria-label="함께 모집하는 단지 고르기">
    {chosen.length > 0 && <ul className="complex-picker-results" aria-label="고른 단지">{chosen.map(complex => <li key={complex.id}><div><strong>{complex.name}</strong></div>
      <button type="button" disabled={disabled} onClick={() => setChosen(chosen.filter(item => item.id !== complex.id))}>빼기<span className="sr-only">: {complex.name}</span></button></li>)}</ul>}
    <ComplexPicker disabled={disabled} initialQuery={initialQuery} rental={rental} chosenIds={chosen.map(complex => complex.id)}
      onSelect={item => setChosen(current => inNameOrder([...current, { id: item.id, name: item.name }]))} />
    <div className="admin-inline"><button type="button" disabled={disabled || chosen.length < 2} onClick={() => onConfirm(chosen)}>{chosen.length < 2 ? '두 곳부터 연결' : `단지 ${chosen.length}곳에 연결`}</button></div>
  </div>
}
