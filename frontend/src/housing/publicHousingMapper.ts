import type {
  AnnouncementAttachment,
  AnnouncementDetail,
  AnnouncementHousingType,
  AnnouncementListItem,
  AnnouncementPage,
  AnnouncementSchedule,
  AnnouncementHome,
  AnnouncementSupplyComplex,
  AnnouncementSupplyRow,
  AnnouncementSupplyTarget,
  ComplexCurrentAnnouncement,
  ComplexDetail,
  ComplexHousingType,
  ComplexListItem,
  ComplexPage,
  MapComplex,
  RawAnnouncementAttachment,
  RawAnnouncementDetail,
  RawAnnouncementHousingType,
  RawAnnouncementListItem,
  RawAnnouncementPage,
  RawAnnouncementSchedule,
  RawAnnouncementHome,
  RawAnnouncementSupplyComplex,
  RawAnnouncementSupplyRow,
  RawAnnouncementSupplyTarget,
  RawComplexCurrentAnnouncement,
  RawComplexDetail,
  RawComplexHousingType,
  RawComplexListItem,
  RawComplexPage,
  RawMapComplex,
  RawRepresentativeAnnouncement,
  RepresentativeAnnouncement,
} from './publicHousing.ts'

export function toComplexPage(raw: RawComplexPage): ComplexPage {
  return {
    totalCount: raw.totalCount ?? null,
    items: raw.items.map(toComplexListItem),
    nextCursor: raw.nextCursor,
    hasNext: raw.hasNext,
    raw,
  }
}

export function toAnnouncementPage(raw: RawAnnouncementPage): AnnouncementPage {
  return {
    totalCount: raw.totalCount ?? null,
    items: raw.items.map(toAnnouncementListItem),
    nextCursor: raw.nextCursor,
    hasNext: raw.hasNext,
    raw,
  }
}

export function toAnnouncementDetail(
  raw: RawAnnouncementDetail,
): AnnouncementDetail {
  return {
    announcementId: canonicalId(raw.announcementId),
    publicationType: raw.publicationType,
    correctionOrCancellationReason: raw.correctionOrCancellationReason,
    applicationStatus: raw.applicationStatus,
    rentalType: raw.rentalType,
    recruitmentType: raw.recruitmentType,
    title: raw.title,
    regionNames: raw.regionNames,
    agency: raw.agency,
    publishedAt: raw.publishedAt,
    applicationStartAt: raw.applicationStartAt,
    applicationEndAt: raw.applicationEndAt,
    dDay: raw.dDay,
    winnerAnnouncementAt: raw.winnerAnnouncementAt,
    viewCount: raw.viewCount,
    targets: raw.targets,
    supplyComplexCount: raw.supplyComplexCount,
    supplyHouseholdCount: raw.supplyHouseholdCount,
    documentLinkUrl: raw.documentLinkUrl,
    receptionPlaces: raw.receptionPlaces,
    schedules: raw.schedules.map(toAnnouncementSchedule),
    applicationSchedules: (raw.applicationSchedules ?? []).map((schedule) => ({
      ...schedule,
      scheduleId: canonicalId(schedule.scheduleId),
      housingComplexId: schedule.housingComplexId === null ? null : canonicalId(schedule.housingComplexId),
    })),
    attachments: raw.attachments.map(toAnnouncementAttachment),
    supplyRows: raw.supplyRows.map(toAnnouncementSupplyRow),
    competition: raw.competition,
    supplyConfirmed: raw.supplyConfirmed ?? true,
    listPhase: raw.listPhase ?? 'NONE',
    raw,
  }
}

export function toComplexDetail(raw: RawComplexDetail): ComplexDetail {
  return {
    complexId: canonicalId(raw.complexId),
    name: raw.name,
    rentalType: raw.rentalType,
    agency: raw.agency,
    address: raw.address,
    completionDate: raw.completionDate,
    buildingType: raw.buildingType,
    hasElevator: raw.hasElevator,
    heatingType: raw.heatingType,
    corridorType: raw.corridorType,
    moveOutCountLastYear: raw.moveOutCountLastYear,
    totalHouseholdCount: raw.totalHouseholdCount,
    totalParkingCount: raw.totalParkingCount,
    depositMin: raw.depositMin,
    depositMax: raw.depositMax,
    monthlyRentMin: raw.monthlyRentMin,
    monthlyRentMax: raw.monthlyRentMax,
    images: raw.images,
    overviewImageUrl: raw.overviewImageUrl,
    housingTypes: raw.housingTypes.map(toComplexHousingType),
    ...(raw.maintenance ? { maintenance: raw.maintenance } : {}),
    currentAnnouncements: raw.currentAnnouncements.map(
      toComplexCurrentAnnouncement,
    ),
    ...(raw.currentHomes ? { currentHomes: raw.currentHomes.map(({ announcementId, groups, homes }) =>
      ({ announcementId: canonicalId(announcementId), groups, homes: homes.map(toAnnouncementHome) })) } : {}),
    raw,
  }
}

