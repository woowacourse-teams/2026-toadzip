import type {
  AverageUsageFee,
  ComplexBasicRentalCondition,
  ComplexFloorPlan,
  ComplexMaintenance,
  HousingAgency,
  RawAnnouncementAttachment,
  RawAnnouncementApplicationSchedule,
  RawAnnouncementCompetition,
  RawAnnouncementDetail,
  RawAnnouncementHousingType,
  RawAnnouncementListItem,
  RawAnnouncementPage,
  RawAnnouncementReceptionPlace,
  RawAnnouncementSchedule,
  RawAnnouncementHome,
  RawAnnouncementSupplyComplex,
  RawAnnouncementSupplyRow,
  RawAnnouncementSupplyTarget,
  SharedTargetCount,
  RawComplexAddress,
  RawComplexCurrentAnnouncement,
  RawComplexDetail,
  RawComplexHousingType,
  RawComplexListItem,
  RawComplexPage,
  RawComplexSupplyCondition,
  RawMapComplex,
  RawMapComplexResponse,
  RawRepresentativeAnnouncement,
} from './publicHousing.ts'

export class PublicHousingContractError extends Error {
  readonly path: string

  constructor(path: string) {
    super(`공공주택 API 응답 형식이 올바르지 않습니다: ${path}`)
    this.name = 'PublicHousingContractError'
    this.path = path
  }
}

export function decodeComplexPageEnvelope(value: unknown): RawComplexPage {
  const envelope = recordAt(value, '$')
  return decodeComplexPage(recordField(envelope, 'data', '$'), '$.data')
}

export function decodeAnnouncementPageEnvelope(
  value: unknown,
): RawAnnouncementPage {
  const envelope = recordAt(value, '$')
  const data = recordAt(recordField(envelope, 'data', '$'), '$.data')
  const items = arrayAt(recordField(data, 'items', '$.data'), '$.data.items')
  const totalCount = data.totalCount == null ? null : safeIntegerAt(data.totalCount, '$.data.totalCount')
  if (totalCount !== null && totalCount < 0) {
    throw new PublicHousingContractError('$.data.totalCount')
  }

  return {
    totalCount,
    items: items.map((item, index) =>
      decodeAnnouncementListItem(item, `$.data.items[${index}]`),
    ),
    nextCursor: nullableStringAt(
      recordField(data, 'nextCursor', '$.data'),
      '$.data.nextCursor',
    ),
    hasNext: booleanAt(
      recordField(data, 'hasNext', '$.data'),
      '$.data.hasNext',
    ),
  }
}

export function decodeAnnouncementDetailEnvelope(
  value: unknown,
): RawAnnouncementDetail {
  const envelope = recordAt(value, '$')
  return decodeAnnouncementDetail(
    recordField(envelope, 'data', '$'),
    '$.data',
  )
}

export function decodeComplexDetailEnvelope(value: unknown): RawComplexDetail {
  const envelope = recordAt(value, '$')
  return decodeComplexDetail(recordField(envelope, 'data', '$'), '$.data')
}

export function decodeComplexFloorPlansEnvelope(value: unknown): readonly ComplexFloorPlan[] {
  const data = recordAt(recordField(recordAt(value, '$'), 'data', '$'), '$.data')
  return arrayAt(recordField(data, 'floorPlans', '$.data'), '$.data.floorPlans')
    .map((plan, index) => decodeComplexFloorPlan(plan, `$.data.floorPlans[${index}]`))
}

function decodeComplexFloorPlan(value: unknown, path: string): ComplexFloorPlan {
  const plan = recordAt(value, path)
  const source = recordAt(recordField(plan, 'source', path), `${path}.source`)
  return {
    typeName: stringAt(recordField(plan, 'typeName', path), `${path}.typeName`),
    exclusiveArea: nullableFiniteNumberAt(recordField(plan, 'exclusiveArea', path), `${path}.exclusiveArea`),
    imageUrl: stringAt(recordField(plan, 'imageUrl', path), `${path}.imageUrl`),
    perspectiveImageUrl: nullableStringAt(recordField(plan, 'perspectiveImageUrl', path), `${path}.perspectiveImageUrl`),
    housingTypeIds: arrayAt(recordField(plan, 'housingTypeIds', path), `${path}.housingTypeIds`)
      .map((id, index) => String(positiveSafeIntegerAt(id, `${path}.housingTypeIds[${index}]`))),
    source: {
      agency: stringAt(recordField(source, 'agency', `${path}.source`), `${path}.source.agency`),
      kind: stringAt(recordField(source, 'kind', `${path}.source`), `${path}.source.kind`),
      name: stringAt(recordField(source, 'name', `${path}.source`), `${path}.source.name`),
      publishedDate: nullableDateStringAt(recordField(source, 'publishedDate', `${path}.source`), `${path}.source.publishedDate`),
      url: stringAt(recordField(source, 'url', `${path}.source`), `${path}.source.url`),
    },
  }
}

export function decodeMapComplexEnvelope(
  value: unknown,
): RawMapComplexResponse {
  const envelope = recordAt(value, '$')
  const data = recordAt(recordField(envelope, 'data', '$'), '$.data')
  const items = arrayAt(recordField(data, 'items', '$.data'), '$.data.items')

  return {
    items: items.map((item, index) =>
      decodeMapComplex(item, `$.data.items[${index}]`),
    ),
  }
}

function decodeComplexPage(value: unknown, path: string): RawComplexPage {
  const response = recordAt(value, path)
  const items = arrayAt(recordField(response, 'items', path), `${path}.items`)

  const totalCount = response.totalCount == null ? null : safeIntegerAt(response.totalCount, `${path}.totalCount`)
  if (totalCount !== null && totalCount < 0) throw new PublicHousingContractError(`${path}.totalCount`)

  return {
    totalCount,
    items: items.map((item, index) =>
      decodeComplexListItem(item, `${path}.items[${index}]`),
    ),
    nextCursor: nullableStringAt(
      recordField(response, 'nextCursor', path),
      `${path}.nextCursor`,
    ),
    hasNext: booleanAt(
      recordField(response, 'hasNext', path),
      `${path}.hasNext`,
    ),
  }
}

