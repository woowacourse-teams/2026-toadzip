import { ListFilters } from '../shared/ListFilters'
import { Link, useSearchParams } from 'react-router'
import { useEffect, useRef, useState } from 'react'
import { collectionCause, failureTarget } from './failurePresentation'
import { failureCategories, type FailureCategory } from './api'
import { isSourceCategory } from './sourceApi'
import {
  getFailureReview, getFailureReviews, retryLhRefinement, type FailureDomain, type FailureReview,
  type FailureReviewPageData, type FailureReviewStatus, type RetryMode,
} from './failureReviewApi'
import { ListPagination } from '../management/ListPagination'
import { StoredDataTable } from '../shared/StoredDataTable'
import styles from './IngestFailurePanel.module.css'
import { failureReturnUrl } from './failureNavigation'
import { NewWindowMark } from '../shared/AdminIcon'

type Props = {
  domain?: FailureDomain; initialCategory?: FailureCategory; executionId: string | null; refreshToken?: number
  runError?: string
  /** 조건을 걸지 않은 미해결 목록의 전체 건수를 알린다. 조건을 걸었거나 아직 모르면 null이다. */
  onPendingCount?: (count: number | null) => void
}

export function IngestFailurePanel({ domain: selectedDomain, initialCategory, executionId, refreshToken = 0,
  runError = '', onPendingCount }: Props) {
  const domain = selectedDomain ?? (initialCategory === 'refinement' ? 'announcement' : 'complex')
  const [params, setParams] = useSearchParams()
  const allowed: (FailureCategory | 'all')[] = domain === 'complex' ? ['all','collection'] : ['all','collection','refinement']
  const rawCategory = params.get('category') ?? initialCategory ?? 'all'
  const category = allowed.includes(rawCategory as FailureCategory | 'all') ? rawCategory as FailureCategory | 'all' : 'all'
  const rawStatus = params.get('status') ?? 'PENDING'
  const status = ['PENDING','RESOLVED','ALL'].includes(rawStatus) ? rawStatus as FailureReviewStatus : 'PENDING'
  const pageText = params.get('page') ?? '0'
  const page = Number(pageText)
  const keyword = params.get('keyword') ?? ''
  const validQuery = allowed.includes(rawCategory as FailureCategory | 'all') && rawStatus === status
    && /^(0|[1-9][0-9]*)$/.test(pageText) && Number.isSafeInteger(page) && page <= 2_147_483_647
    && keyword.length <= 200
  const filterKey = JSON.stringify([domain, category, status, keyword, executionId])
  const [revision, setRevision] = useState(0)
  const query = `${filterKey}/${page}/${revision}/${refreshToken}`
  const [loaded, setLoaded] = useState<{ query: string; filters: string; data: FailureReviewPageData } | null>(null)
  const [failure, setFailure] = useState<{ query: string; message: string } | null>(null)
  const matching = loaded?.filters === filterKey && failure?.query !== query ? loaded.data : null
  const error = failure?.query === query ? failure.message : ''
  const pending = validQuery && !error && loaded?.query !== query
  const dialog = useRef<HTMLDialogElement>(null)
  const selectionKey = params.get('failure') ?? ''
  const [selectionCategory, selectionIdText] = selectionKey.split(':')
  const selectionId = Number(selectionIdText)
  const validSelection = allowed.includes(selectionCategory as FailureCategory)
    && /^[1-9][0-9]*$/.test(selectionIdText ?? '') && Number.isSafeInteger(selectionId)
    && selectionKey === `${selectionCategory}:${selectionIdText}`
  const detailQuery = `${selectionKey}/${revision}/${refreshToken}`
  const [detail, setDetail] = useState<{key: string; query: string; row: FailureReview; checkedAt: string} | null>(null)
  const [detailFailure, setDetailFailure] = useState<{query: string; message: string} | null>(null)
  const selected = detail?.key === selectionKey ? detail.row : null
  const detailError = detailFailure?.query === detailQuery ? detailFailure.message : ''
  const detailPending = validSelection && !detailError && detail?.query !== detailQuery
  const [retrying, setRetrying] = useState<{ key: string; mode: RetryMode } | null>(null)
  const [retryResult, setRetryResult] = useState<{ key: string; error: boolean; message: string } | null>(null)
  const lhTarget = selected && lhPanId(selected)
  const retryDisabled = !!retrying || detailPending || !!detailError
  const resultHeading = useRef<HTMLHeadingElement>(null)
  const showResult = useRef(params.get('result') === '1')
  const returnParams = new URLSearchParams(params)
  returnParams.set('domain', domain)
  returnParams.set('result', '1')
  const returnTo = `/admin/failures?${returnParams}`
  const follow = (path: string, row?: FailureReview) => {
    if (!row) return failureReturnUrl(path, returnTo)
    const next = new URLSearchParams(returnParams)
    next.set('failure', `${row.category}:${row.id}`)
    return failureReturnUrl(path, `/admin/failures?${next}`)
  }
  const pendingCount = matching && category === 'all' && status === 'PENDING' && !keyword && !executionId
    ? matching.totalElements : null
  useEffect(() => { onPendingCount?.(pendingCount) }, [onPendingCount, pendingCount])

  useEffect(() => {
    if (!validQuery) return
    const controller = new AbortController()
    void getFailureReviews(domain, category, status, page, controller.signal, {keyword, executionId}).then(data => {
      if (!controller.signal.aborted) { setLoaded({query,filters:filterKey,data}); setFailure(null) }
    }).catch(cause => {
      if (!controller.signal.aborted) setFailure({query,message:cause instanceof Error ? cause.message : '오류 목록을 불러오지 못했습니다.'})
    })
    return () => controller.abort()
  }, [domain, category, status, page, validQuery, query, filterKey, keyword, executionId])

  useEffect(() => {
    if (!validSelection) { if (dialog.current?.open) dialog.current.close(); return }
    if (!dialog.current?.open) dialog.current?.showModal()
    const controller = new AbortController()
    void getFailureReview(selectionCategory as FailureCategory, selectionId, controller.signal).then(row => {
      if (!controller.signal.aborted) {
        setDetail({key: selectionKey, query: detailQuery, row, checkedAt: new Date().toISOString()})
        setDetailFailure(null)
      }
    }).catch(cause => {
      if (!controller.signal.aborted) setDetailFailure({query: detailQuery,
        message: cause instanceof Error ? cause.message : '오류의 최신 상태를 확인하지 못했습니다.'})
    })
    return () => controller.abort()
  }, [selectionKey, selectionCategory, selectionId, validSelection, detailQuery])

  useEffect(() => {
    if (detail?.query === detailQuery && showResult.current) {
      resultHeading.current?.focus()
      resultHeading.current?.scrollIntoView?.({block: 'start'})
      showResult.current = false
    }
  }, [detail, detailQuery])

  async function retry(mode: RetryMode) {
    if (retrying || !selected || detailPending || detailError) return
    setRetrying({ key: selectionKey, mode })
    setRetryResult(null)
    try {
      const row = await retryLhRefinement(selected.id, mode)
      const checkedAt = new Date().toISOString()
      setDetail(current => current?.key === selectionKey ? { ...current, row, checkedAt } : current)
      const resolved = row.status === 'RESOLVED'
      setRetryResult({ key: selectionKey, error: !resolved,
        message: resolved ? '정제를 마치고 오류를 해결했습니다.' : '다시 정제했지만 실패했습니다. 세부 원인을 확인하세요.' })
    } catch (cause) {
      setRetryResult({ key: selectionKey, error: true,
        message: cause instanceof Error ? cause.message : '처리 결과를 확인할 수 없습니다. 다시 확인해 주세요.' })
    } finally {
      setRetrying(null)
      setRevision(value => value + 1)
    }
  }
  function processed() {
    setRetryResult(null)
    showResult.current = true
    setRevision(value => value + 1)
  }
  function closeSelection() {
    if (!params.has('failure')) return
    setParams(current => { current.delete('failure'); current.delete('result'); return current }, {replace: true})
  }
  function openSelection(row: FailureReview) {
    const key = `${row.category}:${row.id}`
    setRetryResult(null)
    setDetail({key, query: '', row, checkedAt: ''})
    setParams(current => { current.set('failure', key); current.set('domain', domain); return current })
  }

  function filter(key: string, value: string) {
    setParams(current => {
      if (value) current.set(key, value)
      else current.delete(key)
      current.delete('page')
      current.delete('failure')
      current.delete('result')
      return current
    })
  }
  function move(destination: number) {
    setParams(current => { current.set('page',String(destination)); return current })
  }
  const label = domain === 'complex' ? '단지' : '공고'
  return <section className={styles.panel} aria-label={`${label} 오류 목록`}>
    <ListFilters key={`${domain}:${keyword}`} keyword={keyword} searchLabel="이름·원천 식별자"
      initiallyExpanded={category !== 'all'}
      onSearch={value => filter('keyword', value)}
      primary={<label>처리 상태<select value={status} onChange={event => filter('status', event.target.value)}>
        <option value="PENDING">미해결</option><option value="RESOLVED">해결됨</option><option value="ALL">전체 이력</option>
      </select></label>}
      more={<label>문제 단계<select value={category} onChange={event => filter('category', event.target.value)}>
        {allowed.map(value => <option key={value} value={value}>{value === 'all' ? '전체 단계' : failureCategories[value].label}</option>)}
      </select></label>}
      applied={[
        ...(keyword ? [{ key: 'keyword', label: keyword }] : []),
        ...(category !== 'all' ? [{ key: 'category', label: failureCategories[category].label }] : []),
        ...(status !== 'PENDING' ? [{ key: 'status', label: status === 'RESOLVED' ? '해결됨' : '전체 이력' }] : []),
        ...(executionId ? [{ key: 'executionId', label: '선택한 실행' }] : []),
      ]}
      onRemove={key => filter(key, '')} onReset={() => setParams({ domain })} />
    {executionId && <details className={styles.executionFilter}><summary>실행 정보</summary>{executionId}</details>}
    {!validQuery ? <div role="alert" className="admin-alert"><p>조회 조건이 올바르지 않습니다.</p><button type="button" onClick={() => setParams({domain})}>조회 조건 초기화</button></div> : null}
    {error ? <div role="alert" className="admin-alert"><p>{error}</p><button type="button" onClick={() => setRevision(value => value + 1)}>다시 조회</button></div> : null}
    <div className={styles.results} aria-busy={pending}>
      <div className={styles.summary}>
        <span>{matching ? `총 ${matching.totalElements.toLocaleString()}건 · 최근 발생순` : pending ? '조회 중' : ''}
          {matching && executionId ? ' · 실행 필터 적용' : ''}</span>
        <button type="button" disabled={pending} onClick={() => setRevision(value => value + 1)}>새로고침</button>
      </div>
      {pending ? <p role="status" className={styles.loading}>오류 목록을 불러오는 중입니다.</p> : null}
      <div className={styles.scroll} tabIndex={0} role="region" aria-label="실패 목록 가로 스크롤">
        {matching && matching.items.length === 0 ? <div className={styles.empty}><h3>{matching.totalElements === 0 ? '해당 상태의 오류가 없습니다.' : '이 페이지에 오류가 없습니다.'}</h3>
          <p>{status === 'PENDING' ? '해결됨 또는 전체 이력에서 이전 처리 기록을 확인할 수 있습니다.' : '문제 단계나 처리 상태를 바꿔 확인해 주세요.'}</p>
          {matching.totalElements > 0 ? <button type="button" onClick={() => move(0)}>첫 페이지로</button> : null}</div> : null}
        {matching && matching.items.length > 0 ? <table className={styles.table}>
          <caption className="sr-only">{label} 오류 목록 · {matching.page + 1}페이지</caption>
          <colgroup><col className={styles.targetColumn}/><col style={{width:184}}/><col/><col style={{width:152}}/><col style={{width:120}}/><col className={styles.actionColumn}/></colgroup>
          <thead><tr><th scope="col">대상</th><th scope="col">원인</th><th scope="col">세부 원인</th><th scope="col">발생 시각</th><th scope="col">상태</th><th scope="col">확인·처리</th></tr></thead>
          <tbody>{listRows(matching.items).map(({row, same, target, continued, continues, showContext}) => {
            const title = reviewTarget(row).title
            // 목록은 무엇이 왜 실패했는지와 행을 가르는 값만 보여 준다. 근거·서비스 데이터·처리 기록은 확인·처리 창에서 본다.
            return <tr key={`${row.category}-${row.id}`} data-continues={continues || undefined}>
              <th scope="row" title={title}>{continued ? <span className="sr-only">{target.name}</span>
                : row.product ? <Link to={follow(`/admin/${row.product.resourceType}/${row.product.id}`, row)}>{target.name}</Link> : <span>{target.name}</span>}
                {showContext ? <small>{target.context}</small> : null}</th>
              <td>{reasonLabel(row)}</td>
              <td><span className={styles.detail} title={row.detail}>{reviewDetail(row)}</span>
                {same > 0 ? <small>같은 내용 외 {same}건</small> : null}</td>
              <td>{formatListTime(row.occurredAt)}</td>
              <td><span className={`admin-status ${styles.status}`} data-status={row.status}>{statusLabel(row.status)}</span></td>
              <td><button type="button" className="admin-text-button" aria-label={`확인·처리: ${title}`} onClick={() => openSelection(row)}>확인·처리</button></td>
            </tr>
          })}</tbody>
        </table> : null}
      </div>
      <ListPagination label="실패 목록 페이지" page={matching?.page ?? page} totalPages={matching?.totalPages ?? 0} onMove={move} disabled={pending || Boolean(error) || !validQuery}/>
    </div>
    {selectionKey && !validSelection && <p role="alert">오류 상세 주소가 올바르지 않습니다. <button type="button" onClick={closeSelection}>선택 해제</button></p>}
    <dialog ref={dialog} className={styles.dialog} aria-labelledby="failure-detail-title" onClose={closeSelection}>
      <header><h2 id="failure-detail-title">문제 확인·처리</h2><button type="button" data-admin-navigation onClick={() => dialog.current?.close()}>닫기</button></header>
      {detailPending && <p className={styles.detailNotice} role="status">오류와 서비스 데이터의 최신 상태를 확인하는 중입니다.</p>}
      {detailError && <div className={styles.detailNotice} role="alert"><p>{detailError}</p><p>{retryResult?.key === selectionKey && !retryResult.error
        ? '재정제 응답을 표시하고 있습니다. 이후 상태는 다시 조회해 주세요.'
        : '이전 표시값을 최신 처리 결과로 판단하지 마세요.'}</p><button type="button" onClick={processed}>상세 다시 조회</button></div>}
      {selected ? <div className={styles.dialogBody}>
        <div className={styles.dialogSummary}><h3>{reviewTarget(selected).title}</h3>
          <p><span className={`admin-status ${styles.status}`} data-status={selected.status}>{statusLabel(selected.status)}</span> {failureCategories[selected.category].label} · <strong>{reasonLabel(selected)}</strong></p>
          {lhTarget && <small>LH 공고 {lhTarget} · {selected.occurrenceCount}회 발생</small>}
          <p className={styles.hint}>{reviewDetail(selected)} {!lhTarget && nextAction(selected)}</p></div>
        <div className={styles.workflow} aria-label="처리 방법">
          {selected.product ? <Link className="admin-tonal" to={follow(`/admin/${selected.product.resourceType}/${selected.product.id}`)}>{label} 확인·수정</Link> : null}
          {selected.category === 'collection' && <Link className="admin-tonal" to={follow(`/admin/ingest/${domain === 'complex' ? 'complexes#complex' : 'announcements#announcement'}-pipelines`)}>API 키 입력·원천 수집</Link>}
          {lhTarget ? <>
            <Link to={follow(sourceLocation(selected))}>목록 원천</Link>
            <Link to={follow(sourceLocation(selected, 'detail'))}>상세 원천</Link>
          </> : hasSourcePage(selected) && <Link to={follow(sourceLocation(selected))}>원천 데이터</Link>}
        </div>
        {lhTarget && selected.status === 'PENDING' &&
          <div className={styles.workflow} aria-label="이 공고 다시 처리">
            <button type="button" className="admin-tonal" disabled={retryDisabled}
              onClick={() => void retry('REFINE')}>저장 원천으로 다시 정제</button>
            <button type="button" disabled={retryDisabled}
              onClick={() => void retry('RECOLLECT')}>상세 다시 수집·정제</button>
          </div>}
        {retrying?.key === selectionKey && <p role="status">
          {retrying.mode === 'RECOLLECT' ? 'LH 상세를 다시 수집하고 정제하고 있습니다.' : '저장 원천으로 정제하고 있습니다.'}
        </p>}
        {retryResult?.key === selectionKey && <p role={retryResult.error ? 'alert' : 'status'}>{retryResult.message}</p>}
        {runError ? <p role="alert">{runError}</p> : null}
        <div className={styles.dialogResult}>
          <h4 id="failure-result-title" ref={resultHeading} tabIndex={-1}>오류 기록 <strong>{statusLabel(selected.status)}</strong>{selected.lastResolvedAt ? ` · ${formatTime(selected.lastResolvedAt)}` : ''}
            {!detailPending && !detailError && detail?.checkedAt ? <small> · 조회 {formatTime(detail.checkedAt)}</small> : null}</h4>
          <button type="button" disabled={detailPending || !!retrying} onClick={processed}>다시 확인</button>
          {selected.product?.publicDetailAvailable && <Link to={`/?announcementId=${selected.product.id}`} target="_blank" rel="noreferrer">사용자 상세<NewWindowMark /></Link>}
        </div>
        <details className={styles.raw}><summary>서비스 데이터·실패 기록 원문</summary><ProductSummary row={selected}/><ProductDetails row={selected}/><StoredDataTable data={selected.raw} label="실패 기록 원문"/></details>
      </div> : null}
    </dialog>
  </section>
}

