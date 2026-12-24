import { lazy, Suspense, useEffect, useLayoutEffect, useMemo, useRef, useState, type DragEvent, type KeyboardEvent } from 'react'
import { Link, useParams, useSearchParams } from 'react-router'
import { Button } from '../../design-system/components/Button'
import { attachmentErrorMessage, loadAnnouncementAttachment } from '../../housing/announcementAttachments'
import type { PdfFocus } from '../../public-housing/documents/PdfDocumentPreview'
import { applyJsonUpdate, loadJsonWorkspace, previewJsonUpdate, type AppliedEligibility, type JsonPreview, type JsonUpdateInput, type JsonWorkspace } from '../announcement-json/api'
import { correctionReflected, documentReflected } from './applySummary'
import { areaConflicts, reviewChecks } from './reviewChecks'
import { DeliveryResult } from './DeliveryResult'
import { SessionNotice } from './SessionNotice'
import { ReviewSchedules } from './ReviewSchedules'
import { getMatchingHousingTypes } from '../ingest/supplyMatchingApi'
import { getManagementDetail, ManagementError } from '../management/api'
import { labels, rentals } from '../management/fields'
import { recruitmentTypeOfTitle, rentalTypeOfTitle } from './rentalTypeTitle'
import { useUnsavedChanges } from '../management/useUnsavedChanges'
import { baseSheetChanges, draftBaseSheet, draftVersion, loadCorrectionDraft, type CorrectionDraft } from './correctionDraftApi'
import { useCorrectionDraft, type DraftStatus } from './useCorrectionDraft'
import { amountsBeside, evidenceContext, evidenceFor, evidenceQuery, readExtraction, searchText, type Evidence, type Extraction } from './extraction'
import { cancelExtraction, extractAnnouncementPdf, loadLatestExtraction, pdfFileProblem, pdfSha256, OtherPdfJobError, preferredPdf, rememberedJob, resumeExtraction, type ExtractionOptions, type ExtractionState, type PdfExtraction, type SavedExtraction } from './extractionApi'
import { checkAnnouncement, type ComplexLabels, type HousingCandidates } from './matching'
import { applicableCells, assembleReview, fieldNeeds, pendingField, pendingJumpTarget, serverFieldError, serverFieldsError, removedType, rowPendingItems, cellMatches, complexLinkWarnings, createReview, pendingChanges, pendingItems, rebaseReview, savesNoSupply, receptionCells, removedHousingTypes, upgradeDraftReview, withResolutions, ReviewError, reviewSection, type Cell, type ReleaseChoice, type PendingChange, type Review, type ReviewFilter, type ReviewSection } from './review'
import { ReviewCells } from './ReviewCells'
import { SupplyChangeTable } from '../supply/SupplyCorrectionPreview'
import { linkedTypeField, orderField, parcelField, supplyDifferences } from '../supply/supplyDifferences'
import { AddedTypesSummary } from './AddedTypesSummary'
import { AreaConflictTable } from './AreaConflictTable'
import { missingSupply } from './typeSupply'
import { ReviewReception } from './ReviewReception'
import { ReviewSupply, SupplyStatus } from './ReviewSupply'
import { readExtractedEligibility } from './extractedEligibility'
import { EligibilityDraftPanel } from './EligibilityDraftPanel'
import { PdfSource, PreparationFooter, RequestPreparation } from './RequestPreparation'
import { PdfWorkbench } from './PdfWorkbench'
import { useReviewUndo } from './useReviewUndo'
import styles from './PdfCorrection.module.css'
import { lookupComplexes } from './complexLookup'
import type { ComplexResolutions } from '../supply/supplyCorrectionApi'
import { AdminIcon, NewWindowMark } from '../shared/AdminIcon'
import { useConfirm } from '../shared/ConfirmDialog'

const outdatedDraftNotice = '이전 방식의 임시저장이라 복원하지 않고 다시 시작합니다. 응답을 다시 검토하면 새로 임시저장합니다.'
const PdfDocumentPreview = lazy(() => import('../../public-housing/documents/PdfDocumentPreview'))
type Phase = 'prepare' | 'review' | 'result'
// attachmentId가 있으면 공고 첨부라 추출 때 서버가 같은 첨부를 받는다.
type SelectedPdf = { url: string; name: string; file: Blob; attachmentId?: string }
type SectionTab = { key: ReviewSection | 'eligibility'; label: string; count: number; selected: boolean }
/**
 * 검토 영역 탭은 공급정보·일정·접수처·기본정보 세 업무 영역과, 함께 반영할 신청자격만 둔다. 공급정보 안의 단지는 고정 주택형 막대의 단지 선택에서 고른다
 * (단지가 많으면 탭이 여러 줄로 접혀 검토 공간을 차지한다). 확인 수는 그 영역의 남은 확인 항목이다.
 * 신청자격은 원문 대조를 하지 않으면 적용이 막히므로 적용을 누르기 전에도 남은 확인으로 보인다.
 */
function sectionTabs(section: ReviewSection, pending: { id: string; section: ReviewSection }[], eligibility: boolean, eligibilityUnchecked: boolean): SectionTab[] {
  const tab = (key: ReviewSection, label: string): SectionTab => ({ key, label, selected: !eligibility && section === key, count: pending.filter(item => item.section === key).length })
  return [tab('supply', '공급정보'), tab('schedule', '일정'), tab('reception', '접수처·기본정보'), { key: 'eligibility', label: '신청자격', count: eligibilityUnchecked ? 1 : 0, selected: eligibility }]
}
/** 탭 목록. 화살표·Home·End로 탭 사이를 옮기며 바로 연다(자동 활성화). */
function SectionTabs({ tabs, onSelect }: { tabs: SectionTab[]; onSelect: (tab: SectionTab) => void }) {
  const list = useRef<HTMLDivElement>(null)
  function move(event: KeyboardEvent<HTMLDivElement>) {
    const at = tabs.findIndex(tab => tab.selected), last = tabs.length - 1
    const next = event.key === 'ArrowRight' ? (at + 1) % tabs.length : event.key === 'ArrowLeft' ? (at - 1 + tabs.length) % tabs.length : event.key === 'Home' ? 0 : event.key === 'End' ? last : null
    if (next === null) return
    event.preventDefault(); onSelect(tabs[next])
    requestAnimationFrame(() => list.current?.querySelectorAll<HTMLElement>('[role=tab]')[next]?.focus())
  }
  return <div ref={list} role="tablist" aria-label="PDF 보정 영역" className={styles.sections} onKeyDown={move}>{tabs.map(tab => <button type="button" role="tab" key={tab.key} id={tab.selected ? 'pdf-review-tab-active' : undefined}
    aria-selected={tab.selected} aria-controls="pdf-review-panel" tabIndex={tab.selected ? 0 : -1} title={tab.label} aria-label={tab.count > 0 ? `${tab.label} · 확인 ${tab.count}` : undefined} onClick={() => onSelect(tab)}>{tab.label}{tab.count > 0 && <span className={styles.sectionCount}>{` · 확인 ${tab.count}`}</span>}</button>)}</div>
}
const filterLabels: [ReviewFilter, string][] = [['all', '전체'], ['pending', '확인 필요'], ['changed', '변경'], ['new', '추가']]
/** 서버 검증(^https?://[^\s]+$, 2048자 이하)과 같이 소문자 http(s)://로 시작하고 공백이 없어야 한다. */
function validEvidenceUrl(value: string) {
  try { return value.length <= 2048 && /^https?:\/\/\S+$/.test(value) && Boolean(new URL(value)) } catch { return false }
}
async function candidates(workspace: JsonWorkspace, signal?: AbortSignal): Promise<HousingCandidates> {
  const ids = [...new Set([...workspace.supply.sheet.housingTypes, ...workspace.supply.announcementComplexes].map(item => item.housingComplexId).filter(id => id !== null))]
  return Object.fromEntries(await Promise.all(ids.map(async id => [id, await getMatchingHousingTypes(id, signal)])))
}
/**
 * 공고문 PDF 단지마다 서버 단지 찾기(자동 공개와 같은 규칙)를 받고, 찾은 단지의 주택타입 후보를 함께 받는다. 찾지 못하면 결과를 null로 두어
 * 관리자가 단지 정하기에서 고르게 한다. rentalType은 관리자가 미확정 공고 공개에서 고른 공급유형이고, 비면 서버가 저장된 값을 쓴다.
 */
async function resolvedComplexes(id: string, extraction: Extraction, rentalType: string, housing: HousingCandidates, signal?: AbortSignal): Promise<{ resolutions: ComplexResolutions | null; housing: HousingCandidates }> {
  try {
    const resolutions = await lookupComplexes(id, extraction, rentalType, signal)
    const missing = [...new Set(resolutions.complexes.flatMap(item => item.housingComplexId !== null && !(item.housingComplexId in housing) ? [item.housingComplexId] : []))]
    const fetched = Object.fromEntries(await Promise.all(missing.map(async complex => [complex, await getMatchingHousingTypes(complex, signal)])))
    return { resolutions, housing: { ...housing, ...fetched } }
  } catch (cause) {
    if (signal?.aborted) throw cause
    return { resolutions: null, housing }
  }
}
/** 기준 단지는 단지 도메인(단지명 + 임대유형)으로 보여준다. 조회에 실패하면 공급표의 연결 단지명만 쓴다. */
async function complexLabels(workspace: JsonWorkspace, signal?: AbortSignal): Promise<ComplexLabels> {
  const linked = new Map([...workspace.supply.sheet.housingTypes, ...workspace.supply.announcementComplexes]
    .flatMap(item => item.housingComplexId === null ? [] : [[item.housingComplexId, item.housingComplexName] as const]))
  return Object.fromEntries(await Promise.all([...linked].map(async ([id, fallback]) => {
    try {
      const { data } = await getManagementDetail('complexes', String(id), signal)
      const rental = typeof data.rentalType === 'string' ? labels[data.rentalType] ?? data.rentalType : null
      return [id, [typeof data.name === 'string' ? data.name : fallback ?? `단지 #${id}`, rental].filter(Boolean).join(' · ')]
    } catch (cause) {
      if (signal?.aborted) throw cause
      return [id, fallback ?? `단지 #${id}`]
    }
  })))
}
/** 공급표 줄로 옮길 때 초점을 받을, 그 줄에서 답이 남은 첫 칸. 없으면 비어 있는 첫 칸이다. 칸에 초점이 가야 확인할 이유와 선택지가 바로 열린다. */
function pendingInput(target: HTMLElement, id: string) {
  if (id.startsWith('shared:')) return target.querySelector<HTMLElement>('[data-pending]')
  if (!id.startsWith('target:')) return null
  // 여러 줄이 함께 쓰는 수는 따로 들르므로 이 줄의 칸으로 치지 않는다.
  const row = target.closest('tr')
  return [...row?.querySelectorAll<HTMLElement>('td [data-pending]') ?? []].find(item => !item.closest('[data-review-id^="shared:"]'))
    ?? [...row?.querySelectorAll<HTMLInputElement>('input[data-column]') ?? []].find(input => !input.value) ?? null
}
export function PdfCorrectionPage() {
  const { id = '' } = useParams()
  return <PdfCorrectionWorkspace key={id} id={id} />
}

