import { isWaitlistOnly } from './supplyCountLabel'
import { rentalTypeLabel } from '../../housing/rentalTypeLabel.ts'
import { MISSING_DATA_LABEL } from '../../housing/missingData.ts'
import type { HousingAnnouncementDetailAttachment } from '../documents/AnnouncementAttachments.tsx'
import type {
  HousingAnnouncementDetailData,
  HousingAnnouncementDetailReceptionPlace,
  HousingAnnouncementDetailSchedule,
  HousingAnnouncementDetailSupplyRow,
} from './HousingAnnouncementDetailPanel.tsx'
import type {
  AnnouncementDetail,
  AnnouncementSupplyComplex,
  AnnouncementSupplyRow,
} from '../../housing/publicHousing.ts'

export interface HousingAnnouncementSupplyComplexGroup {
  readonly key: string
  readonly complexId: string | null
  readonly name: string
  readonly address: string | null
  readonly totalHouseholdCount: number | null
  readonly overviewImageUrl: string | null
  /** 공고가 이름 하나로 함께 모집하는 단지들(SH '마곡지구'). 단지 한 곳의 묶음이면 비어 있다. */
  readonly togetherComplexes: readonly AnnouncementSupplyComplex[]
  readonly supplyHouseholdCount: number | null
  readonly rows: readonly HousingAnnouncementDetailSupplyRow[]
}

export function toHousingAnnouncementDetailData(
  detail: AnnouncementDetail,
): HousingAnnouncementDetailData {
  return {
    agencyCode: detail.agency?.code ?? null,
    agencyName: detail.agency?.name ?? null,
    announcementId: detail.announcementId,
    applicationEndAt: detail.applicationEndAt,
    applicationStartAt: detail.applicationStartAt,
    applicationStatus: detail.applicationStatus,
    applicationStatusLabel: applicationStatusLabel(detail.applicationStatus),
    attachments: detail.attachments.map(toAttachment),
    correctionOrCancellationReason: detail.correctionOrCancellationReason,
    dDay: detail.dDay,
    documentLinkUrl: detail.documentLinkUrl,
    publicationTypeLabel: publicationTypeLabel(detail.publicationType),
    publishedAt: detail.publishedAt,
    receptionPlaces: detail.receptionPlaces.map(toReceptionPlace),
    recruitmentTypeLabel: recruitmentTypeLabel(detail.recruitmentType),
    regionNames: detail.regionNames,
    rentalTypeLabel: rentalTypeLabel(detail.rentalType) ?? MISSING_DATA_LABEL,
    schedules: detail.schedules.map(toSchedule),
    applicationSchedules: detail.applicationSchedules ?? [],
    supplyComplexCount: detail.supplyComplexCount,
    supplyHouseholdCount: detail.supplyHouseholdCount,
    waitlistOnly: isWaitlistOnly(detail.recruitmentType),
    supplyRows: detail.supplyRows.map(toSupplyRow),
    supplyConfirmed: detail.supplyConfirmed,
    targets: detail.targets,
    title: detail.title,
    viewCount: detail.viewCount,
    winnerAnnouncementAt: detail.winnerAnnouncementAt,
  }
}

export function groupAnnouncementSupplyRows(
  rows: readonly HousingAnnouncementDetailSupplyRow[],
): readonly HousingAnnouncementSupplyComplexGroup[] {
  const groups = new Map<string, HousingAnnouncementDetailSupplyRow[]>()
  rows.forEach((row) => {
    const key = supplyComplexKey(row)
    const current = groups.get(key) ?? []
    groups.set(key, [...current, row])
  })

  return [...groups.entries()].map(([key, groupedRows]) => {
    const first = groupedRows[0]
    if (!first) {
      throw new Error('공급 행 그룹에는 한 개 이상의 행이 필요합니다.')
    }
    const complex = first.complex
    const sharedCounts = new Map(groupedRows.flatMap(row => row.sharedRecruitment ? [row.sharedRecruitment] : [])
      .map(group => [group.id, group.householdCount]))
    return {
      address: complex?.address ?? null,
      complexId: complex?.complexId ?? null,
      key,
      // 집마다 모집하는 공고는 신청자가 공고에 적힌 이름(주택군)으로 신청하므로 건물이 한 곳이어도 그 이름을 보인다.
      name: (first.homes?.length ? first.sourceComplexName : null)
        ?? complex?.name
        ?? first.sourceComplexName
        ?? MISSING_DATA_LABEL,
      overviewImageUrl: complex?.overviewImageUrl ?? null,
      rows: groupedRows,
      togetherComplexes: complex ? [] : [...first.complexes ?? []].sort((one, other) => (one.name ?? '').localeCompare(other.name ?? '', 'ko', { numeric: true })),
      supplyHouseholdCount: sumNullable(
        [...sharedCounts.values(), ...groupedRows.filter(row => !row.sharedRecruitment)
          .map(row => row.totalSupplyHouseholdCount)],
      ),
      totalHouseholdCount: complex?.totalHouseholdCount ?? null,
    }
  })
}

