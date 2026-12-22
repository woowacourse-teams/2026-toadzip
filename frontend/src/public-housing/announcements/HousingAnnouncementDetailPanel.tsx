import { BookmarkButton } from '../../user/bookmarks/BookmarkButton'
import { DetailFeedbackLink } from '../../feedback/DetailFeedbackLink'
import { captureProductEvent } from '../../analytics/productAnalytics'
import { detailVisitId, useDetailScrollAnalytics } from '../detail/detailAnalytics'
import { toHttpUrl } from '../../housing/httpUrl.ts'
import {
  type KeyboardEvent,
  type RefObject,
  type ReactNode,
  useCallback,
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
} from 'react'
import {
  DetailCloseButton,
  DetailFact,
  DetailFacts,
  DetailSection,
} from '../detail/DetailPrimitives.tsx'
import { AttachmentDialog, AttachmentList, type HousingAnnouncementDetailAttachment } from '../documents/AnnouncementAttachments.tsx'
import { EligibilityComparisonSection, type EvidenceTarget } from './EligibilityComparisonSection'
import type { PdfFocus } from '../documents/PdfDocumentPreview.tsx'
import { useConditions } from '../../user/conditions/ConditionsContext'
import { hasAttachmentUrl } from '../../housing/announcementAttachments.ts'
import { AnnouncementStatusBadge } from '../../design-system/components/AnnouncementStatusBadge.tsx'
import { ApplicationScheduleGroups } from './ApplicationScheduleGroups'
import type {
  AnnouncementApplicationSchedule,
  AnnouncementHome,
  AnnouncementHousingType,
  AnnouncementSupplyComplex,
  AnnouncementSupplyTarget,
} from '../../housing/publicHousing.ts'
import {
  groupAnnouncementSupplyRows,
  type HousingAnnouncementSupplyComplexGroup,
} from './announcementDetailPresentation.ts'
import { MISSING_DATA_LABEL } from '../../housing/missingData'
import { useAreaUnit } from '../detail/useAreaUnit'
import { formatPhoneNumber } from '../../housing/phoneNumber'
import { groupAnnouncementSchedules } from './announcementSchedulePresentation'
import { ScheduleGroupCard } from './ScheduleGroupCard'
import { SchedulePeriod } from './SchedulePeriod'
import scheduleStyles from './ScheduleGroups.module.css'
import styles from './HousingAnnouncementDetailPanel.module.css'
import { AnnouncementComplexHousing, type FloorPlanSelection } from './AnnouncementComplexHousing'
import { NotificationInterestButton } from '../../notifications/interest/NotificationInterest'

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
  readonly homes?: readonly AnnouncementHome[]
  readonly exclusiveArea?: number | null
  readonly supplyArea?: number | null
  readonly corrected?: boolean
  readonly sharedRecruitment?: { readonly id: number; readonly householdCount: number | null } | null
  readonly supplyRowId: string
  readonly sourceComplexName: string | null
  readonly sourceHousingTypeName: string | null
  readonly displayHousingTypeName?: string | null
  readonly complex: AnnouncementSupplyComplex | null
  readonly complexes?: readonly AnnouncementSupplyComplex[]
  readonly housingType: AnnouncementHousingType | null
  readonly occupancyExpectedYearMonth: string | null
  readonly supplyTypeLabel: string
  readonly totalSupplyHouseholdCount: number | null
  readonly targets: readonly AnnouncementSupplyTarget[]
}