function decodeAnnouncementDetail(
  value: unknown,
  path: string,
): RawAnnouncementDetail {
  const detail = recordAt(value, path)

  return {
    announcementId: positiveSafeIntegerAt(
      recordField(detail, 'announcementId', path),
      `${path}.announcementId`,
    ),
    publicationType: nullableStringAt(
      recordField(detail, 'publicationType', path),
      `${path}.publicationType`,
    ),
    correctionOrCancellationReason: nullableStringAt(
      recordField(detail, 'correctionOrCancellationReason', path),
      `${path}.correctionOrCancellationReason`,
    ),
    applicationStatus: nullableStringAt(
      recordField(detail, 'applicationStatus', path),
      `${path}.applicationStatus`,
    ),
    rentalType: nullableStringAt(
      recordField(detail, 'rentalType', path),
      `${path}.rentalType`,
    ),
    recruitmentType: nullableStringAt(
      recordField(detail, 'recruitmentType', path),
      `${path}.recruitmentType`,
    ),
    title: nullableStringAt(
      recordField(detail, 'title', path),
      `${path}.title`,
    ),
    regionNames: stringArrayAt(
      recordField(detail, 'regionNames', path),
      `${path}.regionNames`,
    ),
    agency: decodeNullableAgency(
      recordField(detail, 'agency', path),
      `${path}.agency`,
    ),
    publishedAt: nullableDateStringAt(
      recordField(detail, 'publishedAt', path),
      `${path}.publishedAt`,
    ),
    applicationStartAt: nullableDateStringAt(
      recordField(detail, 'applicationStartAt', path),
      `${path}.applicationStartAt`,
    ),
    applicationEndAt: nullableDateStringAt(
      recordField(detail, 'applicationEndAt', path),
      `${path}.applicationEndAt`,
    ),
    dDay: nullableSafeIntegerAt(
      recordField(detail, 'dDay', path),
      `${path}.dDay`,
    ),
    winnerAnnouncementAt: nullableDateStringAt(
      recordField(detail, 'winnerAnnouncementAt', path),
      `${path}.winnerAnnouncementAt`,
    ),
    // 값이 없는 이전 응답은 그대로 두고(모델에서 NONE), 모르는 값은 목록 탭이 없는 것으로 읽는다.
    ...(detail.listPhase === undefined ? {} : {
      listPhase: detail.listPhase === 'RECRUITING' || detail.listPhase === 'CLOSED' ? detail.listPhase : 'NONE',
    }),
    viewCount: safeIntegerAt(
      recordField(detail, 'viewCount', path),
      `${path}.viewCount`,
    ),
    targets: stringArrayAt(
      recordField(detail, 'targets', path),
      `${path}.targets`,
    ),
    supplyComplexCount: safeIntegerAt(
      recordField(detail, 'supplyComplexCount', path),
      `${path}.supplyComplexCount`,
    ),
    supplyHouseholdCount: nullableSafeIntegerAt(
      recordField(detail, 'supplyHouseholdCount', path),
      `${path}.supplyHouseholdCount`,
    ),
    documentLinkUrl: nullableStringAt(
      recordField(detail, 'documentLinkUrl', path),
      `${path}.documentLinkUrl`,
    ),
    receptionPlaces: decodeAnnouncementReceptionPlaces(
      recordField(detail, 'receptionPlaces', path),
      `${path}.receptionPlaces`,
    ),
    schedules: decodeAnnouncementSchedules(
      recordField(detail, 'schedules', path),
      `${path}.schedules`,
    ),
    ...(detail.applicationSchedules === undefined ? {} : {
      applicationSchedules: arrayAt(detail.applicationSchedules, `${path}.applicationSchedules`)
        .map((schedule, index) => decodeApplicationSchedule(schedule, `${path}.applicationSchedules[${index}]`)),
    }),
    attachments: decodeAnnouncementAttachments(
      recordField(detail, 'attachments', path),
      `${path}.attachments`,
    ),
    supplyRows: decodeAnnouncementSupplyRows(
      recordField(detail, 'supplyRows', path),
      `${path}.supplyRows`,
    ),
    competition: decodeNullableAnnouncementCompetition(
      recordField(detail, 'competition', path),
      `${path}.competition`,
    ),
    ...(detail.supplyConfirmed === undefined ? {} : {
      supplyConfirmed: booleanAt(detail.supplyConfirmed, `${path}.supplyConfirmed`),
    }),
  }
}

function decodeApplicationSchedule(value: unknown, path: string): RawAnnouncementApplicationSchedule {
  const schedule = recordAt(value, path)
  return {
    scheduleId: positiveSafeIntegerAt(schedule.scheduleId, `${path}.scheduleId`),
    housingComplexId: schedule.housingComplexId === null
      ? null : positiveSafeIntegerAt(schedule.housingComplexId, `${path}.housingComplexId`),
    complexName: nullableStringAt(schedule.complexName, `${path}.complexName`),
    supplyRank: nullableStringAt(schedule.supplyRank, `${path}.supplyRank`),
    state: stringAt(schedule.state, `${path}.state`),
    condition: nullableStringAt(schedule.condition, `${path}.condition`),
    startDate: dateStringAt(schedule.startDate, `${path}.startDate`),
    endDate: dateStringAt(schedule.endDate, `${path}.endDate`),
    startTime: nullableTimeAt(schedule.startTime, `${path}.startTime`),
    endTime: nullableTimeAt(schedule.endTime, `${path}.endTime`),
    sourceUrl: stringAt(schedule.sourceUrl, `${path}.sourceUrl`),
    sourcePage: schedule.sourcePage === null || schedule.sourcePage === undefined ? null : positiveSafeIntegerAt(schedule.sourcePage, `${path}.sourcePage`),
  }
}

function nullableTimeAt(value: unknown, path: string): string | null {
  if (value === null) {
    return null
  }
  const time = stringAt(value, path)
  if (!/^(?:[01]\d|2[0-3]):[0-5]\d(?::[0-5]\d(?:\.\d+)?)?$/.test(time)) {
    throw new PublicHousingContractError(path)
  }
  return time
}

function decodeAnnouncementReceptionPlaces(
  value: unknown,
  path: string,
): readonly RawAnnouncementReceptionPlace[] {
  return arrayAt(value, path).map((item, index) =>
    decodeAnnouncementReceptionPlace(item, `${path}[${index}]`),
  )
}

function decodeAnnouncementReceptionPlace(
  value: unknown,
  path: string,
): RawAnnouncementReceptionPlace {
  const place = recordAt(value, path)

  return {
    name: nullableStringAt(recordField(place, 'name', path), `${path}.name`),
    method: nullableStringAt(
      recordField(place, 'method', path),
      `${path}.method`,
    ),
    address: nullableStringAt(
      recordField(place, 'address', path),
      `${path}.address`,
    ),
    phoneNumber: nullableStringAt(
      recordField(place, 'phoneNumber', path),
      `${path}.phoneNumber`,
    ),
    url: nullableStringAt(recordField(place, 'url', path), `${path}.url`),
    ...(place.guidance === undefined ? {} : { guidance: nullableStringAt(place.guidance, `${path}.guidance`) }),
  }
}