export function PdfCorrectionWorkspace({ id }: { id: string }) {
  const [params] = useSearchParams()
  const [workspace, setWorkspace] = useState<JsonWorkspace | null>(null), [housing, setHousing] = useState<HousingCandidates>({}), [complexes, setComplexes] = useState<ComplexLabels>({})
  const [phase, setPhase] = useState<Phase>('prepare'), [section, setSection] = useState<ReviewSection>('supply')
  const [eligibilityOpen, setEligibilityOpen] = useState(false)
  const [checkedEligibility, setCheckedEligibility] = useState<string | null>(null)
  const [draftPdf, setDraftPdf] = useState<string | null>(null)
  const [text, setText] = useState(''), [review, setReview] = useState<Review | null>(null)
  // 응답 준비로 돌아갔다 와도 같은 응답·PDF면 검토하던 선택을 그대로 이어 간다.
  const [reviewedWith, setReviewedWith] = useState('')
  const [error, setError] = useState(''), [notice, setNotice] = useState(''), [busy, setBusy] = useState(false), [attempt, setAttempt] = useState(0)
  const [blocked, setBlocked] = useState(false), [uncertain, setUncertain] = useState(false)
  const [chosenRelease, setRelease] = useState<ReleaseChoice>({ rentalType: '', recruitmentType: '' }), [published, setPublished] = useState(false), [unchanged, setUnchanged] = useState(false)
  // 보정과 함께 서버가 반영한 신청자격 결과. 관리자가 신청자격 없이 공개를 골랐으면 withoutEligibility다.
  const [appliedEligibility, setAppliedEligibility] = useState<AppliedEligibility | null>(null), [withoutEligibility, setWithoutEligibility] = useState(false)
  const [attachmentId, setAttachmentId] = useState('')
  const [attachmentPdf, setPdf] = useState<SelectedPdf | null>(null), [pdfError, setPdfError] = useState('')
  // 첨부파일이 없는 기관 공고는 관리자가 원문에서 받은 PDF를 직접 골라 같은 흐름으로 쓴다.
  const [localPdf, setLocalPdf] = useState<SelectedPdf | null>(null), [localPdfError, setLocalPdfError] = useState(''), [dragging, setDragging] = useState(false)
  const pdf = localPdf ?? attachmentPdf
  const [extraction, setExtraction] = useState<ExtractionState>({ status: 'idle' })
  const extractionRun = useRef<AbortController | null>(null)
  // 같은 PDF를 다시 추출하는 비용을 아끼려고 서버에 남긴 최근 결과를 불러올 수 있게 한다.
  const [saved, setSaved] = useState<SavedExtraction | null>(null), [pdfHash, setPdfHash] = useState('')
  const [focus, setFocus] = useState<PdfFocus | null>(null), [mobileView, setMobileView] = useState<'pdf' | 'review'>('review')
  const [reason, setReason] = useState(''), [sourceUrl, setSourceUrl] = useState(''), [sourcePage, setSourcePage] = useState('')
  // 검토를 시작할 때 자동 근거가 저장을 막으면 입력란을 연다. 입력 중 값이 유효해져도 닫지 않아야 URL을 끝까지 칠 수 있다.
  const [reasonInput, setReasonInput] = useState(false)
  const [typeResult, setTypeResult] = useState<Pick<JsonPreview, 'housingTypes' | 'housingTypeWarnings'> & { complexOf?: Map<string, string> }>({ housingTypes: [], housingTypeWarnings: [] })
  // jump는 검토 항목으로 옮기는 요청이다. focus가 false면 화면만 옮기고 포커스는 누른 버튼에 둔다(이전·다음을 이어 누를 수 있게).
  const [filter, setFilter] = useState<ReviewFilter>('all'), [jump, setJump] = useState<{ id: string; nonce: number; focus?: boolean } | null>(null)
  const heading = useRef<HTMLHeadingElement>(null)
  // 서버 임시저장. 저장된 초안이 있으면 복원·폐기를 고르기 전에는 자동 저장하지 않는다(덮어쓰지 않게).
  const drafts = useCorrectionDraft(id)
  const [storedDraft, setStoredDraft] = useState<CorrectionDraft | null>(null), [draftChecked, setDraftChecked] = useState(false)
  const [draftTick, setDraftTick] = useState(0), [draftError, setDraftError] = useState('')
  // 복원 안내는 배너 대신 상단 임시저장 상태 옆에 짧게 둔다. 배너가 쌓이면 PDF와 검토표 높이가 줄어든다.
  const [restoredNote, setRestoredNote] = useState('')
  const restoredText = useRef('')
  // 복원한 초안에는 추출 결과가 없으므로 저장해 둔 AI 워커 경고를 다시 보인다.
  const [restoredWarnings, setRestoredWarnings] = useState<string[]>([])
  // lastSave는 응답이 불분명했던 적용 요청과 그 미리보기다.
  const lastSave = useRef<{ input: JsonUpdateInput; preview: JsonPreview } | null>(null), [registering, setRegistering] = useState(false)
  const reviewPane = useRef<HTMLDivElement>(null), returningFocus = useRef(false)
  const lastPending = useRef<string | null>(null)
  // 공급유형이 없는 미확정 공고는 제목이 말하는 유형으로 시작해 단지를 바로 찾는다. 단지 정하기와 공개 전 확인에서 바꿀 수 있다.
  const titled = useMemo((): ReleaseChoice => {
    const data = unconfirmed(workspace) ? workspace?.detail.data : undefined
    return { rentalType: data && !data.rentalType ? rentalTypeOfTitle(data.name) : '', recruitmentType: data && !data.recruitmentType ? recruitmentTypeOfTitle(data.name) : '' }
  }, [workspace])
  const release = useMemo(() => ({ rentalType: chosenRelease.rentalType || titled.rentalType, recruitmentType: chosenRelease.recruitmentType || titled.recruitmentType }), [chosenRelease, titled])
  const [impact, setImpact] = useState<{ review: Review; release: ReleaseChoice; preview: JsonPreview } | null>(null)
  const [confirm, confirmDialog] = useConfirm()
  const reasonProblem = !reason.trim() ? '보정 이유를 입력하세요.' : !validEvidenceUrl(sourceUrl.trim()) ? '공식 근거 URL에 올바른 http 또는 https 주소를 입력하세요.' : ''
  // 응답은 추출이 끝날 때만 바뀌므로 바로 읽어 추출 요약과 공고 일치 확인에 쓴다.
  const parsed = useMemo(() => readExtraction(text), [text])
  const extractedEligibility = useMemo(() => readExtractedEligibility(text), [text])
  const checks = useMemo(() => parsed.ok && workspace ? checkAnnouncement(parsed.value, workspace.detail.data) : [], [parsed, workspace])
  const backParams = new URLSearchParams(params)
  const supplyParams = new URLSearchParams(backParams); supplyParams.set('section', 'relations')
  const historyParams = new URLSearchParams(backParams); historyParams.set('section', 'history')
  const back = `/admin/announcements/${id}${backParams.size ? `?${backParams}` : ''}`
  const rawFailureReturn = params.get('failureReturnTo'), failureReturn = rawFailureReturn && /^\/admin\/failures(?:\?|$)/.test(rawFailureReturn) ? rawFailureReturn : null
  const active = phase === 'review'
  // 검토표에서 고친 값만 되돌린다. 검토를 새로 만들거나 최신 공고 값으로 다시 맞추면 되돌릴 목록을 비운다.
  const edits = useReviewUndo(review, setReview, active)
  // 준비와 검토는 같은 작업대 배치를 써서 단계를 넘어가도 PDF 뷰어 크기가 그대로다.
  const focused = phase !== 'result'
  // 임시저장이 끝나지 않았거나 실패·충돌한 편집이 있으면 떠나기 전에 묻는다. 서버에 저장된 편집은 다시 열어 이어 갈 수 있다.
  const unsavedDraft = Boolean(review) && drafts.status.state !== 'saved'
  useUnsavedChanges(phase !== 'result' && (uncertain || unsavedDraft || !review && Boolean(text.trim())))
  useEffect(() => {
    const controller = new AbortController(); setWorkspace(null); setError('')
    if (!/^[1-9]\d*$/.test(id)) { setError('올바른 공고 주소가 아닙니다.'); return }
    void loadJsonWorkspace(id, controller.signal).then(async value => {
      const [next, names] = await Promise.all([candidates(value, controller.signal), complexLabels(value, controller.signal)])
      if (!controller.signal.aborted) { setWorkspace(value); setHousing(next); setComplexes(names); setSourceUrl(String(value.detail.data.originalUrl ?? '')); setAttachmentId(String(preferredPdf(value.detail.attachments ?? [])?.attachmentId ?? '')) }
    }).catch(cause => { if (!controller.signal.aborted) setError(cause instanceof Error ? cause.message : '공고를 불러오지 못했습니다.') })
    return () => controller.abort()
  }, [id, attempt])
  useEffect(() => {
    const controller = new AbortController(); let objectUrl: string | undefined
    setPdf(null); setPdfError(''); setFocus(null)
    if (!attachmentId) return
    const attachment = workspace?.detail.attachments?.find(item => String(item.attachmentId) === attachmentId)
    const pending = loadAnnouncementAttachment(id, attachmentId, false, controller.signal, true)
    void pending.then(blob => {
      if (controller.signal.aborted) return
      objectUrl = URL.createObjectURL(blob); setPdf({ url: objectUrl, name: attachment?.fileName ?? '공고문 PDF', file: blob, attachmentId })
    }).catch(cause => { if (!controller.signal.aborted) setPdfError(attachmentErrorMessage(cause)) })
    return () => { controller.abort(); if (objectUrl) URL.revokeObjectURL(objectUrl) }
  }, [id, attachmentId, workspace?.detail.attachments])
  useEffect(() => () => { if (localPdf) URL.revokeObjectURL(localPdf.url) }, [localPdf])
  // 추출은 관리자가 버튼을 누를 때만 한다(호출마다 비용이 든다). PDF를 바꾸면 이전 결과와 진행 중인 요청을 버린다.
  // 화면에 그리기 전에 비워야 새 PDF의 추출 버튼을 바로 눌러도 늦게 도는 초기화가 그 요청을 취소하지 않는다.
  useLayoutEffect(() => {
    // 초안을 먼저 복원한 뒤 첨부 PDF가 도착해도 검토 중인 원문을 지우지 않는다.
    if (phase === 'review') return
    extractionRun.current?.abort(); setExtraction({ status: 'idle' }); setText('')
    // 기본 화면으로 돌아갈 때에는 같은 파일의 검토를 이어갈 수 있어야 한다.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pdf])
  useEffect(() => () => extractionRun.current?.abort(), [])
  useEffect(() => {
    const controller = new AbortController(); setSaved(null)
    if (!/^[1-9]\d*$/.test(id)) return
    void loadLatestExtraction(id, controller.signal).then(value => { if (!controller.signal.aborted) setSaved(value) }).catch(() => {})
    return () => controller.abort()
  }, [id])
  useEffect(() => {
    if (!workspace || draftChecked || storedDraft) return
    const controller = new AbortController()
    void loadCorrectionDraft(id, controller.signal).then(draft => {
      if (controller.signal.aborted) return
      // 이전 방식 초안은 복원하지 않고, 새로 시작한 검토의 첫 임시저장이 그 revision의 초안을 덮어쓴다.
      if (draft && 'outdated' in draft) { drafts.adopt(draft.revision); setDraftChecked(true); setNotice(outdatedDraftNotice); return }
      if (draft) setStoredDraft(draft); else { drafts.adopt(null); setDraftChecked(true) }
    }).catch(cause => { if (!controller.signal.aborted) { setDraftError(`임시저장본을 확인하지 못했습니다. ${cause instanceof Error ? cause.message : ''}`.trim()); setDraftChecked(true) } })
    return () => controller.abort()
  }, [id, workspace, draftChecked, storedDraft, drafts])
  const extractionId = extraction.status === 'done' ? extraction.result.jobId : undefined
  const canSaveDraft = draftChecked && phase === 'review' && drafts.status.state !== 'saving' && drafts.status.state !== 'conflict'
  const savingBlocked = drafts.status.state === 'saving' || drafts.status.state === 'conflict'
  const immediateDraft = useRef<Review | null>(null)
  function saveHousingType(next: Review) {
    if (savingBlocked) return
    // 임시저장본을 복원할지 정하기 전처럼 임시저장할 수 없을 때도 고친 값은 검토에 남긴다.
    if (!canSaveDraft) { change(next); return }
    const updated = { ...next }
    immediateDraft.current = updated
    change(updated)
  }
  const reviewPdf = extraction.status === 'done' ? extraction.saved?.pdfSha256 : draftPdf
  const wrongPdf = Boolean(reviewPdf && pdfHash && reviewPdf !== pdfHash)
  const workerWarnings = extraction.status === 'done' ? extraction.result.warnings : restoredWarnings
  useEffect(() => {
    const saveImmediately = immediateDraft.current === review
    immediateDraft.current = null
    if (!draftChecked || phase !== 'review' || !review || !workspace) return
    drafts.schedule({ baseSnapshotToken: workspace.snapshotToken, ...(reviewPdf || pdfHash ? { pdfSha256: reviewPdf || pdfHash } : {}), ...(extractionId ? { extractionId } : {}),
      payload: { version: draftVersion, text: text || restoredText.current, review, reason, sourceUrl, sourcePage, section, pdfName: pdf?.name ?? '', baseSheet: draftBaseSheet(workspace.supply.sheet), warnings: workerWarnings } })
    // 주택형 저장은 직전 초안이 아닌 이번 검토표를 예약한 다음 바로 보낸다.
    if (saveImmediately && canSaveDraft) void drafts.saveNow()
    // 편집 내용이 바뀔 때만 저장을 예약한다.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [review, reason, sourceUrl, sourcePage, section, draftChecked, draftTick])
  function restoreDraft() {
    if (!storedDraft || !workspace) return
    // 기다리던 추출 결과가 늦게 와서 복원한 초안을 덮지 않게 한다.
    extractionRun.current?.abort(); rememberedJob.clear(id)
    const value = storedDraft.payload
    let next = value.review
    // 공고가 그대로여도 검토를 다시 만들어 고른 것만 이어받는다. 저장 당시 칸을 그대로 쓰면 그 뒤 바뀐 검토 규칙(확인 필요·안내)이 반영되지 않는다.
    try { next = upgradeDraftReview(next, workspace); next = rebaseReview(next, workspace, housing) } catch { setDraftError('임시저장본을 최신 공고 값에 맞추지 못해 저장 당시 그대로 복원했습니다. 기존 값을 다시 확인하세요.') }
    setExtraction({ status: 'idle' }); setCheckedEligibility(null)
    setDraftPdf(storedDraft.pdfSha256 ?? null)
    restoredText.current = value.text; setRestoredWarnings(value.warnings ?? [])
    setText(value.text); setReview(next); edits.reset(); setReviewedWith(pdf ? `${pdf.url}\n${value.text}` : ''); setReason(value.reason); setSourceUrl(value.sourceUrl); setSourcePage(value.sourcePage)
    setSection(value.section); setFilter('all'); setPhase('review'); setError('')
    drafts.adopt(storedDraft.revision); setStoredDraft(null); setDraftChecked(true)
    setRestoredNote(storedDraft.stale ? '최신 공고 값에 맞춰 복원함 · 바뀐 기존 값을 확인하세요' : '임시저장본 복원함')
  }
  async function discardDraft() {
    if (!storedDraft) return
    try {
      await drafts.remove(storedDraft.revision); drafts.adopt(null)
      setStoredDraft(null); setDraftChecked(true); setDraftTick(value => value + 1); setDraftError('')
    } catch (cause) { setDraftError(cause instanceof ManagementError && cause.status === 409 ? '그사이 다른 탭에서 초안이 바뀌어 폐기하지 않았습니다. 최신 초안을 다시 불러오세요.' : '임시저장본을 폐기하지 못했습니다. 다시 시도하세요.') }
  }
  /**
   * 이전 방식(공급행으로 검토하던)의 초안은 지금 검토에 이어 쓸 수 없어 복원하지 않는다. 그 초안의 revision을 이어받아
   * 새로 시작한 검토의 첫 임시저장이 그 초안을 덮어쓰게 한다.
   */
  function startOver(revision: number) {
    drafts.adopt(revision); setStoredDraft(null); setDraftChecked(true); setDraftTick(value => value + 1); setNotice(outdatedDraftNotice)
  }
  async function reloadDraft() {
    try {
      const draft = await loadCorrectionDraft(id)
      if (draft && 'outdated' in draft) startOver(draft.revision)
      else if (draft) setStoredDraft(draft); else { drafts.adopt(null); setDraftTick(value => value + 1) }
    }
    catch { setDraftError('최신 초안을 불러오지 못했습니다. 다시 시도하세요.') }
  }
  useEffect(() => {
    let current = true; setPdfHash('')
    if (pdf) void pdfSha256(pdf.file).then(hash => { if (current) setPdfHash(hash) }).catch(() => {})
    return () => { current = false }
  }, [pdf])
  function loadSaved() {
    if (!saved) return
    extractionRun.current?.abort(); rememberedJob.clear(id)
    setText(saved.extraction.json); setExtraction({ status: 'done', result: saved.extraction, saved })
  }
  /**
   * 추출 작업을 기다려 결과를 화면에 넣는다. 기다리는 작업 번호는 탭에 남겨, 화면을 떠났다 돌아와도 이어서 기다린다.
   * 화면을 떠나며 기다리기를 멈춘 것은 작업이 끝난 것이 아니므로 남긴 번호를 지우지 않는다.
   */
  function runExtraction(target: SelectedPdf, start: (signal: AbortSignal, options: ExtractionOptions) => Promise<PdfExtraction>) {
    extractionRun.current?.abort()
    const controller = new AbortController(); extractionRun.current = controller
    setExtraction({ status: 'running', startedAt: Date.now() }); setText('')
    const onNotice = (message: string | null) => {
      if (!controller.signal.aborted) setExtraction(previous => previous.status === 'running' ? { ...previous, notice: message ?? undefined } : previous)
    }
    const onJob = (jobId: number) => {
      if (controller.signal.aborted) return
      rememberedJob.set(id, jobId)
      setExtraction(previous => previous.status === 'running' ? { ...previous, jobId } : previous)
    }
    void start(controller.signal, { attachmentId: target.attachmentId, onNotice, onJob }).then(result => {
      if (controller.signal.aborted) return
      rememberedJob.clear(id)
      setText(result.json); setExtraction({ status: 'done', result })
      void pdfSha256(target.file).then(hash => { if (!controller.signal.aborted) setSaved({ fileName: target.name, pdfSha256: hash, createdAt: new Date().toISOString(), extraction: result }) }).catch(() => {})
    }).catch(cause => {
      if (controller.signal.aborted) return
      rememberedJob.clear(id)
      if (cause instanceof OtherPdfJobError) { setExtraction({ status: 'idle' }); return }
      setExtraction({ status: 'failed', message: cause instanceof Error ? cause.message : 'PDF에서 값을 추출하지 못했습니다.' })
    })
  }
  function extract() {
    if (!pdf) return
    runExtraction(pdf, (signal, options) => extractAnnouncementPdf(id, pdf.file, pdf.name, signal, options))
  }
  // 추출을 기다리다 화면을 떠났다 돌아오면, PDF를 다시 받은 뒤 남겨 둔 작업에 이어 붙어 끝난 결과를 넣는다.
  // 첫 PDF에만 한 번 이어 붙는다. 관리자가 PDF를 바꾸면 이어 붙지 않는다.
  const resumeChecked = useRef(false)
  useEffect(() => {
    if (!pdf || resumeChecked.current) return
    resumeChecked.current = true
    const jobId = rememberedJob.get(id)
    if (jobId !== null) runExtraction(pdf, (signal, options) => resumeExtraction(id, jobId, pdf.file, signal, options))
    // 첫 PDF가 준비됐을 때만 본다.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pdf])
  /** 진행 중인 추출을 서버에서 끝내고 기다림을 멈춘다. 그사이 끝난 작업이면 기다리던 결과를 그대로 받는다. */
  async function cancelExtract() {
    if (extraction.status !== 'running' || extraction.jobId === undefined) return
    // 응답을 기다리는 사이 PDF를 바꾸거나 다시 추출했으면, 늦은 응답이 새 실행을 끊거나 덮지 않게 한다.
    const run = extractionRun.current
    const current = () => run !== null && extractionRun.current === run && !run.signal.aborted
    try {
      const message = await cancelExtraction(id, extraction.jobId)
      if (message === null || !current()) return
      run!.abort(); rememberedJob.clear(id); setExtraction({ status: 'failed', message })
    } catch (cause) {
      if (current()) setExtraction(previous => previous.status === 'running' ? { ...previous, notice: cause instanceof Error ? `추출을 취소하지 못했습니다. ${cause.message}` : '추출을 취소하지 못했습니다.' } : previous)
    }
  }
  useEffect(() => {
    heading.current?.focus()
    if (reviewPane.current) reviewPane.current.scrollTop = 0
  }, [phase])
  useEffect(() => {
    if (!jump) return
    const target = reviewPane.current?.querySelector<HTMLElement>(`[data-review-id="${CSS.escape(jump.id)}"]`)
    // 행·조건·일정 묶음은 머리(저장할 위치·확인 안내)가 보이도록 위에 맞추고, 값 칸은 가운데에 둔다.
    if (target) reveal(target, jump.id.startsWith('cell:') ? 'center' : 'start')
    if (jump.focus !== false && target) (pendingInput(target, jump.id) ?? target).focus({ preventScroll: true })
  }, [jump])
  function nextPending() {
    if (!review) return
    // 방금 간 칸이 아직 남아 있으면 그다음 칸으로 간다. 답하지 않고 넘어가도 같은 칸에 머물지 않는다.
    // 단지를 정하지 않은 주택형은 단지마다 한 번만 들른다.
    const seen = new Set<string>(), items = pendingItems(review, workspace ?? undefined, release).filter(entry => {
      if (!entry.id.startsWith('row:')) return true
      const complex = pendingJumpTarget(entry.id, review)
      return !seen.has(complex) && Boolean(seen.add(complex))
    })
    const item = items[(items.findIndex(entry => entry.id === lastPending.current) + 1) % items.length]
    if (!item) return
    lastPending.current = item.id
    if (filter !== 'pending') setFilter('all')
    // 단지 정하기 확인은 그 확인을 푸는 곳(단지 정하기)으로 간다. 상태 배지와 같은 규칙이다.
    const target = pendingJumpTarget(item.id, review)
    // 두 패널이 함께 보일 때는 확인할 값과 그 근거를 나란히 보여 준다.
    if (window.matchMedia?.('(min-width: 901px)').matches) {
      const cell = target.startsWith('cell:') ? applicableCells(review).find(value => `cell:${value.path}` === target) : undefined
      const source = target.startsWith('schedule:') ? evidenceFor(review.extraction.evidence, `schedules[${target.slice(9)}]`) : cell?.evidence
      if (source) focusEvidence(source, cell)
    }
    setSection(item.section); setEligibilityOpen(false); setMobileView('review'); setJump(previous => ({ id: target, nonce: (previous?.nonce ?? 0) + 1 }))
  }
  function chooseLocalPdf(file: File | undefined) {
    if (!file) return
    const problem = pdfFileProblem(file)
    setLocalPdfError(problem)
    if (problem) return
    setFocus(null); setLocalPdf({ url: URL.createObjectURL(file), name: file.name, file })
  }
  /** 공고문에서 수를 누른 뒤 고르던 칸으로 초점을 돌려준다. 보던 자리를 잃지 않게 그 칸의 근거로 옮기지 않는다. */
  function returnFocus(input: HTMLInputElement) {
    returningFocus.current = true
    input.focus({ preventScroll: true })
    returningFocus.current = false
  }
  function evidence(item: Evidence, cell?: Cell) {
    if (returningFocus.current) return
    focusEvidence(item, cell)
    setMobileView('pdf')
  }
  function focusEvidence(item: Evidence, cell?: Cell) {
    const type = cell && review ? evidenceContext(review.extraction, cell.path) : [], beside = cell && !type.length ? amountsBeside(item.quote, cell.extracted.value) : []
    const context = type.length ? type : beside
    setFocus(previous => ({ page: item.page, query: evidenceQuery(item.quote, cell ? cell.extracted.value : undefined, cell?.kind === 'money', context), context, otherwise: beside.length ? searchText(item.quote) : undefined, quote: item.quote, nonce: (previous?.nonce ?? 0) + 1 }))
  }
  /** 영역 탭이나 단지를 바꾸면 새 영역의 처음부터 보이게 검토 영역을 맨 위로 올린다. */
  function scrollReviewTop() { if (reviewPane.current) reviewPane.current.scrollTop = 0 }
  /** 대상을 검토 영역에 보이게 옮긴다. 위쪽 고정 막대(탭·필터)나 그 아래 붙은 공급표 열 머리에 가리면 그만큼 더 내려 바로 아래에 둔다. */
  function reveal(target: HTMLElement, block: 'start' | 'center') {
    target.scrollIntoView?.({ block })
    // 주택형 안의 칸으로 이동할 때는 패널의 닫기와 저장도 검토 영역 안에 둔다.
    target.closest(`.${styles.stDetail}`)?.scrollIntoView?.({ block: 'nearest' })
    const pane = reviewPane.current, top = pane?.querySelector<HTMLElement>('[data-review-top]')
    if (!pane || !top) return
    const head = target.closest('table')?.tHead?.rows[0]?.cells[0]
    const covered = Math.max(top.getBoundingClientRect().bottom, head?.getBoundingClientRect().bottom ?? 0) + 8 - target.getBoundingClientRect().top
    if (covered > 0) pane.scrollTop -= covered
  }
  // 키보드로 칸을 오갈 때도 포커스가 고정 막대 뒤에 숨지 않게 막대 높이만큼 스크롤 여백을 둔다. 막대 내용은 렌더마다, 폭은 창 크기마다 바뀐다.
  useLayoutEffect(() => {
    const fit = () => {
      const pane = reviewPane.current, top = pane?.querySelector<HTMLElement>('[data-review-top]')
      const height = top && getComputedStyle(top).position === 'sticky' ? top.offsetHeight : 0
      if (pane) pane.style.scrollPaddingTop = height ? `${height + 8}px` : ''
      // 공급표의 열 머리가 고정 막대 바로 아래에 붙도록 막대 높이를 알려 준다.
      if (pane?.clientHeight) pane.style.setProperty('--review-body-height', `${pane.clientHeight - height}px`)
      pane?.style.setProperty('--review-top-height', `${height}px`)
    }
    fit()
    const top = reviewPane.current?.querySelector('[data-review-top]')
    if (!top || typeof ResizeObserver === 'undefined') return
    const observer = new ResizeObserver(fit)
    observer.observe(top)
    if (reviewPane.current) observer.observe(reviewPane.current)
    return () => observer.disconnect()
  })
  // 복원한 초안처럼 추출 상태 없이 검토 중인 입력이 있으면, 같은 PDF·응답일 때 다시 추출하지 않고 그 입력으로 돌아간다.
  // 다른 파일을 봤다가 검토에 쓴 PDF를 다시 열면 주소는 바뀌어도 해시가 같다. 새로 추출한 결과가 없으면 고친 값을 버리지 않고 그 검토로 돌아간다.
  const reopened = Boolean(draftPdf && draftPdf === pdfHash && extraction.status !== 'running' && (!text || text === restoredText.current))
  const resumable = Boolean(review && pdf && (reviewedWith === `${pdf.url}\n${text}` || reopened))
  function change(next: Review) { edits.record(next); setError('') }
  // 단지 찾기 결과를 받은 공급유형. 관리자가 공개 전 확인에서 공급유형을 바꾸면 단지를 다시 찾는다.
  const jeonse = (release.rentalType || workspace?.detail.data.rentalType) === 'LONG_TERM_JEONSE'
  const rentalChoice = unconfirmed(workspace) ? release.rentalType : ''
  const resolvedWith = useRef<string | null>(null), [lookupAttempt, setLookupAttempt] = useState(0)
  async function start() {
    if (!workspace || !pdf || busy) return
    if (resumable) {
      const source = text || restoredText.current
      setMobileView('review'); setText(source); setReviewedWith(`${pdf.url}\n${source}`); setPhase('review'); setError(''); return
    }
    if (!parsed.ok) return
    setMobileView('review')
    setBusy(true)
    const found = await resolvedComplexes(id, parsed.value, rentalChoice, housing).finally(() => setBusy(false))
    resolvedWith.current = rentalChoice; setHousing(found.housing)
    const next = createReview(parsed.value, workspace, found.housing, found.resolutions)
    setReview(next); edits.reset(); setReviewedWith(`${pdf.url}\n${text}`); setReason(`${pdf.name} · AI 자동 추출 후 PDF와 대조`); setReasonInput(!validEvidenceUrl(sourceUrl.trim()))
    setSourcePage([...new Set(parsed.value.evidence.map(item => item.page))].sort((a, b) => a - b).join(', ').slice(0, 100))
    // 검토에 쓴 PDF와 원문을 남겨, PDF를 다시 골라도 같은 파일이면 이 검토로 돌아오게 한다.
    setDraftPdf((extraction.status === 'done' ? extraction.saved?.pdfSha256 : null) ?? (pdfHash || null))
    restoredText.current = text; setRestoredWarnings(workerWarnings); setCheckedEligibility(null)
    setPhase('review'); setSection('supply'); setFilter('all'); setError(''); setNotice('')
  }
  // 공급유형이 바뀌었거나 단지 찾기 없이 만든 검토(임시저장본 복원)면 단지를 다시 찾는다. 관리자가 고른 단지는 그대로 둔다.
  const reviewing = Boolean(review && workspace)
  useEffect(() => {
    if (!reviewing || resolvedWith.current === rentalChoice || !review || !workspace) return
    const controller = new AbortController()
    resolvedWith.current = rentalChoice
    resolvedComplexes(id, review.extraction, rentalChoice, housing, controller.signal).then(found => {
      setHousing(found.housing); setReview(current => current && withResolutions(current, workspace, found.resolutions, found.housing)); edits.reset()
    }, () => { if (resolvedWith.current === rentalChoice) resolvedWith.current = null })
    return () => controller.abort()
    // 검토의 다른 값이 바뀔 때마다 다시 찾지 않는다.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [reviewing, rentalChoice, lookupAttempt])
  /**
   * 보정안을 만들어 서버 미리보기로 검증하고, 통과하면 무엇이 달라지는지 확인 창으로 물은 뒤 그 확인 토큰으로 저장한다.
   * 검증에서 막히면 저장하지 않고 문제 칸으로 옮기고, 확인 창에서 취소하면 저장하지 않는다.
   */
  async function apply(previewOnly = false) {
    if (!review || !workspace || blocked || busy || reasonProblem || emptySupply) return
    if (wrongPdf || reviewPdf && !pdfHash) {
      setError(wrongPdf ? '이전 추출과 현재 PDF가 다릅니다. PDF 다시 선택에서 추출에 사용한 파일을 열어 주세요.'
        : '추출에 사용한 PDF와 일치하는지 확인할 수 없습니다. 파일을 불러온 뒤 다시 시도하세요.')
      return
    }
    const editing = reviewPane.current?.querySelector<HTMLElement>('[data-editing=true] input')
    if (editing) {
      setMobileView('review')
      editing.focus()
      setError('편집 중인 주택형을 먼저 저장하거나 취소하세요.')
      return
    }
    setBusy(true); setError('')
    let input: JsonUpdateInput | undefined, preview: JsonPreview
    try {
      input = assembleReview(review, workspace, { reason: reason.trim(), sourceUrl: sourceUrl.trim(), sourcePage: sourcePage.trim() || null }, unconfirmed(workspace) ? release : undefined)
      const missing = input.correction.sheet.housingTypes.find(type => !type.exclusiveArea && type.housingTypeId === null && review.rows.some(row => row.key === type.key))
      if (missing) {
        const index = review.rows.findIndex(row => row.key === missing.key)
        if (index >= 0) throw new ReviewError(`${missing.name}의 전용면적을 입력하거나 기존 주택타입에 연결하세요.`, `cell:housingTypes[${index}].exclusiveArea`)
      }
      preview = await previewJsonUpdate(id, input)
      if (previewOnly) { setImpact({ review, release, preview }); setBusy(false); return }
    } catch (cause) { fail(cause, false, input); setBusy(false); return }
    // PDF와 지금 값이 같아도 거절하지 않는다. 적용하면 서버가 값은 그대로 두고 공고문으로 확인한 것(공고문 소유·재확인 해제·실패 해결·이력)만 남긴다.
    if (eligibilityCount && checkedEligibility !== text) {
      setBusy(false)
      setError('신청자격도 함께 반영됩니다. PDF 근거를 대조한 뒤 신청자격 탭에서 확인해 주세요.')
      goTo('eligibility')
      return
    }
    if (conflicts.length && !await confirm({ title: '전용면적이 다른 주택타입에 연결할까요?', tone: 'danger',
      body: <><AreaConflictTable conflicts={conflicts} /><p>같은 집인지 PDF와 대조하세요. 취소하면 연결을 다시 선택할 수 있습니다.</p></>,
      confirmLabel: '면적 차이 확인 후 연결' })) { setBusy(false); return }
    const publishes = Boolean(preview.publishes)
    const confirmed = await confirm({ title: publishes ? '보정 내용을 적용하고 공고를 공개할까요?' : '보정 내용을 적용할까요?',
      body: <ApplyConfirmBody release={publishedAs} eligibility={eligibilitySummary} preview={preview} jeonse={jeonse} pendingCount={pending.length} checkCount={checkCount} removedCount={removedCount} skippedCount={skippedCount} />,
      confirmLabel: publishes ? '적용하고 공개' : '보정 확정', tone: publishes || removedCount > 0 || Boolean(preview.supply?.replacedHousingTypes?.length) ? 'danger' : 'primary' })
    if (!confirmed) { setBusy(false); return }
    await save(input, preview)
  }
  /**
   * 미리보기가 돌려준 확인 토큰으로 저장한다. 서버는 미리보기 뒤 값이 바뀌었으면 저장하지 않는다. 열린 PDF가 있으면 그 추출로 신청자격도 같은 요청에서 반영한다.
   * 공개하는 보정은 신청자격을 함께 공개하지 못하면 서버가 공고도 공개하지 않는다. 그 이유를 보이고, 관리자가 고르면 같은 확인 토큰으로 신청자격 없이 공개한다.
   * PDF 해시를 아직 얻지 못했으면 서버가 신청자격을 만들 수 없으므로 보내기 전에 같은 확인을 받는다.
   */
  async function save(input: JsonUpdateInput, preview: JsonPreview, skipEligibility = false) {
    lastSave.current = { input, preview }
    try {
      // 화면을 연 사이 자동 공개됐을 수 있어 요청 값이 아니라 적용 직전 미리보기의 공개 여부를 본다.
      if (preview.publishes && !pdfHash && !skipEligibility) {
        if (await confirmWithoutEligibility('공고문 PDF를 읽지 못해 신청자격을 함께 만들 수 없습니다.')) await save(input, preview, true)
        return
      }
      const latest = await applyJsonUpdate(id, input, preview.confirmationToken, skipEligibility ? { publishWithoutEligibility: true } : pdfHash ? { eligibilityPdfSha256: pdfHash } : {})
      finishApplied(latest, preview, latest.eligibility); setWithoutEligibility(skipEligibility)
    } catch (cause) {
      if (cause instanceof ManagementError && cause.status === 409 && cause.code === 'ANNOUNCEMENT_ELIGIBILITY_UNAVAILABLE') {
        if (await confirmWithoutEligibility(cause.message)) await save(input, preview, true)
        return
      }
      // 스냅숏 충돌도 같은 409를 쓴다. 공개 요청은 공개 여부를 공급표·문서로 확인할 수 없어 반영됐다고 보지 않고 재비교한다.
      if (cause instanceof ManagementError && cause.status === 409 && cause.code === 'ADMIN_DATA_CONFLICT') {
        try {
          const latest = await loadJsonWorkspace(id)
          if (!input.publish && correctionReflected(input.correction.sheet, latest.supply) && documentReflected(input, latest)) { finishApplied(latest, preview, null); setNotice('이 보정은 이미 반영돼 있습니다. 같은 요청을 다시 저장하지 않았습니다.'); return }
          setError(input.publish
            ? '현재값이 바뀌었거나 같은 보정 요청을 이미 처리했다는 응답을 받았습니다. 공개 요청이 반영됐는지 확인하지 못했습니다. 입력을 유지하고 최신값의 공급정보·기본정보·공개 상태를 비교하세요.'
            : '같은 보정 요청을 이미 처리했다는 응답을 받았지만 저장된 공급정보·기본정보·일정이 이 화면의 변경과 다릅니다. 이 변경은 반영되지 않았습니다. 최신값을 불러와 비교한 뒤 다시 적용하세요.')
          setBlocked(true); return
        } catch { /* 최신값을 못 읽으면 일반 실패로 알린다. */ }
      }
      fail(cause, true, input)
    } finally { setBusy(false) }
  }
  /** 신청자격 없이 공고만 공개할지 묻는다. 고르지 않으면 공개하지 않은 이유를 남기고 검토 화면에 둔다. */
  async function confirmWithoutEligibility(reason: string) {
    const skip = await confirm({ title: '신청자격 없이 공고를 공개할까요?',
      body: <><p>{`신청자격을 함께 공개하지 못해 공고를 공개하지 않았습니다. ${reason}`}</p><p>신청자격 없이 공개하면 사용자는 이 공고의 신청자격 판정을 볼 수 없습니다. 공개한 뒤 적용 결과 화면에서 신청자격을 다시 반영할 수 있습니다.</p></>,
      confirmLabel: '신청자격 없이 공개', tone: 'danger' })
    if (!skip) { setError(`신청자격을 함께 공개하지 못해 공고를 공개하지 않았습니다. ${reason}`); setMobileView('review') }
    return skip
  }
  function finishApplied(latest: JsonWorkspace, preview: JsonPreview, eligibility: AppliedEligibility | null) {
    setAppliedEligibility(eligibility); setWithoutEligibility(false)
    setTypeResult({ housingTypes: preview.housingTypes, housingTypeWarnings: preview.housingTypeWarnings, complexOf: new Map(preview.supply?.after.housingTypes.map(type => [type.key, type.complexName])) }); setPublished(Boolean(preview.publishes)); setUnchanged(Boolean(preview.unchanged)); setWorkspace(latest); setPhase('result'); setText(''); setBlocked(false); setUncertain(false)
    // 복원하지 않은 임시저장본도 적용한 보정보다 오래된 것이라 함께 지운다. 그사이 다른 탭이 더 저장했으면 revision이 달라 지워지지 않는다.
    setNotice(''); setRestoredNote(''); setStoredDraft(null); setDraftChecked(true)
    // 적용을 확인한 뒤에만 초안을 지운다. 지우지 못해도 적용은 끝났고, 다음에 열면 이미 적용한 초안(stale)으로 보인다.
    void drafts.remove(storedDraft?.revision).catch(() => setDraftError('보정은 적용했지만 임시저장본을 지우지 못했습니다. 다음에 열 때 폐기하세요.'))
  }
  function fail(cause: unknown, saving: boolean, input?: JsonUpdateInput) {
    const rejected = cause instanceof ManagementError && cause.status >= 400 && cause.status < 500
    const uncertainSave = saving && !rejected
    setUncertain(uncertainSave); setBlocked(uncertainSave || cause instanceof ManagementError && cause.status === 409)
    // 서버 검증 메시지가 칸 경로로 오면 화면 칸 이름으로 바꿔 보여 주고 그 칸으로 옮긴다.
    const field = !rejected || !review ? null : Object.keys(cause.fields).length && input ? serverFieldsError(review, input, cause.fields) : serverFieldError(review, cause.message)
    setError(uncertainSave ? '저장 응답을 받지 못했습니다. 최신 저장값을 조회해 적용 여부를 확인한 뒤 다시 비교하세요.' : field ? field.message : cause instanceof Error ? cause.message : '보정 내용을 적용하지 못했습니다. 다시 시도하세요.')
    setMobileView('review')
    // 적용 전 검증에 걸리면 문제 항목으로 바로 이동한다.
    if (cause instanceof ReviewError && cause.reviewId) goTo(cause.reviewId)
    else if (field?.reviewId) goTo(field.reviewId)
  }
  function goTo(target: string) {
    if (target === 'eligibility') { setEligibilityOpen(true); setMobileView('review'); scrollReviewTop(); return }
    // 확인 필요 필터에서도 보이는 곳(남은 확인 항목·행·단지 정하기)으로 가면 필터를 유지하고, 아니면 전체로 연다.
    const visible = /^(row:|complex$)/.test(target) || Boolean(review && pendingItems(review, workspace ?? undefined, release).some(item => item.id === target))
    setMobileView('review'); setSection(reviewSection(target)); setEligibilityOpen(false); setFilter(current => current === 'pending' && visible ? current : 'all'); setJump(previous => ({ id: target, nonce: (previous?.nonce ?? 0) + 1 }))
  }
  async function reload() {
    setBusy(true); setError('')
    try {
      const latest = await loadJsonWorkspace(id), [nextHousing, names] = await Promise.all([candidates(latest), complexLabels(latest)])
      const sent = uncertain && !unconfirmed(workspace) ? lastSave.current : null
      // 응답만 잃고 저장은 끝난 요청이다. 검토로 돌아가면 이미 적용한 내용이 다시 임시저장된다.
      if (sent && !sent.input.publish && correctionReflected(sent.input.correction.sheet, latest.supply) && documentReflected(sent.input, latest)) {
        setBlocked(false); setUncertain(false); finishApplied(latest, sent.preview, null); setNotice('이 보정은 이미 반영돼 있습니다. 같은 요청을 다시 저장하지 않았습니다.'); return
      }
      // 단지 찾기로 받은 주택타입 후보는 그대로 두고 지금 공급표 단지의 후보만 새로 받는다.
      const merged = { ...housing, ...nextHousing }
      if (review) { setReview(rebaseReview(review, latest, merged)); edits.reset() }
      setWorkspace(latest); setHousing(merged); setComplexes(names); setBlocked(false); setUncertain(false); setPhase('review')
      setNotice('최신 저장값을 불러왔습니다. 수동 입력은 유지했습니다. 달라진 기존 값과 선택 항목을 비교한 뒤 다시 적용하세요.')
    } catch (cause) { setError(cause instanceof Error ? cause.message : '최신값을 불러오지 못했습니다.') }
    finally { setBusy(false) }
  }
  if (!workspace) return <section className={styles.page}><h1>PDF로 공고 보정</h1>{error ? <div role="alert" className="admin-alert"><p>{error}</p><Button onClick={() => setAttempt(value => value + 1)}>다시 불러오기</Button></div> : <p role="status">공고와 연결 주택형을 불러오는 중…</p>}</section>
  if (workspace.detail.summary.deleted) return <section className={styles.page}><h1>휴지통의 공고입니다.</h1><p>공고를 복구한 뒤 보정하세요.</p><Link to={back}>공고 상세로 돌아가기</Link></section>
  const pending = review ? pendingItems(review, workspace ?? undefined, release) : []
  const changes = review ? pendingChanges(review, workspace) : []
  // 지울 주택형과 검산 경고는 '확인 필요'로 세지 않으므로, 적용 버튼 옆 요약에 따로 보여 모른 채 저장하지 않게 한다.
  const removedCount = review ? removedHousingTypes(review, workspace).length : 0
  const skippedCount = review?.rows.filter((_, index) => removedType(review, index)).length ?? 0
  const warnings = review ? [...workerWarnings, ...missingComplexWarnings(review), ...complexLinkWarnings(review)] : []
  const waitlistOnly = (workspace.detail.data.recruitmentType || release.recruitmentType) === 'WAITLIST'
  const outstanding = review ? reviewChecks(review, warnings, true, waitlistOnly) : []
  const checkCount = outstanding.length
  const emptySupply = !review || !workspace || savesNoSupply(review, workspace)
  const conflicts = review ? areaConflicts(review) : []
  const eligibilityCount = extractedEligibility ? extractedEligibility.groups.reduce((total, group) =>
    total + group.requirements.length + group.qualifications.length, extractedEligibility.exclusions.length) : 0
  const eligibilitySummary = wrongPdf ? '추출한 PDF와 다른 파일' : !pdfHash ? 'PDF 확인 불가' : eligibilityCount
    ? `요건 ${eligibilityCount}개 · ${checkedEligibility === text ? '원문 대조 완료' : '원문 대조 필요'}` : '추출 요건 미확인'
  // 제목으로 미리 고른 유형을 못 보고 공개하지 않게 확인 창에 적는다.
  const publishedAs = (['rentalType', 'recruitmentType'] as const).map((field, at) => {
    const type = release[field] || String(workspace.detail.data[field] ?? '')
    return `${['공급 유형', '모집 유형'][at]}: ${type ? choiceLabel(type, titled[field]) : '없음'}`
  }).join(' · ')
  const preview = impact?.review === review && impact.release === release ? impact.preview : null
  const counts = { changed: 0, new: 0 }
  if (review) for (const cell of applicableCells(review)) if (cell.extracted.state === 'changed' || cell.extracted.state === 'new') counts[cell.extracted.state] += 1
  const empty = `이 영역에는 ‘${filterLabels.find(([key]) => key === filter)?.[1]}’ 항목이 없습니다.`
  const fieldNeed = review ? fieldNeeds(review, workspace, release) : new Map<string, string>()
  const visibleIn = (cells: Review['metadata']) => filter === 'all' || cells.some(cell => cellMatches(cell, filter) || filter === 'pending' && pendingField(cell, fieldNeed))

  const dropProps = phase === 'prepare' ? {
    'data-dragging': dragging,
    onDragOver: (event: DragEvent<HTMLElement>) => { event.preventDefault(); setDragging(true) },
    onDragLeave: () => setDragging(false),
    onDrop: (event: DragEvent<HTMLElement>) => { event.preventDefault(); setDragging(false); chooseLocalPdf(event.dataTransfer.files[0]) },
  } : {}
  const pdfPane = <section className={styles.pdfPane} aria-label="PDF 근거" hidden={mobileView !== 'pdf'} data-pane="pdf" {...dropProps}>
    <header>
      {phase === 'prepare' ? <PdfSource attachments={workspace.detail.attachments?.filter(item => /\.pdf(?:$|[?\s])/i.test(item.fileName)) ?? []} attachmentId={attachmentId}
        onAttachment={value => {
          setLocalPdf(null); setLocalPdfError('')
          if (value !== attachmentId) { setPdf(null); setAttachmentId(value) }
        }}
        localPdf={Boolean(localPdf)} onLocalFile={chooseLocalPdf} pdf={pdf} pdfError={localPdfError || (localPdf ? '' : pdfError)} /> : <>
        <strong title={pdf?.name}>{pdf?.name ?? '공고문 PDF'}</strong>
        {focus && pdf && <button type="button" className={styles.stTextButton} title={focus.quote}
          onClick={() => setFocus({ ...focus, nonce: focus.nonce + 1 })}>근거 {focus.page}쪽으로</button>}
      </>}
    </header>
    {pdf ? <Suspense fallback={<p role="status">PDF 뷰어를 불러오는 중…</p>}><PdfDocumentPreview url={pdf.url} name={pdf.name} focus={focus} /></Suspense> : <p role={pdfError ? 'alert' : 'status'} className={styles.pdfEmpty}>{pdfError || 'PDF를 고르거나 여기에 끌어다 놓으세요.'}</p>}
  </section>
  return <section className={styles.page} data-focused={focused}>
    <header className={styles.heading}>
      <div><Link to={back} aria-label="공고 상세로 돌아가기"><AdminIcon name="arrowLeft" />공고 상세</Link>
        <h1 ref={heading} tabIndex={-1}>PDF로 공고 보정</h1><p className={styles.title} title={workspace.detail.summary.name}>{workspace.detail.summary.name}</p>
        {review && phase !== 'result' && <p className={styles.progress} aria-label="검토 진행">{`주택형 ${review.rows.filter((_, index) => !removedType(review, index) && !rowPendingItems(pending, index).length).length}/${review.rows.filter((_, index) => !removedType(review, index)).length} 확인`}{' · '}<DraftState waiting={Boolean(storedDraft)} status={drafts.status} onRetry={() => void drafts.saveNow()} onReload={() => void reloadDraft()} />{restoredNote && <>{' · '}<span role="status" className={styles.draftState}>{restoredNote}</span></>}</p>}</div>
      <ol aria-label="보정 진행"><li aria-current={phase === 'prepare' ? 'step' : undefined}>PDF 추출</li><li aria-current={phase === 'review' ? 'step' : undefined}>비교·보정</li><li aria-current={phase === 'result' ? 'step' : undefined}>적용 결과</li></ol></header>
    {error && <div role="alert" className={styles.error}><p>{error}</p>{blocked && <Button data-design-system onClick={() => void reload()} disabled={busy}>입력을 유지하고 최신값 비교</Button>}</div>}
    {notice && <div role="status" className={`${styles.notice} ${styles.dismissible}`}><p>{notice}</p><Button data-design-system className={styles.quietButton} onClick={() => setNotice('')}>알림 닫기</Button></div>}
    {draftError && <div role="alert" className={`${styles.error} ${styles.dismissible}`}><p>{draftError}</p><Button data-design-system className={styles.quietButton} onClick={() => setDraftError('')}>알림 닫기</Button></div>}
    {storedDraft && <DraftOffer draft={storedDraft} workspace={workspace} pdfHash={pdfHash} onRestore={restoreDraft} onDiscard={() => void discardDraft()} />}
    {focused && <>
      <div className={styles.mobileSwitch}>
        <Button data-design-system aria-pressed={mobileView === 'pdf'} onClick={() => setMobileView('pdf')}>PDF 보기</Button>
        <Button data-design-system aria-pressed={mobileView === 'review'} onClick={() => setMobileView('review')}>{active ? '검토표 보기' : '추출 보기'}</Button>
      </div>
      <PdfWorkbench pdf={pdfPane} onReturnFocus={returnFocus}>
      {phase === 'prepare' && <div className={styles.reviewPane} hidden={mobileView !== 'review'} data-pane="prepare"><RequestPreparation announcementName={workspace.detail.summary.name} pdf={pdf} extraction={extraction} onExtract={extract} onCancel={() => void cancelExtract()} parsed={parsed} checks={checks} saved={saved} samePdf={saved && pdfHash ? saved.pdfSha256 === pdfHash : null} onLoadSaved={loadSaved} /></div>}
      {active && review &&
      <div ref={reviewPane} className={styles.reviewPane} hidden={mobileView !== 'review'} data-pane="review">
        {checks.some(check => check.matches === false) && <p className={styles.error}>PDF의 {checks.filter(check => check.matches === false).map(check => `${check.label}(${check.pdf})`).join('·')}이 현재 공고와 다릅니다. 이 공고의 PDF로 받은 응답인지 확인하세요.</p>}
        <div data-review-top className={styles.reviewTop}>
          <div className={styles.tabRow}>
            <SectionTabs tabs={sectionTabs(section, pending, eligibilityOpen, eligibilityCount > 0 && checkedEligibility !== text)} onSelect={tab => {
              if (tab.key === 'eligibility') setEligibilityOpen(true)
              else { setEligibilityOpen(false); setSection(tab.key) }
              scrollReviewTop()
            }} />
            {!eligibilityOpen && <div className={styles.filters} role="group" aria-label="검토 항목 필터">{filterLabels.map(([key, label]) => <Button data-design-system key={key} aria-pressed={filter === key} onClick={() => { setFilter(key); scrollReviewTop() }}>{label}{key !== 'all' && ` ${key === 'pending' ? pending.length : counts[key]}`}</Button>)}</div>}
          </div>
          {!eligibilityOpen && section === 'supply' && <SupplyStatus jeonse={jeonse} review={review} workspace={workspace} pending={pending} onNext={nextPending} />}
        </div>
        <fieldset disabled={busy || blocked} className={styles.reviewFields}><div role="tabpanel" id="pdf-review-panel" aria-labelledby="pdf-review-tab-active">
          {eligibilityOpen && <>
            {wrongPdf ? <fieldset disabled className={styles.reviewFields}>
              <p role="alert" className={styles.warningNote}>현재 PDF와 추출에 사용한 파일이 달라 저장된 신청자격만 표시합니다. PDF를 다시 선택해 주세요.</p>
              <EligibilityDraftPanel announcementId={id} pdfSha256={null} />
            </fieldset>
              : <EligibilityDraftPanel announcementId={id} pdfSha256={pdfHash} onEvidence={evidence} extracted={extractedEligibility}
                comparison={eligibilityCount ? { count: eligibilityCount, checked: checkedEligibility === text,
                  onChange: checked => { setCheckedEligibility(checked ? text : null); setError('') } } : undefined}
                extractedAt={saved && saved.pdfSha256 === pdfHash ? saved.createdAt : null}
                warnings={workerWarnings.filter(item => item.startsWith('신청자격'))} />}
          </>}
          {!eligibilityOpen && <>
          {section === 'supply' && <ReviewSupply waitlistOnly={waitlistOnly} jeonse={jeonse} onRegistering={setRegistering} onSave={saveHousingType} saveDisabled={savingBlocked} warnings={warnings} review={review} workspace={workspace} housing={housing} complexes={complexes} filter={filter} empty={empty} onChange={change} onEvidence={evidence} jump={jump} onJump={goTo} rentalType={unconfirmed(workspace) ? release.rentalType || undefined : undefined}
            onRentalType={unconfirmed(workspace) && !workspace!.detail.data.rentalType ? rentalType => setRelease({ ...release, rentalType }) : undefined} onRetryLookup={() => { resolvedWith.current = null; setLookupAttempt(value => value + 1) }} />}
          {section === 'schedule' && <><h2>일정</h2><p>공고문 일정과 같은 지금 일정은 공고문 값으로 고치고, 같은 일정이 없으면 새로 더합니다.</p>{review.extraction.undatedSchedules.length > 0 && <p className={styles.hint}>날짜 없이 안내한 일정: {review.extraction.undatedSchedules.join(' · ')}</p>}<ReviewSchedules review={review} workspace={workspace} filter={filter} empty={empty} onChange={change} onEvidence={evidence} /></>}
          {section === 'reception' && <><h2>접수처·기본정보</h2><p>{unconfirmed(workspace) ? '미확정 공고는 접수 시작일·접수 종료일을 채워야 저장됩니다. 당첨자를 개별 안내하는 공고는 당첨자 발표일을 비워 둘 수 있습니다. 공급·모집 유형은 공개 전 확인에서 선택하세요.' : '임대유형·모집유형·기관·공고명은 현재값을 유지합니다.'} 접수처는 인터넷 접수와 현장 접수처를 따로 저장합니다. PDF 접수처는 접수 방식과 이름이 같은 기존 접수처와 대조하고(아니면 새 접수처로 더함), PDF에 없는 기존 접수처는 빼기를 고르면 지웁니다.</p>{visibleIn(receptionCells(review.reception)) && <h3>접수처</h3>}<ReviewReception review={review} workspace={workspace} needs={fieldNeed} filter={filter} onChange={change} onEvidence={evidence} />{visibleIn(review.metadata) && <h3>공고 기본 일정</h3>}<ReviewCells cells={review.metadata} scope="기본정보" needs={fieldNeed} filter={filter} onChange={metadata => change({ ...review, metadata })} onEvidence={evidence} />{!visibleIn(receptionCells(review.reception)) && !visibleIn(review.metadata) && <p className={styles.hint}>{empty}</p>}</>}
          </>}
        </div></fieldset>
        {unconfirmed(workspace) && <ReleaseCheck value={release} titled={titled} current={{ rentalType: workspace!.detail.data.rentalType, recruitmentType: workspace!.detail.data.recruitmentType }} needs={fieldNeed} disabled={busy || blocked || registering} onChange={setRelease} />}
      </div>}
      </PdfWorkbench>
    </>}
    {phase === 'prepare' && <PreparationFooter ready={Boolean(pdf) && (resumable || parsed.ok && extraction.status === 'done') && !busy} resuming={resumable} needsRepair={extraction.status === 'done' && !parsed.ok} status={extraction.status} onReview={() => void start()} />}
    {active && review && <>
      {/* 화면에서 하단 버튼 위에 놓이므로 문서 순서도 버튼 앞에 둬 Tab 이동이 보이는 순서를 따른다. */}
      {/* 근거는 추출할 때 자동으로 채운다. 원문 URL이 없을 때처럼 저장을 막는 값만 직접 입력하게 한다. */}
      {phase === 'review' && (reasonInput || reasonProblem) && <section className={styles.reason} aria-label="적용 근거 입력"><p role="status" className={styles.error}>{reasonProblem}</p><label>보정 이유<textarea value={reason} maxLength={2000} disabled={busy || blocked} onChange={event => { setReason(event.target.value) }} /></label><label>공식 근거 URL<input value={sourceUrl} maxLength={2048} disabled={busy || blocked} onChange={event => { setSourceUrl(event.target.value) }} /></label><label>근거 쪽<input value={sourcePage} maxLength={100} disabled={busy || blocked} onChange={event => { setSourcePage(event.target.value) }} /></label></section>}
      <SessionNotice status={drafts.status} save={drafts.saveNow} />
      {preview && <section className={styles.impact} aria-label="적용 영향" tabIndex={-1}>
        <div className={styles.actions}><strong>적용 영향</strong>
          <button className={styles.stTextButton} type="button" onClick={() => setImpact(null)}>닫기</button>
        </div>
        <ApplyConfirmBody release={publishedAs} preview={preview} jeonse={jeonse} eligibility={eligibilitySummary} pendingCount={pending.length} checkCount={checkCount} removedCount={removedCount} skippedCount={skippedCount} />
        {conflicts.length > 0 && <><strong className={styles.removalNote}>전용면적이 다른 연결</strong><AreaConflictTable conflicts={conflicts} /></>}
        {outstanding.map(item => <p key={item.key}>{item.message}</p>)}
      </section>}
      <footer className={styles.footer}><div><strong>{changes.length}개 값 반영</strong><span>{changeSummary(changes)}</span>
        <button type="button" className={styles.stTextButton} onClick={() => goTo('eligibility')}>신청자격 · {eligibilitySummary}</button>
        {conflicts.length > 0 && <strong className={styles.removalNote}>전용면적이 다른 연결 {conflicts.length}건</strong>}
        {emptySupply && <strong className={styles.removalNote}>주택형을 추가해야 적용할 수 있습니다.</strong>}{removedCount > 0 && <span className={styles.removalNote}>{`저장하면 주택형 ${removedCount}개를 지웁니다.`}</span>}</div><div className={styles.actions}><Button data-design-system className={styles.quietButton} disabled={!edits.canUndo} onClick={edits.undo} title="되돌리기 (Ctrl/⌘+Z)"><AdminIcon name="undo" />되돌리기</Button><Button data-design-system className={styles.quietButton} disabled={!edits.canRedo} onClick={edits.redo} title="다시 하기 (Ctrl/⌘+Shift+Z)" aria-label="다시 하기"><AdminIcon name="redo" /></Button><Button data-design-system className={styles.secondaryButton} disabled={!canSaveDraft} title={storedDraft ? undecidedDraft : undefined} onClick={() => void drafts.saveNow()}>임시저장</Button>{pending.length > 0 ? <Button data-design-system className={styles.pendingButton} onClick={nextPending}>{`미해결 ${pending.length}개`}<AdminIcon name="chevronDown" /></Button> : !emptySupply && !checkCount && !conflicts.length && (!eligibilityCount || checkedEligibility === text) && <span className={styles.pendingDone}>확인 필요 없음</span>}{checkCount > 0 && <Button data-design-system className={styles.pendingButton} onClick={() => goTo('notices')}>{`검산 경고 ${checkCount}건`}</Button>}<Button data-design-system className={styles.secondaryButton} disabled={busy} onClick={() => { setPhase('prepare'); setMobileView('pdf'); setError('') }}>PDF 다시 선택</Button>
        <Button data-design-system className={styles.secondaryButton} disabled={busy || blocked || emptySupply || Boolean(reasonProblem)} onClick={() => void apply(true)}>적용 영향 보기</Button>
        {unconfirmed(workspace) && <strong className={styles.removalNote}>확정 즉시 공개 · 신규 공고 알림</strong>}
        <Button data-design-system disabled={busy || blocked || emptySupply || Boolean(reasonProblem)} onClick={() => void apply()}>{busy ? '적용 중…' : '보정 내용 적용'}</Button></div></footer>
    </>}
    {phase === 'result' && unchanged && <section className={styles.result}><h2>저장할 변경이 없습니다.</h2><p>PDF와 지금 값이 같아 값은 그대로 두고, 공고문으로 확인한 것으로 남겼습니다.</p><div className={styles.actions}><Link to={back}>공고 상세로 돌아가기</Link>{failureReturn && <Link to={failureReturn}>실패 검토로 돌아가기</Link>}</div></section>}
    {phase === 'result' && !unchanged && <section className={styles.result}><h2>{published ? '공고를 공개했습니다.' : '공고 보정을 적용했습니다.'}</h2><p>{unconfirmed(workspace) ? '선택한 변경을 저장했습니다. 이 공고는 아직 미확정이라 사용자에게 보이지 않습니다. 보정을 다시 적용하면 공개됩니다.' : published ? '사용자에게 공개했습니다. 공개 화면에서 공고와 단지의 현재 공급정보를 확인하세요.' : '선택한 변경을 저장했습니다. 공개 화면에서 공고와 단지의 현재 공급정보를 확인하세요.'}</p>{withoutEligibility && <p className={styles.warningNote}>신청자격 없이 공개했습니다. 아래 신청자격에서 &lsquo;신청자격 반영하기&rsquo;로 다시 반영할 수 있습니다.</p>}<p>보정 저장은 공고 전체 검토 완료와 다릅니다.</p><div className={styles.actions}><Link to={`/announcements/${id}`} target="_blank" rel="noreferrer">공개 공고 확인<NewWindowMark /></Link><Link to={`/admin/announcements/${id}?${supplyParams}`}>저장된 공급정보 확인</Link><Link to={`/admin/announcements/${id}?${historyParams}`}>출처·수정 이력 보기</Link>{failureReturn && <Link to={failureReturn}>실패 검토로 돌아가기</Link>}</div>
      {(typeResult.housingTypes.length > 0 || typeResult.housingTypeWarnings.length > 0) && <section className={styles.renames} aria-labelledby="housing-type-result-title"><h3 id="housing-type-result-title">공고로 갱신한 주택타입</h3><p className={styles.hint}>주택형에 연결한 주택타입의 이름·공급면적·세대수(건설호수)를 이번 공고 값으로 맞췄습니다. 관리자가 직접 고친 값과 더 최근 공고의 값은 유지합니다.</p>
        {typeResult.housingTypes.length > 0 && <details open={typeResult.housingTypes.length <= 8}><summary>{`주택타입 ${typeResult.housingTypes.length}개`}</summary><ul>{typeResult.housingTypes.map(item => <li key={`${item.rowKey}:${item.housingTypeId ?? item.after.name}`}>
          {[typeResult.complexOf?.get(item.rowKey), item.housingTypeId === null ? '새 주택타입' : `「${item.typeName}」 →`, typeValuesLabel(item.after)].filter(Boolean).join(' ')}</li>)}</ul></details>}
        {typeResult.housingTypeWarnings.length > 0 && <ul aria-label="유지한 주택타입 값">{typeResult.housingTypeWarnings.map((warning, index) => <li key={index}>{warning}</li>)}</ul>}</section>}
    </section>}
    {phase === 'result' && <section className={styles.result}>
      <strong>서버 저장 확인 · {unconfirmed(workspace) ? '공개 전' : workspace.detail.summary.announcement?.releaseStatus === 'PUBLISHED' || published ? '공개 중' : '공개 상태 미확인'} · 주택형 {workspace.supply.sheet.housingTypes.length}개</strong>
      <DeliveryResult id={id} />
    </section>}
    {/* 공급정보를 적용한 바로 뒤가 신청자격 초안을 만들 때라, 적용 결과 아래에 신청자격 패널을 둔다. */}
    {phase === 'result' && <section className={styles.result}><EligibilityDraftPanel announcementId={id} pdfSha256={pdfHash} applied={appliedEligibility} /></section>}
    {confirmDialog}
  </section>
}

function typeValuesLabel(values: JsonPreview['housingTypes'][number]['after']) {
  const won = (value: number | null | undefined) => typeof value === 'number' ? `${value.toLocaleString('ko-KR')}원` : '미확인'
  return [`이름 ${values.name}`, `공급면적 ${values.supplyArea ?? '미확인'}㎡`, `세대수 ${values.householdCount ?? '미확인'}`,
    ...(values.basicDeposit != null || values.basicMonthlyRent != null ? [`기본 보증금 ${won(values.basicDeposit)} · 월 ${won(values.basicMonthlyRent)}`] : [])].join(' · ')
}

/**
 * 적용 확인 창의 본문. 서버 미리보기가 돌려준 값(바뀌는 기본정보·공급정보·일정·주택타입, 단지 이름 변경, 공개 여부)과
 * 화면에 남은 미해결·검산 경고·지울 주택형 수만 적는다.
 */
function ApplyConfirmBody({ release, preview, jeonse, eligibility, pendingCount, checkCount, removedCount, skippedCount }: { release: string; eligibility: string; preview: JsonPreview; jeonse: boolean; pendingCount: number; checkCount: number; removedCount: number; skippedCount: number }) {
  // 단지 이름 변경은 서버가 주의 문장으로만 알린다. 휴지통으로 옮길 숫자 형명 주택타입은 서버가 따로 내려준다.
  const renames = preview.warnings.filter(warning => warning.startsWith('단지 이름 '))
  const replacedTypes = preview.supply?.replacedHousingTypes ?? []
  const supplyChanges = preview.supply ? supplyDifferences(preview.supply.before, preview.supply.after) : []
  // 주택형을 이으면 줄 순서가 함께 밀려 모든 주택형에 순서 변경이 생긴다. 고친 값이 묻히지 않게 한 문장으로만 알린다.
  // 새 주택형은 따로 한 줄씩 보이고, 관리자가 읽을 수 없는 내부 번호(필지·주택타입)는 값 대신 뜻만 적는다.
  const values = supplyChanges.filter(change => ![orderField, parcelField].includes(change.field) && !change.addedType)
    .map(change => change.field === linkedTypeField ? { ...change, before: change.before === '없음' ? '없음' : '지금 연결', after: change.after === '없음' ? '없음' : '단지에 있는 다른 주택형' } : change)
  const after = preview.supply?.after, known = new Set(preview.supply?.before.housingTypes.map(type => type.key))
  const missing = after ? missingSupply(after, jeonse) : []
  const changes = [
    ...(preview.fields.length ? [`기본정보 ${preview.fields.length}개 값을 바꿉니다.`] : []),
    ...(preview.supply ? [`공급정보를 바꿉니다(주택형 ${preview.supply.before.housingTypes.length}개 → ${preview.supply.after.housingTypes.length}개).`] : []),
    ...(supplyChanges.some(change => change.field === orderField) ? ['주택형 순서가 바뀝니다.'] : []),
    ...(preview.schedules.length ? [`일정 ${preview.schedules.length}개를 저장합니다.`] : []),
    ...(preview.housingTypes.length ? [`단지의 주택타입 ${preview.housingTypes.length}개를 이 공고 값으로 맞춥니다.`] : []),
    ...renames,
    ...replacedTypes,
  ]
  return <>
    {preview.publishes && <p className={styles.warningNote}>이 공고는 미확정이라 적용하면 곧바로 사용자 화면에 공개되고 신규 공고 알림이 나갑니다.</p>}
    {preview.publishes && <p>{release}</p>}
    <p>신청자격 · {eligibility} · 적용 시 함께 반영을 시도합니다.</p>
    {!preview.publishes && <p>신규 공고 알림을 보내지 않습니다.</p>}
    {preview.unchanged ? <p>PDF와 지금 값이 같아 값은 바뀌지 않습니다. 공고문으로 확인한 기록만 남깁니다.</p>
      : changes.length > 0 && <ul>{changes.map((change, index) => <li key={index}>{change}</li>)}</ul>}
    {skippedCount > 0 && <p className={styles.warningNote}>{`공고문의 주택형 ${skippedCount}개는 삭제해 저장하지 않습니다.`}</p>}
    {missing.map(text => <p key={text} className={styles.warningNote}>{text}</p>)}
    {after && <AddedTypesSummary sheet={after} types={after.housingTypes.filter(type => !known.has(type.key))} />}
    {values.length > 0 && <div className={styles.confirmChanges}><strong>{`공급정보에서 바뀌는 값 ${values.length}개`}</strong><SupplyChangeTable changes={values} /></div>}
    {preview.housingTypeWarnings.map((item, index) => <p key={index}>{item}</p>)}
    {removedCount > 0 && <p>{`주택형 ${removedCount}개를 지웁니다.`}</p>}
    {(pendingCount > 0 || checkCount > 0) && <p>{`남은 확인: ${[pendingCount > 0 ? `미해결 ${pendingCount}개` : '', checkCount > 0 ? `검산 경고 ${checkCount}건` : ''].filter(Boolean).join(', ')}. 이대로 적용합니다.`}</p>}
    <p>적용한 뒤에는 되돌리기 기능이 없습니다.</p>
  </>
}

const changeSections: PendingChange['section'][] = ['기본정보', '접수처', '공급정보', '일정']
function changeSummary(changes: PendingChange[]) {
  return changeSections.map(section => `${section} ${changes.filter(change => change.section === section).length}`).join(' · ')
}



const undecidedDraft = '임시저장 안 됨 · 위 임시저장본을 복원하거나 폐기하세요'
function DraftState({ status, waiting, onRetry, onReload }: { status: DraftStatus; waiting: boolean; onRetry: () => void; onReload: () => void }) {
  const time = (value: string) => new Date(value).toLocaleTimeString('ko-KR', { hour: '2-digit', minute: '2-digit' })
  if (status.state === 'conflict') return <span role="alert" className={styles.draftFailed}>임시저장 멈춤: 다른 탭/세션에서 더 최신 초안이 저장됐습니다. 이 화면의 편집은 그대로 남아 있습니다. <Button data-design-system className={styles.quietButton} onClick={onReload}>최신 초안 불러오기</Button></span>
  if (waiting) return <span className={styles.draftFailed}>{undecidedDraft}</span>
  if (status.state === 'failed') return <span className={styles.draftFailed}>임시저장 실패 <Button data-design-system className={styles.quietButton} onClick={onRetry}>다시 시도</Button></span>
  const label = status.state === 'saving' ? '저장 중…' : status.state === 'saved' ? `저장됨 ${time(status.at)}` : status.state === 'pending' ? '저장 대기' : '임시저장 전'
  return <span className={styles.draftState} aria-label={`임시저장 상태: ${label}`}>{label}</span>
}

/** 저장된 초안을 복원할지 폐기할지 고르게 한다. 초안 뒤 공고가 바뀌었거나 다른 PDF였으면 무엇이 다른지 먼저 보여 준다. */
function DraftOffer({ draft, workspace, pdfHash, onRestore, onDiscard }: { draft: CorrectionDraft; workspace: JsonWorkspace; pdfHash: string; onRestore: () => void; onDiscard: () => void }) {
  const changes = draft.stale ? baseSheetChanges(draft.payload.baseSheet, workspace.supply.sheet) : []
  const otherPdf = Boolean(draft.pdfSha256 && pdfHash && draft.pdfSha256 !== pdfHash)
  const at = new Date(draft.updatedAt).toLocaleString('ko-KR')
  return <section className={styles.draftOffer} role="region" aria-label="임시저장한 작업">
    <p><strong>임시저장한 작업이 있습니다.</strong> {at} 저장 · {draft.payload.pdfName || 'PDF 이름 없음'} · 주택형 {draft.payload.review.rows.length}개</p>
    {draft.stale && <div className={styles.warningNote}><p><strong>경고</strong> 초안을 저장한 뒤 공고 데이터가 바뀌었습니다{changes.length ? '.' : '(공급표 밖의 기본정보·일정이 바뀌었거나 이미 적용한 초안입니다).'} 복원하면 최신 기존 값에 맞춰 다시 비교합니다.</p>
      {changes.length > 0 && <details open={changes.length <= 5}><summary>{`바뀐 주택형 ${changes.length}개`}</summary><ul aria-label="초안 뒤 바뀐 주택형">{changes.map(change => <li key={change}>{change}</li>)}</ul></details>}</div>}
    {otherPdf && <div className={styles.warningNote}><p><strong>경고</strong> {`초안은 지금 열린 PDF와 다른 파일(SHA-256 ${draft.pdfSha256!.slice(0, 8)}…)로 작업했습니다. 근거 쪽 번호가 맞지 않을 수 있습니다.`}</p></div>}
    <div className={styles.actions}><Button data-design-system onClick={onRestore}>임시저장본 복원</Button><Button data-design-system className={styles.secondaryButton} onClick={onDiscard}>임시저장본 폐기</Button></div>
  </section>
}

/** GH·SH 원천으로 만든 공고는 관리자가 PDF 보정을 적용하기 전까지 사용자에게 보이지 않는다. */
/** 공고문 단지 개요에는 주소가 있는데 공급표에 없는 단지. 공급표를 빠뜨렸을 수 있어 자동 공개도 보류한다. */
function missingComplexWarnings(review: Review) {
  const missing = review.resolutions?.missingFromSheet ?? []
  return missing.length ? [`공고문 단지 개요의 ${missing.join(', ')} 단지가 공급표에 없습니다. 공급표에 빠진 단지가 있는지 확인하세요.`] : []
}
function unconfirmed(workspace: JsonWorkspace | null) {
  return workspace?.detail.summary.announcement?.releaseStatus === 'UNCONFIRMED'
}

/** '현재값 유지' 옵션 이름. 지금 값이 무엇인지 함께 보이고, 값이 없으면 골라야 한다고 알린다. */
function keepLabel(current: unknown) {
  return typeof current === 'string' && current ? `현재값 유지 (${labels[current] ?? current})` : '현재값 없음 · 고르세요'
}
/** 공고 제목으로 미리 고른 값은 관리자가 확인할 수 있게 밝힌다. */
const choiceLabel = (type: string, titled: string) => `${labels[type] ?? type}${type === titled ? ' (제목 기준)' : ''}`
function ReleaseCheck({ value, titled, current, needs, disabled, onChange }: { value: ReleaseChoice; titled: ReleaseChoice; current: { rentalType: unknown; recruitmentType: unknown }; needs: Map<string, string>; disabled: boolean; onChange: (next: ReleaseChoice) => void }) {
  return <section className={styles.releaseCheck} aria-label="공개 전 확인"><h2>공개 전 확인</h2>
    <p className={styles.hint}>미확정 공고라 아직 사용자에게 보이지 않습니다. 보정을 적용하면 곧바로 공개되고 신규 공고 알림과 신청자격도 함께 반영됩니다. 적용하려면 접수처·기본정보에서 접수 시작일·접수 종료일을 채우고, 여기서 공급·모집 유형을 정하고, 주택형을 단지에 연결해야 합니다.</p>
    <label>공급 유형<select data-review-id="release:rentalType" aria-invalid={needs.has('release:rentalType')} title={needs.get('release:rentalType')} value={value.rentalType} disabled={disabled} onChange={event => onChange({ ...value, rentalType: event.target.value })}><option value="">{keepLabel(current.rentalType)}</option>{rentals.map(type => <option key={type} value={type}>{choiceLabel(type, titled.rentalType)}</option>)}</select></label>
    <label>모집 유형<select data-review-id="release:recruitmentType" aria-invalid={needs.has('release:recruitmentType')} title={needs.get('release:recruitmentType')} value={value.recruitmentType} disabled={disabled} onChange={event => onChange({ ...value, recruitmentType: event.target.value })}><option value="">{keepLabel(current.recruitmentType)}</option>{['NEW', 'WAITLIST', 'ETC'].map(type => <option key={type} value={type}>{choiceLabel(type, titled.recruitmentType)}</option>)}</select></label>
  </section>
}
