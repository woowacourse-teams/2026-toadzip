import { SupplyCorrectionHistory } from '../supply/SupplyCorrectionHistory'
import { PdfCorrectionHistory } from '../announcement-pdf/PdfCorrectionHistory'
import { Fragment, useEffect, useState } from 'react'
import { sourceCategories, isSourceCategory } from '../ingest/sourceApi'
import { getManagementHistory } from './api'
import type { ManagementChange, ManagementResource } from './managementContract'
import { labels } from './fields'
import { StoredDataTable } from '../shared/StoredDataTable'
import { storedFieldLabel } from '../shared/storedFieldLabels'
import { storedDataRows, storedDataValue } from '../shared/storedDataPresentation'
import { isRecord } from './managementContract'
/** folded면 제목을 접이식 요약으로 두고 닫아 둔다. 공고 상세처럼 이력을 평소에 보지 않는 화면에서 쓴다. */
export function ChangeHistory({ resource, id, version, folded = false }: {resource:ManagementResource;id:string;version:number;folded?:boolean}) {
  const [items, setItems] = useState<ManagementChange[]>([])
  const [page, setPage] = useState(0)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(true)
  const [attempt, setAttempt] = useState(0)
  const [expanded, setExpanded] = useState<number | null>(null)
  useEffect(() => {
    let active = true; setBusy(true); setError('')
    void getManagementHistory(resource,id,page).then(value => { if(active) setItems(value) }).catch(cause => {
      if(active) setError(cause instanceof Error ? cause.message : '이력을 불러오지 못했습니다.')
    }).finally(() => { if(active) setBusy(false) })
    return () => { active = false }
  },[resource,id,page,version,attempt])
  const body = <>{error ? <div role="alert" className="admin-alert"><p>{error}</p><button type="button" onClick={() => setAttempt(v => v+1)}>다시 불러오기</button></div> : null}
    {busy ? <p role="status">이력을 불러오는 중…</p> : !error && !items.length ? <p>아직 관리자 변경 이력이 없습니다.</p> : null}
    {!busy && !error && items.length > 0 && <div className="admin-table-scroll"><table className="admin-table admin-change-table"><caption className="sr-only">수정 이력 목록</caption>
      <thead><tr><th scope="col">작업</th><th scope="col">처리자</th><th scope="col">처리 시각</th><th scope="col"><span className="sr-only">상세</span></th></tr></thead>
      <tbody>{items.map(item => {
        const label = labels[item.action] ?? item.action, actor = actorLabel(item.actor), time = new Date(item.occurredAt).toLocaleString('ko-KR'), open = expanded === item.id
        return <Fragment key={item.id}><tr><th scope="row">{label}</th><td>{actor}</td><td>{time}</td>
          <td><button type="button" aria-expanded={open} aria-label={`${label} · ${actor} · ${time} ${open ? '닫기' : '상세 보기'}`} onClick={() => setExpanded(open ? null : item.id)}>{open ? '닫기' : '상세 보기'}</button></td></tr>
          {open && <tr className="admin-change-detail"><td colSpan={4}>
            {item.action === 'CONFIRM_FROM_PDF' ? <p>PDF와 지금 값이 같아 값은 바꾸지 않고 공고문으로 확인한 것으로 남겼습니다.</p> : item.action === 'CORRECT_SUPPLY' ? <SupplyCorrectionHistory before={readValue(item.beforeValue)} after={readValue(item.afterValue)} /> : ['CORRECT_FROM_PDF', 'UPDATE_FROM_JSON'].includes(item.action) ? <PdfCorrectionHistory before={readValue(item.beforeValue)} after={readValue(item.afterValue)} /> : <ChangedValues before={readValue(item.beforeValue)} after={readValue(item.afterValue)} />}
            {/* 공고 이력은 바뀐 값만 보여준다. 전체 값 나열은 변수명 위주라 판단에 쓰이지 않는다. */}
            {resource !== 'announcements' && <details className="admin-history-record"><summary>전체 기록 보기</summary><div className="admin-change-values"><div><StoredDataTable data={readValue(item.beforeValue)} label="변경 전" readable /></div><div><StoredDataTable data={readValue(item.afterValue)} label="변경 후" readable /></div></div></details>}
          </td></tr>}</Fragment>
      })}</tbody></table></div>}
    {/* 한 페이지에 20건씩 온다. 첫 페이지가 다 차지 않았으면 넘길 이력이 없어 페이지 이동을 두지 않는다. */}
    {(page > 0 || items.length >= 20) && <div className="admin-pagination"><button disabled={page === 0 || busy} onClick={() => setPage(v => v-1)}>이전 이력</button><span>{page+1} 페이지</span><button disabled={items.length < 20 || busy} onClick={() => setPage(v => v+1)}>다음 이력</button></div>}</>
  return folded ? <details className="admin-verification-review"><summary>수정 이력</summary>{body}</details> : <section><h2>수정 이력</h2>{body}</section>
}
/** 자동 공개 보정·서버 내부 호출·로그인 회원 ID로 남은 처리자를 사람이 읽는 말로 바꾼다. */
function actorLabel(actor: string): string {
  if (actor === 'pdf-publication-agent') return '자동 보정'
  if (actor === 'system') return '시스템'
  return /^\d+$/.test(actor) ? `관리자 (회원 ${actor})` : actor
}
function readValue(text:string): unknown { try { return JSON.parse(text) as unknown } catch { return text } }
/** 이전 이력의 한 곳짜리 `receptionPlace` 객체를 새 `receptionPlaces` 목록의 접수처 1로 읽어, 이전·새 이력을 같은 칸으로 비교한다. */
function withReceptionPlaces(value: unknown): unknown {
  if (!isRecord(value) || !('receptionPlace' in value) || 'receptionPlaces' in value) return value
  const { receptionPlace, ...rest } = value
  return { ...rest, receptionPlaces: isRecord(receptionPlace) ? [receptionPlace] : [] }
}
/** 단순 값 목록은 몇 번째 칸인지가 아니라 빠진 값과 더한 값으로 비교한다. 하나만 빠져도 뒤가 모두 바뀐 것처럼 밀리지 않게 한다. */
function withoutKeptItems(before: unknown, after: unknown): readonly [unknown, unknown] {
  if (Array.isArray(before) && Array.isArray(after)) {
    if ([...before, ...after].some(item => typeof item === 'object' && item !== null)) return [before, after]
    const added = [...after]
    const removed = before.filter(item => {
      const kept = added.indexOf(item)
      if (kept >= 0) added.splice(kept, 1)
      return kept < 0
    })
    return [[...removed, ...added.map(() => undefined)], [...removed.map(() => undefined), ...added]]
  }
  if (!isRecord(before) || !isRecord(after)) return [before, after]
  const shared = Object.keys(before).filter(key => key in after).map(key => [key, withoutKeptItems(before[key], after[key])] as const)
  return [{ ...before, ...Object.fromEntries(shared.map(([key, [item]]) => [key, item])) }, { ...after, ...Object.fromEntries(shared.map(([key, [, item]]) => [key, item])) }]
}
function ChangedValues({ before, after }: { before: unknown; after: unknown }) {
  const [earlier, later] = withoutKeptItems(withReceptionPlaces(before), withReceptionPlaces(after))
  const previous = new Map(storedDataRows(earlier).map(row => [row.path, row.value]))
  const next = new Map(storedDataRows(later).map(row => [row.path, row.value]))
  const paths = [...new Set([...previous.keys(), ...next.keys()])].filter(path => path !== 'version' && !path.startsWith('documentEvidence') && !path.startsWith('comparisonEvidence')
    && (previous.has(path) !== next.has(path) || JSON.stringify(previous.get(path)) !== JSON.stringify(next.get(path))))
  return <div className="admin-history-summary">
    {paths.length ? <div className="admin-table-scroll"><table className="admin-table"><caption>수정한 항목</caption><thead><tr><th scope="col">항목</th><th scope="col">변경 전</th><th scope="col">변경 후</th></tr></thead><tbody>{paths.map(path => <tr key={path}><th scope="row">{storedFieldLabel(path)}</th><td>{storedDataValue(path, previous.get(path))}</td><td>{storedDataValue(path, next.get(path))}</td></tr>)}</tbody></table></div> : <p>비교할 값의 차이가 없습니다. 전체 기록에서 내용을 확인하세요.</p>}
    {isRecord(after) && isRecord(after.documentEvidence) ? <StoredDataTable data={after.documentEvidence} label="확인한 PDF 근거" readable /> : null}
    {isRecord(after) && isRecord(after.comparisonEvidence) ? <ComparisonEvidence value={after.comparisonEvidence} /> : null}
  </div>
}