function decodeAnnouncementSchedules(
  value: unknown,
  path: string,
): readonly RawAnnouncementSchedule[] {
  return arrayAt(value, path).map((item, index) =>
    decodeAnnouncementSchedule(item, `${path}[${index}]`),
  )
}

function decodeAnnouncementSchedule(
  value: unknown,
  path: string,
): RawAnnouncementSchedule {
  const schedule = recordAt(value, path)

  return {
    ...(schedule.complexName === undefined ? {} : {
      complexName: nullableStringAt(schedule.complexName, `${path}.complexName`),
    }),
    scheduleId: positiveSafeIntegerAt(
      recordField(schedule, 'scheduleId', path),
      `${path}.scheduleId`,
    ),
    type: nullableStringAt(
      recordField(schedule, 'type', path),
      `${path}.type`,
    ),
    name: nullableStringAt(
      recordField(schedule, 'name', path),
      `${path}.name`,
    ),
    startAt: nullableDateTimeStringAt(
      recordField(schedule, 'startAt', path),
      `${path}.startAt`,
    ),
    endAt: nullableDateTimeStringAt(
      recordField(schedule, 'endAt', path),
      `${path}.endAt`,
    ),
  }
}

function decodeAnnouncementAttachments(
  value: unknown,
  path: string,
): readonly RawAnnouncementAttachment[] {
  return arrayAt(value, path).map((item, index) =>
    decodeAnnouncementAttachment(item, `${path}[${index}]`),
  )
}

function decodeAnnouncementAttachment(
  value: unknown,
  path: string,
): RawAnnouncementAttachment {
  const attachment = recordAt(value, path)

  return {
    attachmentId: positiveSafeIntegerAt(
      recordField(attachment, 'attachmentId', path),
      `${path}.attachmentId`,
    ),
    fileName: nullableStringAt(
      recordField(attachment, 'fileName', path),
      `${path}.fileName`,
    ),
    fileType: nullableStringAt(
      recordField(attachment, 'fileType', path),
      `${path}.fileType`,
    ),
    fileUrl: nullableStringAt(
      recordField(attachment, 'fileUrl', path),
      `${path}.fileUrl`,
    ),
  }
}

function decodeAnnouncementSupplyRows(
  value: unknown,
  path: string,
): readonly RawAnnouncementSupplyRow[] {
  return arrayAt(value, path).map((item, index) =>
    decodeAnnouncementSupplyRow(item, `${path}[${index}]`),
  )
}

function decodeAnnouncementSupplyRow(
  value: unknown,
  path: string,
): RawAnnouncementSupplyRow {
  const row = recordAt(value, path)

  return {
    ...(Object.hasOwn(row, 'corrected') ? { corrected: booleanAt(row.corrected, `${path}.corrected`) } : {}),
    ...(Object.hasOwn(row, 'displayHousingTypeName') ? { displayHousingTypeName: nullableStringAt(row.displayHousingTypeName, `${path}.displayHousingTypeName`) } : {}),
    ...(Object.hasOwn(row, 'exclusiveArea') ? { exclusiveArea: nullableFiniteNumberAt(row.exclusiveArea, `${path}.exclusiveArea`), supplyArea: nullableFiniteNumberAt(row.supplyArea, `${path}.supplyArea`) } : {}),
    ...(Object.hasOwn(row, 'complexes') ? { complexes: arrayAt(row.complexes, `${path}.complexes`)
      .map((complex, index) => decodeAnnouncementSupplyComplex(complex, `${path}.complexes[${index}]`)) } : {}),
    ...(Object.hasOwn(row, 'homes') ? {
      homes: decodeHomes(row.homes, `${path}.homes`), homesGrouped: booleanAt(recordField(row, 'homesGrouped', path), `${path}.homesGrouped`),
    } : {}),
    ...(row.sharedRecruitment != null ? { sharedRecruitment: decodeSharedRecruitment(row.sharedRecruitment, `${path}.sharedRecruitment`) } : {}),
    supplyRowId: positiveSafeIntegerAt(
      recordField(row, 'supplyRowId', path),
      `${path}.supplyRowId`,
    ),
    sourceComplexName: nullableStringAt(
      recordField(row, 'sourceComplexName', path),
      `${path}.sourceComplexName`,
    ),
    sourceHousingTypeName: nullableStringAt(
      recordField(row, 'sourceHousingTypeName', path),
      `${path}.sourceHousingTypeName`,
    ),
    complex: decodeNullableAnnouncementSupplyComplex(
      recordField(row, 'complex', path),
      `${path}.complex`,
    ),
    housingType: decodeNullableAnnouncementHousingType(
      recordField(row, 'housingType', path),
      `${path}.housingType`,
    ),
    occupancyExpectedYearMonth: nullableYearMonthStringAt(
      recordField(row, 'occupancyExpectedYearMonth', path),
      `${path}.occupancyExpectedYearMonth`,
    ),
    supplyType: nullableStringAt(
      recordField(row, 'supplyType', path),
      `${path}.supplyType`,
    ),
    totalSupplyHouseholdCount: nullableSafeIntegerAt(
      recordField(row, 'totalSupplyHouseholdCount', path),
      `${path}.totalSupplyHouseholdCount`,
    ),
    ...(row.maintenanceFee == null ? {} : { maintenanceFee: nullableSafeIntegerAt(row.maintenanceFee, `${path}.maintenanceFee`) }),
    targets: decodeAnnouncementSupplyTargets(
      recordField(row, 'targets', path),
      `${path}.targets`,
    ),
  }
}

function decodeHomes(value: unknown, path: string): readonly RawAnnouncementHome[] {
  return arrayAt(value, path).map((item, index) => decodeHome(item, `${path}[${index}]`))
}

