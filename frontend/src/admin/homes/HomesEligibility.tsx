import { adminFetch } from '../auth/adminSessionActivity'
import { useCallback, useEffect, useMemo, useState } from 'react'
import { loadAnnouncementAttachment } from '../../housing/announcementAttachments'
import { EligibilityDraftPanel } from '../announcement-pdf/EligibilityDraftPanel'
import { readExtractedEligibility } from '../announcement-pdf/extractedEligibility'
import { extractAnnouncementPdf, loadLatestExtraction, preferredPdf, rememberedJob, resumeExtraction, type ExtractionOptions, type SavedExtraction } from '../announcement-pdf/extractionApi'
import { useExtractionRun } from '../announcement-pdf/extractionRun'
import type { ManagementDetailData } from '../management/managementContract'
import styles from './HomesPanel.module.css'

const message = (cause: unknown) => cause instanceof Error ? cause.message : '공고문을 읽지 못했습니다.'
const readAt = (value: string) => new Date(value).toLocaleString('ko-KR', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' })

/**
 * 매입임대 공고의 신청자격. 집과 금액은 주택목록에서 오므로 공고문에서는 신청자격만 쓴다. 공고문 추출은 호출마다 비용이 들어 관리자가 누를 때만 하고,
 * 저장한 추출이 있으면 그것을 쓴다.
 */
export function HomesEligibility({ id, detail, onOpenHomes }: { id: string; detail: ManagementDetailData; onOpenHomes: () => void }) {
  const file = preferredPdf(detail.attachments ?? [])
  const attachmentId = file ? String(file.attachmentId) : null, fileName = file?.fileName ?? ''
  const [saved, setSaved] = useState<SavedExtraction | null>(null)
  const [reading, setReading] = useState(false)
  const [job, setJob] = useState<number | null>(null)
  const [progress, setProgress] = useState<string | null>(null)
  const [error, setError] = useState('')
  const { start, cancel: cancelRun, stop } = useExtractionRun(id)

  /** 추출이 끝나면 서버가 저장한 결과를 받는다. */
  const read = useCallback((begin: (pdf: Blob, signal: AbortSignal, options: ExtractionOptions) => Promise<unknown>) => {
    if (!attachmentId) return
    setReading(true); setJob(null); setProgress(null); setError('')
    start(async (signal, options) => {
      await begin(await loadAnnouncementAttachment(id, attachmentId, false, signal, adminFetch), signal, { ...options, attachmentId })
      return loadLatestExtraction(id, signal)
    }, { notice: setProgress, job: setJob,
      done: latest => { setSaved(latest); setReading(false) },
      failed: cause => { if (cause !== null) setError(message(cause)); setReading(false) } })
  }, [id, attachmentId, start])

  /** 워커가 작업을 가져가지 않을 때 기다림을 멈춘다. */
  async function cancel(jobId: number) {
    try {
      const stopped = await cancelRun(jobId)
      if (stopped !== null) { setReading(false); setError(stopped) }
    } catch (cause) { setProgress(`취소하지 못했습니다. ${message(cause)}`) }
  }

  useEffect(() => {
    const controller = new AbortController()
    loadLatestExtraction(id, controller.signal).then(latest => { if (!controller.signal.aborted) setSaved(latest) },
      cause => { if (!controller.signal.aborted) setError(message(cause)) })
    const jobId = rememberedJob.get(id)
    if (jobId !== null) read((pdf, signal, options) => resumeExtraction(id, jobId, pdf, signal, options))
    return () => { controller.abort(); stop() }
  }, [id, read, stop])

  const extracted = useMemo(() => saved ? readExtractedEligibility(saved.extraction.json) : undefined, [saved])
  if (!detail.supplySheet.housingTypes.length) {
    return <section className={styles.panel} aria-label="신청자격"><h2>신청자격</h2>
      <p>주택목록을 저장하면 신청자격을 반영할 수 있습니다. <button type="button" data-admin-navigation onClick={onOpenHomes}>주택목록으로 이동</button></p></section>
  }
  const notice = <div className={styles.notice}>
    <div><strong>{saved?.fileName ?? (fileName || '첨부된 공고문 PDF가 없습니다')}</strong>
      {reading ? <small role="status">공고문을 읽는 중… {progress ?? '보통 1~3분 걸립니다.'}</small>
        : saved ? <small>{readAt(saved.createdAt)}에 읽음</small> : file ? <small>약 1~3분 소요 · 추출 비용 발생</small> : null}</div>
    {reading && job !== null ? <button type="button" onClick={() => void cancel(job)}>읽기 취소</button>
      : file && !detail.summary.deleted ? <button type="button" className="admin-tonal" disabled={reading} onClick={() => read((pdf, signal, options) => extractAnnouncementPdf(id, pdf, fileName, signal, options))}>
      {saved ? '공고문 다시 읽기' : '공고문 읽기'}</button> : null}
    {error ? <p role="alert" className="admin-alert">{error}</p> : null}
  </div>
  return <EligibilityDraftPanel announcementId={id} pdfSha256={saved?.pdfSha256 ?? null} extracted={extracted} extractedAt={saved?.createdAt}
    warnings={saved?.extraction.warnings} direct notice={notice} />
}
