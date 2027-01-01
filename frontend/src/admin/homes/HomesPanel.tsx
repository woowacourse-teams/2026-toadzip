import { useCallback, useEffect, useRef, useState } from 'react'
import { useConfirm } from '../shared/ConfirmDialog'
import { useUnsavedChanges } from '../management/useUnsavedChanges'
import { valueAt } from '../management/fields'
import type { ManagementDetailData } from '../management/managementContract'
import { BuildingPlace } from './BuildingPlace'
import { findAddress, type FoundAddresses } from './findAddress'
import { buildingRequest, decideBuilding, type BuildingChoice, type BuildingDecision } from './homeBuildings'
import { clearHomes, getHomesSummary, readCollectedHomes, readUploadedHomes, saveHomes, type HomeListPreview, type HomesSummary } from './homesApi'
import styles from './HomesPanel.module.css'

const message = (cause: unknown) => cause instanceof Error ? cause.message : '요청을 처리하지 못했습니다.'
const count = (value: number, unit: string) => `${value.toLocaleString()}${unit}`

/** 주소 API는 짧은 시간에 여러 번 부르면 잠시 모두 거절한다. 쉬지 않으면 7~11곳에서 막혔고 1초에 한 곳이면 막히지 않았다. */
const ADDRESS_INTERVAL_MS = 1_000

/** 공개에 필요한데 비어 있는 기본정보. 서버의 공개 조건과 같다. */
function missingBasics({ data }: ManagementDetailData) {
  return [['recruitmentType', '모집 유형'], ['applicationStartDate', '접수 시작일'], ['applicationEndDate', '접수 종료일']]
    .filter(([name]) => !valueAt(data, name)).map(([, label]) => label)
}

/**
 * 매입임대 공고의 주택목록. 집마다 면적과 금액이 달라 공고문 대신 첨부 엑셀을 읽는다. 저장한 집이 없고 엑셀이 하나면 열자마자 읽고, 건물 대부분은
 * 주소로 정해지므로 정해지지 않은 건물만 관리자가 고른다.
 */
