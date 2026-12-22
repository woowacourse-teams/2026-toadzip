import { useEffect, useRef, useState } from 'react'
import { lookupAddresses, type AddressCandidate } from '../announcement-pdf/addressLookupApi'
import { ComplexPicker } from '../management/ComplexPicker'
import { complexFacts } from '../management/fields'
import { useUnsavedChanges } from '../management/useUnsavedChanges'
import { useConfirm } from '../shared/ConfirmDialog'
import { attachDefaults, buildingRequest, decideBuilding, supplyTargets, targetKey, type BuildingChoice, type BuildingDecision } from './homeBuildings'
import { clearHomes, getHomesSummary, previewHomes, saveHomes, type HomeListBuilding, type HomeListPreview, type HomesSummary } from './homesApi'
import styles from './HomesPanel.module.css'

const message = (cause: unknown) => cause instanceof Error ? cause.message : '요청을 처리하지 못했습니다.'

/**
 * 공고의 주택목록(집마다 면적과 금액이 다른 공고의 집). 기관이 붙인 엑셀을 올리면 서버가 읽고, 건물마다 어느 단지인지 정한 뒤 저장한다. 건물 대부분은
 * 주소로 정해지고, 정해지지 않은 건물만 관리자가 고른다.
 */
export function HomesPanel({ id, rental, disabled = false, onChanged, onBusyChange }: {
  id: string; rental: string; disabled?: boolean; onChanged: () => void; onBusyChange: (busy: boolean) => void
}) {
  const [summary, setSummary] = useState<HomesSummary | null>(null)
  const [preview, setPreview] = useState<HomeListPreview | null>(null)
  const [decisions, setDecisions] = useState<(BuildingDecision | null)[]>([])
  const [attach, setAttach] = useState(false)
  const [rows, setRows] = useState<(number | null)[]>([])
  const [targets, setTargets] = useState<string[][]>([])
  const [publish, setPublish] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const lookup = useRef<AbortController | null>(null)
  const [confirm, confirmDialog] = useConfirm()
  useUnsavedChanges(preview !== null)
  useEffect(() => { onBusyChange(busy) }, [busy, onBusyChange])
  useEffect(() => {
    const controller = new AbortController()
    getHomesSummary(id, controller.signal).then(setSummary, cause => { if (!controller.signal.aborted) setError(message(cause)) })
    return () => { controller.abort(); lookup.current?.abort() }
  }, [id])

  async function run(work: () => Promise<void>) {
    setBusy(true); setError('')
    try { await work() } catch (cause) { setError(message(cause)) } finally { setBusy(false) }
  }

  async function read(file: File) {
    lookup.current?.abort()
    const controller = new AbortController()
    lookup.current = controller
    setPreview(null)
    await run(async () => {
      const next = await previewHomes(id, file)
      if (controller.signal.aborted) return
      const first = next.buildings.map((_, index) => decideBuilding(rental, next.registered[index], null))
      const defaults = attachDefaults(next)
      setDecisions(first); setAttach(next.supplyRows.length > 0 && next.groups.length > 0)
      setRows(defaults.rows); setTargets(defaults.targets); setPreview(next)
      void findAddresses(next, first, controller.signal)
    })
  }

  /** 등록된 단지로 정해지지 않은 건물만 주소를 하나씩 검색한다. 검색하지 못한 건물은 관리자가 주소를 고쳐 다시 찾거나 등록된 단지에서 고른다. */
  async function findAddresses(list: HomeListPreview, first: (BuildingDecision | null)[], signal: AbortSignal) {
    for (const [index, building] of list.buildings.entries()) {
      if (first[index]) continue
      const found = await findAddress(building.address, signal)
      if (signal.aborted) return
      searched(list, index, found)
    }
  }

  function searched(list: HomeListPreview, index: number, { addresses, problem }: FoundAddresses) {
    const decision = decideBuilding(rental, list.registered[index], addresses)
    setDecisions(current => current.map((item, at) => at === index ? decision && { ...decision, problem } : item))
  }

  const choose = (index: number, choice: BuildingChoice) => setDecisions(current => current.map((item, at) =>
    at === index ? { registered: item?.registered ?? [], addresses: item?.addresses ?? [], choice } : item))

  const buildings = preview?.buildings.map((building, index) => {
    const decision = decisions[index]
    return decision ? buildingRequest(building, decision.choice) : null
  }) ?? []
  const undecided = buildings.filter(building => building === null).length
  const attachReady = !attach || rows.every(row => row !== null) && new Set(rows).size === rows.length && targets.every(chosen => chosen.length > 0)
  const ready = preview !== null && undecided === 0 && attachReady

  function save() {
    if (!preview || !ready) return
    void run(async () => {
      const options = supplyTargets(preview.supplyRows)
      const supplyRowIds = rows.flatMap(row => row === null ? [] : [row])
      const saved = await saveHomes(id, {
        version: preview.version, list: preview.list, buildings: buildings.filter(building => building !== null), publish,
        ...(attach ? { supplyRowIds,
          leaseTargets: targets.map(chosen => options.filter(target => chosen.includes(targetKey(target)))) } : {}),
      })
      setSummary(saved); setPreview(null); onChanged()
    })
  }

  async function clear() {
    if (!summary || !await confirm({ title: '주택목록을 지울까요?', body: `집 ${summary.homeCount}채의 면적과 금액이 공고에서 빠집니다.`, confirmLabel: '지우기' })) return
    void run(async () => { setSummary(await clearHomes(id, summary.version)); onChanged() })
  }

  const locked = disabled || busy
  return <section className={styles.panel} aria-label="주택목록">
    <div className="admin-inline"><h2>주택목록</h2>
      <label className={`admin-tonal ${styles.file}`} data-disabled={locked || undefined}>엑셀 올리기<input className="sr-only" type="file" accept=".xlsx" disabled={locked} onChange={event => {
        const file = event.target.files?.[0]
        event.target.value = ''
        if (file) void read(file)
      }} /></label>
      {summary && summary.homeCount > 0 && !preview ? <button type="button" className="admin-danger" disabled={locked} onClick={() => void clear()}>주택목록 지우기</button> : null}
    </div>
    {error ? <p role="alert" className="admin-alert">{error}</p> : null}
    {!preview && summary ? <p>{summary.homeCount > 0 ? `집 ${summary.homeCount.toLocaleString()}채 · 건물 ${summary.buildingCount.toLocaleString()}곳` : '등록된 집이 없습니다.'}</p> : null}
    {busy && !preview ? <p role="status">읽는 중…</p> : null}
    {preview ? <>
      <p>집 {preview.homes.length.toLocaleString()}채 · 건물 {preview.buildings.length.toLocaleString()}곳{preview.groups.length ? ` · 주택군 ${preview.groups.length}개` : ''}
        {noLease(preview) ? ` · 금액 없는 집 ${noLease(preview)}채` : ''}</p>
      {preview.supplyRows.length > 0 && preview.groups.length > 0 ? <fieldset disabled={locked} className={styles.supply}><legend>공급표</legend>
        <label><input type="radio" name="supply" checked={attach} onChange={() => setAttach(true)} />지금 공급표에 집 붙이기</label>
        <label><input type="radio" name="supply" checked={!attach} onChange={() => setAttach(false)} />이 목록으로 공급표 새로 만들기 (지금 모집수는 지워집니다)</label>
      </fieldset> : null}
      {attach ? <div className={styles.attach}>
        {preview.groups.map((group, index) => <label key={group}>{group}
          <select value={rows[index] ?? ''} disabled={locked} onChange={event => setRows(current => current.map((row, at) => at === index ? Number(event.target.value) || null : row))}>
            <option value="">주택형 선택</option>
            {preview.supplyRows.map(row => <option key={row.supplyRowId} value={row.supplyRowId}>{row.complexName} · {row.housingTypeName}</option>)}
          </select></label>)}
      </div> : null}
      {attach ? <div className={styles.columns}>
        {preview.leaseColumns.map((column, index) => <fieldset key={column} disabled={locked}><legend>{column || '금액'}</legend>
          {supplyTargets(preview.supplyRows).map(target => { const key = targetKey(target); return <label key={key}>
            <input type="checkbox" checked={targets[index].includes(key)} onChange={event => setTargets(current => current.map((chosen, at) => at !== index ? chosen
              : event.target.checked ? [...chosen, key] : chosen.filter(item => item !== key)))} />{[target.label, target.applicationCondition].filter(Boolean).join(' · ')}</label> })}
        </fieldset>)}
      </div> : null}
      <ul className={styles.buildings} aria-label="건물">{preview.buildings.map((building, index) => {
        const decision = decisions[index]
        return <li key={building.address}>
          <div><strong>{building.name}</strong><small>{building.address} · {preview.homes.filter(home => home.building === index).length}채</small></div>
          <BuildingPlace building={building} rental={rental} decision={decision} disabled={locked}
            onChoose={choice => choose(index, choice)} onSearched={found => searched(preview, index, found)} />
        </li>
      })}</ul>
      <div className="admin-save-bar">
        {summary && !summary.published ? <label className={styles.publish}><input type="checkbox" checked={publish} disabled={locked} onChange={event => setPublish(event.target.checked)} />저장하고 공고 공개</label> : null}
        <button type="button" disabled={busy} onClick={() => { lookup.current?.abort(); setPreview(null) }}>취소</button>
        <button type="button" className="admin-primary" disabled={locked || !ready} onClick={save}>{busy ? '저장 중…' : undecided ? `건물 ${undecided}곳 확인 필요` : '주택목록 저장'}</button>
      </div>
    </> : null}
    {confirmDialog}
  </section>
}