function toComplexListItem(raw: RawComplexListItem): ComplexListItem {
  return {
    complexId: canonicalId(raw.complexId),
    thumbnailImageUrl: raw.thumbnailImageUrl,
    regionName: raw.regionName,
    neighborhoodName: raw.neighborhoodName,
    name: raw.name,
    rentalType: raw.rentalType,
    agency: raw.agency,
    exclusiveAreaMin: knownArea(raw.exclusiveAreaMin),
    exclusiveAreaMax: knownArea(raw.exclusiveAreaMax),
    depositMin: raw.depositMin,
    depositMax: raw.depositMax,
    monthlyRentMin: raw.monthlyRentMin,
    monthlyRentMax: raw.monthlyRentMax,
    representativeAnnouncement: toRepresentativeAnnouncement(
      raw.representativeAnnouncement,
    ),
    raw,
  }
}

function toAnnouncementListItem(
  raw: RawAnnouncementListItem,
): AnnouncementListItem {
  return {
    announcementId: canonicalId(raw.announcementId),
    publicationType: raw.publicationType,
    applicationStatus: raw.applicationStatus,
    rentalType: raw.rentalType,
    recruitmentType: raw.recruitmentType,
    title: raw.title,
    regionNames: raw.regionNames,
    publishedAt: raw.publishedAt,
    applicationStartAt: raw.applicationStartAt,
    applicationEndAt: raw.applicationEndAt,
    dDay: raw.dDay,
    winnerAnnouncementAt: raw.winnerAnnouncementAt ?? null,
    viewCount: raw.viewCount,
    supplyComplexCount: raw.supplyComplexCount,
    supplyHouseholdCount: raw.supplyHouseholdCount,
    waitlistCount: raw.waitlistCount,
    agency: raw.agency,
    actualCompetitionRate: raw.actualCompetitionRate,
    predictedCompetitionRate: raw.predictedCompetitionRate,
    thumbnailImageUrl: raw.thumbnailImageUrl,
    supplyConfirmed: raw.supplyConfirmed ?? true,
    raw,
  }
}

function toAnnouncementSchedule(
  raw: RawAnnouncementSchedule,
): AnnouncementSchedule {
  return {
    complexName: raw.complexName ?? null,
    scheduleId: canonicalId(raw.scheduleId),
    type: raw.type,
    name: raw.name,
    startAt: raw.startAt,
    endAt: raw.endAt,
  }
}

function toAnnouncementAttachment(
  raw: RawAnnouncementAttachment,
): AnnouncementAttachment {
  return {
    attachmentId: canonicalId(raw.attachmentId),
    fileName: raw.fileName,
    fileType: raw.fileType,
    fileUrl: raw.fileUrl,
  }
}

function toAnnouncementSupplyRow(
  raw: RawAnnouncementSupplyRow,
): AnnouncementSupplyRow {
  return {
    ...(raw.corrected !== undefined ? { corrected: raw.corrected } : {}),
    ...(raw.displayHousingTypeName !== undefined ? { displayHousingTypeName: raw.displayHousingTypeName } : {}),
    ...('exclusiveArea' in raw ? { exclusiveArea: raw.exclusiveArea, supplyArea: raw.supplyArea } : {}),
    ...(raw.sharedRecruitment ? { sharedRecruitment: raw.sharedRecruitment } : {}),
    supplyRowId: canonicalId(raw.supplyRowId),
    sourceComplexName: raw.sourceComplexName,
    sourceHousingTypeName: raw.sourceHousingTypeName,
    complex: raw.complex === null ? null : toAnnouncementSupplyComplex(raw.complex),
    ...(raw.complexes ? { complexes: raw.complexes.map(toAnnouncementSupplyComplex) } : {}),
    ...(raw.homes ? { homes: raw.homes.map(toAnnouncementHome), homesGrouped: raw.homesGrouped } : {}),
    housingType: toNullableAnnouncementHousingType(raw.housingType),
    occupancyExpectedYearMonth: raw.occupancyExpectedYearMonth,
    supplyType: raw.supplyType,
    totalSupplyHouseholdCount: raw.totalSupplyHouseholdCount,
    ...(raw.maintenanceFee != null ? { maintenanceFee: raw.maintenanceFee } : {}),
    targets: raw.targets.map(toAnnouncementSupplyTarget),
  }
}

function toAnnouncementHome({ housingComplexId, leases, ...home }: RawAnnouncementHome): AnnouncementHome {
  return {
    ...home,
    complexId: canonicalId(housingComplexId),
    leases: leases.map((lease) => ({ ...lease, supplyTargetId: canonicalId(lease.supplyTargetId) })),
  }
}

function toAnnouncementSupplyComplex(raw: RawAnnouncementSupplyComplex): AnnouncementSupplyComplex {
  return {
    complexId: canonicalId(raw.complexId),
    name: raw.name,
    address: raw.address,
    latitude: raw.latitude,
    longitude: raw.longitude,
    totalHouseholdCount: raw.totalHouseholdCount,
    overviewImageUrl: raw.overviewImageUrl,
    ...(raw.maintenance ? { maintenance: raw.maintenance } : {}),
  }
}