function decodeHome(value: unknown, path: string): RawAnnouncementHome {
  const home = recordAt(value, path)
  const text = (key: string) => nullableStringAt(recordField(home, key, path), `${path}.${key}`)
  return {
    housingComplexId: positiveSafeIntegerAt(recordField(home, 'housingComplexId', path), `${path}.housingComplexId`),
    buildingDong: text('buildingDong'),
    unitNumber: stringAt(recordField(home, 'unitNumber', path), `${path}.unitNumber`),
    unitTypeName: text('unitTypeName'),
    exclusiveArea: nullableFiniteNumberAt(recordField(home, 'exclusiveArea', path), `${path}.exclusiveArea`),
    roomCount: nullableSafeIntegerAt(recordField(home, 'roomCount', path), `${path}.roomCount`),
    floorLabel: text('floorLabel'),
    elevatorInstalled: home.elevatorInstalled === null ? null
      : booleanAt(recordField(home, 'elevatorInstalled', path), `${path}.elevatorInstalled`),
    genderLimit: text('genderLimit'),
    leases: arrayAt(recordField(home, 'leases', path), `${path}.leases`).map((item, index) => {
      const leasePath = `${path}.leases[${index}]`
      const lease = recordAt(item, leasePath)
      const won = (key: string) => nullableSafeIntegerAt(recordField(lease, key, leasePath), `${leasePath}.${key}`)
      return {
        supplyTargetId: positiveSafeIntegerAt(recordField(lease, 'supplyTargetId', leasePath), `${leasePath}.supplyTargetId`),
        target: nullableStringAt(recordField(lease, 'target', leasePath), `${leasePath}.target`),
        deposit: won('deposit'),
        monthlyRent: won('monthlyRent'),
        maxConvertedDeposit: won('maxConvertedDeposit'),
        minConvertedMonthlyRent: won('minConvertedMonthlyRent'),
        noDepositMonthlyRent: won('noDepositMonthlyRent'),
      }
    }),
  }
}

function decodeSharedRecruitment(value: unknown, path: string): NonNullable<RawAnnouncementSupplyRow['sharedRecruitment']> {
  const group = recordAt(value, path)
  return { id: positiveSafeIntegerAt(recordField(group, 'id', path), `${path}.id`),
    householdCount: nullableSafeIntegerAt(recordField(group, 'householdCount', path), `${path}.householdCount`) }
}

function decodeNullableAnnouncementSupplyComplex(
  value: unknown,
  path: string,
): RawAnnouncementSupplyComplex | null {
  return value === null ? null : decodeAnnouncementSupplyComplex(value, path)
}

function decodeAnnouncementSupplyComplex(value: unknown, path: string): RawAnnouncementSupplyComplex {
  const complex = recordAt(value, path)
  return {
    complexId: positiveSafeIntegerAt(
      recordField(complex, 'complexId', path),
      `${path}.complexId`,
    ),
    name: nullableStringAt(
      recordField(complex, 'name', path),
      `${path}.name`,
    ),
    address: nullableStringAt(
      recordField(complex, 'address', path),
      `${path}.address`,
    ),
    totalHouseholdCount: nullableSafeIntegerAt(
      recordField(complex, 'totalHouseholdCount', path),
      `${path}.totalHouseholdCount`,
    ),
    // 위치와 예비 모집 구분을 주지 않는 이전 서버의 응답도 읽는다.
    ...(complex.latitude === undefined ? {} : {
      latitude: nullableFiniteNumberAt(complex.latitude, `${path}.latitude`),
      longitude: nullableFiniteNumberAt(complex.longitude, `${path}.longitude`),
    }),
    overviewImageUrl: nullableStringAt(
      recordField(complex, 'overviewImageUrl', path),
      `${path}.overviewImageUrl`,
    ),
    ...(complex.maintenance == null ? {} : { maintenance: decodeMaintenance(complex.maintenance, `${path}.maintenance`) }),
  }
}

function decodeMaintenance(value: unknown, path: string): ComplexMaintenance {
  const maintenance = recordAt(value, path)
  const month = nullableYearMonthStringAt(recordField(maintenance, 'month', path), `${path}.month`)
  if (month === null) throw new PublicHousingContractError(`${path}.month`)
  const average = maintenance.averageUsageFee ?? null
  return { month, averageUsageFee: average === null ? null : decodeAverageUsageFee(average, `${path}.averageUsageFee`) }
}

function decodeAverageUsageFee(value: unknown, path: string): AverageUsageFee {
  const fee = recordAt(value, path)
  const amount = (key: string) => nullableSafeIntegerAt(fee[key] ?? null, `${path}.${key}`)
  const total = amount('total')
  if (total === null) throw new PublicHousingContractError(`${path}.total`)
  return { total, electricity: amount('electricity'), water: amount('water'), heating: amount('heating') }
}

function decodeNullableAnnouncementHousingType(
  value: unknown,
  path: string,
): RawAnnouncementHousingType | null {
  if (value === null) {
    return null
  }

  const housingType = recordAt(value, path)
  return {
    housingTypeId: positiveSafeIntegerAt(
      recordField(housingType, 'housingTypeId', path),
      `${path}.housingTypeId`,
    ),
    name: nullableStringAt(
      recordField(housingType, 'name', path),
      `${path}.name`,
    ),
    exclusiveArea: nullableFiniteNumberAt(
      recordField(housingType, 'exclusiveArea', path),
      `${path}.exclusiveArea`,
    ),
    supplyArea: nullableFiniteNumberAt(
      recordField(housingType, 'supplyArea', path),
      `${path}.supplyArea`,
    ),
    floorPlanImageUrl: nullableStringAt(
      recordField(housingType, 'floorPlanImageUrl', path),
      `${path}.floorPlanImageUrl`,
    ),
    floorPlan3dImageUrl: nullableStringAt(
      recordField(housingType, 'floorPlan3dImageUrl', path),
      `${path}.floorPlan3dImageUrl`,
    ),
  }
}

function decodeAnnouncementSupplyTargets(
  value: unknown,
  path: string,
): readonly RawAnnouncementSupplyTarget[] {
  return arrayAt(value, path).map((item, index) =>
    decodeAnnouncementSupplyTarget(item, `${path}[${index}]`),
  )
}

