import { captureProductEvent, createAnalyticsId } from '../../analytics/productAnalytics'
import { useDocumentPreviewTelemetry } from './documentAnalytics'
import { lazy, Suspense, useCallback, useEffect, useId, useLayoutEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { Button } from '../../design-system/components/Button.tsx'
import { ExpandPanel } from '../../design-system/components/ExpandPanel.tsx'
import { Icon } from '../../design-system/components/Icon.tsx'
import { IconButton } from '../../design-system/components/IconButton.tsx'
import { attachmentErrorMessage, hasAttachmentUrl, loadAnnouncementAttachment } from '../../housing/announcementAttachments.ts'
import { DetailCloseButton } from '../detail/DetailPrimitives.tsx'
import { PdfPreviewBoundary } from './PdfPreviewBoundary.tsx'
import styles from './AnnouncementAttachments.module.css'
import type { PdfFocus } from './PdfDocumentPreview.tsx'
import { closeDialog, showDialog } from '../../design-system/exitMotion.ts'

export interface HousingAnnouncementDetailAttachment {
  readonly attachmentId: string
  readonly fileName: string | null
  readonly fileTypeLabel: string
  readonly fileUrl: string | null
}

const HwpDocumentPreview = lazy(() => import('./HwpDocumentPreview.tsx'))
const PdfDocumentPreview = lazy(loadPdfDocumentPreview)

function loadPdfDocumentPreview() {
  return import('./PdfDocumentPreview.tsx')
}

interface AttachmentsProps {
  readonly announcementId: string
  readonly attachments: readonly HousingAnnouncementDetailAttachment[]
}

export function AttachmentList({ announcementId, attachments }: AttachmentsProps) {
  const [expanded, setExpanded] = useState(false)
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const selected = attachments.find((attachment) => attachment.attachmentId === selectedId)
  const titleId = useId()
  const listId = useId()
  if (attachments.length === 0) return null
  return (
    <section className={styles.accordion} aria-labelledby={titleId}>
      <h3 id={titleId}>
        <button type="button" aria-expanded={expanded} aria-controls={listId} onClick={() => setExpanded(!expanded)}>
          <span>첨부파일 <small>{attachments.length}개</small></span>
          <span className={styles.chevron} data-expanded={expanded} aria-hidden="true"><Icon name="down" size={20} /></span>
        </button>
      </h3>
      <ExpandPanel id={listId} open={expanded}>
        {attachmentGroups(attachments).map(({ label, files }) => <div key={label} className={styles.fileGroup}>
          <h4>{label}</h4>
          <ul aria-label={label}>
            {files.map((attachment) => <li key={attachment.attachmentId}>
              <button type="button" className={styles.file} aria-label={`${attachment.fileName ?? '첨부파일'} 보기`}
                disabled={!hasAttachmentUrl(attachment)} onClick={() => setSelectedId(attachment.attachmentId)}>
                <span className={styles.format}>{fileFormat(attachment.fileName)}</span>
                <span>{attachment.fileName?.replace(EXTENSION, '') ?? '이름 없는 파일'}</span>
              </button>
              <DownloadButton announcementId={announcementId} attachment={attachment} iconOnly />
            </li>)}
          </ul>
        </div>)}
      </ExpandPanel>
      {selected && <AttachmentDialog key={selected.attachmentId} announcementId={announcementId}
        attachments={[selected]} initialSelectionMethod="manual" onClose={() => setSelectedId(null)} />}
    </section>
  )
}

const EXTENSION = /\.([a-z0-9]+)$/i

/** 'PDF', 'HWPX'. 확장자가 없으면 '파일' */
function fileFormat(name: string | null) {
  return EXTENSION.exec(name?.trim() ?? '')?.[1]?.toUpperCase() ?? '파일'
}

/** 종류마다 한 번만 제목을 적는다. 꼭 읽어야 하는 공고문을 먼저 두고, 나머지는 받은 순서를 지킨다. */
function attachmentGroups(attachments: readonly HousingAnnouncementDetailAttachment[]) {
  const labels = [...new Set(attachments.map(({ fileTypeLabel }) => fileTypeLabel))]
    .sort((left, right) => Number(right.includes('공고문')) - Number(left.includes('공고문')))
  return labels.map((label) => ({ label, files: attachments.filter(({ fileTypeLabel }) => fileTypeLabel === label) }))
}

export function AttachmentDialog({ announcementId, attachments, onClose, initialSelectionMethod = 'automatic', initialAttachmentId, focus = null }: AttachmentsProps & {
  readonly onClose: () => void
  readonly initialSelectionMethod?: 'automatic' | 'manual'
  /** 처음 열 첨부. 없으면 하나일 때만 바로 연다. */
  readonly initialAttachmentId?: string
  /** PDF를 열 때 이동할 쪽과 찾을 낱말 */
  readonly focus?: PdfFocus | null
}) {
  const [dialogId] = useState(createAnalyticsId)
  const [initialSelection] = useState(() => initialAttachmentId ?? (attachments.length === 1 ? attachments[0]?.attachmentId : undefined))
  const [selectedId, setSelectedId] = useState(initialSelection)
  const selected = attachments.find((attachment) => attachment.attachmentId === selectedId)
  const dialogRef = useRef<HTMLDialogElement>(null)
  const titleId = useId()

  useLayoutEffect(() => {
    const trigger = document.activeElement
    const dialog = dialogRef.current
    showDialog(dialog)
    if (initialSelection) captureProductEvent('document_attachment_selected', {
      announcement_id: announcementId, attachment_id: initialSelection,
      selection_method: initialSelectionMethod, document_dialog_id: dialogId,
    }, { dedupeKey: `attachment-selection:${dialogId}` })
    return () => {
      closeDialog(dialog)
      if (trigger instanceof HTMLElement && trigger.isConnected) trigger.focus({ preventScroll: true })
    }
  }, [announcementId, initialSelection, initialSelectionMethod, dialogId])

  return createPortal(
    <dialog ref={dialogRef} className={`${styles.dialog} ph-no-capture`} aria-labelledby={titleId}
      onCancel={(event) => { event.preventDefault(); onClose() }}
      onKeyDown={(event) => event.stopPropagation()}
      onClick={(event) => {
        if (event.target !== event.currentTarget) return
        const rect = event.currentTarget.getBoundingClientRect()
        if (event.clientX < rect.left || event.clientX > rect.right || event.clientY < rect.top || event.clientY > rect.bottom) onClose()
      }}>
      <header className={styles.header}>
        <div><h2 id={titleId}>첨부파일</h2><p>{selected?.fileName ?? '확인할 파일을 선택해 주세요.'}</p></div>
        <DetailCloseButton label="첨부파일 닫기" onClose={onClose} />
      </header>
      {selected ? <SelectedAttachment
        key={JSON.stringify([announcementId, selected.attachmentId, selected.fileUrl, selected.fileName])}
        announcementId={announcementId} attachment={selected} focus={selected.attachmentId === initialSelection ? focus : null}
        onBack={attachments.length > 1 ? () => {
          setSelectedId(undefined)
          dialogRef.current?.querySelector<HTMLButtonElement>('header button')?.focus()
        } : undefined}
      /> : <ul className={styles.choices} aria-label="확인할 첨부파일">
        {attachments.map((attachment) => <li key={attachment.attachmentId}>
          <button type="button" disabled={!hasAttachmentUrl(attachment)} onClick={() => {
            captureProductEvent('document_attachment_selected', { announcement_id: announcementId, attachment_id: attachment.attachmentId, selection_method: 'manual', document_dialog_id: dialogId })
            setSelectedId(attachment.attachmentId)
            dialogRef.current?.querySelector<HTMLButtonElement>('header button')?.focus()
          }}>
            <span className={styles.fileIcon} aria-hidden="true">▤</span>
            <span><small>{attachment.fileTypeLabel}</small><strong>{attachment.fileName ?? '이름 없는 파일'}</strong>
              {!hasAttachmentUrl(attachment) && <small>파일을 사용할 수 없어요.</small>}</span>
            <span aria-hidden="true">›</span>
          </button>
        </li>)}
      </ul>}
    </dialog>, document.body,
  )
}

// This selection owns the original Blob; changing files drops it with the preview.
function SelectedAttachment({ announcementId, attachment, onBack, focus }: {
  readonly announcementId: string
  readonly attachment: HousingAnnouncementDetailAttachment
  readonly onBack?: () => void
  readonly focus: PdfFocus | null
}) {
  const [documentOpenId] = useState(createAnalyticsId)
  const [originalBlob, setOriginalBlob] = useState<Blob | null>(null)
  return <>
    <div className={styles.toolbar}>
      {onBack && <Button onClick={onBack}>파일 목록</Button>}
      <span>{attachment.fileTypeLabel}</span>
      <DownloadButton announcementId={announcementId} attachment={attachment} originalBlob={originalBlob} />
    </div>
    <AttachmentPreview announcementId={announcementId} attachment={attachment} onLoad={setOriginalBlob} documentOpenId={documentOpenId} focus={focus} />
  </>
}

type PreviewState = { readonly type: 'loading' } | { readonly type: 'ready'; readonly url: string }
  | { readonly type: 'error'; readonly message: string }

function AttachmentPreview({ announcementId, attachment, onLoad, documentOpenId, focus }: {
  readonly focus: PdfFocus | null
  readonly documentOpenId: string
  readonly onLoad: (blob: Blob) => void
  readonly announcementId: string
  readonly attachment: HousingAnnouncementDetailAttachment
}) {
  const [state, setState] = useState<PreviewState>({ type: 'loading' })
  const [attempt, setAttempt] = useState(0)
  const [shown, setShown] = useState(false)
  const show = useCallback(() => setShown(true), [])
  const telemetry = useDocumentPreviewTelemetry(announcementId, attachment.attachmentId, documentOpenId, attempt)
  const extension = attachment.fileName?.trim().match(EXTENSION)?.[1]?.toLowerCase()
  const hwp = extension === 'hwp' || extension === 'hwpx'
  const unsupported = extension !== undefined && extension !== 'pdf' && !hwp
  const available = hasAttachmentUrl(attachment)

  useEffect(() => {
    telemetry.requested()
    if (unsupported || !available) { telemetry.failed(unsupported ? 'unsupported' : 'unavailable'); return }
    const controller = new AbortController()
    let url: string | undefined
    // Warm code while the original downloads; native imports share in-flight work.
    // Core initializes pdfjsLib before the web viewer reads it. Keep web import
    // failures out of React.lazy's cache and let usePdfViewer handle them on mount.
    if (!hwp) void loadPdfDocumentPreview()
      .then(() => import('pdfjs-dist/legacy/web/pdf_viewer.mjs')).catch(() => {})
    loadAnnouncementAttachment(announcementId, attachment.attachmentId, hwp, controller.signal)
      .then((blob) => {
        if (controller.signal.aborted) return
        onLoad(blob)
        url = URL.createObjectURL(blob)
        setState({ type: 'ready', url })
      }).catch((error: unknown) => {
        if (!controller.signal.aborted) {
          telemetry.failed('request_failed')
          setState({ type: 'error', message: attachmentErrorMessage(error) })
        }
      })
    return () => {
      controller.abort()
      if (url) URL.revokeObjectURL(url)
    }
  }, [announcementId, attachment.attachmentId, available, attempt, unsupported, hwp, onLoad, telemetry])

  function retry() {
    telemetry.action('retry')
    setState({ type: 'loading' })
    setShown(false)
    setAttempt((current) => current + 1)
  }

  if (!hasAttachmentUrl(attachment)) return <p className={styles.message}>파일을 사용할 수 없어요. 공고 원문에서 확인해 주세요.</p>
  if (unsupported) return <p className={styles.message}>이 파일은 미리보기를 지원하지 않아요. 다운로드해서 확인해 주세요.</p>
  if (state.type === 'error') return <div className={styles.message}>
    <p role="alert">{state.message}</p>
    <button type="button" onClick={retry}>다시 시도</button>
  </div>
  // 파일, 뷰어, 첫 쪽을 차례로 기다리는 동안 안내는 하나로 두고, 볼 수 있게 되면 한 번에 바꾼다.
  return <div className={styles.preview}>
    {!shown && <p role="status" className={`${styles.message} ${styles.cover}`}>{hwp ? '한글 문서를 불러오는 중…' : 'PDF를 불러오는 중…'}</p>}
    {state.type === 'ready' && <div className={styles.viewer} inert={!shown}>
    {hwp ? <p className={styles.viewerHint}>원본과 글꼴·페이지 나눔이 다를 수 있어요. 정확한 서식은 다운로드해서 확인해 주세요.</p> : <p className={styles.viewerHint}>미리보기가 표시되지 않으면 <a href={state.url} target="_blank" rel="noreferrer">PDF 새 창에서 보기</a>를 이용해 주세요.</p>}
    <PdfPreviewBoundary key={state.url} onFailure={() => { telemetry.failed('viewer_failed'); show() }} label={hwp ? '한글' : 'PDF'}>
      <Suspense fallback={null}>
        {hwp ? <HwpDocumentPreview onShown={show} telemetry={telemetry} onRetry={retry} url={state.url} name={attachment.fileName ?? '첨부파일'} />
          : <PdfDocumentPreview onShown={show} telemetry={telemetry} url={state.url} name={attachment.fileName ?? '첨부파일'} focus={focus} />}
      </Suspense>
    </PdfPreviewBoundary>
    </div>}
  </div>
}

function DownloadButton({ announcementId, attachment, originalBlob, iconOnly = false }: {
  readonly iconOnly?: boolean
  readonly originalBlob?: Blob | null
  readonly announcementId: string
  readonly attachment: HousingAnnouncementDetailAttachment
}) {
  const [pending, setPending] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const requestRef = useRef<AbortController | null>(null)
  const mounted = useRef(false)
  useEffect(() => {
    mounted.current = true
    // User-started downloads outlive this button; the API still enforces its timeout.
    return () => { mounted.current = false }
  }, [])

  async function download() {
    if (requestRef.current) return
    const downloadId = createAnalyticsId()
    const properties = { announcement_id: announcementId, attachment_id: attachment.attachmentId, document_download_id: downloadId }
    captureProductEvent('document_download_requested', properties)
    const controller = new AbortController()
    requestRef.current = controller
    setPending(true)
    setError(null)
    try {
      const blob = originalBlob ?? await loadAnnouncementAttachment(announcementId, attachment.attachmentId, true, controller.signal)
      if (controller.signal.aborted) return
      saveAttachmentBlob(blob, attachment.fileName ?? '첨부파일')
      captureProductEvent('document_download_handed_off', properties)
    } catch (error: unknown) {
      captureProductEvent('document_download_failed', { ...properties, failure_reason: 'request_failed' })
      if (mounted.current) setError(attachmentErrorMessage(error))
    } finally {
      requestRef.current = null
      if (mounted.current) setPending(false)
    }
  }

  return <div className={iconOnly ? styles.iconDownloadAction : styles.downloadAction}>
    {iconOnly ? <IconButton size="lg" disabled={pending || !hasAttachmentUrl(attachment)}
      label={`${attachment.fileName ?? '첨부파일'} 다운로드`} title={pending ? '다운로드 준비 중…' : '다운로드'}
      aria-busy={pending} onClick={() => void download()}>
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">
        <path d="M12 3v12m-5-5 5 5 5-5M4 15v5h16v-5" />
      </svg>
    </IconButton> : <Button disabled={pending || !hasAttachmentUrl(attachment)}
      aria-label={`${attachment.fileName ?? '첨부파일'} 다운로드`} onClick={() => void download()}>
      {pending ? '준비 중…' : '다운로드'}
    </Button>}
    {error && <small role="alert">{error}</small>}
  </div>
}

function saveAttachmentBlob(blob: Blob, name: string) {
  // A dedicated URL keeps preview cleanup from invalidating the browser's download.
  const url = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = name
  try {
    document.body.append(anchor)
    anchor.click()
  } catch (error) {
    URL.revokeObjectURL(url)
    throw error
  } finally {
    anchor.remove()
  }
  // Anchor downloads have no completion event. Allow the browser to start reading;
  // revocation does not cancel reads already started (File API §8.4).
  setTimeout(() => URL.revokeObjectURL(url), 60_000)
}
