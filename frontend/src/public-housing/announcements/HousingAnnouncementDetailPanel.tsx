import { BookmarkButton } from '../../user/bookmarks/BookmarkButton'
import { DetailFeedbackLink } from '../../feedback/DetailFeedbackLink'
import { captureProductEvent } from '../../analytics/productAnalytics'
import { detailVisitId, useDetailScrollAnalytics } from '../detail/detailAnalytics'
import { toHttpUrl } from '../../housing/httpUrl.ts'
import { type KeyboardEvent, type ReactNode, type RefObject, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { DetailCloseButton } from '../detail/DetailPrimitives.tsx'
import { AttachmentDialog, AttachmentList, type HousingAnnouncementDetailAttachment } from '../documents/AnnouncementAttachments.tsx'
import { EligibilityComparisonSection, type EvidenceTarget } from './EligibilityComparisonSection'
import type { PdfFocus } from '../documents/PdfDocumentPreview.tsx'
import { useConditions } from '../../user/conditions/ConditionsContext'
import { hasAttachmentUrl } from '../../housing/announcementAttachments.ts'
import { isCorrectedAnnouncement, readableAnnouncementTitle } from '../../housing/announcementTitle.ts'
import { agencyLabel, agencyLabelBesideLogo } from '../../housing/agencyLabel'
import { regionSummary } from '../../housing/regionLabel.ts'
import { AnnouncementStatusBadge } from '../../design-system/components/AnnouncementStatusBadge.tsx'
import { Icon } from '../../design-system/components/Icon.tsx'
import { Button } from '../../design-system/components/Button.tsx'
import type {
  AnnouncementApplicationSchedule,
  AnnouncementHousingType,
  AnnouncementHome,
  AnnouncementSupplyComplex,
  AnnouncementSupplyTarget,
} from '../../housing/publicHousing.ts'
import { groupAnnouncementSupplyRows } from './announcementDetailPresentation.ts'
import { MISSING_DATA_LABEL } from '../../housing/missingData'
import { AnnouncementCoreSection } from './AnnouncementCoreSection'
import { AnnouncementComplexHousing } from './AnnouncementComplexHousing'
import { isComparisonUnavailable, isEligibilityUnread } from './supplyEligibility'
import { useEligibilityGuide } from './useEligibilityGuide'
import { usePastResults } from './usePastResults'
import { AnnouncementReceptionSection } from './AnnouncementReceptionSection'
import { AnnouncementScheduleSection } from './AnnouncementScheduleSection'
import { CorrectionBadge } from './CorrectionBadge'
import { SaveSuggestion } from './SaveSuggestion'
import { NotificationInterestButton } from '../../notifications/interest/NotificationInterest'
import { DetailPanelHeader } from '../detail/DetailPanelHeader'
import panelStyles from '../detail/DetailPanel.module.css'
import styles from './HousingAnnouncementDetailPanel.module.css'

export interface HousingAnnouncementDetailReceptionPlace {
  readonly name: string | null
  readonly methodLabel: string
  readonly address: string | null
  readonly phoneNumber: string | null
  readonly url: string | null
  readonly guidance: string | null
}

export interface HousingAnnouncementDetailSchedule {
  readonly scheduleId: string
  readonly complexName?: string | null
  readonly type: string | null
  readonly typeLabel: string
  readonly name: string | null
  readonly startAt: string | null
  readonly endAt: string | null
}

export interface HousingAnnouncementDetailSupplyRow {
  readonly complexes?: readonly AnnouncementSupplyComplex[]
  /** 이 행으로 모집하는 집. 집마다 면적과 금액이 다른 매입임대에만 있다. */
  readonly homes?: readonly AnnouncementHome[]
  /** 집들을 묶어 신청받는 주택군인지 */
  readonly homesGrouped?: boolean
  /** 이 줄이 집 한 채일 때 그 집 */
  readonly home?: AnnouncementHome
  readonly exclusiveArea?: number | null
  readonly supplyArea?: number | null
  readonly corrected?: boolean
  readonly sharedRecruitment?: { readonly id: number; readonly householdCount: number | null } | null
  readonly supplyRowId: string
  readonly sourceComplexName: string | null
  readonly sourceHousingTypeName: string | null
  readonly displayHousingTypeName?: string | null
  readonly complex: AnnouncementSupplyComplex | null
  readonly housingType: AnnouncementHousingType | null
  readonly occupancyExpectedYearMonth: string | null
  readonly totalSupplyHouseholdCount: number | null
  /** 이 줄의 전용면적으로 나눈 한 달 공용관리비 */
  readonly maintenanceFee?: number | null
  readonly targets: readonly AnnouncementSupplyTarget[]
}

export interface HousingAnnouncementDetailData {
  readonly announcementId: string
  readonly publicationTypeLabel: string
  readonly correctionOrCancellationReason: string | null
  readonly applicationStatus: string | null
  readonly applicationStatusLabel: string
  readonly rentalTypeLabel: string
  readonly title: string | null
  readonly regionNames: readonly string[]
  readonly agencyCode: string | null
  readonly agencyName: string | null
  readonly publishedAt: string | null
  readonly viewCount: number
  readonly applicationStartAt: string | null
  readonly applicationEndAt: string | null
  readonly dDay: number | null
  readonly winnerAnnouncementAt: string | null
  readonly targets: readonly string[]
  readonly supplyComplexCount: number
  readonly supplyHouseholdCount: number | null
  /** 표에 실린 모집 수가 모두 예비입주자 수다. 모집수를 '예비입주자 N명'으로 보인다. */
  readonly waitlistOnly?: boolean
  readonly documentLinkUrl: string | null
  readonly receptionPlaces: readonly HousingAnnouncementDetailReceptionPlace[]
  readonly schedules: readonly HousingAnnouncementDetailSchedule[]
  readonly applicationSchedules?: readonly AnnouncementApplicationSchedule[]
  readonly attachments: readonly HousingAnnouncementDetailAttachment[]
  readonly supplyRows: readonly HousingAnnouncementDetailSupplyRow[]
  /** false면 공고문 확인 전이라 공급정보가 없다. 없으면 확인한 정보로 본다. */
  readonly supplyConfirmed?: boolean
}

/** 공고에서 단지를 열어 보고 돌아왔을 때 이어서 볼 자리 */
export interface AnnouncementReadingPosition {
  readonly announcementId: string
  readonly target: string | null
  /** 단지가 많은 공고에서 고른 시·군·구 */
  readonly district: string | null
  /** 단지 상세에서 열었을 때 그 단지. 매입임대는 이 건물이 든 신청 단위를 고른 채로 연다. */
  readonly fromComplexId?: string
  /** 지역을 고르지 않고 모든 단지를 펼쳤는지 */
  readonly showsAll?: boolean
  readonly scrollTop: number
}

export interface HousingAnnouncementDetailPanelProps {
  readonly initialPosition?: AnnouncementReadingPosition | null
  /** 단지 상세로 넘어가기 직전의 자리를 알린다 */
  readonly onLeave?: (position: AnnouncementReadingPosition) => void
  /** 단지 줄에 마우스를 올리거나 뗐을 때 */
  readonly onComplexHover?: (complexId: string | null) => void
  /** 고른 지역의 단지들. 전체로 되돌리면 null */
  readonly onDistrictChange?: (complexIds: readonly string[] | null) => void
  readonly returnToMyPage?: boolean
  readonly detail: HousingAnnouncementDetailData
  readonly onClose: () => void
  readonly backButton?: ReactNode
  readonly onOpenComplex?: (complexId: string) => void
  /** 내 조건에 맞는 공고만 남긴 목록으로 보낸다 */
  readonly onBrowseMatched?: () => void
}

export function HousingAnnouncementDetailPanel({
  returnToMyPage,
  detail,
  onClose,
  onOpenComplex,
  backButton,
  initialPosition,
  onLeave,
  onComplexHover,
  onDistrictChange,
  onBrowseMatched,
}: HousingAnnouncementDetailPanelProps) {
  const [target, setTarget] = useState(initialPosition?.target ?? null)
  const [showsAll, setShowsAll] = useState(initialPosition?.showsAll ?? false)
  const initialPositionRef = useRef(initialPosition)
  const scrollAnalytics = useDetailScrollAnalytics('ANNOUNCEMENT', detail.announcementId)
  const scrollRef = useRef<HTMLDivElement>(null)
  const groups = useMemo(
    () => groupAnnouncementSupplyRows(detail.supplyRows),
    [detail.supplyRows],
  )
  const [district, setDistrict] = useState(() =>
    groups.find(({ unit, complexId }) => unit !== undefined && complexId === initialPosition?.fromComplexId)?.unit?.name
      ?? initialPosition?.district ?? null)
  const eligibilityUnread = isEligibilityUnread(groups)
  const { guide, failed: guideFailed } = useEligibilityGuide(detail.announcementId)
  const pastResults = usePastResults(detail.announcementId, detail.agencyCode === 'LH' && detail.supplyRows.some(({ homes }) => (homes?.length ?? 0) > 0))
  // 안내를 받았으면 회원의 비교와 같은 값으로, 비교할 수 있는 공고인지 안다.
  const notComparable = guide === undefined ? isComparisonUnavailable(groups) : guide === null
  const [attachmentAnnouncementId, setAttachmentAnnouncementId] = useState<string | null>(null)
  const announcementFiles = detail.attachments.filter((attachment) =>
    attachment.fileTypeLabel.includes('공고문') && hasAttachmentUrl(attachment))
  const primaryAttachment = announcementFiles.find((attachment) => /\.pdf$/i.test(attachment.fileName?.trim() ?? ''))
    ?? announcementFiles.find((attachment) => /\.hwpx?$/i.test(attachment.fileName?.trim() ?? ''))
    ?? announcementFiles[0]
  const [evidence, setEvidence] = useState<{ readonly announcementId: string; readonly attachment: HousingAnnouncementDetailAttachment; readonly focus: PdfFocus | null } | null>(null)
  const [documentReadId, setDocumentReadId] = useState<string | null>(null)
  const { notify } = useConditions()
  // 비교하거나 입력할 것이 남아 있으면 위의 비교 상자가 먼저 할 일이라, 아래 버튼은 주색을 쓰지 않는다.
  const [comparisonLeads, setComparisonLeads] = useState(false)
  // 근거의 원문 파일이 첨부에 있으면 그 파일, 없으면 대표 공고문을 근거 쪽으로 연다.
  const openEvidence = ({ evidence: ref, label }: EvidenceTarget) => {
    const normalize = (name: string) => name.replace(/\s/g, '').toLowerCase()
    const matched = ref.fileName
      ? detail.attachments.find((attachment) => hasAttachmentUrl(attachment) && attachment.fileName && normalize(attachment.fileName) === normalize(ref.fileName ?? ''))
      : undefined
    const attachment = matched ?? primaryAttachment
    const pdf = Boolean(attachment && /\.pdf$/i.test(attachment.fileName?.trim() ?? ''))
    if (!pdf) notify(`공고문 ${ref.page}쪽을 확인해 주세요`)
    if (!attachment) return
    setEvidence({ announcementId: detail.announcementId, attachment, focus: pdf ? { page: ref.page, query: ref.location ?? label, nonce: Date.now() } : null })
  }
  const title = (detail.title && readableAnnouncementTitle(detail.title)) ?? MISSING_DATA_LABEL
  const titleId = `announcement-detail-title-${detail.announcementId}`
  const headingRef = useRef<HTMLHeadingElement>(null)

  useLayoutEffect(() => {
    const position = initialPositionRef.current
    if (scrollRef.current) scrollRef.current.scrollTop = position?.announcementId === detail.announcementId ? position.scrollTop : 0
    headingRef.current?.focus({ preventScroll: true })
  }, [detail.announcementId])

  function handlePanelKeyDown(event: KeyboardEvent<HTMLElement>) {
    if (event.key !== 'Escape') {
      return
    }
    event.stopPropagation()
    onClose()
  }

  return (
    <aside
      className={panelStyles.panel}
      aria-label={`${title} 상세 정보`}
      onKeyDown={handlePanelKeyDown}
    >
      <AnnouncementHeader
        returnToMyPage={returnToMyPage}
        backButton={backButton}
        detail={detail}
        title={title}
        titleId={titleId}
        headingRef={headingRef}
        onClose={onClose}
      />

      <div
        ref={scrollRef}
        {...scrollAnalytics}
        className={panelStyles.scroll}
        role="region"
        aria-label={`${title} 상세 내용`}
        tabIndex={0}
      >
        <EligibilityComparisonSection detail={detail} unread={notComparable} onOpenEvidence={openEvidence} onBrowseMatched={onBrowseMatched} onLeadingChange={setComparisonLeads} />
        <AnnouncementCoreSection detail={detail} groups={groups} eligibilityUnread={eligibilityUnread} />
        <ReasonNotice key={`reason:${detail.announcementId}`} detail={detail} />
        <AnnouncementScheduleSection detail={detail} complexes={groups} />
        {detail.receptionPlaces.length > 0
          ? <AnnouncementReceptionSection places={detail.receptionPlaces} />
          : <UnknownReception detail={detail} />}
        <AnnouncementComplexHousing
          key={`complex-housing:${detail.announcementId}`}
          groups={groups}
          rentalTypeLabel={detail.rentalTypeLabel}
          waitlistOnly={detail.waitlistOnly === true}
          supplyConfirmed={detail.supplyConfirmed !== false}
          sourceUrl={detail.documentLinkUrl}
          linkedComplexCount={detail.supplyComplexCount}
          target={target}
          onTargetChange={setTarget}
          district={district}
          onDistrictChange={(name, complexIds) => { setDistrict(name); onDistrictChange?.(complexIds) }}
          showsAll={showsAll}
          onShowAll={() => setShowsAll(true)}
          ranked={detail.schedules.some(({ name }) => name?.includes('순위'))}
          guide={guide} guideFailed={guideFailed}
          pastResults={pastResults}
          onOpenDocument={primaryAttachment && ((page) => page === undefined ? setAttachmentAnnouncementId(detail.announcementId)
            : openEvidence({ evidence: { page, location: null, fileName: null }, label: '' }))}
          onComplexHover={onComplexHover}
          onOpenComplex={onOpenComplex && ((complexId) => {
            onComplexHover?.(null)
            onLeave?.({ announcementId: detail.announcementId, target, district, showsAll, scrollTop: scrollRef.current?.scrollTop ?? 0 })
            onOpenComplex(complexId)
          })}
        />
        <div>
          {!showsSourceInReception(detail) && <SourceLink detail={detail} />}
          <AttachmentList key={detail.announcementId} announcementId={detail.announcementId} attachments={detail.attachments} />
        </div>
        <DetailFeedbackLink target={{ resource: 'ANNOUNCEMENT', id: Number(detail.announcementId), name: title }} />
      </div>

      {documentReadId === detail.announcementId && <SaveSuggestion key={detail.announcementId} announcementId={detail.announcementId} name={title} />}
      <DetailActions detail={detail} name={title} hasAnnouncementFile={primaryAttachment !== undefined} quiet={comparisonLeads}
        onOpenAttachments={() => setAttachmentAnnouncementId(detail.announcementId)} />
      {attachmentAnnouncementId === detail.announcementId && primaryAttachment && (
        <AttachmentDialog key={detail.announcementId} announcementId={detail.announcementId} attachments={[primaryAttachment]}
          onClose={() => { setAttachmentAnnouncementId(null); setDocumentReadId(detail.announcementId) }} />
      )}
      {evidence?.announcementId === detail.announcementId && (
        <AttachmentDialog key={`evidence:${evidence.focus?.nonce ?? evidence.attachment.attachmentId}`} announcementId={detail.announcementId}
          attachments={[evidence.attachment]} initialAttachmentId={evidence.attachment.attachmentId} focus={evidence.focus}
          onClose={() => { setEvidence(null); setDocumentReadId(detail.announcementId) }} />
      )}
    </aside>
  )
}

function AnnouncementHeader({ returnToMyPage, backButton, detail, title, titleId, headingRef, onClose }: {
  returnToMyPage?: boolean
  detail: HousingAnnouncementDetailData
  title: string
  titleId: string
  headingRef: RefObject<HTMLHeadingElement | null>
  backButton?: ReactNode
  onClose: () => void
}) {
  const context = [
    regionSummary(detail.regionNames),
    detail.rentalTypeLabel === MISSING_DATA_LABEL ? null : detail.rentalTypeLabel,
    agencyLabelBesideLogo(detail.agencyCode, detail.agencyName),
  ].filter(Boolean).join(' · ')
  const cancelled = detail.applicationStatus === 'CANCELLED' || detail.publicationTypeLabel === '취소공고'
  return (
    <DetailPanelHeader agencyCode={detail.agencyCode} context={context} titleId={titleId} title={title} headingRef={headingRef} backButton={backButton}
      badges={<>
        {detail.applicationStatus !== null && <AnnouncementStatusBadge label={detail.applicationStatusLabel}
          tone={statusTone(detail.applicationStatus)} countdown={null} />}
        {!cancelled && isCorrected(detail) && <CorrectionBadge />}
        {cancelled && detail.applicationStatus !== 'CANCELLED' && <AnnouncementStatusBadge label="공고취소" tone="cancelled" countdown={null} />}
      </>}
      actions={<>
        <BookmarkButton type="ANNOUNCEMENT" targetId={detail.announcementId} name={title} iconOnly size="md" />
        <DetailCloseButton label="공고 상세 닫기" onClose={onClose} returnToMyPage={returnToMyPage} />
      </>} />
  )
}

const REASON_PREVIEW_LENGTH = 110

function ReasonNotice({ detail }: { detail: HousingAnnouncementDetailData }) {
  const [open, setOpen] = useState(false)
  if (!detail.correctionOrCancellationReason?.trim()) return null
  const reason = readableReason(detail.correctionOrCancellationReason)
  // 긴 정정문이 단지와 주택형을 밀어내지 않게 앞부분만 먼저 보인다.
  const long = reason.length > REASON_PREVIEW_LENGTH || reason.split('\n').length > 3
  const label = detail.publicationTypeLabel === '취소공고' ? '취소 사유' : '정정 내용'
  return (
    <section className={styles.reason} aria-label={label}>
      <h3>{label}</h3>
      <p data-clamped={(long && !open) || undefined}>{reason}</p>
      {long && <button type="button" aria-expanded={open} aria-label={`${label} ${open ? '접기' : '모두 보기'}`} onClick={() => setOpen((value) => !value)}>
        {open ? '접기' : '모두 보기'}<Icon name="down" size={16} />
      </button>}
    </section>
  )
}

/** 원문이 한 줄로 이어 붙인 '1. … 2. … ※ …'을 항목마다 줄을 바꿔 보인다. */
function readableReason(reason: string) {
  return reason.trim().replace(/^■\s*/, '').replace(/\s+(?=(?:\d{1,2}\. |[※■*]\s))/g, '\n')
}

/** 접수처 자료가 없는 공고. 어디서 신청하는지 모른 채 끝나지 않게 원문으로 바로 보낸다. */
function UnknownReception({ detail }: { detail: HousingAnnouncementDetailData }) {
  if (!showsSourceInReception(detail)) return null
  return <section className={styles.unknownReception} aria-label="신청 방법">
    <h3>신청 방법</h3>
    <p>접수처·제출 서류는 {agencyLabel(detail.agencyCode, detail.agencyName) ?? '공고'} 사이트에서 확인해 주세요.</p>
    <SourceLink detail={detail} />
  </section>
}

function showsSourceInReception(detail: HousingAnnouncementDetailData) {
  return detail.receptionPlaces.length === 0 && toHttpUrl(detail.documentLinkUrl) !== null
    && detail.applicationStatus !== 'CLOSED' && detail.applicationStatus !== 'CANCELLED'
}

function SourceLink({ detail }: { detail: HousingAnnouncementDetailData }) {
  const sourceUrl = toHttpUrl(detail.documentLinkUrl)
  if (!sourceUrl) return null
  const agency = agencyLabel(detail.agencyCode, detail.agencyName)
  return <a className={styles.sourceLink} href={sourceUrl} target="_blank" rel="noreferrer"
    onClick={(event) => captureSourceClick(detail, event.currentTarget)}>{agency ? `${agency} 공고 보기` : '공고 사이트 보기'}</a>
}

/** 접수 전에는 잊지 않게 알림을, 접수가 시작된 뒤에는 신청에 필요한 공고문을 먼저 권한다. */
function DetailActions({ detail, name, hasAnnouncementFile, quiet, onOpenAttachments }: {
  detail: HousingAnnouncementDetailData
  name: string
  hasAnnouncementFile: boolean
  /** 화면의 다른 버튼이 주 행동일 때 */
  quiet: boolean
  onOpenAttachments: () => void
}) {
  const notifyFirst = detail.applicationStatus === 'BEFORE_APPLICATION'
  const documentButton = <Button size="lg" variant={notifyFirst || quiet ? 'secondary' : 'primary'} disabled={!hasAnnouncementFile}
    onClick={onOpenAttachments}>공고문 보기</Button>
  const notifyButton = <NotificationInterestButton target={{ type: 'ANNOUNCEMENT', id: detail.announcementId, name }}
    source="ANNOUNCEMENT_DETAIL" appearance={notifyFirst && !quiet ? 'primary' : 'secondary'} />
  return (
    <footer className={panelStyles.actions}>
      {notifyFirst ? <>{notifyButton}{documentButton}</> : <>{documentButton}{notifyButton}</>}
    </footer>
  )
}

/** 공고 원문 사이트로 나가는 링크를 눌렀을 때의 집계. 화면 아래 링크와 공고문 확인 중 안내의 링크가 함께 쓴다. */
function captureSourceClick(detail: HousingAnnouncementDetailData, link: HTMLAnchorElement) {
  captureProductEvent('announcement_source_clicked', { announcement_id: detail.announcementId,
    detail_visit_id: detailVisitId(link) })
}

function isCorrected(detail: HousingAnnouncementDetailData) {
  return detail.publicationTypeLabel === '정정공고'
    || isCorrectedAnnouncement({ publicationType: null, title: detail.title })
}

function statusTone(value: string | null) {
  if (value === 'APPLYING') return 'applying'
  if (value === 'BEFORE_APPLICATION') return 'upcoming'
  if (value === 'CANCELLED') return 'cancelled'
  return 'closed'
}