function decodeAnnouncementSupplyTarget(
  value: unknown,
  path: string,
): RawAnnouncementSupplyTarget {
  const target = recordAt(value, path)

  return {
    supplyTargetId: positiveSafeIntegerAt(
      recordField(target, 'supplyTargetId', path),
      `${path}.supplyTargetId`,
    ),
    target: nullableStringAt(
      recordField(target, 'target', path),
      `${path}.target`,
    ),
    priority: nullableStringAt(
      recordField(target, 'priority', path),
      `${path}.priority`,
    ),
    supplyHouseholdCount: nullableSafeIntegerAt(
      recordField(target, 'supplyHouseholdCount', path),
      `${path}.supplyHouseholdCount`,
    ),
    waitlistCount: nullableSafeIntegerAt(
      recordField(target, 'waitlistCount', path),
      `${path}.waitlistCount`,
    ),
    deposit: nullableSafeIntegerAt(
      recordField(target, 'deposit', path),
      `${path}.deposit`,
    ),
    monthlyRent: nullableSafeIntegerAt(
      recordField(target, 'monthlyRent', path),
      `${path}.monthlyRent`,
    ),
    convertibleDeposit: nullableSafeIntegerAt(
      recordField(target, 'convertibleDeposit', path),
      `${path}.convertibleDeposit`,
    ),
    applicationCondition: nullableStringAt(
      recordField(target, 'applicationCondition', path),
      `${path}.applicationCondition`,
    ),
    ...sharedTargetCounts(target, path),
  }
}

/** 공통 모집수가 있는 칸만 읽는다. 없는 칸은 DTO에 넣지 않아 이전 응답과 모양이 같다. */
function sharedTargetCounts(target: Record<string, unknown>, path: string) {
  const supply = decodeSharedTargetCount(target, 'sharedSupplyHouseholdCount', path)
  const waitlist = decodeSharedTargetCount(target, 'sharedWaitlistCount', path)
  return { ...supply ? { sharedSupplyHouseholdCount: supply } : {}, ...waitlist ? { sharedWaitlistCount: waitlist } : {} }
}

/** 공통 모집수는 나중에 더한 칸이라 없는 응답(이전 서버)도 묶음 없음으로 읽는다. */
function decodeSharedTargetCount(
  target: Record<string, unknown>,
  field: string,
  path: string,
): SharedTargetCount | null {
  const value = target[field]
  if (value === undefined || value === null) {
    return null
  }
  const shared = recordAt(value, `${path}.${field}`)
  return {
    count: safeIntegerAt(recordField(shared, 'count', `${path}.${field}`), `${path}.${field}.count`),
    targets: stringArrayAt(recordField(shared, 'targets', `${path}.${field}`), `${path}.${field}.targets`),
  }
}

function decodeNullableAnnouncementCompetition(
  value: unknown,
  path: string,
): RawAnnouncementCompetition | null {
  if (value === null) {
    return null
  }

  const competition = recordAt(value, path)
  return {
    actualRate: nullableFiniteNumberAt(
      recordField(competition, 'actualRate', path),
      `${path}.actualRate`,
    ),
    predictedRate: nullableFiniteNumberAt(
      recordField(competition, 'predictedRate', path),
      `${path}.predictedRate`,
    ),
  }
}

function decodeComplexDetail(value: unknown, path: string): RawComplexDetail {
  const detail = recordAt(value, path)

  return {
    complexId: positiveSafeIntegerAt(
      recordField(detail, 'complexId', path),
      `${path}.complexId`,
    ),
    name: nullableStringAt(recordField(detail, 'name', path), `${path}.name`),
    rentalType: nullableStringAt(
      recordField(detail, 'rentalType', path),
      `${path}.rentalType`,
    ),
    agency: decodeNullableAgency(
      recordField(detail, 'agency', path),
      `${path}.agency`,
    ),
    address: decodeNullableComplexAddress(
      recordField(detail, 'address', path),
      `${path}.address`,
    ),
    completionDate: nullableDateStringAt(
      recordField(detail, 'completionDate', path),
      `${path}.completionDate`,
    ),
    buildingType: nullableStringAt(
      recordField(detail, 'buildingType', path),
      `${path}.buildingType`,
    ),
    hasElevator: nullableBooleanAt(
      recordField(detail, 'hasElevator', path),
      `${path}.hasElevator`,
    ),
    heatingType: nullableStringAt(
      recordField(detail, 'heatingType', path),
      `${path}.heatingType`,
    ),
    corridorType: nullableStringAt(
      recordField(detail, 'corridorType', path),
      `${path}.corridorType`,
    ),
    moveOutCountLastYear: nullableSafeIntegerAt(
      recordField(detail, 'moveOutCountLastYear', path),
      `${path}.moveOutCountLastYear`,
    ),
    totalHouseholdCount: nullableSafeIntegerAt(
      recordField(detail, 'totalHouseholdCount', path),
      `${path}.totalHouseholdCount`,
    ),
    totalParkingCount: nullableSafeIntegerAt(
      recordField(detail, 'totalParkingCount', path),
      `${path}.totalParkingCount`,
    ),
    depositMin: nullableSafeIntegerAt(
      detail.depositMin ?? null,
      `${path}.depositMin`,
    ),
    depositMax: nullableSafeIntegerAt(
      detail.depositMax ?? null,
      `${path}.depositMax`,
    ),
    monthlyRentMin: nullableSafeIntegerAt(
      detail.monthlyRentMin ?? null,
      `${path}.monthlyRentMin`,
    ),
    monthlyRentMax: nullableSafeIntegerAt(
      detail.monthlyRentMax ?? null,
      `${path}.monthlyRentMax`,
    ),
    images: stringArrayAt(
      recordField(detail, 'images', path),
      `${path}.images`,
    ),
    overviewImageUrl: nullableStringAt(
      recordField(detail, 'overviewImageUrl', path),
      `${path}.overviewImageUrl`,
    ),
    ...(detail.maintenance == null ? {} : { maintenance: decodeMaintenance(detail.maintenance, `${path}.maintenance`) }),
    housingTypes: decodeComplexHousingTypes(
      recordField(detail, 'housingTypes', path),
      `${path}.housingTypes`,
    ),
    currentAnnouncements: decodeComplexCurrentAnnouncements(
      recordField(detail, 'currentAnnouncements', path),
      `${path}.currentAnnouncements`,
    ),
    ...(Object.hasOwn(detail, 'currentHomes') ? { currentHomes: arrayAt(detail.currentHomes, `${path}.currentHomes`).map((item, index) => {
      const homesPath = `${path}.currentHomes[${index}]`
      const current = recordAt(item, homesPath)
      return {
        announcementId: positiveSafeIntegerAt(recordField(current, 'announcementId', homesPath), `${homesPath}.announcementId`),
        groups: arrayAt(recordField(current, 'groups', homesPath), `${homesPath}.groups`).map((group, groupIndex) => {
          const groupPath = `${homesPath}.groups[${groupIndex}]`
          const { name, waitlistCount } = recordAt(group, groupPath)
          return { name: stringAt(name, `${groupPath}.name`), waitlistCount: nullableSafeIntegerAt(waitlistCount, `${groupPath}.waitlistCount`) }
        }),
        homes: decodeHomes(recordField(current, 'homes', homesPath), `${homesPath}.homes`),
      }
    }) } : {}),
  }
}