export function HomesPanel({ id, detail, onChanged, onBusyChange, onOpenBasics }: {
  id: string; detail: ManagementDetailData; onChanged: () => void; onBusyChange: (busy: boolean) => void; onOpenBasics: () => void
}) {
  const rental = String(detail.data.rentalType ?? '')
  const deleted = detail.summary.deleted
  const files = (detail.attachments ?? []).filter(file => /\.xlsx$/i.test(file.fileName.trim()))
  const onlyFile = files.length === 1 ? files[0].attachmentId : null
  const [summary, setSummary] = useState<HomesSummary | null>(null)
  const [preview, setPreview] = useState<HomeListPreview | null>(null)
  const [decisions, setDecisions] = useState<(BuildingDecision | null)[]>([])
  const [reserves, setReserves] = useState<string[]>([])
  /** 저장한 집이 있는지 물어본 뒤에 파일을 보인다. 실패해도 관리자가 직접 읽을 수 있다. */
  const [checked, setChecked] = useState(false)
  const [work, setWork] = useState<'reading' | 'saving' | null>(null)
  const [touched, setTouched] = useState(false)
  const [error, setError] = useState('')
  const reading = useRef<AbortController | null>(null)
  const [confirm, confirmDialog] = useConfirm()
  useUnsavedChanges(touched)
  useEffect(() => { onBusyChange(work === 'saving') }, [work, onBusyChange])

  /** 새로 읽으면 앞서 읽던 것과 주소 검색을 그만둔다. */
  const read = useCallback(async (load: (signal: AbortSignal) => Promise<HomeListPreview>) => {
    reading.current?.abort()
    const controller = new AbortController()
    reading.current = controller
    setPreview(null); setTouched(false); setError(''); setWork('reading')
    let next: HomeListPreview
    try { next = await load(controller.signal) } catch (cause) {
      if (!controller.signal.aborted) { setError(message(cause)); setWork(null) }
      return
    }
    if (controller.signal.aborted) return
    const first = next.buildings.map(building => decideBuilding(rental, building, null))
    setDecisions(first); setReserves(next.groups.map(group => String(group.reserveCount ?? group.savedReserveCount ?? '')))
    setPreview(next); setWork(null)
    // 등록된 단지로 정해지지 않은 건물만 주소를 하나씩, 사이를 두고 검색한다.
    let searchedBefore = false
    for (const [index, building] of next.buildings.entries()) {
      if (first[index]) continue
      if (searchedBefore) await new Promise(resolve => setTimeout(resolve, ADDRESS_INTERVAL_MS))
      if (controller.signal.aborted) return
      searchedBefore = true
      const found = await findAddress(building.address, building.pnu, controller.signal)
      if (controller.signal.aborted) return
      setDecisions(current => replaced(current, index, searched(rental, next, index, found)))
    }
  }, [rental])

  useEffect(() => {
    const controller = new AbortController()
    getHomesSummary(id, controller.signal).then(saved => {
      if (controller.signal.aborted) return
      setSummary(saved); setChecked(true)
      if (saved.homeCount === 0 && onlyFile !== null && !deleted) void read(signal => readCollectedHomes(id, onlyFile, signal))
    }, cause => { if (!controller.signal.aborted) { setError(message(cause)); setChecked(true) } })
    return () => { controller.abort(); reading.current?.abort() }
  }, [id, onlyFile, deleted, read])

  function choose(index: number, choice: BuildingChoice) {
    setTouched(true)
    setDecisions(current => replaced(current, index, { ...current[index], registered: current[index]?.registered ?? [], addresses: current[index]?.addresses ?? [], choice }))
  }

  const buildings = preview?.buildings.map((building, index) => {
    const decision = decisions[index]
    return decision ? buildingRequest(building, decision.choice) : null
  }) ?? []
  const searching = preview ? decisions.filter(decision => decision === null).length : 0
  const undecided = buildings.filter(building => building === null).length - searching
  const missing = missingBasics(detail)

  async function save(publish: boolean) {
    if (!preview) return
    setWork('saving'); setError('')
    try {
      setSummary(await saveHomes(id, { version: preview.version, list: preview.list, buildings: buildings.filter(building => building !== null),
        reserveCounts: reserves.map(value => value === '' ? null : Number(value)), publish }))
      setPreview(null); setTouched(false); onChanged()
    } catch (cause) { setError(message(cause)) } finally { setWork(null) }
  }

  async function clear() {
    if (!summary || !await confirm({ title: '주택목록을 지울까요?', body: `집 ${count(summary.homeCount, '채')}의 면적과 금액이 공고에서 빠집니다.`, confirmLabel: '지우기' })) return
    setWork('saving'); setError('')
    try { setSummary(await clearHomes(id, summary.version)); onChanged() } catch (cause) { setError(message(cause)) } finally { setWork(null) }
  }

  const locked = deleted || work !== null
  const place = (index: number) => {
    const building = preview!.buildings[index]
    return <li key={building.address}>
      <div><strong>{building.name}</strong><small>{building.address} · {count(preview!.homes.filter(home => home.building === index).length, '채')}</small></div>
      <BuildingPlace building={building} rental={rental} decision={decisions[index]} disabled={locked} onChoose={choice => choose(index, choice)}
        onSearched={found => { setTouched(true); setDecisions(current => replaced(current, index, searched(rental, preview!, index, found))) }} />
    </li>
  }
  const indexes = preview?.buildings.map((_, index) => index) ?? []
  const open = indexes.filter(index => decisions[index]?.choice.kind === 'choose'), settled = indexes.filter(index => buildings[index] !== null)
  const newBuildings = decisions.filter(decision => decision?.choice.kind === 'new').length
  const noLease = preview?.homes.filter(home => !home.hasLease).length ?? 0
  const groupDiffers = (group: HomeListPreview['groups'][number]) => group.agencyHomeCount !== null && group.agencyHomeCount !== group.homeCount
  const differing = preview?.groups.filter(groupDiffers) ?? []
  const agencyDiffers = preview !== null && preview.agencyHomeCount !== null && preview.agencyHomeCount !== preview.homes.length

  return <section className={styles.panel} aria-label="주택목록">
    <div className="admin-inline"><h2>주택목록</h2>
      {summary && summary.homeCount > 0 && !preview ? <button type="button" className="admin-danger" disabled={locked} onClick={() => void clear()}>주택목록 지우기</button> : null}
      <label className={styles.file} data-disabled={locked || undefined}>엑셀 직접 올리기<input className="sr-only" type="file" accept=".xlsx" disabled={locked} onChange={event => {
        const file = event.target.files?.[0]
        event.target.value = ''
        if (file) void read(signal => readUploadedHomes(id, file, signal))
      }} /></label>
    </div>
    {error ? <p role="alert" className="admin-alert">{error}</p> : null}
    {!preview && summary && summary.homeCount > 0 ? <p>집 {count(summary.homeCount, '채')} · 건물 {count(summary.buildingCount, '곳')} · {summary.published ? '공개 중' : '저장됨, 비공개'}</p> : null}
    {!preview && !deleted && checked ? files.length ? <ul className={styles.files} aria-label="첨부된 엑셀">{files.map(file => <li key={file.attachmentId}><span>{file.fileName}</span>
      <button type="button" className="admin-tonal" disabled={locked} onClick={() => void read(signal => readCollectedHomes(id, file.attachmentId, signal))}>
        {summary?.homeCount ? '다시 읽기' : '읽기'}<span className="sr-only">: {file.fileName}</span></button></li>)}</ul>
      : summary?.homeCount === 0 ? <p>첨부된 엑셀이 없습니다. 공식 원문에서 주택목록을 받아 올려 주세요.</p> : null : null}
    {work === 'reading' ? <p role="status">엑셀을 읽는 중…</p> : null}
    {preview ? <>
      <p>집 {count(preview.homes.length, '채')} · 건물 {count(preview.buildings.length, '곳')}{noLease ? ` · 금액 없는 집 ${count(noLease, '채')}` : ''}</p>
      {agencyDiffers && differing.length === 0 ? <p className="admin-warning">LH가 알려 준 집 수({count(preview.agencyHomeCount!, '채')})와 다릅니다. 정정된 목록이 있는지 공식 원문에서 확인해 주세요.</p> : null}
      {differing.length ? <p className="admin-warning">LH 공급호수와 다른 주택군 {count(differing.length, '곳')}: {differing.map(group => group.name).join(', ')}. 정정된 목록이 있는지 공식 원문에서 확인해 주세요.</p> : null}
      {preview.groups.length ? <div className="admin-table-scroll"><table className="admin-table"><caption className="sr-only">주택군별 모집</caption>
        <thead><tr><th scope="col">주택군</th><th scope="col">목록의 집</th><th scope="col">LH 공급호수</th><th scope="col">예비입주자 모집인원</th></tr></thead>
        <tbody>{preview.groups.map((group, index) => <tr key={group.name}>
          <th scope="row">{group.name}</th><td>{count(group.homeCount, '채')}</td>
          <td>{group.agencyHomeCount === null ? '확인 못 함' : count(group.agencyHomeCount, '채')}
            {groupDiffers(group) ? <small className={styles.differs}>목록과 다름</small> : null}</td>
          <td><span className={styles.reserve}><input type="number" min={0} step={1} inputMode="numeric" aria-label={`${group.name} 예비입주자 모집인원`} value={reserves[index]} disabled={locked}
            onChange={event => { const { value } = event.target; setTouched(true); setReserves(current => replaced(current, index, value)) }} />명</span>
            {group.savedReserveCount !== null && group.savedReserveCount !== group.reserveCount ? <small>앞서 저장한 값 {count(group.savedReserveCount, '명')}</small> : null}</td>
        </tr>)}</tbody></table></div> : null}
      {reserves.some((value, index) => value === '' || preview.groups[index].reserveCount === null) ? <small>예비입주자 모집인원은 공고문을 보고 입력해 주세요. 한 곳이라도 비우면 공고 전체의 모집 수는 사용자 화면에 '공고문에서 확인'으로 보입니다.</small> : null}
      {searching > 0 ? <p role="status">건물 주소 확인 중… {count(searching, '곳')} 남음</p> : null}
      {open.length ? <section className={styles.open} aria-label="확인이 필요한 건물"><h3>확인이 필요한 건물 {count(open.length, '곳')}</h3><ul className={styles.buildings}>{open.map(place)}</ul></section> : null}
      {settled.length ? <details className={styles.settled}><summary>정해진 건물 {count(settled.length, '곳')}{newBuildings ? ` · 새로 등록할 건물 ${count(newBuildings, '곳')} 포함` : ''}</summary><ul className={styles.buildings}>{settled.map(place)}</ul></details> : null}
      <div className="admin-save-bar">
        <p className={styles.reason}>{undecided > 0 ? `건물 ${count(undecided, '곳')}을 정하면 저장할 수 있습니다.`
          : !summary?.published && missing.length ? <>공개하려면 {missing.join('·')}을 먼저 채워야 합니다. <button type="button" data-admin-navigation onClick={onOpenBasics}>기본정보로 이동</button></> : null}</p>
        <button type="button" disabled={work === 'saving'} onClick={() => { reading.current?.abort(); setPreview(null); setTouched(false) }}>취소</button>
        <button type="button" className={summary?.published ? 'admin-primary' : undefined} disabled={locked || undecided + searching > 0} onClick={() => void save(false)}>{summary?.published ? '저장' : '비공개로 저장'}</button>
        {!summary?.published ? <button type="button" className="admin-primary" disabled={locked || undecided + searching > 0 || missing.length > 0} onClick={() => void save(true)}>저장하고 공개</button> : null}
      </div>
    </> : null}
    {confirmDialog}
  </section>
}

function replaced<T>(items: T[], index: number, item: T): T[] { return items.map((current, at) => at === index ? item : current) }

function searched(rental: string, preview: HomeListPreview, index: number, { addresses, problem }: FoundAddresses): BuildingDecision | null {
  const decision = decideBuilding(rental, preview.buildings[index], addresses)
  return decision && { ...decision, problem: problem ?? decision.problem }
}
