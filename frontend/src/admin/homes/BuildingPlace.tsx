import { useState } from 'react'
import { ComplexPicker } from '../management/ComplexPicker'
import { complexFacts } from '../management/fields'
import { findAddress, type FoundAddresses } from './findAddress'
import type { BuildingChoice, BuildingDecision } from './homeBuildings'
import type { BuildingMatch, HomeListBuilding } from './homesApi'
import styles from './HomesPanel.module.css'

/** 건물 하나를 저장할 단지. 정해졌으면 그 단지와 바꾸기, 아니면 고를 수 있는 단지와 주소를 보인다. */
export function BuildingPlace({ building, rental, decision, disabled, onChoose, onSearched }: {
  building: HomeListBuilding & BuildingMatch; rental: string; decision: BuildingDecision | null; disabled: boolean
  onChoose: (choice: BuildingChoice) => void; onSearched: (found: FoundAddresses) => void
}) {
  if (!decision) return null
  const { choice, registered, addresses, problem } = decision
  if (choice.kind !== 'choose') return <div className={styles.place}>
    <span>{choice.kind === 'existing' ? <>등록된 단지 · {choice.complex.name}{choice.complex.roadAddress ? <small>{choice.complex.roadAddress}</small> : null}</> : `새 건물 · ${choice.address.roadAddress}`}</span>
    <button type="button" disabled={disabled} onClick={() => onChoose({ kind: 'choose' })}>바꾸기<span className="sr-only">: {building.name}</span></button>
  </div>
  const usable = addresses.filter(address => address.latitude !== null)
  return <div className={styles.choices} role="group" aria-label={`${building.name} 단지 고르기`}>
    {problem ? <p role="status">{problem}</p> : null}
    {registered.map(complex => <button key={complex.housingComplexId} type="button" disabled={disabled} onClick={() => onChoose({ kind: 'existing', complex })}>
      등록된 단지 · {complex.name} ({complexFacts(complex.rentalType, null)})</button>)}
    {usable.map(address => <button key={`${address.pnu}:${address.roadAddress}`} type="button" disabled={disabled} onClick={() => onChoose({ kind: 'new', address })}>새 건물 · {address.roadAddress}</button>)}
    <AddressSearch building={building} disabled={disabled} onSearched={onSearched} />
    <ComplexPicker disabled={disabled} hasCandidates={registered.length + usable.length > 0} rental={rental}
      onSelect={item => onChoose({ kind: 'existing', complex: { housingComplexId: item.id, name: item.name, roadAddress: item.subtitle, rentalType: item.rental } })} />
  </div>
}

/** 목록의 주소가 달라 찾지 못한 건물의 주소를 고쳐 다시 찾는다. */
function AddressSearch({ building, disabled, onSearched }: { building: HomeListBuilding & BuildingMatch; disabled: boolean; onSearched: (found: FoundAddresses) => void }) {
  const [keyword, setKeyword] = useState(building.address)
  const [busy, setBusy] = useState(false)
  async function search() {
    setBusy(true)
    const found = await findAddress(keyword, building.pnu)
    setBusy(false)
    onSearched(found)
  }
  return <div className="admin-inline"><label>새 건물 주소<input value={keyword} disabled={disabled} readOnly={busy} onChange={event => setKeyword(event.target.value)}
    onKeyDown={event => { if (event.key === 'Enter') { event.preventDefault(); if (!busy && !disabled && keyword.trim()) void search() } }} /></label>
    <button type="button" disabled={disabled || busy || !keyword.trim()} onClick={() => void search()}>{busy ? '검색 중…' : '주소 검색'}</button></div>
}