function decodeNullableComplexAddress(
  value: unknown,
  path: string,
): RawComplexAddress | null {
  if (value === null) {
    return null
  }

  const address = recordAt(value, path)
  return {
    regionName: nullableStringAt(
      recordField(address, 'regionName', path),
      `${path}.regionName`,
    ),
    roadAddress: nullableStringAt(
      recordField(address, 'roadAddress', path),
      `${path}.roadAddress`,
    ),
    latitude: nullableFiniteNumberAt(
      recordField(address, 'latitude', path),
      `${path}.latitude`,
    ),
    longitude: nullableFiniteNumberAt(
      recordField(address, 'longitude', path),
      `${path}.longitude`,
    ),
  }
}

function decodeComplexHousingTypes(
  value: unknown,
  path: string,
): readonly RawComplexHousingType[] {
  return arrayAt(value, path).map((item, index) =>
    decodeComplexHousingType(item, `${path}[${index}]`),
  )
}

function decodeComplexHousingType(
  value: unknown,
  path: string,
): RawComplexHousingType {
  const housingType = recordAt(value, path)

  return {
    housingTypeId: positiveSafeIntegerAt(
      recordField(housingType, 'housingTypeId', path),
      `${path}.housingTypeId`,
    ),
    name: nullableStringAt(
      recordField(housingType, 'name', path),
      `${path}.name`,
    ),
    exclusiveArea: nullableFiniteNumberAt(
      recordField(housingType, 'exclusiveArea', path),
      `${path}.exclusiveArea`,
    ),
    supplyArea: nullableFiniteNumberAt(
      recordField(housingType, 'supplyArea', path),
      `${path}.supplyArea`,
    ),
    floorPlanImageUrl: nullableStringAt(
      recordField(housingType, 'floorPlanImageUrl', path),
      `${path}.floorPlanImageUrl`,
    ),
    floorPlan3dImageUrl: nullableStringAt(
      recordField(housingType, 'floorPlan3dImageUrl', path),
      `${path}.floorPlan3dImageUrl`,
    ),
    isDuplex: nullableBooleanAt(
      recordField(housingType, 'isDuplex', path),
      `${path}.isDuplex`,
    ),
    maintenanceFee: nullableSafeIntegerAt(
      recordField(housingType, 'maintenanceFee', path),
      `${path}.maintenanceFee`,
    ),
    basicRentalCondition: decodeBasicRentalCondition(
      housingType.basicRentalCondition ?? null,
      `${path}.basicRentalCondition`,
    ),
    currentSupplyConditions: decodeComplexSupplyConditions(
      recordField(housingType, 'currentSupplyConditions', path),
      `${path}.currentSupplyConditions`,
    ),
  }
}

function decodeBasicRentalCondition(
  value: unknown,
  path: string,
): ComplexBasicRentalCondition | null {
  if (value === null) return null
  const condition = recordAt(value, path)
  const deposit = nullableSafeIntegerAt(recordField(condition, 'deposit', path), `${path}.deposit`)
  const monthlyRent = nullableSafeIntegerAt(recordField(condition, 'monthlyRent', path), `${path}.monthlyRent`)
  if (deposit !== null && deposit < 0) throw new PublicHousingContractError(`${path}.deposit`)
  if (monthlyRent !== null && monthlyRent < 0) throw new PublicHousingContractError(`${path}.monthlyRent`)
  return {
    deposit,
    monthlyRent,
    source: nullableStringAt(recordField(condition, 'source', path), `${path}.source`),
    sourceUrl: nullableStringAt(recordField(condition, 'sourceUrl', path), `${path}.sourceUrl`),
    collectedAt: nullableStringAt(recordField(condition, 'collectedAt', path), `${path}.collectedAt`),
  }
}

function decodeComplexSupplyConditions(
  value: unknown,
  path: string,
): readonly RawComplexSupplyCondition[] {
  return arrayAt(value, path).map((item, index) =>
    decodeComplexSupplyCondition(item, `${path}[${index}]`),
  )
}

function decodeComplexSupplyCondition(
  value: unknown,
  path: string,
): RawComplexSupplyCondition {
  const condition = recordAt(value, path)

  return {
    target: nullableStringAt(
      recordField(condition, 'target', path),
      `${path}.target`,
    ),
    deposit: nullableSafeIntegerAt(
      recordField(condition, 'deposit', path),
      `${path}.deposit`,
    ),
    monthlyRent: nullableSafeIntegerAt(
      recordField(condition, 'monthlyRent', path),
      `${path}.monthlyRent`,
    ),
    convertibleDeposit: nullableSafeIntegerAt(
      recordField(condition, 'convertibleDeposit', path),
      `${path}.convertibleDeposit`,
    ),
    // 게시일을 내려 주기 전 백엔드와 함께 배포되는 동안에는 없을 수 있어 날짜 없음으로 읽는다.
    postedDate: Object.hasOwn(condition, 'postedDate')
      ? nullableDateStringAt(condition.postedDate, `${path}.postedDate`)
      : null,
    ...(condition.supplyConfirmed === undefined ? {} : {
      supplyConfirmed: booleanAt(condition.supplyConfirmed, `${path}.supplyConfirmed`),
    }),
  }
}

function decodeComplexCurrentAnnouncements(
  value: unknown,
  path: string,
): readonly RawComplexCurrentAnnouncement[] {
  return arrayAt(value, path).map((item, index) =>
    decodeComplexCurrentAnnouncement(item, `${path}[${index}]`),
  )
}