function ProductSummary({row}: {row:FailureReview}) {
  if (!row.product) return <><strong>{row.productLinkStatus === 'NOT_FOUND' ? '등록 데이터 없음' : '대상 연결 확인 필요'}</strong>
    <small>{row.productLinkStatus === 'NOT_FOUND' ? '이 원천 식별자에 연결된 서비스 데이터가 없습니다.' : '오류 기록만으로 현재 등록·노출 상태를 확정할 수 없습니다.'}</small></>
  const product=row.product
  return <><strong>{product.deleted ? '휴지통에 있는 데이터' : '등록 데이터 있음'}</strong>
    <small>{product.publicListEligible ? '기본 목록 조회 조건 충족' : product.listExclusionReasons.map(reason => exclusionLabels[reason] ?? reason).join(' · ')}</small>
    <small>{`공급행 ${product.supplyRowCount ?? 0}개 · 연결 단지 ${product.linkedComplexCount ?? 0}개`}</small></>
}

function ProductDetails({row}: {row:FailureReview}) {
  const product=row.product
  if (!product) return null
  return <div className={styles.facts}>
    <p>사용자 상세: {product.publicDetailAvailable ? '조회 가능' : '조회 불가'}</p>
    {product.supplyRowCount === 0 ? <p>공급정보가 없어 단지·주택형 비교를 제공할 수 없습니다.</p> : null}
    <p>검토된 접수 일정 {product.applicationScheduleCount ?? 0}개 · 첨부파일 {product.attachmentCount ?? 0}개</p>
    {product.applicationScheduleReviewed ? product.applicationScheduleCount === 0 ? <p>검토된 접수 일정이 없습니다. 공고문 확인이 필요합니다.</p> : null
      : product.applicationStartDate && product.applicationEndDate ? <p>기존 접수 기간: {product.applicationStartDate} ~ {product.applicationEndDate}</p> : <p>기존 접수 기간이 없습니다.</p>}
  </div>
}

