import { countsOnlyWaitlist, recruitmentCount, recruitsBeyondWaitlist, recruitsOnlyWaitlist } from './recruitmentCount'
import { isWaitlistOnly } from './supplyCountLabel'
import { rentalTypeLabel } from '../../housing/rentalTypeLabel.ts'
import { MISSING_DATA_LABEL } from '../../housing/missingData.ts'
import { rowsByHome } from '../../housing/recruitedHome.ts'
import type { HousingAnnouncementDetailAttachment } from '../documents/AnnouncementAttachments.tsx'
import type {
  HousingAnnouncementDetailData,
  HousingAnnouncementDetailReceptionPlace,
  HousingAnnouncementDetailSchedule,
  HousingAnnouncementDetailSupplyRow,
} from './HousingAnnouncementDetailPanel.tsx'
import type {
  AnnouncementDetail,
  AnnouncementSupplyRow,
} from '../../housing/publicHousing.ts'

/** 신청자가 고르는 단위. 매입임대는 '전주시 덕진구'처럼 건물 여러 곳을 묶어 신청받고 그 안에서 집을 정하기도 한다. */
export interface HousingAnnouncementSupplyUnit {
  readonly name: string
  readonly homeCount: number
  /** 이 단위에서 뽑는 수. 모르면 null */
  readonly recruitmentCount: number | null
  /** 뽑는 수가 바로 입주할 집이 아니라 예비입주자 수인지 */
  readonly waitlistOnly: boolean
}

export interface HousingAnnouncementSupplyComplexGroup {
  /** 건물 여러 곳을 묶어 신청받을 때만 있다. */
  readonly unit?: HousingAnnouncementSupplyUnit
  readonly key: string
  readonly complexId: string | null
  readonly name: string
  readonly address: string | null
  readonly totalHouseholdCount: number | null
  /** 관리비가 부과된 달(YYYY-MM). 관리비를 모르면 없다. */
  readonly maintenanceMonth?: string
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
    viewCount: detail.viewCount,
    receptionPlaces: detail.receptionPlaces.map(toReceptionPlace),
    regionNames: detail.regionNames,
    rentalTypeLabel: rentalTypeLabel(detail.rentalType) ?? MISSING_DATA_LABEL,
    schedules: detail.schedules.map(toSchedule),
    applicationSchedules: detail.applicationSchedules ?? [],
    supplyComplexCount: detail.supplyComplexCount,
    supplyHouseholdCount: detail.supplyHouseholdCount,
    waitlistOnly: (isWaitlistOnly(detail.recruitmentType) && !recruitsBeyondWaitlist(detail.supplyRows)) || recruitsOnlyWaitlist(detail.supplyRows) || countsOnlyWaitlist(detail.supplyRows),
    supplyRows: detail.supplyRows.map(toSupplyRow),
    supplyConfirmed: detail.supplyConfirmed,
    targets: detail.targets,
    title: detail.title,
    winnerAnnouncementAt: detail.winnerAnnouncementAt,
  }
}

export function groupAnnouncementSupplyRows(
  rows: readonly HousingAnnouncementDetailSupplyRow[],
): readonly HousingAnnouncementSupplyComplexGroup[] {
  const groups = new Map<string, HousingAnnouncementDetailSupplyRow[]>()
  const units = new Map<string, HousingAnnouncementSupplyUnit>()
  for (const row of rows) {
    const unit = supplyUnit(row)
    for (const split of rowsByHome(row)) {
      const key = `${unit ? `unit:${row.supplyRowId}:` : ''}${supplyComplexKey(split)}`
      if (unit) units.set(key, unit)
      const current = groups.get(key)
      if (current) current.push(split)
      else groups.set(key, [split])
    }
  }

  return [...groups.entries()].map(([key, groupedRows]) => {
    const first = groupedRows[0]
    if (!first) {
      throw new Error('공급 행 그룹에는 한 개 이상의 행이 필요합니다.')
    }
    const complex = first.complex
    const unit = units.get(key)
    return {
      ...(unit ? { unit } : {}),
      ...(complex?.maintenance ? { maintenanceMonth: complex.maintenance.month } : {}),
      address: complex?.address ?? null,
      complexId: complex?.complexId ?? null,
      key,
      name: complex?.name
        ?? first.sourceComplexName
        ?? MISSING_DATA_LABEL,
      rows: groupedRows,
      totalHouseholdCount: complex?.totalHouseholdCount ?? null,
    }
  })
}

/** 집마다 따로 신청하는 공고는 묶는 단위가 없다. */
function supplyUnit(row: HousingAnnouncementDetailSupplyRow): HousingAnnouncementSupplyUnit | null {
  if (!row.homes?.length || !row.homesGrouped) return null
  return {
    name: row.sourceComplexName ?? MISSING_DATA_LABEL,
    homeCount: row.homes.length,
    recruitmentCount: recruitmentCount(row, row.targets)?.count ?? null,
    waitlistOnly: countsOnlyWaitlist([row]),
  }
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
    complex: row.complex,
    ...(row.complexes ? { complexes: row.complexes } : {}),
    ...(row.homes ? { homes: row.homes, homesGrouped: row.homesGrouped } : {}),
    housingType: row.housingType,
    occupancyExpectedYearMonth: row.occupancyExpectedYearMonth,
    sourceComplexName: row.sourceComplexName,
    sourceHousingTypeName: row.sourceHousingTypeName,
    displayHousingTypeName: row.displayHousingTypeName,
    supplyRowId: row.supplyRowId,
    targets: row.targets,
    totalSupplyHouseholdCount: row.totalSupplyHouseholdCount,
    maintenanceFee: row.maintenanceFee,
  }
}

function supplyComplexKey(row: HousingAnnouncementDetailSupplyRow) {
  if (row.complex) {
    return `complex:${row.complex.complexId}`
  }
  return `source:${row.sourceComplexName ?? 'unknown'}`
}

export function applicationStatusLabel(value: string | null) {
  return codeLabel(value, {
    APPLYING: '접수중',
    BEFORE_APPLICATION: '공고중',
    CANCELLED: '공고취소',
    CONDITIONAL: '조건부 접수',
    CLOSED: '접수 마감',
  }, MISSING_DATA_LABEL)
}

function publicationTypeLabel(value: string | null) {
  return codeLabel(value, {
    CANCELLATION: '취소공고',
    CORRECTION: '정정공고',
    ORIGINAL: '원공고',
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
    ONLINE: '인터넷',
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
