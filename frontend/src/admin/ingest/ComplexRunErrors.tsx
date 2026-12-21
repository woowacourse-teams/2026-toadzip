import { useEffect, useId, useState } from 'react'
import { getFailureReviews, type FailureReview, type FailureReviewPageData } from './failureReviewApi'
import { collectionCause, failureTarget } from './failurePresentation'
import styles from './ComplexIngest.module.css'
import { ComplexIconButton } from './ComplexIconButton'
import { ComplexStageHelp } from './ComplexStageHelp'
import { IconButton } from '../../design-system/components/IconButton'
import { AdminIcon } from '../shared/AdminIcon'

// 단지 실행의 실패 중 지금 조회할 수 있는 것은 외부 수집 실패뿐이다.
export function ComplexRunErrors({ executionId }: { executionId: string }) {
  const [page, setPage] = useState(0)
  const [keyword, setKeyword] = useState('')
  const [attempt, setAttempt] = useState(0)
  const searchId = useId()
  const [loaded, setLoaded] = useState<{ query: string; data: FailureReviewPageData } | null>(null)
  const [error, setError] = useState<{ query: string; message: string } | null>(null)
  const query = JSON.stringify([executionId, page, keyword, attempt])
  const data = loaded?.query === query ? loaded.data : null
  const message = error?.query === query ? error.message : null
  const busy = !data && !message
  useEffect(() => {
    const controller = new AbortController()
    async function load() {
      const result = await getFailureReviews('complex', 'collection', 'ALL', page, controller.signal, { executionId, keyword })
      if (!controller.signal.aborted) setLoaded({ query, data: result })
    }
    void load().catch(cause => {
      if (!controller.signal.aborted) setError({ query, message: cause instanceof Error ? cause.message : '오류를 조회하지 못했습니다.' })
    })
    return () => controller.abort()
  }, [executionId, page, keyword, query])

  return <section className={styles.errors} aria-label="이번 실행의 오류">
    <header className={styles.errorHeading}><div className={styles.helpLabel}><h3>결과 오류</h3>
      <ComplexStageHelp stage="결과 오류 조회">선택한 실행에서 마지막으로 발생한 오류의 현재 기록입니다. 실행 완료가 개별 오류의 해결을 뜻하지는 않습니다.</ComplexStageHelp>
    </div>{data && <span className={styles.errorCount} role="status" aria-label={`수집 오류 검색 결과 ${data.totalElements.toLocaleString('ko-KR')}건`}>{data.totalElements.toLocaleString('ko-KR')}건</span>}</header>
    <div className={styles.errorTools}>
      <form role="search" aria-label="오류 대상 검색" className={styles.searchForm} onSubmit={event => { event.preventDefault(); setPage(0); setKeyword(String(new FormData(event.currentTarget).get('keyword') ?? '').trim()) }}>
        <label htmlFor={searchId}>대상 검색</label><div className={styles.searchField}>
          <input id={searchId} className={styles.searchInput} type="search" name="keyword" maxLength={200} placeholder="이름 또는 원천 식별자 검색" />
          <IconButton data-design-system type="submit" label="검색" title="검색" className={styles.searchButton}>
            <AdminIcon name="search" />
          </IconButton>
        </div>
      </form>
      <button type="button" disabled={busy} onClick={() => setAttempt(value => value + 1)}>다시 조회</button>
    </div>
    {busy && <p role="status">오류를 조회하고 있습니다…</p>}
    {message && <p role="alert" className="form-error">오류 조회 실패: {message}</p>}
    {data && <>
      {!data.totalElements && <p>이 실행에 기록된 수집 오류가 없습니다.</p>}
      <ul className={styles.errorList}>{data.items.map(row => <ErrorItem key={`${row.category}-${row.id}`} row={row} />)}</ul>
      {data.totalPages > 1 && <nav className={styles.errorTools} aria-label="오류 페이지">
        <ComplexIconButton icon="previous" label="이전" disabled={page === 0} onClick={() => setPage(value => value - 1)} />
        <span>{page + 1} / {data.totalPages} 페이지</span>
        <ComplexIconButton icon="next" label="다음" disabled={!data.hasNext} onClick={() => setPage(value => value + 1)} />
      </nav>}
    </>}
  </section>
}

function ErrorItem({ row }: { row: FailureReview }) {
  const target = failureTarget(row)
  const cause = collectionCause(row)
  return <li><div className={styles.resultHeading}><strong>{target.title}</strong>
    <span>{row.status === 'RESOLVED' ? '해결됨' : row.status === 'SKIPPED' ? '건너뜀' : '미해결'}</span></div>
    <small>{[target.source, target.context].filter(Boolean).join(' · ')}</small>
    <p><strong>{cause.title}</strong></p><p>{row.detail}</p>
    <p className={styles.muted}>다음 행동: {row.status === 'RESOLVED' ? '해결된 기록입니다. 재발 여부는 이후 실행에서 확인하세요.' : cause.action}</p>
  </li>
}