const exclusionLabels: Record<string,string> = {
  ADMIN_DELETED:'휴지통 보관으로 목록 제외',
  NOT_LISTABLE_PUBLICATION_TYPE:'공고 종류상 기본 목록 제외', MISSING_PREVIOUS_ANNOUNCEMENT:'정정 공고의 이전 공고 연결 없음',
  HAS_SUCCESSOR:'후속 공고가 있어 기본 목록 제외',
  UNCONFIRMED:'미확정 공고라 사용자에게 숨김',
}
function statusLabel(status:string) { return status === 'RESOLVED' ? '해결됨' : status === 'SKIPPED' ? '건너뜀' : '미해결' }
function formatTime(value:string) {
  const date=new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString('ko-KR',{timeZone:'Asia/Seoul',hour12:false})
}
function formatListTime(value:string) {
  const date=new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString('ko-KR',{timeZone:'Asia/Seoul',hourCycle:'h23',
    year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit'})
}
function reasonLabel(row:FailureReview) {
  if (row.category === 'collection') return collectionCause(row).title
  const labels:Record<string,string> = {
    SOURCE_LOOKUP_FAILED:'정제할 원천을 읽지 못함', SOURCE_REFINEMENT_FAILED:'원천을 공고로 만들지 못함',
  }
  return labels[row.reason] ?? row.reason
}
function nextAction(row:FailureReview) {
  if (row.status === 'RESOLVED') return '해결된 기록입니다. 다시 발생하면 미해결로 표시됩니다.'
  if (row.status === 'SKIPPED') return '건너뛴 사유와 원천 요청 조건을 확인하세요.'
  if (row.category === 'collection') return collectionCause(row).action
  return '원인을 확인한 뒤 그 기관의 공고 수집을 다시 실행하세요. 다시 정제되면 해결로 바뀝니다.'
}
function lhPanId(row: FailureReview) {
  if (row.category !== 'refinement' || row.source !== 'LH_ANNOUNCEMENT' || row.reason !== 'SOURCE_REFINEMENT_FAILED') return null
  return typeof row.raw.panId === 'string' ? row.raw.panId.trim() : null
}

// 이전 오류는 예외 종류만 남아 있다. 원문은 실패 기록에서 그대로 확인한다.
function reviewDetail(row: FailureReview) {
  if (!lhPanId(row)) return row.detail
  const [message, cause] = row.detail.split(' 원인: ')
  if (message.startsWith('원천 정제를 완료하지 못했습니다.')) {
    if (cause === 'LhAnnouncementEnrichmentRejectedException') return 'LH 상세 값을 해석하지 못했습니다. 실패한 항목은 이전 기록에 없습니다.'
    if (cause?.includes('DataIntegrityViolationException')) return '공고 저장 중 데이터 오류가 발생했습니다. 세부 원인은 이전 기록에 없습니다.'
    return row.detail
  }
  return message
}

function sourceCategory(row:FailureReview) {
  return row.category === 'collection' ? row.source ?? 'MYHOME_COMPLEX'
    : row.source === 'LH_ANNOUNCEMENT' ? 'LH_ANNOUNCEMENT_CATALOG' : row.source ?? 'SH_ANNOUNCEMENT'
}
/** 원천 데이터 화면이 다루지 않는 출처(LH 공고 페이지 등)는 이을 곳이 없다. */
function hasSourcePage(row:FailureReview) {
  return isSourceCategory(sourceCategory(row))
}
function sourceLocation(row:FailureReview, view?: 'detail') {
  const category=sourceCategory(row)
  const keyword=row.category === 'refinement' && typeof row.raw.panId === 'string' ? row.raw.panId
    : typeof row.raw.sourceAnnouncementIdentifier === 'string' ? row.raw.sourceAnnouncementIdentifier : ''
  const params=new URLSearchParams({category:view === 'detail' ? 'LH_ANNOUNCEMENT_DETAIL' : category})
  if (keyword) params.set('keyword',keyword.slice(0,200))
  return `/admin/sources?${params}`
}
function reviewTarget(row:FailureReview) {
  if (row.category === 'collection') return failureTarget(row)
  return {title:row.target,context:null,source:null}
}
// 목록의 대상 칸에 쓸 값. 이름이 없는 대상은 원천 식별자를 이름처럼 내세우지 않고 보조 글자로 내린다.
function listTarget(row:FailureReview) {
  const stage = failureCategories[row.category].label
  if (row.category === 'collection') {
    const target = failureTarget(row)
    return {group:`collection:${target.title}`, name:target.title, context:[stage, target.context].filter(Boolean).join(' · ')}
  }
  return {
    group: row.product ? `${row.product.resourceType}:${row.product.id}` : `source:${row.identifier}:${row.name ?? ""}`,
    name: row.name ?? '이름 없음',
    context: [stage, row.name ? null : row.identifier].filter(Boolean).join(' · '),
  }
}
// 한 페이지 안에서 대상·원인·세부 원인이 모두 같은 기록은 한 줄로 합치고, 같은 대상이 이어지면 이름을 첫 줄에만 쓴다.
// 서버 페이지는 그대로 두고 받은 20건의 표시만 바꾸므로 건수·페이지 이동·필터에는 영향이 없다.
function listRows(items:FailureReview[]) {
  const merged = new Map<string, {row:FailureReview; same:number}>()
  for (const row of items) {
    const key = JSON.stringify([row.category, row.status, row.product?.id ?? null, row.identifier, row.target, row.reason, row.detail])
    const found = merged.get(key)
    if (found) found.same += 1
    else merged.set(key, {row, same:0})
  }
  const rows = [...merged.values()].map(item => ({...item, target:listTarget(item.row)}))
  return rows.map((item, index) => {
    const previous = rows[index - 1]?.target
    const continued = previous?.group === item.target.group
    return {...item, continued, continues: rows[index + 1]?.target.group === item.target.group,
      showContext: !continued || previous?.context !== item.target.context}
  })
}
