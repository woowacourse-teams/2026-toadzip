import { useEffect, useState } from 'react'
import { Button } from '../../design-system/components/Button'
import type { JsonWorkspace } from '../announcement-json/api'
import type { readExtraction } from './extraction'
import type { ExtractionState, SavedExtraction } from './extractionApi'
import type { AnnouncementCheck } from './matching'
import { PdfFilePicker } from './PdfFilePicker'
import styles from './PdfCorrection.module.css'

type SourceProps = {
  attachments: NonNullable<JsonWorkspace['detail']['attachments']>
  attachmentId: string
  onAttachment: (id: string) => void
  localPdf: boolean
  onLocalFile: (file: File | undefined) => void
  pdf: { url: string; name: string } | null
  pdfError: string
}
type Props = {
  announcementName: string
  pdf: { url: string; name: string } | null
  extraction: ExtractionState
  onExtract: () => void
  /** 진행 중인 추출을 끝낸다. 워커가 작업을 가져가지 않을 때 기다림을 멈추는 데 쓴다. */
  onCancel: () => void
  parsed: ReturnType<typeof readExtraction>
  checks: AnnouncementCheck[]
  saved: SavedExtraction | null
  /** 저장한 결과가 지금 고른 PDF와 같은 파일에서 나왔는지 */
  samePdf: boolean | null
  onLoadSaved: () => void
}

/** 준비 단계 PDF 패널 머리. 첨부 PDF 드롭다운과 내 PC 고르기를 PDF 바로 위에 둔다. */
export function PdfSource({ attachments, attachmentId, onAttachment, localPdf, onLocalFile, pdf, pdfError }: SourceProps) {
  return <div className={styles.sourceFile}>
    {localPdf && pdf ? <div className={styles.localSource}><strong title={pdf.name}>내 PC · {pdf.name}</strong>
      {attachments.length > 0 && <button type="button" onClick={() => onAttachment(attachmentId)}>첨부 PDF로 돌아가기</button>}
    </div>
      : attachments.length ? <PdfFilePicker files={attachments} value={attachmentId} onChange={onAttachment} />
      : <strong>연결된 PDF가 없습니다</strong>}
    <div className={styles.sourceActions}>
      <label className={styles.downloadButton}>내 PC에서 PDF 고르기<input type="file" accept="application/pdf,.pdf" className={styles.srOnly} onChange={event => {
        const file = event.target.files?.[0]; event.target.value = ''
        onLocalFile(file)
      }} /></label>
    </div>
    {pdfError && <p role="alert" className={styles.error}>{pdfError}</p>}
  </div>
}

/** PDF 보정 준비 단계의 오른쪽 패널. 왼쪽 PDF를 보며 제목 확인 → 추출 순서로 진행한다. */
export function RequestPreparation({ announcementName, pdf, extraction, onExtract, onCancel, parsed, checks, saved, samePdf, onLoadSaved }: Props) {
  const previous = saved && pdf && extraction.status !== 'running' && extraction.status !== 'done'
    ? <SavedResult saved={saved} samePdf={samePdf} onLoad={onLoadSaved} /> : null
  return <div className={styles.preparation}>
    <section aria-labelledby="pdf-title-check" className={styles.prepareStep}>
      <h2 id="pdf-title-check">1. 제목 확인</h2>
      <p className={styles.announcementName}>{announcementName}</p>
      <p className={styles.hint}>PDF 첫 쪽의 공고명과 비교하세요.</p>
    </section>
    <section aria-labelledby="pdf-extract-step" className={styles.prepareStep}>
      <h2 id="pdf-extract-step">2. {extraction.status === 'done' ? '추출 결과' : '값 추출'}</h2>
      {previous}
      <ExtractionStatus extraction={extraction} hasPdf={Boolean(pdf)} parsed={parsed} checks={checks} onExtract={onExtract} onCancel={onCancel} samePdf={samePdf} />
    </section>
  </div>
}

/** 검토 단계와 같은 자리의 하단 버튼 줄. 추출이 끝나야 검토 버튼을 누를 수 있다. */
/** 하단 상태는 오른쪽 추출 상태(status)와 같은 기준으로 적는다. 추출 중이나 실패 뒤에 '추출 전'이라고 하지 않는다. */
export function PreparationFooter({ ready, resuming = false, needsRepair = false, status, onReview }: { ready: boolean; resuming?: boolean; needsRepair?: boolean; status: ExtractionState['status']; onReview: () => void }) {
  const [title, detail] = resuming ? ['검토하던 내용이 있습니다', '고친 값을 그대로 이어서 검토합니다.']
    : ready ? ['추출을 마쳤습니다', '다음 화면에서 기존 값과 비교하고 반영할 값을 고릅니다.']
    : needsRepair ? ['추출 결과를 수정해야 합니다', '오류를 확인한 뒤 다시 추출하세요.']
    : status === 'running' ? ['추출 중입니다', '보통 1~3분 걸립니다. 끝나면 검토할 수 있습니다.']
    : status === 'failed' ? ['추출하지 못했습니다', '오류를 확인한 뒤 다시 추출하세요.']
    : ['추출 전입니다', '검토 후 적용해야 공고가 변경됩니다.']
  return <footer className={styles.footer}>
    <div><strong>{title}</strong><span>{detail}</span></div>
    <Button data-design-system disabled={!ready} onClick={onReview}>추출 결과 검토하기</Button>
  </footer>
}

