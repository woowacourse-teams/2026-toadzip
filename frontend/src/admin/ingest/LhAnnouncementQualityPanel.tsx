import { useEffect, useRef, useState } from 'react'
import {
  getLhAnnouncementQuality,
  type DataPipelineExecution,
  type LhAnnouncementQuality,
} from './api'

export function LhAnnouncementQualityPanel({ collectionExecution }: {
  collectionExecution: DataPipelineExecution
}) {
  const [quality, setQuality] = useState<LhAnnouncementQuality | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const reloadVersion = useRef(0)

  useEffect(() => {
    void reload()
    return () => { reloadVersion.current += 1 }
  }, [collectionExecution.executionId, collectionExecution.status])

  async function reload() {
    const version = ++reloadVersion.current
    setLoading(true)
    try {
      const nextQuality = await getLhAnnouncementQuality()
      if (version !== reloadVersion.current) return
      setQuality(nextQuality)
      setError(null)
    } catch (cause) {
      if (version !== reloadVersion.current) return
      setError(cause instanceof Error ? cause.message : 'LH 데이터 품질을 조회하지 못했습니다.')
    } finally {
      if (version === reloadVersion.current) setLoading(false)
    }
  }

  return (
    <section className="data-pipeline-group" aria-labelledby="lh-quality-title">
      <div className="data-pipeline-group-heading">
        <div>
          <h3 id="lh-quality-title">LH 공고 데이터 정확성</h3>
          <p>수집 요청의 성공과 제품 정보의 충족 상태를 따로 확인합니다. 제품 지표는 현재 삭제되지 않은 LH 공고 기준입니다.</p>
        </div>
        <button type="button" onClick={() => void reload()} disabled={loading}>다시 조회</button>
      </div>
      {loading && quality === null ? <p>품질 지표를 불러오는 중입니다.</p> : null}
      {error ? <p role="alert" className="data-pipeline-error">{error}</p> : null}
      {quality ? (
        <div className="lh-quality-content">
          <section className="lh-quality-metric-group" aria-labelledby="lh-collection-metrics">
            <h4 id="lh-collection-metrics">수집 상태</h4>
            <div className="lh-quality-metrics lh-quality-metrics-pair">
              <div><h5>최근 LH 상세 수집</h5><p>{collectionRate(collectionExecution, 'COLLECT_LH_ANNOUNCEMENT_DETAILS')}</p>
                <small>원천 선택 충돌 {selectionFailures(collectionExecution, 'COLLECT_LH_ANNOUNCEMENT_DETAILS')}건</small></div>
              <div><h5>상세 원천 확보</h5><p>{coverage(quality.detailCollection.collectedRequests, quality.detailCollection.totalRequests)}</p>
                <small>가장 최근 실제 수집 {time(quality.detailCollection.latestCollectedAt)}</small></div>
            </div>
          </section>
          <section className="lh-quality-metric-group" aria-labelledby="lh-product-metrics">
            <h4 id="lh-product-metrics">제품 정보</h4>
            <div className="lh-quality-metrics">
              <div><h5>단지 연결</h5><p>{coverage(quality.connection.complexLinked, quality.connection.total)}</p></div>
              <div><h5>주택형 연결</h5><p>{coverage(quality.connection.housingTypeLinked, quality.connection.total)}</p></div>
              <div><h5>숫자 금액 확보</h5><p>{coverage(quality.amounts.fulfilled, quality.amounts.total)}</p></div>
              <div><h5>일정 검토</h5><p>{coverage(quality.schedules.reviewed, quality.schedules.total)}</p>
                <small>확인한 접수 일정 {quality.schedules.withApplicationSchedule}건</small></div>
            </div>
          </section>
          <p className="ingest-meta">원천 확보는 최신 LH 공고목록의 수집 대상 공고가 현재 조회 조건에 맞는 성공 원천을 가졌는지입니다. 과거 성공도 포함하며 이번 실행의 성공률이나 현재 값의 최신성을 뜻하지 않습니다. 가장 최근 실제 수집 시각은 대상 중 최댓값입니다. 금액 확보는 공급행에 보증금·월세 숫자 쌍이 하나 이상 있는 경우입니다.</p>
          <section className="lh-quality-summary">
            <h4>연결되지 않은 공급행 사유</h4>
            {Object.keys(quality.connection.unlinkedReasons).length === 0 ? <p>현재 미연결 공급행이 없습니다.</p> : (
              <ul>{Object.entries(quality.connection.unlinkedReasons).map(([reason, count]) => (
                <li key={reason}>{reason}: {count}행</li>
              ))}</ul>
            )}
          </section>
          <details className="lh-quality-candidates">
            <summary><span>미수집 LH 임대 공고 조사 후보 {quality.unlinkedLhLeaseCatalogCount}건</span><span>목록 보기</span></summary>
            <p className="ingest-meta">최신 LH 공고목록의 수집 대상 중 상세 원천이 현재 조회 조건으로 아직 수집되지 않은 공고입니다. 수집에 실패했거나 아직 수집 전인지 확인합니다.</p>
            <div className="lh-quality-candidate-scroll" tabIndex={0} aria-label="미수집 LH 공고 후보 목록">
              <ul>{quality.unlinkedLhCandidates.map((candidate) => (
                <li key={candidate.sourceKey}>
                  <strong>공고 번호 {candidate.panId}</strong>
                  <span>원천 식별자 {candidate.sourceKey}</span>
                  <time dateTime={candidate.changedAt}>변경 {time(candidate.changedAt)}</time>
                </li>
              ))}</ul>
            </div>
            {quality.unlinkedLhLeaseCatalogCount > quality.unlinkedLhCandidates.length ? (
              <p className="ingest-meta">최근 변경 50건만 표시합니다.</p>
            ) : null}
          </details>
        </div>
      ) : null}
    </section>
  )
}

function coverage(fulfilled: number, total: number): string {
  if (total === 0) return '대상 없음'
  return `${fulfilled}/${total} (${Math.round(fulfilled / total * 100)}%)`
}

function collectionRate(execution: DataPipelineExecution, step: string): string {
  const reports = [...(execution.completedStepResults ?? []), ...execution.partiallyFailedSteps]
  const matched = reports.find((item) => item.step === step)?.report
  if (typeof matched !== 'object' || matched === null || !('successfulRequestCount' in matched)
    || !('failedRequestCount' in matched)) return '이번 실행의 요청별 결과 없음'
  const successful = matched.successfulRequestCount
  const failed = matched.failedRequestCount
  if (typeof successful !== 'number' || typeof failed !== 'number') return '이번 실행의 요청별 결과 없음'
  const attemptedFailures = failed - selectionFailures(execution, step)
  if (attemptedFailures < 0) return '이번 실행의 요청별 결과 없음'
  if (successful + attemptedFailures === 0) return '실제 요청 없음'
  return coverage(successful, successful + attemptedFailures)
}

function selectionFailures(execution: DataPipelineExecution, step: string): number {
  const reports = [...(execution.completedStepResults ?? []), ...execution.partiallyFailedSteps]
  const report = reports.find((item) => item.step === step)?.report
  if (typeof report !== 'object' || report === null || !('selectionFailedRequestCount' in report)) return 0
  const count = report.selectionFailedRequestCount
  return typeof count === 'number' && Number.isSafeInteger(count) && count >= 0 ? count : 0
}

function time(value: string | null): string {
  return value ? new Date(value).toLocaleString('ko-KR') : '기록 없음'
}