export interface HousingAnnouncementDetailData {
  readonly announcementId: string
  readonly publicationTypeLabel: string
  readonly correctionOrCancellationReason: string | null
  readonly applicationStatus: string | null
  readonly applicationStatusLabel: string
  readonly rentalTypeLabel: string
  readonly recruitmentTypeLabel: string
  readonly title: string | null
  readonly regionNames: readonly string[]
  readonly agencyCode: string | null
  readonly agencyName: string | null
  readonly publishedAt: string | null
  readonly applicationStartAt: string | null
  readonly applicationEndAt: string | null
  readonly dDay: number | null
  readonly winnerAnnouncementAt: string | null
  readonly viewCount: number
  readonly targets: readonly string[]
  readonly supplyComplexCount: number
  readonly supplyHouseholdCount: number | null
  /** 예비입주자만 모집하는 공고. 모집수를 '예비입주자 N명'으로 보인다. */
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

export interface HousingAnnouncementDetailPanelProps {
  readonly returnToMyPage?: boolean
  readonly detail: HousingAnnouncementDetailData
  readonly onClose: () => void
  readonly backButton?: ReactNode
  readonly onOpenComplex?: (complexId: string) => void
}

const DETAIL_SECTIONS = [
  { key: 'eligibility', label: '자격' },
  { key: 'summary', label: '요약' },
  { key: 'schedule', label: '일정' },
  { key: 'housing', label: '주택형' },
] as const

type DetailSectionKey = typeof DETAIL_SECTIONS[number]['key']

export function HousingAnnouncementDetailPanel({
  returnToMyPage,
  detail,
  onClose,
  onOpenComplex,
  backButton,
}: HousingAnnouncementDetailPanelProps) {
  const scrollAnalytics = useDetailScrollAnalytics('ANNOUNCEMENT', detail.announcementId)
  const { areaUnit, toggleAreaUnit } = useAreaUnit()
  const sectionId = useId()
  const { scrollRef, sectionRefs, activeSection, trackSection, scrollToSection } =
    useAnnouncementSections(detail.announcementId)
  const groups = useMemo(
    () => groupAnnouncementSupplyRows(detail.supplyRows),
    [detail.supplyRows],
  )
  const [floorPlan, setFloorPlan] = useState<FloorPlanSelection | null>(null)
  const [attachmentAnnouncementId, setAttachmentAnnouncementId] = useState<string | null>(null)
  const announcementFiles = detail.attachments.filter((attachment) =>
    attachment.fileTypeLabel.includes('공고문') && hasAttachmentUrl(attachment))
  const primaryAttachment = announcementFiles.find((attachment) => /\.pdf$/i.test(attachment.fileName?.trim() ?? ''))
    ?? announcementFiles.find((attachment) => /\.hwpx?$/i.test(attachment.fileName?.trim() ?? ''))
    ?? announcementFiles[0]
  const [evidence, setEvidence] = useState<{ readonly announcementId: string; readonly attachment: HousingAnnouncementDetailAttachment; readonly focus: PdfFocus | null } | null>(null)
  const { notify } = useConditions()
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
  const title = detail.title ?? MISSING_DATA_LABEL
  const titleId = `announcement-detail-title-${detail.announcementId}`
  const headingRef = useRef<HTMLHeadingElement>(null)

  useEffect(() => {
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
      className={styles.panel}
      aria-label={`${title} 상세 정보`}
      onKeyDown={handlePanelKeyDown}
    >
      <StickyHeader
        returnToMyPage={returnToMyPage}
        backButton={backButton}
        detail={detail}
        title={title}
        titleId={titleId}
        headingRef={headingRef}
        onClose={onClose}
      />

      <nav className={styles.sectionNav} aria-label="공고 상세 섹션">
        {DETAIL_SECTIONS.map(({ key, label }) => (
          <a key={key} href={`#${sectionId}-${key}`}
            aria-current={activeSection === key ? 'location' : undefined}
            onClick={(event) => {
              event.preventDefault()
              scrollToSection(key)
            }}>
            {label}
          </a>
        ))}
      </nav>

      <div
        ref={scrollRef}
        {...scrollAnalytics}
        onScroll={(event) => { scrollAnalytics.onScroll(event); trackSection() }}
        className={styles.scroll}
        role="region"
        aria-label={`${title} 상세 내용`}
        tabIndex={0}
      >
        <div id={`${sectionId}-eligibility`} className={styles.sectionGroup}
          role="region" aria-label="자격 영역" tabIndex={-1}
          ref={(node) => { sectionRefs.current.eligibility = node }}>
          <div className={styles.summaryBlock}>
            <div className={styles.summaryIdentity}>
              <NoticeIntro detail={detail} groups={groups} />
              <BookmarkButton type="ANNOUNCEMENT" targetId={detail.announcementId} name={title} iconOnly size="md" />
            </div>
            <div className={styles.notificationAction}>
              <NotificationInterestButton
                target={{ type: 'ANNOUNCEMENT', id: detail.announcementId, name: title }}
                source="ANNOUNCEMENT_DETAIL"
              />
            </div>
          </div>
          <EligibilityComparisonSection detail={detail} onOpenEvidence={openEvidence} />
        </div>
        <div id={`${sectionId}-summary`} className={styles.sectionGroup}
          role="region" aria-label="요약 영역" tabIndex={-1}
          ref={(node) => { sectionRefs.current.summary = node }}>
          <CoreInformation detail={detail} />
          <ReasonNotice detail={detail} />
        </div>
        <div id={`${sectionId}-schedule`} className={styles.sectionGroup}
          role="region" aria-label="일정 영역" tabIndex={-1}
          ref={(node) => { sectionRefs.current.schedule = node }}>
          <ScheduleSection detail={detail} groups={groups} />
          <ReceptionPlaces places={detail.receptionPlaces} />
        </div>
        <div id={`${sectionId}-housing`} className={styles.sectionGroup}
          role="region" aria-label="주택형 영역" tabIndex={-1}
          ref={(node) => { sectionRefs.current.housing = node }}>
          <AnnouncementComplexHousing
            key={`complex-housing:${detail.announcementId}`}
            areaUnit={areaUnit}
            onToggleAreaUnit={toggleAreaUnit}
            groups={groups}
            supplyHouseholdCount={detail.supplyHouseholdCount}
            waitlistOnly={detail.waitlistOnly === true}
            supplyConfirmed={detail.supplyConfirmed !== false}
            linkedComplexCount={detail.supplyComplexCount}
            documentLinkUrl={detail.documentLinkUrl}
            onDocumentLinkClick={(event) => captureSourceClick(detail, event.currentTarget)}
            onOpenComplex={onOpenComplex}
            onOpenFloorPlan={setFloorPlan}
          />
          <AttachmentList key={detail.announcementId} announcementId={detail.announcementId} attachments={detail.attachments} />
        </div>
        <DetailFeedbackLink target={{ resource: 'ANNOUNCEMENT', id: Number(detail.announcementId), name: title }} />
      </div>

      <DocumentActions detail={detail} hasAnnouncementFile={primaryAttachment !== undefined}
        onOpenAttachments={() => setAttachmentAnnouncementId(detail.announcementId)} />
      {attachmentAnnouncementId === detail.announcementId && primaryAttachment && (
        <AttachmentDialog key={detail.announcementId} announcementId={detail.announcementId} attachments={[primaryAttachment]}
          onClose={() => setAttachmentAnnouncementId(null)} />
      )}
      {evidence?.announcementId === detail.announcementId && (
        <AttachmentDialog key={`evidence:${evidence.focus?.nonce ?? evidence.attachment.attachmentId}`} announcementId={detail.announcementId}
          attachments={[evidence.attachment]} initialAttachmentId={evidence.attachment.attachmentId} focus={evidence.focus}
          onClose={() => setEvidence(null)} />
      )}
      {floorPlan && (
        <FloorPlanDialog selection={floorPlan} onClose={() => setFloorPlan(null)} />
      )}
    </aside>
  )
}

function useAnnouncementSections(announcementId: string) {
  const scrollRef = useRef<HTMLDivElement>(null)
  const sectionRefs = useRef<Record<DetailSectionKey, HTMLDivElement | null>>({
    eligibility: null, summary: null, schedule: null, housing: null,
  })
  const [selection, setSelection] = useState<{ announcementId: string; key: DetailSectionKey }>({
    announcementId, key: DETAIL_SECTIONS[0].key,
  })
  const activeSection = selection.announcementId === announcementId ? selection.key : DETAIL_SECTIONS[0].key

  const trackSection = useCallback(() => {
    const scroll = scrollRef.current
    if (!scroll) return
    let key: DetailSectionKey = DETAIL_SECTIONS[0].key
    if (scroll.scrollTop > 0) {
      const top = scroll.getBoundingClientRect().top
      for (const section of DETAIL_SECTIONS) {
        const node = sectionRefs.current[section.key]
        if (node && node.getBoundingClientRect().top <= top + 24) key = section.key
      }
      // A short final section may never reach the top of the scroll container.
      if (scroll.scrollTop + scroll.clientHeight >= scroll.scrollHeight - 1) key = 'housing'
    }
    setSelection((previous) => previous.announcementId === announcementId && previous.key === key
      ? previous : { announcementId, key })
  }, [announcementId])

  useEffect(() => {
    if (scrollRef.current) scrollRef.current.scrollTop = 0
  }, [announcementId])

  useEffect(() => {
    if (typeof ResizeObserver === 'undefined') return
    const observer = new ResizeObserver(trackSection)
    if (scrollRef.current) observer.observe(scrollRef.current)
    for (const section of Object.values(sectionRefs.current)) {
      if (section) observer.observe(section)
    }
    return () => observer.disconnect()
  }, [trackSection])

  function scrollToSection(key: DetailSectionKey) {
    const scroll = scrollRef.current
    const section = sectionRefs.current[key]
    if (!scroll || !section) return
    const top = section.getBoundingClientRect().top - scroll.getBoundingClientRect().top + scroll.scrollTop
    section.focus({ preventScroll: true })
    scroll.scrollTo({ top: Math.max(0, top),
      behavior: window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth' })
  }

  return { scrollRef, sectionRefs, activeSection, trackSection, scrollToSection }
}

function StickyHeader({
  returnToMyPage,
  backButton,
  detail,
  title,
  titleId,
  headingRef,
  onClose,
}: {
  returnToMyPage?: boolean
  detail: HousingAnnouncementDetailData
  title: string
  titleId: string
  headingRef: RefObject<HTMLHeadingElement | null>
  backButton?: ReactNode
  onClose: () => void
}) {
  const hasCountdown = (detail.applicationStatus === 'APPLYING'
    || detail.applicationStatus === 'BEFORE_APPLICATION')
    && detail.dDay !== null && Number.isFinite(detail.dDay) && detail.dDay >= 0
  const statusLabel = detail.applicationStatus === null
    ? MISSING_DATA_LABEL
    : detail.applicationStatusLabel
  const missingContextLabels = [
    detail.rentalTypeLabel === MISSING_DATA_LABEL ? '임대유형' : null,
    statusLabel === MISSING_DATA_LABEL ? '접수상태' : null,
    detail.publicationTypeLabel === MISSING_DATA_LABEL ? '공고구분' : null,
  ].filter((label): label is string => label !== null)

  return (
    <header className={styles.header}>
      {backButton}
      <div className={styles.headerMain}>
        <div
          className={styles.headerContext}
          role="group"
          aria-label={missingContextLabels.length > 0
            ? `${missingContextLabels.join(' · ')} ${MISSING_DATA_LABEL}`
            : '공고 분류 및 접수 상태'}
        >
          {detail.rentalTypeLabel !== statusLabel && <span>{detail.rentalTypeLabel}</span>}
          <AnnouncementStatusBadge
            label={statusLabel}
            tone={statusTone(detail.applicationStatus)}
            countdown={hasCountdown ? {
              visible: deadlineLabel(detail),
              accessible: deadlineAccessibleLabel(detail),
            } : null}
          />
          {/* 상태 배지가 '접수마감'처럼 띄어쓰기만 다르게 같은 말을 하면 다시 적지 않는다. */}
          {!hasCountdown && withoutSpaces(deadlineLabel(detail)) !== withoutSpaces(statusLabel)
            && deadlineLabel(detail) !== detail.rentalTypeLabel && (
            <span aria-label={deadlineAccessibleLabel(detail)}>{deadlineLabel(detail)}</span>
          )}
          {/* 원공고는 표시하지 않고, 정정·취소 공고만 빨간 딱지로 알린다. */}
          {publicationBadge(detail.publicationTypeLabel) && (
            <span data-publication="changed">{publicationBadge(detail.publicationTypeLabel)}</span>
          )}
        </div>
        <h2 ref={headingRef} id={titleId} tabIndex={-1} title={title}>{title}</h2>
      </div>
      <DetailCloseButton label="공고 상세 닫기" onClose={onClose} returnToMyPage={returnToMyPage} />
    </header>
  )
}

function NoticeIntro({
  detail,
  groups,
}: {
  detail: HousingAnnouncementDetailData
  groups: readonly HousingAnnouncementSupplyComplexGroup[]
}) {
  const firstGroup = groups[0]
  const remainingComplexes = Math.max(detail.supplyComplexCount - Math.max(firstGroup?.togetherComplexes.length ?? 0, 1), 0)
  const agency = agencyLabel(detail)
  const region = regionLabel(detail.regionNames)
  const missingAgencyAndRegion = agency === MISSING_DATA_LABEL && region === MISSING_DATA_LABEL
  return (
    <section className={styles.intro} aria-label="공고 요약">
      <p className={styles.introMeta}>
        {missingAgencyAndRegion ? (
          <>
            <span className={styles.visuallyHidden}>공사·지역 </span>
            <span>{MISSING_DATA_LABEL}</span>
          </>
        ) : (
          <>
            <strong data-agency={detail.agencyCode}>{agency}</strong>
            <span aria-hidden="true">{'\u00a0·\u00a0'}</span>
            <b>{region}</b>
          </>
        )}
      </p>
      {firstGroup && (
        <p>
          <strong>{firstGroup.name}</strong>
          {remainingComplexes > 0 && <em>외 {remainingComplexes}곳</em>}
        </p>
      )}
      <small>{detail.recruitmentTypeLabel}</small>
    </section>
  )
}

function CoreInformation({ detail }: { detail: HousingAnnouncementDetailData }) {
  const audiences = detail.targets.map((target) => target.trim()).filter(Boolean)
  return (
    <DetailSection appearance="block" title="공고 핵심 정보">
      <DetailFacts appearance="list">
        <DetailFact term="접수 시작" value={formatDate(detail.applicationStartAt)} />
        <DetailFact term="접수 마감" value={formatDate(detail.applicationEndAt)} />
        <DetailFact term="공급 단지" value={formatNullableCount(detail.supplyComplexCount, '개 단지')} />
        {detail.waitlistOnly
          ? <DetailFact term="예비입주자" value={formatNullableCount(detail.supplyHouseholdCount, '명')} />
          : <DetailFact term="공급 세대" value={formatNullableCount(detail.supplyHouseholdCount, '세대')} />}
        <DetailFact term="지역" value={regionLabel(detail.regionNames)} />
        <DetailFact term="공사" value={agencyLabel(detail)} />
        <DetailFact term="신청 대상" value={audiences.join(' · ') || MISSING_DATA_LABEL} wide />
      </DetailFacts>
      <div className={styles.meta}>
        <span>게시 {formatDate(detail.publishedAt)}</span>
        <span>조회 {detail.viewCount.toLocaleString('ko-KR')}</span>
      </div>
    </DetailSection>
  )
}

function ReasonNotice({ detail }: { detail: HousingAnnouncementDetailData }) {
  if (!hasText(detail.correctionOrCancellationReason)) {
    return null
  }
  return (
    <section className={styles.reason} aria-label={`${detail.publicationTypeLabel} 사유`}>
      <strong>{detail.publicationTypeLabel} 안내</strong>
      <p>{detail.correctionOrCancellationReason}</p>
    </section>
  )
}

function ScheduleSection({ detail, groups }: {
  detail: HousingAnnouncementDetailData
  groups: readonly HousingAnnouncementSupplyComplexGroup[]
}) {
  const applicationSchedules = detail.applicationSchedules ?? []
  const hasVerifiedSchedules = applicationSchedules.length > 0
  const schedules = detail.schedules
  const legacyApplicationSchedules = schedules.filter((schedule) => schedule.type === 'APPLICATION')
  const hasApplicationSchedule = hasVerifiedSchedules || legacyApplicationSchedules.length > 0
  const hasWinnerSchedule = schedules.some(
    (schedule) => schedule.type === 'WINNER_ANNOUNCEMENT',
  )
  const hasApplicationFallback = !hasApplicationSchedule && (
    detail.applicationStartAt !== null || detail.applicationEndAt !== null
  )
  const hasWinnerDate = detail.winnerAnnouncementAt !== null && !hasWinnerSchedule
  const followUpSchedules = [
    ...schedules.filter((schedule) => schedule.type !== 'APPLICATION'),
    ...(hasWinnerDate ? [{ scheduleId: 'winner-fallback', type: 'WINNER_ANNOUNCEMENT',
      typeLabel: '당첨자 발표', name: null, startAt: detail.winnerAnnouncementAt, endAt: null }] : []),
  ]
  const receptionSchedules = hasApplicationFallback ? [{
    scheduleId: 'application-fallback', type: 'APPLICATION', typeLabel: '접수 기간', name: null,
    startAt: detail.applicationStartAt, endAt: detail.applicationEndAt,
  }] : legacyApplicationSchedules

  return (
    <>
      <DetailSection appearance="block" title="접수 일정">
        {hasVerifiedSchedules && <ApplicationScheduleGroups schedules={applicationSchedules} complexes={groups} />}
        {!hasApplicationSchedule && !hasApplicationFallback && <EmptyState>{MISSING_DATA_LABEL}</EmptyState>}
        {!hasVerifiedSchedules && receptionSchedules.length > 0 && (
          <AnnouncementScheduleGroups schedules={receptionSchedules} complexes={groups} caption="접수 일정"
            current={hasApplicationFallback && detail.applicationStatus === 'APPLYING'} />
        )}
      </DetailSection>
      {followUpSchedules.length > 0 && (
        <DetailSection appearance="block" title="후속 일정">
          <AnnouncementScheduleGroups schedules={followUpSchedules} complexes={groups} caption="후속 일정" />
        </DetailSection>
      )}
    </>
  )
}

function AnnouncementScheduleGroups({ schedules, complexes, caption, current = false }: {
  schedules: readonly HousingAnnouncementDetailSchedule[]
  complexes: readonly HousingAnnouncementSupplyComplexGroup[]
  caption: string
  current?: boolean
}) {
  return <div className={scheduleStyles.groups}>
    {groupAnnouncementSchedules(schedules, complexes).map((group) => (
      <ScheduleGroupCard key={group.key} name={group.name} targets={group.targets} caption={caption}>
        {group.schedules.map((schedule) => (
          <ScheduleItem key={schedule.scheduleId} label={schedule.name ?? schedule.typeLabel}
            startAt={schedule.startAt} endAt={schedule.endAt} current={current} />
        ))}
      </ScheduleGroupCard>
    ))}
  </div>
}

function ScheduleItem({
  label,
  startAt,
  endAt,
  current = false,
}: {
  label: string
  startAt: string | null
  endAt: string | null
  current?: boolean
}) {
  return (
    <li className={scheduleStyles.item} data-current={current || undefined} aria-current={current ? 'step' : undefined}>
      <header className={scheduleStyles.heading}>
        <h5>{label}</h5>
        {current && <span className={scheduleStyles.state} data-confirmed="true">현재 단계</span>}
      </header>
      <SchedulePeriod startAt={startAt} endAt={endAt} hideMidnight />
    </li>
  )
}

function ReceptionPlaces({
  places,
}: {
  places: readonly HousingAnnouncementDetailReceptionPlace[]
}) {
  if (places.length === 0) {
    return null
  }
  return (
    <DetailSection appearance="block" title="접수 방법">
      <ul className={styles.receptionList}>
        {places.map((place, index) => {
          const url = toHttpUrl(place.url)
          return (
            <li key={`${place.name ?? 'place'}-${index}`}>
              <div className={styles.receptionHeading}>
                <div className={styles.receptionIdentity}>
                  <strong>{place.name ?? MISSING_DATA_LABEL}</strong>
                  <span>{place.methodLabel}</span>
                </div>
                {url && <ExternalLink href={url}>접수처 열기</ExternalLink>}
              </div>
              {hasText(place.guidance) && <p className={styles.receptionGuidance}>{place.guidance}</p>}
              {(hasText(place.address) || hasText(place.phoneNumber)) && (
                <DetailFacts appearance="list">
                  {hasText(place.address) && <DetailFact term="주소" value={place.address} wide />}
                  {hasText(place.phoneNumber) && <DetailFact term="문의" value={formatPhoneNumber(place.phoneNumber) ?? MISSING_DATA_LABEL} wide />}
                </DetailFacts>
              )}
            </li>
          )
        })}
      </ul>
    </DetailSection>
  )
}

function DocumentActions({ detail, hasAnnouncementFile, onOpenAttachments }: {
  detail: HousingAnnouncementDetailData
  hasAnnouncementFile: boolean
  onOpenAttachments: () => void
}) {
  const sourceUrl = toHttpUrl(detail.documentLinkUrl)
  return (
    <footer className={styles.documents}>
      <nav aria-label="공고문 바로가기">
        <button type="button" disabled={!hasAnnouncementFile} onClick={onOpenAttachments}>공고문 보기</button>
        {sourceUrl && <a href={sourceUrl} target="_blank" rel="noreferrer"
          onClick={(event) => captureSourceClick(detail, event.currentTarget)}>공고 사이트로 이동</a>}
        {!sourceUrl && <DisabledLink>공고 사이트로 이동</DisabledLink>}
      </nav>
    </footer>
  )
}

function FloorPlanDialog({
  selection,
  onClose,
}: {
  selection: FloorPlanSelection
  onClose: () => void
}) {
  const dialogRef = useRef<HTMLElement>(null)
  const returnFocusRef = useRef<HTMLElement | null>(null)
  const titleId = `announcement-floor-plan-${safeId(selection.complexName)}-${safeId(selection.housingTypeName)}`

  useEffect(() => {
    returnFocusRef.current = document.activeElement as HTMLElement | null
    dialogRef.current?.querySelector<HTMLElement>('button')?.focus()
    return () => returnFocusRef.current?.focus()
  }, [])

  return (
    <div
      className={styles.modalLayer}
      role="presentation"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) {
          onClose()
        }
      }}
    >
      <section
        ref={dialogRef}
        className={styles.modal}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        onKeyDown={(event) => handleDialogKeyDown(event, onClose)}
      >
        <header>
          <div>
            <span>{selection.complexName}</span>
            <h2 id={titleId}>{selection.housingTypeName} 평면도</h2>
          </div>
          <DetailCloseButton label="평면도 닫기" onClose={onClose} />
        </header>
        <div className={styles.floorPlans}>
          {selection.twoDimensionalUrl && (
            <figure>
              <img src={selection.twoDimensionalUrl} alt={`${selection.housingTypeName} 2D 평면도`} />
              <figcaption>2D 평면도</figcaption>
            </figure>
          )}
          {selection.threeDimensionalUrl && (
            <figure>
              <img src={selection.threeDimensionalUrl} alt={`${selection.housingTypeName} 3D 평면도`} />
              <figcaption>3D 평면도</figcaption>
            </figure>
          )}
        </div>
      </section>
    </div>
  )
}

function EmptyState({ children }: { children: ReactNode }) {
  return <p className={styles.empty}>{children}</p>
}

function ExternalLink({ href, children }: { href: string; children: ReactNode }) {
  return (
    <a href={href} target="_blank" rel="noreferrer">{children}</a>
  )
}

/** 공고 원문 사이트로 나가는 링크를 눌렀을 때의 집계. 화면 아래 링크와 공고문 확인 중 안내의 링크가 함께 쓴다. */
function captureSourceClick(detail: HousingAnnouncementDetailData, link: HTMLAnchorElement) {
  captureProductEvent('announcement_source_clicked', { announcement_id: detail.announcementId,
    detail_visit_id: detailVisitId(link) })
}

function DisabledLink({ children }: { children: ReactNode }) {
  return <span className={styles.disabledLink} aria-disabled="true">{children}</span>
}

function withoutSpaces(value: string) {
  return value.replace(/\s/g, '')
}

function deadlineLabel(detail: HousingAnnouncementDetailData) {
  if (detail.applicationStatus === 'CONDITIONAL') {
    return '조건부 접수'
  }
  if (detail.applicationStatus === 'CANCELLED') {
    return '공고 취소'
  }
  if (detail.applicationStatus === 'CLOSED') {
    return '접수 마감'
  }
  if (detail.dDay === null || !Number.isInteger(detail.dDay)) {
    return MISSING_DATA_LABEL
  }
  if (detail.applicationStatus === 'BEFORE_APPLICATION' && detail.dDay >= 0) {
    return `접수 시작 ${detail.dDay === 0 ? 'D-Day' : `D-${detail.dDay}`}`
  }
  if (detail.dDay === 0) {
    return 'D-day'
  }
  if (detail.dDay < 0) {
    return '접수 마감'
  }
  return `D-${detail.dDay}`
}

function deadlineAccessibleLabel(detail: HousingAnnouncementDetailData) {
  if (detail.applicationStatus === 'CONDITIONAL') {
    return '조건부 접수'
  }
  if (detail.applicationStatus === 'CANCELLED') {
    return '공고 취소'
  }
  if (detail.applicationStatus === 'CLOSED' || (detail.dDay !== null && detail.dDay < 0)) {
    return '접수 마감'
  }
  if (detail.dDay === null || !Number.isInteger(detail.dDay)) {
    return MISSING_DATA_LABEL
  }
  if (detail.applicationStatus === 'BEFORE_APPLICATION') {
    return detail.dDay === 0 ? '접수 시작일 당일' : `접수 시작까지 ${detail.dDay}일`
  }
  if (detail.dDay === 0) {
    return '접수 마감일'
  }
  return `접수 마감까지 ${detail.dDay}일`
}

function statusTone(value: string | null) {
  if (value === 'APPLYING') {
    return 'applying'
  }
  if (value === 'BEFORE_APPLICATION') {
    return 'upcoming'
  }
  if (value === 'CANCELLED') {
    return 'cancelled'
  }
  return 'closed'
}

function agencyLabel(detail: HousingAnnouncementDetailData) {
  return detail.agencyCode ?? detail.agencyName ?? MISSING_DATA_LABEL
}

function regionLabel(regions: readonly string[]) {
  return regions.length > 0 ? regions.join(' · ') : MISSING_DATA_LABEL
}

function formatDate(value: string | null) {
  if (!value) {
    return MISSING_DATA_LABEL
  }
  const match = /^(\d{4})-(\d{2})-(\d{2})/.exec(value)
  if (!match) {
    return MISSING_DATA_LABEL
  }
  return `${match[1]}.${match[2]}.${match[3]}`
}

function formatNullableCount(value: number | null, unit: string) {
  if (value === null) {
    return MISSING_DATA_LABEL
  }
  return `${value.toLocaleString('ko-KR')}${unit}`
}

function handleDialogKeyDown(
  event: KeyboardEvent<HTMLElement>,
  onClose: () => void,
) {
  if (event.key === 'Escape') {
    event.preventDefault()
    event.stopPropagation()
    onClose()
    return
  }
  if (event.key !== 'Tab') {
    return
  }
  const focusable = event.currentTarget.querySelectorAll<HTMLElement>(
    'button:not(:disabled), a[href], [tabindex]:not([tabindex="-1"])',
  )
  if (focusable.length === 0) {
    return
  }
  const first = focusable[0]
  const last = focusable[focusable.length - 1]
  const wrapsBackward = event.shiftKey && document.activeElement === first
  const wrapsForward = !event.shiftKey && document.activeElement === last
  if (!wrapsBackward && !wrapsForward) {
    return
  }
  event.preventDefault()
  if (wrapsBackward) {
    last?.focus()
  }
  if (wrapsForward) {
    first?.focus()
  }
}

function publicationBadge(label: string) {
  if (label === '정정공고') return '정정'
  if (label === '취소공고') return '취소'
  return null
}

function safeId(value: string) {
  return value.replace(/[^a-zA-Z0-9_-]/g, '-')
}

function hasText(value: string | null): value is string {
  return value !== null && value.trim().length > 0
}