type FoundAddresses = { addresses: AddressCandidate[]; problem?: string }

/** 위치를 아는 주소만 새 건물의 주소로 쓸 수 있다. */
async function findAddress(keyword: string, signal?: AbortSignal): Promise<FoundAddresses> {
  try {
    const addresses = await lookupAddresses(keyword, signal)
    return addresses.some(address => address.latitude !== null) ? { addresses } : { addresses, problem: '위치를 아는 주소를 찾지 못했습니다.' }
  } catch (cause) {
    return { addresses: [], problem: message(cause) }
  }
}

/** 목록의 주소가 달라 찾지 못한 건물의 주소를 고쳐 다시 찾는다. */
function AddressSearch({ address, problem, disabled, onSearched }: {
  address: string; problem?: string; disabled: boolean; onSearched: (found: FoundAddresses) => void
}) {
  const [keyword, setKeyword] = useState(address)
  const [busy, setBusy] = useState(false)
  async function search() {
    setBusy(true)
    onSearched(await findAddress(keyword))
    setBusy(false)
  }
  return <div className="admin-inline"><label>새 건물 주소<input value={keyword} disabled={disabled || busy} onChange={event => setKeyword(event.target.value)}
    onKeyDown={event => { if (event.key === 'Enter') { event.preventDefault(); if (!busy && !disabled && keyword.trim()) void search() } }} /></label>
    <button type="button" disabled={disabled || busy || !keyword.trim()} onClick={() => void search()}>{busy ? '검색 중…' : '주소 검색'}</button>
    {problem && !busy ? <small role="status">{problem}</small> : null}</div>
}

