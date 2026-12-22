import { useUnsavedChanges } from './useUnsavedChanges'
import { useEffect, useRef, useState } from 'react'
import { getManagementDetail, requestManagementApi } from './api'
import { supplyConfirmed, type ManagementDetailData, type ManagementValues } from './managementContract'
import { formValues, type Field } from './fields'
import styles from './ScheduleEditor.module.css'
import { applicationDraftsFromEvents, parseRange } from './scheduleText'
import { loadJsonWorkspace, type JsonWorkspace } from '../announcement-json/api'
import { severalComplexes, type LinkedComplex } from '../supply/supplyCorrectionApi'
import { choices } from '../announcement-pdf/review'

const rowFields: Field[] = [{name:'supplyRank',label:'공급 순위'}, {name:'state',label:'일정 상태',options:['CONFIRMED','CONDITIONAL'],required:true},
  {name:'condition',label:'접수 조건'}, {name:'startDate',label:'시작일',type:'date',required:true},{name:'endDate',label:'종료일',type:'date',required:true},
  {name:'startTime',label:'시작 시각',type:'time'},{name:'endTime',label:'종료 시각',type:'time'}]
const evidenceFields: Field[] = [{name:'sourceUrl',label:'근거 URL',type:'url',required:true},{name:'sourcePage',label:'공고문 페이지',type:'number',min:1}]

/** 입력창에 보여 줄 수 있는 값만 쓴다. 형식이 맞지 않는 외부 값은 빈 칸으로 보이고 그대로 빈 값으로 저장된다. */
function text(value: unknown, pattern?: RegExp): string {
  if (typeof value === 'number' && Number.isFinite(value)) return String(value)
  if (typeof value !== 'string') return ''
  return !pattern || pattern.test(value) ? value : ''
}
const DATE = /^\d{4}-\d{2}-\d{2}$/, TIME = /^\d{2}:\d{2}(:\d{2})?$/