function decodeComplexCurrentAnnouncement(
  value: unknown,
  path: string,
): RawComplexCurrentAnnouncement {
  const announcement = recordAt(value, path)

  return {
    announcementId: positiveSafeIntegerAt(
      recordField(announcement, 'announcementId', path),
      `${path}.announcementId`,
    ),
    title: nullableStringAt(
      recordField(announcement, 'title', path),
      `${path}.title`,
    ),
    publicationType: nullableStringAt(
      recordField(announcement, 'publicationType', path),
      `${path}.publicationType`,
    ),
    applicationStatus: nullableStringAt(
      recordField(announcement, 'applicationStatus', path),
      `${path}.applicationStatus`,
    ),
    targets: stringArrayAt(
      recordField(announcement, 'targets', path),
      `${path}.targets`,
    ),
    applicationStartAt: nullableDateStringAt(
      recordField(announcement, 'applicationStartAt', path),
      `${path}.applicationStartAt`,
    ),
    applicationEndAt: nullableDateStringAt(
      recordField(announcement, 'applicationEndAt', path),
      `${path}.applicationEndAt`,
    ),
    dDay: nullableSafeIntegerAt(
      recordField(announcement, 'dDay', path),
      `${path}.dDay`,
    ),
    actualCompetitionRate: nullableFiniteNumberAt(
      recordField(announcement, 'actualCompetitionRate', path),
      `${path}.actualCompetitionRate`,
    ),
    ...(announcement.supplyConfirmed === undefined ? {} : {
      supplyConfirmed: booleanAt(announcement.supplyConfirmed, `${path}.supplyConfirmed`),
    }),
  }
}

function decodeComplexListItem(
  value: unknown,
  path: string,
): RawComplexListItem {
  const item = recordAt(value, path)

  return {
    complexId: positiveSafeIntegerAt(
      recordField(item, 'complexId', path),
      `${path}.complexId`,
    ),
    thumbnailImageUrl: nullableStringAt(
      recordField(item, 'thumbnailImageUrl', path),
      `${path}.thumbnailImageUrl`,
    ),
    regionName: nullableStringAt(
      recordField(item, 'regionName', path),
      `${path}.regionName`,
    ),
    // 이 값을 주지 않는 이전 서버의 응답도 읽는다.
    ...(item.neighborhoodName === undefined ? {} : {
      neighborhoodName: nullableStringAt(item.neighborhoodName, `${path}.neighborhoodName`),
    }),
    name: nullableStringAt(recordField(item, 'name', path), `${path}.name`),
    rentalType: nullableStringAt(
      recordField(item, 'rentalType', path),
      `${path}.rentalType`,
    ),
    agency: decodeNullableAgency(
      recordField(item, 'agency', path),
      `${path}.agency`,
    ),
    exclusiveAreaMin: nullableFiniteNumberAt(
      recordField(item, 'exclusiveAreaMin', path),
      `${path}.exclusiveAreaMin`,
    ),
    exclusiveAreaMax: nullableFiniteNumberAt(
      recordField(item, 'exclusiveAreaMax', path),
      `${path}.exclusiveAreaMax`,
    ),
    depositMin: nullableSafeIntegerAt(
      recordField(item, 'depositMin', path),
      `${path}.depositMin`,
    ),
    depositMax: nullableSafeIntegerAt(
      recordField(item, 'depositMax', path),
      `${path}.depositMax`,
    ),
    monthlyRentMin: nullableSafeIntegerAt(
      recordField(item, 'monthlyRentMin', path),
      `${path}.monthlyRentMin`,
    ),
    monthlyRentMax: nullableSafeIntegerAt(
      recordField(item, 'monthlyRentMax', path),
      `${path}.monthlyRentMax`,
    ),
    representativeAnnouncement: decodeNullableRepresentativeAnnouncement(
      recordField(item, 'representativeAnnouncement', path),
      `${path}.representativeAnnouncement`,
    ),
  }
}

function decodeAnnouncementListItem(
  value: unknown,
  path: string,
): RawAnnouncementListItem {
  const item = recordAt(value, path)

  return {
    announcementId: positiveSafeIntegerAt(
      recordField(item, 'announcementId', path),
      `${path}.announcementId`,
    ),
    publicationType: nullableStringAt(
      recordField(item, 'publicationType', path),
      `${path}.publicationType`,
    ),
    applicationStatus: nullableStringAt(
      recordField(item, 'applicationStatus', path),
      `${path}.applicationStatus`,
    ),
    rentalType: nullableStringAt(
      recordField(item, 'rentalType', path),
      `${path}.rentalType`,
    ),
    recruitmentType: nullableStringAt(
      recordField(item, 'recruitmentType', path),
      `${path}.recruitmentType`,
    ),
    title: nullableStringAt(
      recordField(item, 'title', path),
      `${path}.title`,
    ),
    regionNames: stringArrayAt(
      recordField(item, 'regionNames', path),
      `${path}.regionNames`,
    ),
    publishedAt: nullableDateStringAt(
      recordField(item, 'publishedAt', path),
      `${path}.publishedAt`,
    ),
    applicationStartAt: nullableDateStringAt(
      recordField(item, 'applicationStartAt', path),
      `${path}.applicationStartAt`,
    ),
    applicationEndAt: nullableDateStringAt(
      recordField(item, 'applicationEndAt', path),
      `${path}.applicationEndAt`,
    ),
    dDay: nullableSafeIntegerAt(
      recordField(item, 'dDay', path),
      `${path}.dDay`,
    ),
    ...(Object.hasOwn(item, 'winnerAnnouncementAt') ? {
      winnerAnnouncementAt: nullableDateStringAt(item.winnerAnnouncementAt, `${path}.winnerAnnouncementAt`),
    } : {}),
    viewCount: safeIntegerAt(
      recordField(item, 'viewCount', path),
      `${path}.viewCount`,
    ),
    supplyComplexCount: safeIntegerAt(
      recordField(item, 'supplyComplexCount', path),
      `${path}.supplyComplexCount`,
    ),
    supplyHouseholdCount: nullableSafeIntegerAt(
      recordField(item, 'supplyHouseholdCount', path),
      `${path}.supplyHouseholdCount`,
    ),
    ...(item.waitlistCount === undefined ? {} : {
      waitlistCount: nullableSafeIntegerAt(item.waitlistCount, `${path}.waitlistCount`),
    }),
    agency: decodeNullableAgency(
      recordField(item, 'agency', path),
      `${path}.agency`,
    ),
    actualCompetitionRate: nullableFiniteNumberAt(
      recordField(item, 'actualCompetitionRate', path),
      `${path}.actualCompetitionRate`,
    ),
    predictedCompetitionRate: nullableFiniteNumberAt(
      recordField(item, 'predictedCompetitionRate', path),
      `${path}.predictedCompetitionRate`,
    ),
    thumbnailImageUrl: nullableStringAt(
      recordField(item, 'thumbnailImageUrl', path),
      `${path}.thumbnailImageUrl`,
    ),
    ...(item.supplyConfirmed === undefined ? {} : {
      supplyConfirmed: booleanAt(item.supplyConfirmed, `${path}.supplyConfirmed`),
    }),
  }
}