const noLease = (preview: HomeListPreview) => preview.homes.filter(home => !home.hasLease).length

/** 건물 하나를 저장할 단지. 정해졌으면 그 단지와 바꾸기, 아니면 고를 수 있는 단지와 주소를 보인다. */
function BuildingPlace({ building, rental, decision, disabled, onChoose, onSearched }: {
  building: HomeListBuilding; rental: string; decision: BuildingDecision | null; disabled: boolean
  onChoose: (choice: BuildingChoice) => void; onSearched: (found: FoundAddresses) => void
}) {
  const { name } = building
  if (!decision) return <span className={styles.place}>주소 확인 중…</span>
  const { choice, registered, addresses, problem } = decision
  if (choice.kind !== 'choose') return <div className={styles.place}>
    <span>{choice.kind === 'existing' ? `등록된 단지 · ${choice.complex.name}` : '새 건물'}</span>
    <button type="button" disabled={disabled} onClick={() => onChoose({ kind: 'choose' })}>바꾸기<span className="sr-only">: {name}</span></button>
  </div>
  return <div className={styles.choices} role="group" aria-label={`${name} 단지 고르기`}>
    {registered.map(complex => <button key={complex.housingComplexId} type="button" disabled={disabled} onClick={() => onChoose({ kind: 'existing', complex })}>
      등록된 단지 · {complex.name} ({complexFacts(complex.rentalType, null)})</button>)}
    {addresses.map(address => <button key={address.roadAddress} type="button" disabled={disabled} onClick={() => onChoose({ kind: 'new', address })}>새 건물 · {address.roadAddress}</button>)}
    <AddressSearch address={building.address} problem={problem} disabled={disabled} onSearched={onSearched} />
    <ComplexPicker disabled={disabled} hasCandidates={registered.length + addresses.length > 0} rental={rental}
      onSelect={item => onChoose({ kind: 'existing', complex: { housingComplexId: item.id, name: item.name, roadAddress: item.subtitle, rentalType: item.rental } })} />
  </div>
}