export function ScheduleEditor({ value, id, onSaved, onBusyChange }: {value:ManagementDetailData;id:string;onSaved:(value:ManagementDetailData)=>void;onBusyChange?:(busy:boolean)=>void}) {
  const [editing,setEditing] = useState(false)
  const [rows,setRows] = useState<ManagementValues[]>([])
  const [evidence,setEvidence] = useState({ sourceUrl: '', sourcePage: '' })
  const [pasted,setPasted] = useState('')
  const [pasteNotice,setPasteNotice] = useState('')
  const [busy,setBusy] = useState(false)
  const [error,setError] = useState('')
  // 수집·PDF 보정으로 저장된 일정. 직접 입력의 초안으로 쓴다.
  const [events,setEvents] = useState<JsonWorkspace['events'] | null>(null)
  const [eventsError,setEventsError] = useState('')
  // 공고 단지 하나가 단지 여러 곳을 부르면 공급표 주택형에는 단지가 없다. 그 구성 단지도 일정의 단지로 고른다.
  const [members,setMembers] = useState<LinkedComplex[]>([])
  const [prefilled,setPrefilled] = useState(0)
  useEffect(() => { onBusyChange?.(busy) }, [busy, onBusyChange])
  useUnsavedChanges(editing)
  // 편집을 열면 누른 버튼이 사라지므로 초점을 폼의 첫 입력으로 옮긴다.
  const form = useRef<HTMLFormElement>(null)
  useEffect(() => { if (editing) form.current?.querySelector<HTMLElement>('input, select, textarea')?.focus() }, [editing])
  // 폼을 닫으면 폼이 사라지므로 초점을 폼을 여는 버튼으로 돌린다.
  const opener = useRef<HTMLButtonElement>(null)
  const wasEditing = useRef(false)
  useEffect(() => { if (wasEditing.current && !editing) opener.current?.focus(); wasEditing.current = editing }, [editing])
  useEffect(() => {
    const controller = new AbortController()
    setEventsError('')
    void loadJsonWorkspace(id, controller.signal).then(next => { if (!controller.signal.aborted) { setEvents(next.events); setMembers((next.supply?.announcementComplexes ?? []).flatMap(complex => severalComplexes(complex) ?? [])) } })
      .catch(() => { if (!controller.signal.aborted) { setEvents(null); setEventsError('공고문·수집 일정을 불러오지 못했습니다.') } })
    return () => controller.abort()
  }, [id, value.data.version])
  // 공급표 주택형의 공고 단지명·연결 단지로 일정의 단지를 맞춘다.
  const supplyComplexes = value.supplySheet.housingTypes.map(type => ({ housingComplexId: type.housingComplexId, housingComplexName: type.housingComplexName, sourceComplexName: type.complexName }))
  const drafts = events ? applicationDraftsFromEvents(events, supplyComplexes) : []
  const complexes = Array.from(new Map([...supplyComplexes.filter(r => r.housingComplexId !== null),
    ...members.map(complex => ({ housingComplexId: complex.id, housingComplexName: complex.name }))].map(r => [r.housingComplexId,r])).values())
  function startEditing(fromEvents?: ManagementValues[]) {
    const next = fromEvents?.length ? fromEvents.map(row => ({ ...row, sourceUrl: value.data.originalUrl, sourcePage: null })) : value.schedules.length ? value.schedules : [{
      housingComplexId: null, supplyRank: null, state: 'CONFIRMED', condition: null,
      startDate: value.data.applicationStartDate, endDate: value.data.applicationEndDate,
      startTime: null, endTime: null, sourceUrl: value.data.originalUrl, sourcePage: null,
    }]
    setRows(next)
    setEvidence({ sourceUrl: text(next[0].sourceUrl), sourcePage: text(next[0].sourcePage, /^\d+$/) })
    setPasted(''); setPasteNotice(''); setError(''); setPrefilled(fromEvents?.length ?? 0)
    setEditing(true)
  }
  function update(index: number, key: string, input: string) {
    setRows(current => current.map((item,i) => i === index ? {...item,[key]: key === 'housingComplexId' ? (input ? Number(input) : null) : input === '' ? null : input} : item))
  }
  // 공고문 일정 문구를 줄마다 한 일정으로 읽어 날짜·시각을 채운다. 모자란 줄은 일정을 추가한다.
  function fillFromText() {
    const year = Number(String(value.data.applicationStartDate ?? value.data.postedDate ?? '').slice(0, 4)) || new Date().getFullYear()
    const ranges = pasted.split('\n').map(line => parseRange(line, year)).filter(range => range !== null)
    if (!ranges.length) { setPasteNotice('날짜를 찾지 못했습니다. 예: 2026.10.27(화) 10:00 ~ 10.30(금) 17:00'); return }
    setRows(current => {
      const next = [...current]
      ranges.forEach((range, index) => { next[index] = { ...(next[index] ?? {...current[0], housingComplexId:null, supplyRank:null, condition:null}), ...range } })
      return next
    })
    setPasteNotice(`일정 ${ranges.length}개의 날짜를 채웠습니다. 확인 후 저장하세요.`)
  }
  const differentPages = new Set(rows.map(row => text(row.sourcePage, /^\d+$/))).size > 1
  // 단지마다 같은 일정이 반복되므로 유형·이름·기간이 같은 일정은 한 줄로 묶는다.
  const groups = [...(events ?? []).reduce((map, event) => {
    const key = [event.data.scheduleType, event.data.name, event.data.startAt, event.data.endAt].map(String).join('|')
    const group = map.get(key) ?? { key, first: event, complexes: [] as string[] }
    if (event.complexName) group.complexes.push(event.complexName)
    return map.set(key, group)
  }, new Map<string, { key: string; first: JsonWorkspace['events'][number]; complexes: string[] }>()).values()]
  const label = (event: JsonWorkspace['events'][number]) => choices.scheduleType.find(([key]) => key === event.data.scheduleType)?.[1] ?? String(event.data.scheduleType ?? '')
  const when = (value: unknown) => typeof value === 'string' ? value.replace('T', ' ').replace(/:00$/, '').replace(' 00:00', '') : ''
  // 공개된 공고 가운데 공급정보를 확정한 공고만 공고의 접수 기간으로 접수 알림을 보낸다(서버 NotificationScheduleRepository의 조건 중 화면이 아는 것).
  // 공개된 정정공고로 대체됐는지는 이 화면이 알 수 없다.
  const confirmed = supplyConfirmed(value.summary.announcement)
  const releaseStatus = value.summary.announcement?.releaseStatus
  const unpublished = releaseStatus !== undefined && releaseStatus !== 'PUBLISHED'
  const period = text(value.data.applicationStartDate, DATE) && text(value.data.applicationEndDate, DATE)
    ? `${text(value.data.applicationStartDate, DATE)} ~ ${text(value.data.applicationEndDate, DATE)}` : ''
  const scheduleLine = (row: ManagementValues) => [
    `${String(row.startDate)}${text(row.startTime, TIME) ? ` ${text(row.startTime, TIME).slice(0, 5)}` : ''} ~ ${String(row.endDate)}${text(row.endTime, TIME) ? ` ${text(row.endTime, TIME).slice(0, 5)}` : ''}`,
    complexes.find(complex => complex.housingComplexId === row.housingComplexId)?.housingComplexName ?? (row.housingComplexId ? '연결이 끊긴 단지' : '공고 전체'),
    text(row.supplyRank) || '전체 순위', row.state === 'CONFIRMED' ? '' : `조건부 · ${text(row.condition)} · 알림 제외`,
  ].filter(Boolean).join(' · ')
  return <section className="admin-detail-section"><header className="admin-inline"><h2>접수 일정</h2>{!value.summary.deleted && !editing ? <button ref={opener} onClick={() => startEditing()}>{value.schedules.length ? '직접 입력한 일정 수정' : '직접 입력'}</button> : null}</header>
    {!editing ? <>
      {value.schedules.length ? <>
        <ul className={styles.entered} aria-label="직접 입력한 접수 일정">{value.schedules.map((row, index) => <li key={index}>{scheduleLine(row)}</li>)}</ul>
        <p className={styles.hint}>사용자 화면의 접수 상태와 접수 알림은 위 직접 입력한 일정을 씁니다. 조건부 일정은 접수 알림에서 제외됩니다.</p>
      </> : <>
        <p className={styles.period}><span className={styles.periodName}>접수 기간</span> {period || '접수 기간이 비어 있습니다'}</p>
        <p className={!period || unpublished || !confirmed ? 'admin-warning' : styles.hint}>{!period ? '접수 상태를 보일 수 없고 접수 알림도 보내지 않습니다. \'PDF로 보정\'을 적용하거나 기본정보에서 접수 시작일·종료일을 채워 주세요.'
          : unpublished ? `아직 공개하지 않은 공고라 접수 알림은 보내지 않습니다. ${confirmed ? '공개하면 이 접수 기간으로 알립니다.' : '공개하고 공급정보를 확정하면 이 접수 기간으로 알립니다.'}`
          : confirmed ? '사용자 화면의 접수 상태와 접수 알림은 공고의 이 접수 기간을 씁니다. 단지·순위마다 기간이 다를 때만 직접 입력하세요.'
          : '사용자 화면의 접수 상태는 이 기간을 씁니다. 공급정보 확정 전이라 접수 알림은 보내지 않습니다. \'PDF로 보정\'을 적용해 공급정보를 확정하면 이 기간으로 알립니다.'}</p>
      </>}
      <section className={styles.collected} aria-labelledby="collected-schedules-title"><header className="admin-inline"><h3 id="collected-schedules-title">공고문·수집 일정 {groups.length}개</h3>
        {drafts.length > 0 && !value.summary.deleted && <button onClick={() => startEditing(drafts)}>이 일정으로 채워 입력</button>}</header>
        {eventsError ? <p role="alert">{eventsError}</p> : events === null ? <p role="status">불러오는 중…</p> : !events.length ? <p>수집되거나 PDF로 저장된 일정이 없습니다.</p>
          : <ul>{groups.map(group => <li key={group.key}>
            <strong>{label(group.first)}</strong>
            <span>{String(group.first.data.name ?? '')}</span>
            <span className={styles.range}>{when(group.first.data.startAt)}{group.first.data.endAt && group.first.data.endAt !== group.first.data.startAt ? ` ~ ${when(group.first.data.endAt)}` : ''}</span>
            <span className={styles.complexes} title={group.complexes.join(', ')}>{group.complexes.length > 1 ? `단지 ${group.complexes.length}곳` : group.complexes[0] ?? '공고 전체'}</span>
          </li>)}</ul>}
      </section>
    </> :
      <form ref={form} className={styles.form} onSubmit={event => {
        event.preventDefault()
        const formData = new FormData(event.currentTarget)
        const shared = formValues(formData, evidenceFields, {})
        const schedules = rows.map((row, index) => {
          const values = formValues(formData, rowFields.map(field => ({ ...field, name: `${index}.${field.name}` })), {})[String(index)]
          const complexId = formData.get(`${index}.housingComplexId`)
          return {
            ...row,
            ...(values && typeof values === 'object' && !Array.isArray(values) ? values : {}),
            ...shared,
            housingComplexId: complexId ? Number(complexId) : null,
          }
        })
        setBusy(true);setError('')
        void requestManagementApi(`/api/admin/announcements/${id}/application-schedules?version=${value.data.version}`,'PUT',{schedules})
          .then(() => getManagementDetail('announcements',id)).then(next => {onSaved(next);setEditing(false)})
          .catch(cause => setError(cause instanceof Error ? cause.message : '일정을 저장하지 못했습니다.')).finally(() => setBusy(false))
      }}>
        {prefilled > 0 && <p role="status" className={styles.hint}>공고문·수집 일정에서 접수 일정 {prefilled}개를 채웠습니다. 단지·기간을 확인하고 저장하세요.</p>}
        <fieldset className={styles.evidence} disabled={busy}><legend>근거 · 모든 일정에 적용</legend>
          <label>근거 URL<input name="sourceUrl" type="url" required value={evidence.sourceUrl} onChange={event => setEvidence(current => ({...current, sourceUrl: event.target.value}))} /></label>
          <label>공고문 페이지 (선택)<input name="sourcePage" type="number" min={1} value={evidence.sourcePage} onChange={event => setEvidence(current => ({...current, sourcePage: event.target.value}))} /></label>
          {differentPages && <p className={styles.hint}>일정마다 다른 페이지가 저장돼 있습니다. 저장하면 모두 이 페이지로 바뀝니다.</p>}
        </fieldset>
        <div className={styles.paste}>
          <label>공고문 일정 붙여넣기<textarea rows={2} value={pasted} placeholder="2026.10.27(화) 10:00 ~ 10.30(금) 17:00 (줄마다 일정 하나)" onChange={event => { setPasted(event.target.value); setPasteNotice('') }} /></label>
          <button type="button" disabled={busy || !pasted.trim()} onClick={fillFromText}>날짜 채우기</button>
          {pasteNotice && <p role="status" className={styles.hint}>{pasteNotice}</p>}
        </div>
        {rows.map((row,index) => <fieldset className={styles.row} disabled={busy} key={index}><legend>접수 일정 {index+1}</legend>
          <div className={styles.dates}>
            <label>시작일<input name={`${index}.startDate`} type="date" required value={text(row.startDate, DATE)} onChange={event => update(index, 'startDate', event.target.value)} /></label>
            <label>시작 시각<input name={`${index}.startTime`} type="time" value={text(row.startTime, TIME)} onChange={event => update(index, 'startTime', event.target.value)} /></label>
            <span className={styles.tilde} aria-hidden="true">~</span>
            <label>종료일<input name={`${index}.endDate`} type="date" required value={text(row.endDate, DATE)} onChange={event => update(index, 'endDate', event.target.value)} /></label>
            <label>종료 시각<input name={`${index}.endTime`} type="time" value={text(row.endTime, TIME)} onChange={event => update(index, 'endTime', event.target.value)} /></label>
            <label>일정 상태<select name={`${index}.state`} required value={text(row.state) || 'CONFIRMED'} onChange={event => update(index, 'state', event.target.value)}>
              <option value="CONFIRMED">확정</option><option value="CONDITIONAL">조건부</option></select></label>
            <button type="button" className="admin-danger" disabled={rows.length === 1} onClick={() => setRows(current => current.filter((_,i) => i !== index))}>일정 제거</button>
          </div>
          <details className={styles.more} open={Boolean(row.housingComplexId || text(row.supplyRank) || text(row.condition)) || undefined}><summary>단지·순위·조건</summary>
            <div className={styles.moreFields}>
              <label>적용 단지<select name={`${index}.housingComplexId`} value={row.housingComplexId ? String(row.housingComplexId) : ''} onChange={event => update(index, 'housingComplexId', event.target.value)}><option value="">공고 전체</option>
                {/* 목록에 없는 단지를 '공고 전체'로 바꿔 저장하지 않게 지금 값을 그대로 둔다. */}
                {Boolean(row.housingComplexId) && !complexes.some(r => r.housingComplexId === row.housingComplexId) && <option value={String(row.housingComplexId)}>연결이 끊긴 단지</option>}
                {complexes.map(r => <option key={r.housingComplexId} value={r.housingComplexId ?? ''}>{r.housingComplexName}</option>)}</select></label>
              <label>공급 순위<input name={`${index}.supplyRank`} value={text(row.supplyRank)} onChange={event => update(index, 'supplyRank', event.target.value)} /></label>
              <label>접수 조건<input name={`${index}.condition`} value={text(row.condition)} onChange={event => update(index, 'condition', event.target.value)} /></label>
            </div>
          </details></fieldset>)}
        {error ? <p role="alert">{error}</p> : null}<div className="admin-inline"><button disabled={busy || rows.length >= 100} type="button" onClick={() => setRows(current => [...current,{...current[0],housingComplexId:null,supplyRank:null,condition:null}])}>일정 추가</button>
          <button disabled={busy} className="admin-primary">{busy ? '저장 중…' : '접수 일정 저장'}</button><button disabled={busy} type="button" onClick={() => setEditing(false)}>취소</button></div></form>}
  </section>
}