/** 공고의 단지 수. 여러 곳을 함께 모집하는 묶음은 그 단지 수로 세고, 다른 묶음과 겹친 단지는 한 번만 센다. */
export function announcedComplexCount(groups: readonly HousingAnnouncementSupplyComplexGroup[]) {
  return new Set(groups.flatMap(group => group.complexId ? [group.complexId]
    : group.togetherComplexes.length > 0 ? group.togetherComplexes.map(complex => complex.complexId) : [group.key])).size
}

function toReceptionPlace(
  place: AnnouncementDetail['receptionPlaces'][number],
): HousingAnnouncementDetailReceptionPlace {
  return {
    address: place.address,
    methodLabel: receptionMethodLabel(place.method),
    name: place.name,
    phoneNumber: place.phoneNumber,
    url: place.url,
    guidance: place.guidance ?? null,
  }
}

function toSchedule(
  schedule: AnnouncementDetail['schedules'][number],
): HousingAnnouncementDetailSchedule {
  return {
    complexName: schedule.complexName ?? null,
    endAt: schedule.endAt,
    name: schedule.name,
    scheduleId: schedule.scheduleId,
    startAt: schedule.startAt,
    type: schedule.type,
    typeLabel: scheduleTypeLabel(schedule.type),
  }
}

function toAttachment(
  attachment: AnnouncementDetail['attachments'][number],
): HousingAnnouncementDetailAttachment {
  return {
    attachmentId: attachment.attachmentId,
    fileName: attachment.fileName,
    fileTypeLabel: attachmentTypeLabel(attachment.fileType),
    fileUrl: attachment.fileUrl,
  }
}

function toSupplyRow(
  row: AnnouncementSupplyRow,
): HousingAnnouncementDetailSupplyRow {
  return {
    ...(row.corrected !== undefined ? { corrected: row.corrected } : {}),
    ...('exclusiveArea' in row ? { exclusiveArea: row.exclusiveArea, supplyArea: row.supplyArea } : {}),
    ...(row.sharedRecruitment ? { sharedRecruitment: row.sharedRecruitment } : {}),
    ...(row.homes ? { homes: row.homes } : {}),
    complex: row.complex,
    ...(row.complexes ? { complexes: row.complexes } : {}),
    housingType: row.housingType,
    occupancyExpectedYearMonth: row.occupancyExpectedYearMonth,
    sourceComplexName: row.sourceComplexName,
    sourceHousingTypeName: row.sourceHousingTypeName,
    displayHousingTypeName: row.displayHousingTypeName,
    supplyRowId: row.supplyRowId,
    supplyTypeLabel: supplyTypeLabel(row.supplyType),
    targets: row.targets,
    totalSupplyHouseholdCount: row.totalSupplyHouseholdCount,
  }
}

function supplyComplexKey(row: HousingAnnouncementDetailSupplyRow) {
  if (row.complex) {
    return row.homes?.length ? `complex:${row.complex.complexId}:${row.sourceComplexName ?? ''}` : `complex:${row.complex.complexId}`
  }
  return `source:${row.sourceComplexName ?? 'unknown'}`
}

function sumNullable(values: readonly (number | null)[]) {
  const known = values.filter((value): value is number => value !== null)
  if (known.length === 0) {
    return null
  }
  return known.reduce((total, value) => total + value, 0)
}

export function applicationStatusLabel(value: string | null) {
  return codeLabel(value, {
    APPLYING: '접수중',
    BEFORE_APPLICATION: '공고중',
    CANCELLED: '공고취소',
    CONDITIONAL: '조건부 접수',
    CLOSED: '접수마감',
  }, MISSING_DATA_LABEL)
}

function publicationTypeLabel(value: string | null) {
  return codeLabel(value, {
    CANCELLATION: '취소공고',
    CORRECTION: '정정공고',
    ORIGINAL: '원공고',
  }, MISSING_DATA_LABEL)
}

function recruitmentTypeLabel(value: string | null) {
  return codeLabel(value, {
    ETC: '기타 모집',
    NEW: '신규 입주자 모집',
    WAITLIST: '예비입주자 모집',
  }, MISSING_DATA_LABEL)
}

function scheduleTypeLabel(value: string | null) {
  return codeLabel(value, {
    APPLICATION: '접수 기간',
    CONTRACT: '계약',
    DOCUMENT_SUBMISSION: '서류 제출',
    ETC: '기타 일정',
    MOVE_IN: '입주',
    WINNER_ANNOUNCEMENT: '당첨자 발표',
  }, MISSING_DATA_LABEL)
}

function receptionMethodLabel(value: string | null) {
  return codeLabel(value, {
    ETC: '기타',
    MAIL: '우편',
    ONLINE: '온라인',
    VISIT: '방문',
  }, MISSING_DATA_LABEL)
}

function attachmentTypeLabel(value: string | null) {
  return codeLabel(value, {
    ANNOUNCEMENT: '공고문',
    CANCELLATION: '취소공고문',
    CORRECTION: '정정공고문',
    ETC: '기타 첨부파일',
    REFERENCE: '참고자료',
  }, MISSING_DATA_LABEL)
}

function supplyTypeLabel(value: string | null) {
  return codeLabel(value, {
    NEW: '신규공급',
    RESUPPLY: '재공급',
  }, MISSING_DATA_LABEL)
}

function codeLabel(
  value: string | null,
  labels: Readonly<Record<string, string>>,
  fallback: string,
) {
  if (value === null) {
    return fallback
  }
  return labels[value] ?? fallback
}