function ComparisonEvidence({ value }: { value: Record<string, unknown> }) {
  const sources = Array.isArray(value.sources) ? value.sources.filter(isRecord) : []
  return <section aria-label="확인한 DB 원천 근거"><h3>확인한 DB 원천 근거</h3>
    {typeof value.note === 'string' ? <p>{value.note}</p> : null}
    {typeof value.target === 'string' ? <p>확인 대상: {value.target === 'basic' ? '기본정보' : value.target.replace('type:', '주택형 #').replace('row:', '공급행 #').replace('target:', '공급대상 #')}</p> : null}
    {!sources.length ? <p>연결한 DB 원천 없이 공식 자료를 직접 확인해 수정했습니다.</p> : <ul>{sources.map((source, index) => {
      const rows = isRecord(source.data) ? [source.data] : Array.isArray(source.rows) ? source.rows.filter(isRecord) : []
      const category = typeof source.category === 'string' && isSourceCategory(source.category) ? sourceCategories[source.category] : 'DB 원천'
      return <li key={index}><strong>{category} · {rows.length && typeof rows[0].name === 'string' ? rows[0].name : '현재 원천 없음'}</strong>
        {rows.map((row, rowIndex) => <div key={rowIndex}>{typeof row.collectedAt === 'string' ? <p>수집 시각 {new Date(row.collectedAt).toLocaleString('ko-KR')}</p> : null}
          <details><summary>수정 당시 원천 값{rows.length > 1 ? ` · ${rowIndex + 1}` : ''}</summary><StoredDataTable data={row.raw} label={`수정 근거 원천 ${index + 1}-${rowIndex + 1}`} /></details></div>)}</li>
    })}</ul>}
  </section>
}