function ExtractionStatus({ extraction, hasPdf, parsed, checks, onExtract, onCancel, samePdf }: { extraction: ExtractionState; hasPdf: boolean; parsed: ReturnType<typeof readExtraction>; checks: AnnouncementCheck[]; onExtract: () => void; onCancel: () => void; samePdf: boolean | null }) {
  const retry = <div className={styles.extractionStart}>
    <p className={styles.hint}>다시 추출하면 비용이 발생합니다.</p>
    <Button data-design-system className={styles.secondaryButton} onClick={onExtract}>다시 추출</Button>
  </div>
  if (extraction.status === 'idle') return hasPdf
    ? <div className={styles.extractionStart}><p className={styles.hint}>{samePdf ? '새로 추출하면 비용이 발생합니다. 약 1~3분 소요' : '약 1~3분 소요 · 추출 비용 발생'}</p><Button data-design-system className={samePdf ? styles.secondaryButton : undefined} onClick={onExtract}>PDF에서 값 추출</Button></div>
    : <p role="status" className={styles.hint}>PDF를 고르면 추출할 수 있습니다.</p>
  if (extraction.status === 'running') return <>
    <Elapsed startedAt={extraction.startedAt} />
    {extraction.notice && <p role="status" className={styles.hint}>{extraction.notice}</p>}
    {extraction.jobId !== undefined && <Button data-design-system className={styles.secondaryButton} onClick={onCancel}>추출 취소</Button>}
  </>
  if (extraction.status === 'failed') return <div role="alert" className={styles.error}><p>{extraction.message}</p>{retry}</div>
  if (!parsed.ok) return <div role="alert" className={styles.error}><p>{parsed.error}</p>{retry}</div>
  const { result } = extraction
  const mismatched = checks.some(check => check.matches === false)
  const identity = checks.map(check => check.matches === null ? `${check.label} 확인 불가` : check.matches ? `${check.label} 일치` : `${check.label} 다름(PDF ${check.pdf})`).join(' · ')
  const tokens = [['입력', result.usage.promptTokens], ['출력', result.usage.outputTokens], ['생각', result.usage.thinkingTokens]]
    .filter(([, value]) => value !== null).map(([label, value]) => `${label} ${(value as number).toLocaleString('ko-KR')}`).join(' · ')
  return <div className={styles.extractionResult}>
    <p role={mismatched ? 'alert' : 'status'} className={mismatched ? styles.error : styles.notice}>{mismatched ? `현재 공고와 다른 PDF일 수 있습니다 · ${identity}`
      : `주택형 ${parsed.value.sheet.housingTypes.length}개 · 대상별 칸 ${parsed.value.sheet.cells.length}개 · 일정 ${parsed.value.schedules.length}개 · 미확인 ${parsed.value.unresolved.length}개 · ${identity}`}</p>
    {!parsed.value.sheet.housingTypes.length && <p role="alert" className={styles.warningNote}>주택형을 읽지 못했습니다. 추출 결과 검토하기에서 단지와 주택형을 직접 추가할 수 있습니다.</p>}
    {extraction.saved && <p className={styles.hint}>{savedAt(extraction.saved.createdAt)}에 {extraction.saved.fileName}에서 추출해 저장한 결과를 불러왔습니다.</p>}
    <p className={styles.hint}>전체 {result.totalPages}쪽 중 {result.pages.join(', ')}쪽을 읽었습니다.{tokens && ` 토큰 ${tokens}`}</p>
    {result.warnings.length > 0 && <section aria-labelledby="pdf-extraction-warnings"><h4 id="pdf-extraction-warnings">확인할 점 {result.warnings.length}개</h4><ul>{result.warnings.map(warning => <li key={warning}>{warning}</li>)}</ul></section>}
    {retry}
  </div>
}

/** 저장한 이전 결과. 같은 PDF면 다시 추출하지 않고 불러오도록 먼저 권한다. */
function SavedResult({ saved, samePdf, onLoad }: { saved: SavedExtraction; samePdf: boolean | null; onLoad: () => void }) {
  return <section aria-labelledby="pdf-saved-result" className={styles.savedResult}>
    <h3 id="pdf-saved-result">이전 결과</h3>
    <p className={styles.hint}>{savedAt(saved.createdAt)} · {saved.fileName}</p>
    <p className={styles.hint}>{samePdf === null ? '파일 일치 여부 미확인' : samePdf ? '지금 PDF와 같은 파일입니다. 추가 비용 없이 불러올 수 있습니다.' : '지금 고른 PDF와 다른 파일에서 추출했습니다.'}</p>
    <Button data-design-system className={samePdf ? undefined : styles.secondaryButton} onClick={onLoad}>이전 결과 불러오기</Button>
  </section>
}

function savedAt(value: string) {
  return new Date(value).toLocaleString('ko-KR', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' })
}

function Elapsed({ startedAt }: { startedAt: number }) {
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => { const timer = window.setInterval(() => setNow(Date.now()), 1000); return () => window.clearInterval(timer) }, [])
  const seconds = Math.max(0, Math.floor((now - startedAt) / 1000))
  return <div className={styles.extractionProgress}>
    <p role="status">PDF에서 값을 추출하는 중… {seconds}초 · 보통 1~3분 걸립니다.</p>
    <div role="progressbar" aria-label="추출 진행" className={styles.loadingBar}><span /></div>
  </div>
}