function toNullableAnnouncementHousingType(
  raw: RawAnnouncementHousingType | null,
): AnnouncementHousingType | null {
  if (raw === null) {
    return null
  }

  return {
    housingTypeId: canonicalId(raw.housingTypeId),
    name: raw.name,
    exclusiveArea: knownArea(raw.exclusiveArea),
    supplyArea: raw.supplyArea,
    floorPlanImageUrl: raw.floorPlanImageUrl,
    floorPlan3dImageUrl: raw.floorPlan3dImageUrl,
  }
}

function toAnnouncementSupplyTarget(
  raw: RawAnnouncementSupplyTarget,
): AnnouncementSupplyTarget {
  const amountKnown = hasKnownAmount(raw)
  return {
    supplyTargetId: canonicalId(raw.supplyTargetId),
    target: raw.target,
    priority: raw.priority,
    supplyHouseholdCount: raw.supplyHouseholdCount,
    waitlistCount: raw.waitlistCount,
    deposit: amountKnown ? raw.deposit : null,
    monthlyRent: amountKnown ? raw.monthlyRent : null,
    convertibleDeposit: raw.convertibleDeposit,
    applicationCondition: raw.applicationCondition,
    ...raw.sharedSupplyHouseholdCount ? { sharedSupplyHouseholdCount: raw.sharedSupplyHouseholdCount } : {},
    ...raw.sharedWaitlistCount ? { sharedWaitlistCount: raw.sharedWaitlistCount } : {},
  }
}

function toRepresentativeAnnouncement(
  raw: RawRepresentativeAnnouncement | null,
): RepresentativeAnnouncement | null {
  if (raw === null) {
    return null
  }

  return {
    announcementId: canonicalId(raw.announcementId),
    publicationType: raw.publicationType,
    applicationStatus: raw.applicationStatus,
    applicationEndAt: raw.applicationEndAt,
    dDay: raw.dDay,
  }
}

function toComplexHousingType(raw: RawComplexHousingType): ComplexHousingType {
  return {
    housingTypeId: canonicalId(raw.housingTypeId),
    name: raw.name,
    exclusiveArea: knownArea(raw.exclusiveArea),
    supplyArea: raw.supplyArea,
    floorPlanImageUrl: raw.floorPlanImageUrl,
    floorPlan3dImageUrl: raw.floorPlan3dImageUrl,
    isDuplex: raw.isDuplex,
    maintenanceFee: raw.maintenanceFee,
    basicRentalCondition: hasKnownAmount(raw.basicRentalCondition) ? raw.basicRentalCondition : null,
    currentSupplyConditions: raw.currentSupplyConditions.map((condition) => ({
      target: condition.target,
      deposit: hasKnownAmount(condition) ? condition.deposit : null,
      monthlyRent: hasKnownAmount(condition) ? condition.monthlyRent : null,
      convertibleDeposit: condition.convertibleDeposit,
      postedDate: condition.postedDate,
      supplyConfirmed: condition.supplyConfirmed ?? true,
    })),
  }
}

function toComplexCurrentAnnouncement(
  raw: RawComplexCurrentAnnouncement,
): ComplexCurrentAnnouncement {
  return {
    announcementId: canonicalId(raw.announcementId),
    title: raw.title,
    publicationType: raw.publicationType,
    applicationStatus: raw.applicationStatus,
    targets: raw.targets,
    applicationStartAt: raw.applicationStartAt,
    applicationEndAt: raw.applicationEndAt,
    dDay: raw.dDay,
    actualCompetitionRate: raw.actualCompetitionRate,
    supplyConfirmed: raw.supplyConfirmed ?? true,
  }
}

export function toMapComplex(raw: RawMapComplex): MapComplex {
  return {
    ...(raw.applicationStatus !== undefined ? { applicationStatus: raw.applicationStatus } : {}),
    complexId: canonicalId(raw.complexId),
    name: raw.name,
    latitude: raw.latitude,
    longitude: raw.longitude,
    rentalType: raw.rentalType,
    agency: raw.agency,
    exclusiveAreaMin: knownArea(raw.exclusiveAreaMin),
    exclusiveAreaMax: knownArea(raw.exclusiveAreaMax),
    depositMin: raw.depositMin,
    depositMax: raw.depositMax,
    monthlyRentMin: raw.monthlyRentMin,
    monthlyRentMax: raw.monthlyRentMax,
    raw,
  }
}

const LARGEST_HOUSING_AREA = 300

/** '30.49㎡'가 소수점이 빠진 '3,049㎡'로 오기도 한다. 임대주택 면적일 수 없는 값은 모르는 값으로 둔다. */
function knownArea(area: number | null) {
  return area !== null && area > LARGEST_HOUSING_AREA ? null : area
}

/** 원천은 금액을 모를 때 보증금과 월세를 모두 0으로 준다. 한쪽만 0이면 실제 0원이다. */
function hasKnownAmount(condition: { readonly deposit: number | null; readonly monthlyRent: number | null } | null) {
  return condition !== null && !(condition.deposit === 0 && condition.monthlyRent === 0)
}

function canonicalId(id: number): string {
  return String(id)
}