export function decodeMapComplex(
  value: unknown,
  path: string,
): RawMapComplex {
  const item = recordAt(value, path)

  return {
    ...(Object.hasOwn(item, 'applicationStatus') ? {
      applicationStatus: nullableStringAt(item.applicationStatus, `${path}.applicationStatus`),
    } : {}),
    complexId: positiveSafeIntegerAt(
      recordField(item, 'complexId', path),
      `${path}.complexId`,
    ),
    name: nullableStringAt(recordField(item, 'name', path), `${path}.name`),
    latitude: finiteNumberAt(
      recordField(item, 'latitude', path),
      `${path}.latitude`,
    ),
    longitude: finiteNumberAt(
      recordField(item, 'longitude', path),
      `${path}.longitude`,
    ),
    rentalType: nullableStringAt(
      recordField(item, 'rentalType', path),
      `${path}.rentalType`,
    ),
    agency: decodeNullableAgency(
      recordField(item, 'agency', path),
      `${path}.agency`,
    ),
    exclusiveAreaMin: nullableFiniteNumberAt(
      recordField(item, 'exclusiveAreaMin', path),
      `${path}.exclusiveAreaMin`,
    ),
    exclusiveAreaMax: nullableFiniteNumberAt(
      recordField(item, 'exclusiveAreaMax', path),
      `${path}.exclusiveAreaMax`,
    ),
    depositMin: nullableSafeIntegerAt(
      recordField(item, 'depositMin', path),
      `${path}.depositMin`,
    ),
    depositMax: nullableSafeIntegerAt(
      recordField(item, 'depositMax', path),
      `${path}.depositMax`,
    ),
    monthlyRentMin: nullableSafeIntegerAt(
      recordField(item, 'monthlyRentMin', path),
      `${path}.monthlyRentMin`,
    ),
    monthlyRentMax: nullableSafeIntegerAt(
      recordField(item, 'monthlyRentMax', path),
      `${path}.monthlyRentMax`,
    ),
  }
}

function decodeAgency(value: unknown, path: string): HousingAgency {
  const agency = recordAt(value, path)

  return {
    code: nullableStringAt(recordField(agency, 'code', path), `${path}.code`),
    name: nullableStringAt(recordField(agency, 'name', path), `${path}.name`),
  }
}

function decodeNullableAgency(
  value: unknown,
  path: string,
): HousingAgency | null {
  if (value === null) {
    return null
  }
  return decodeAgency(value, path)
}

function decodeNullableRepresentativeAnnouncement(
  value: unknown,
  path: string,
): RawRepresentativeAnnouncement | null {
  if (value === null) {
    return null
  }

  const announcement = recordAt(value, path)
  return {
    announcementId: positiveSafeIntegerAt(
      recordField(announcement, 'announcementId', path),
      `${path}.announcementId`,
    ),
    publicationType: nullableStringAt(
      recordField(announcement, 'publicationType', path),
      `${path}.publicationType`,
    ),
    applicationStatus: nullableStringAt(
      recordField(announcement, 'applicationStatus', path),
      `${path}.applicationStatus`,
    ),
    applicationEndAt: nullableDateStringAt(
      recordField(announcement, 'applicationEndAt', path),
      `${path}.applicationEndAt`,
    ),
    dDay: nullableSafeIntegerAt(
      recordField(announcement, 'dDay', path),
      `${path}.dDay`,
    ),
  }
}

function recordField(
  record: Record<string, unknown>,
  field: string,
  path: string,
): unknown {
  if (!Object.hasOwn(record, field)) {
    throw new PublicHousingContractError(`${path}.${field}`)
  }
  return record[field]
}

function recordAt(value: unknown, path: string): Record<string, unknown> {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) {
    throw new PublicHousingContractError(path)
  }
  return value as Record<string, unknown>
}

function arrayAt(value: unknown, path: string): readonly unknown[] {
  if (!Array.isArray(value)) {
    throw new PublicHousingContractError(path)
  }
  return value
}

function stringArrayAt(value: unknown, path: string): readonly string[] {
  return arrayAt(value, path).map((item, index) =>
    stringAt(item, `${path}[${index}]`),
  )
}

function stringAt(value: unknown, path: string): string {
  if (typeof value !== 'string') {
    throw new PublicHousingContractError(path)
  }
  return value
}

function nullableStringAt(value: unknown, path: string): string | null {
  if (value === null) {
    return null
  }
  return stringAt(value, path)
}

function booleanAt(value: unknown, path: string): boolean {
  if (typeof value !== 'boolean') {
    throw new PublicHousingContractError(path)
  }
  return value
}

function nullableBooleanAt(value: unknown, path: string): boolean | null {
  if (value === null) {
    return null
  }
  return booleanAt(value, path)
}

function finiteNumberAt(value: unknown, path: string): number {
  if (typeof value !== 'number' || !Number.isFinite(value)) {
    throw new PublicHousingContractError(path)
  }
  return value
}

function nullableFiniteNumberAt(value: unknown, path: string): number | null {
  if (value === null) {
    return null
  }
  return finiteNumberAt(value, path)
}

function positiveSafeIntegerAt(value: unknown, path: string): number {
  const integer = safeIntegerAt(value, path)
  if (integer <= 0) {
    throw new PublicHousingContractError(path)
  }
  return integer
}

function safeIntegerAt(value: unknown, path: string): number {
  if (!Number.isSafeInteger(value)) {
    throw new PublicHousingContractError(path)
  }
  return value as number
}

function nullableSafeIntegerAt(value: unknown, path: string): number | null {
  if (value === null) {
    return null
  }
  return safeIntegerAt(value, path)
}

function dateStringAt(value: unknown, path: string): string {
  const date = stringAt(value, path)
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date)) {
    throw new PublicHousingContractError(path)
  }
  return date
}

function nullableDateStringAt(value: unknown, path: string): string | null {
  if (value === null) {
    return null
  }
  return dateStringAt(value, path)
}

function nullableDateTimeStringAt(
  value: unknown,
  path: string,
): string | null {
  if (value === null) {
    return null
  }

  const dateTime = stringAt(value, path)
  if (!/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?$/.test(dateTime)) {
    throw new PublicHousingContractError(path)
  }
  return dateTime
}

function nullableYearMonthStringAt(
  value: unknown,
  path: string,
): string | null {
  if (value === null) {
    return null
  }

  const yearMonth = stringAt(value, path)
  if (!/^\d{4}-\d{2}$/.test(yearMonth)) {
    throw new PublicHousingContractError(path)
  }
  return yearMonth
}
