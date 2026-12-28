export interface MapBounds {
  readonly southWestLat: number
  readonly southWestLng: number
  readonly northEastLat: number
  readonly northEastLng: number
}

export interface HousingAgency {
  readonly code: string | null
  readonly name: string | null
}

export interface RawRepresentativeAnnouncement {
  readonly announcementId: number
  readonly publicationType: string | null
  readonly applicationStatus: string | null
  readonly applicationEndAt: string | null
  readonly dDay: number | null
}

export interface RawComplexListItem {
  readonly complexId: number
  readonly thumbnailImageUrl: string | null
  readonly regionName: string | null
  readonly neighborhoodName?: string | null
  readonly name: string | null
  readonly rentalType: string | null
  readonly agency: HousingAgency | null
  readonly exclusiveAreaMin: number | null
  readonly exclusiveAreaMax: number | null
  readonly depositMin: number | null
  readonly depositMax: number | null
  readonly monthlyRentMin: number | null
  readonly monthlyRentMax: number | null
  readonly representativeAnnouncement: RawRepresentativeAnnouncement | null
}

export interface RawComplexPage {
  readonly totalCount?: number | null
  readonly items: readonly RawComplexListItem[]
  readonly nextCursor: string | null
  readonly hasNext: boolean
}

export interface RawMapComplex {
  readonly applicationStatus?: string | null
  readonly complexId: number
  readonly name: string | null
  readonly latitude: number
  readonly longitude: number
  readonly rentalType: string | null
  readonly agency: HousingAgency | null
  readonly exclusiveAreaMin: number | null
  readonly exclusiveAreaMax: number | null
  readonly depositMin: number | null
  readonly depositMax: number | null
  readonly monthlyRentMin: number | null
  readonly monthlyRentMax: number | null
}

export interface RawMapComplexResponse {
  readonly items: readonly RawMapComplex[]
}

export interface RepresentativeAnnouncement {
  readonly announcementId: string
  readonly publicationType: string | null
  readonly applicationStatus: string | null
  readonly applicationEndAt: string | null
  readonly dDay: number | null
}

export interface ComplexListItem {
  readonly complexId: string
  readonly thumbnailImageUrl: string | null
  readonly regionName: string | null
  /** 단지가 있는 읍·면·동 이름('공덕동') */
  readonly neighborhoodName?: string | null
  readonly name: string | null
  readonly rentalType: string | null
  readonly agency: HousingAgency | null
  readonly exclusiveAreaMin: number | null
  readonly exclusiveAreaMax: number | null
  readonly depositMin: number | null
  readonly depositMax: number | null
  readonly monthlyRentMin: number | null
  readonly monthlyRentMax: number | null
  readonly representativeAnnouncement: RepresentativeAnnouncement | null
  readonly raw: RawComplexListItem
}

export interface ComplexPage {
  readonly totalCount?: number | null
  readonly items: readonly ComplexListItem[]
  readonly nextCursor: string | null
  readonly hasNext: boolean
  readonly raw: RawComplexPage
}

export interface MapComplex {
  readonly applicationStatus?: string | null
  readonly complexId: string
  readonly name: string | null
  readonly latitude: number
  readonly longitude: number
  readonly rentalType: string | null
  readonly agency: HousingAgency | null
  readonly exclusiveAreaMin: number | null
  readonly exclusiveAreaMax: number | null
  readonly depositMin: number | null
  readonly depositMax: number | null
  readonly monthlyRentMin: number | null
  readonly monthlyRentMax: number | null
  readonly raw: RawMapComplex
}

export interface RawComplexAddress {
  readonly regionName: string | null
  readonly roadAddress: string | null
  readonly latitude: number | null
  readonly longitude: number | null
}

export interface RawComplexSupplyCondition {
  readonly target: string | null
  readonly deposit: number | null
  readonly monthlyRent: number | null
  readonly convertibleDeposit: number | null
  /** 이 조건을 낸 공고의 게시일(YYYY-MM-DD). */
  readonly postedDate: string | null
  /** 공고문으로 확정한 공급정보인지. 이 필드가 없던 이전 API 응답을 위해 생략할 수 있다. */
  readonly supplyConfirmed?: boolean
}

export interface ComplexBasicRentalCondition {
  readonly deposit: number | null
  readonly monthlyRent: number | null
  readonly source: string | null
  readonly sourceUrl: string | null
  readonly collectedAt: string | null
}

/** K-apt가 공개한 한 달 관리비에서 단지 전체에 같은 값. 주택형마다 다른 공용관리비는 주택형에 있다. */
export interface ComplexMaintenance {
  /** 관리비가 부과된 달(YYYY-MM) */
  readonly month: string
  /** 한 세대가 쓴 만큼 낸 전기·수도·난방 등의 평균. 이상한 값이면 null */
  readonly averageUsageFee: AverageUsageFee | null
}

export interface AverageUsageFee {
  readonly total: number
  readonly electricity: number | null
  readonly water: number | null
  /** 개별난방 단지는 가스 회사에 따로 내므로 null */
  readonly heating: number | null
}

export interface RawComplexHousingType {
  readonly housingTypeId: number
  readonly name: string | null
  readonly exclusiveArea: number | null
  readonly supplyArea: number | null
  readonly floorPlanImageUrl: string | null
  readonly floorPlan3dImageUrl: string | null
  readonly isDuplex: boolean | null
  /** 이 전용면적의 한 달 공용관리비 */
  readonly maintenanceFee: number | null
  readonly basicRentalCondition: ComplexBasicRentalCondition | null
  readonly currentSupplyConditions: readonly RawComplexSupplyCondition[]
}

export interface RawComplexCurrentAnnouncement {
  readonly announcementId: number
  readonly title: string | null
  readonly publicationType: string | null
  readonly applicationStatus: string | null
  readonly targets: readonly string[]
  readonly applicationStartAt: string | null
  readonly applicationEndAt: string | null
  readonly dDay: number | null
  readonly actualCompetitionRate: number | null
  /** 공고문으로 확정한 공급정보인지. 이 필드가 없던 이전 API 응답을 위해 생략할 수 있다. */
  readonly supplyConfirmed?: boolean
}

export interface RawComplexDetail {
  readonly complexId: number
  readonly name: string | null
  readonly rentalType: string | null
  readonly agency: HousingAgency | null
  readonly address: RawComplexAddress | null
  readonly completionDate: string | null
  readonly buildingType: string | null
  readonly hasElevator: boolean | null
  readonly heatingType: string | null
  readonly corridorType: string | null
  readonly moveOutCountLastYear: number | null
  readonly totalHouseholdCount: number | null
  readonly totalParkingCount: number | null
  readonly depositMin: number | null
  readonly depositMax: number | null
  readonly monthlyRentMin: number | null
  readonly monthlyRentMax: number | null
  readonly images: readonly string[]
  readonly overviewImageUrl: string | null
  readonly housingTypes: readonly RawComplexHousingType[]
  /** 관리비를 아는 단지에만 있다. */
  readonly maintenance?: ComplexMaintenance | null
  readonly currentAnnouncements: readonly RawComplexCurrentAnnouncement[]
  /** 이 건물에서 지금 모집하는 집. 집마다 금액이 다른 매입임대 건물에만 있다. */
  readonly currentHomes?: readonly { readonly announcementId: number, readonly groups: readonly RecruitmentGroup[], readonly homes: readonly RawAnnouncementHome[] }[]
}

export type ComplexAddress = RawComplexAddress

export interface ComplexSupplyCondition {
  readonly target: string | null
  readonly deposit: number | null
  readonly monthlyRent: number | null
  readonly convertibleDeposit: number | null
  /** 이 조건을 낸 공고의 게시일(YYYY-MM-DD). */
  readonly postedDate: string | null
  /** 공고문으로 확정한 공고의 조건인지. 공고문 확인 전 공고는 공급정보가 없어 조건이 오지 않는다. */
  readonly supplyConfirmed: boolean
}

export interface ComplexHousingType {
  readonly housingTypeId: string
  readonly name: string | null
  readonly exclusiveArea: number | null
  readonly supplyArea: number | null
  readonly floorPlanImageUrl: string | null
  readonly floorPlan3dImageUrl: string | null
  readonly isDuplex: boolean | null
  /** 이 전용면적의 한 달 공용관리비 */
  readonly maintenanceFee: number | null
  readonly basicRentalCondition: ComplexBasicRentalCondition | null
  readonly currentSupplyConditions: readonly ComplexSupplyCondition[]
}

export interface ComplexCurrentAnnouncement {
  readonly announcementId: string
  readonly title: string | null
  readonly publicationType: string | null
  readonly applicationStatus: string | null
  readonly targets: readonly string[]
  readonly applicationStartAt: string | null
  readonly applicationEndAt: string | null
  readonly dDay: number | null
  readonly actualCompetitionRate: number | null
  /** 공고문으로 확정한 공급정보인지. false면 공고문 확인 전이라 이 공고의 공급정보가 없다. */
  readonly supplyConfirmed: boolean
}

/** 현재 공고 하나가 이 건물에서 모집하는 집 */
/** 여러 집을 묶어 신청받는 주택군. 예비입주자 수는 이 건물만이 아니라 주택군 전체의 수다. */
export interface RecruitmentGroup {
  readonly name: string
  readonly waitlistCount: number | null
}

export interface ComplexCurrentHomes {
  readonly announcementId: string
  /** 집마다 따로 신청하면 비어 있다. */
  readonly groups: readonly RecruitmentGroup[]
  readonly homes: readonly AnnouncementHome[]
}

/** 기관이 모집 공고나 공공데이터로 내놓은 평면도 한 장. 그림이 기관 서버에 있으면 열리지 않을 수 있다. */
export interface ComplexFloorPlan {
  /** 기관이 적은 주택형 이름. '26A', '청년'처럼 단지의 주택형 이름과 다를 수 있다. */
  readonly typeName: string
  /** 기관이 그림과 함께 적은 전용면적 */
  readonly exclusiveArea: number | null
  readonly imageUrl: string
  readonly perspectiveImageUrl: string | null
  /** 이 평면도로 볼 수 있는 단지 주택형. 확인하지 못하면 비어 있다. */
  readonly housingTypeIds: readonly string[]
  readonly source: ComplexFloorPlanSource
}

export interface ComplexFloorPlanSource {
  readonly agency: string
  /** 기관 공고면 ANNOUNCEMENT, 공공데이터면 OPEN_DATA */
  readonly kind: string
  readonly name: string
  readonly publishedDate: string | null
  readonly url: string
}

export interface ComplexDetail {
  readonly complexId: string
  readonly name: string | null
  readonly rentalType: string | null
  readonly agency: HousingAgency | null
  readonly address: ComplexAddress | null
  readonly completionDate: string | null
  readonly buildingType: string | null
  readonly hasElevator: boolean | null
  readonly heatingType: string | null
  readonly corridorType: string | null
  readonly moveOutCountLastYear: number | null
  readonly totalHouseholdCount: number | null
  readonly totalParkingCount: number | null
  readonly depositMin: number | null
  readonly depositMax: number | null
  readonly monthlyRentMin: number | null
  readonly monthlyRentMax: number | null
  readonly images: readonly string[]
  readonly overviewImageUrl: string | null
  readonly housingTypes: readonly ComplexHousingType[]
  readonly maintenance?: ComplexMaintenance | null
  readonly currentAnnouncements: readonly ComplexCurrentAnnouncement[]
  readonly currentHomes?: readonly ComplexCurrentHomes[]
  readonly raw: RawComplexDetail
}

export interface RawAnnouncementListItem {
  readonly announcementId: number
  readonly publicationType: string | null
  readonly applicationStatus: string | null
  readonly rentalType: string | null
  readonly recruitmentType: string | null
  readonly title: string | null
  readonly regionNames: readonly string[]
  readonly publishedAt: string | null
  readonly applicationStartAt: string | null
  readonly applicationEndAt: string | null
  readonly dDay: number | null
  /** 이 필드가 없던 이전 API 응답을 위해 생략할 수 있다. */
  readonly winnerAnnouncementAt?: string | null
  readonly viewCount: number
  readonly supplyComplexCount: number
  readonly supplyHouseholdCount: number | null
  /** supplyHouseholdCount 가운데 예비입주자로 모집하는 수. 공급표를 확인하기 전이면 null이다. */
  readonly waitlistCount?: number | null
  readonly agency: HousingAgency | null
  readonly actualCompetitionRate: number | null
  readonly predictedCompetitionRate: number | null
  readonly thumbnailImageUrl: string | null
  /** false면 공고문 확인 전이라 공급 세대수가 없다. 이 필드가 없던 이전 API 응답을 위해 생략할 수 있다. */
  readonly supplyConfirmed?: boolean
}

export interface RawAnnouncementPage {
  readonly totalCount?: number | null
  readonly items: readonly RawAnnouncementListItem[]
  readonly nextCursor: string | null
  readonly hasNext: boolean
}

export interface AnnouncementListItem {
  readonly announcementId: string
  readonly publicationType: string | null
  readonly applicationStatus: string | null
  readonly rentalType: string | null
  readonly recruitmentType: string | null
  readonly title: string | null
  readonly regionNames: readonly string[]
  readonly publishedAt: string | null
  readonly applicationStartAt: string | null
  readonly applicationEndAt: string | null
  readonly dDay: number | null
  readonly winnerAnnouncementAt?: string | null
  readonly viewCount: number
  readonly supplyComplexCount: number
  readonly supplyHouseholdCount: number | null
  /** supplyHouseholdCount 가운데 예비입주자로 모집하는 수. 공급표를 확인하기 전이면 null이다. */
  readonly waitlistCount?: number | null
  readonly agency: HousingAgency | null
  readonly actualCompetitionRate: number | null
  readonly predictedCompetitionRate: number | null
  readonly thumbnailImageUrl: string | null
  /** false면 공고문 확인 전이라 공급 세대수가 없다. 값이 없는 이전 응답은 확인한 정보로 본다. */
  readonly supplyConfirmed: boolean
  readonly raw: RawAnnouncementListItem
}

export interface AnnouncementPage {
  readonly totalCount?: number | null
  readonly items: readonly AnnouncementListItem[]
  readonly nextCursor: string | null
  readonly hasNext: boolean
  readonly raw: RawAnnouncementPage
}

export interface RawAnnouncementReceptionPlace {
  readonly name: string | null
  readonly method: string | null
  readonly address: string | null
  readonly phoneNumber: string | null
  readonly url: string | null
  /** 이 접수처의 안내 한 줄. 예전 응답·스냅샷에는 없다. */
  readonly guidance?: string | null
}

export interface RawAnnouncementSchedule {
  readonly scheduleId: number
  readonly complexName?: string | null
  readonly type: string | null
  readonly name: string | null
  readonly startAt: string | null
  readonly endAt: string | null
}

export interface RawAnnouncementApplicationSchedule {
  readonly scheduleId: number
  readonly housingComplexId: number | null
  readonly complexName: string | null
  readonly supplyRank: string | null
  readonly state: string
  readonly condition: string | null
  readonly startDate: string
  readonly endDate: string
  readonly startTime: string | null
  readonly endTime: string | null
  readonly sourceUrl: string
  /** 공고문 페이지. 관리자가 알 때만 있다. */
  readonly sourcePage: number | null
}

export interface AnnouncementApplicationSchedule extends Omit<RawAnnouncementApplicationSchedule, 'scheduleId' | 'housingComplexId'> {
  readonly scheduleId: string
  readonly housingComplexId: string | null
}

export interface RawAnnouncementAttachment {
  readonly attachmentId: number
  readonly fileName: string | null
  readonly fileType: string | null
  readonly fileUrl: string | null
}

export interface RawAnnouncementSupplyComplex {
  readonly complexId: number
  readonly name: string | null
  readonly address: string | null
  readonly latitude?: number | null
  readonly longitude?: number | null
  readonly totalHouseholdCount: number | null
  readonly overviewImageUrl: string | null
  /** 관리비를 아는 단지에만 있다. */
  readonly maintenance?: ComplexMaintenance | null
}

export interface RawAnnouncementHousingType {
  readonly housingTypeId: number
  readonly name: string | null
  readonly exclusiveArea: number | null
  readonly supplyArea: number | null
  readonly floorPlanImageUrl: string | null
  readonly floorPlan3dImageUrl: string | null
}

export interface RawAnnouncementSupplyTarget {
  readonly supplyTargetId: number
  readonly target: string | null
  readonly priority: string | null
  readonly supplyHouseholdCount: number | null
  readonly waitlistCount: number | null
  readonly deposit: number | null
  readonly monthlyRent: number | null
  readonly convertibleDeposit: number | null
  readonly applicationCondition: string | null
  readonly sharedSupplyHouseholdCount?: SharedTargetCount | null
  readonly sharedWaitlistCount?: SharedTargetCount | null
}

/** 같은 공급행의 다른 대상과 함께 쓰는 수. 대상마다 나누지 않은 공고문 그대로의 수와 그 수를 함께 쓰는 대상 이름이다. */
export interface SharedTargetCount {
  readonly count: number
  readonly targets: readonly string[]
}

/** 집 한 채의 신청 대상별 금액(원). target은 대상을 나누지 않은 목록이면 null이다. */
export interface AnnouncementHomeLease {
  readonly supplyTargetId: string
  readonly target: string | null
  readonly deposit: number | null
  readonly monthlyRent: number | null
  /** 보증금을 최대로 올렸을 때의 보증금과 월세 */
  readonly maxConvertedDeposit: number | null
  readonly minConvertedMonthlyRent: number | null
  /** 보증금 없이 낼 때의 월세 */
  readonly noDepositMonthlyRent: number | null
}

/** 공고의 주택목록에 있는 집 한 채. 공급형·층·성별은 목록에 적힌 그대로다. */
export interface AnnouncementHome {
  readonly complexId: string
  readonly buildingDong: string | null
  readonly unitNumber: string
  readonly unitTypeName: string | null
  readonly exclusiveArea: number | null
  readonly roomCount: number | null
  readonly floorLabel: string | null
  readonly elevatorInstalled: boolean | null
  readonly genderLimit: string | null
  readonly leases: readonly AnnouncementHomeLease[]
}

export type RawAnnouncementHome = Omit<AnnouncementHome, 'complexId' | 'leases'> & {
  readonly housingComplexId: number
  readonly leases: readonly (Omit<AnnouncementHomeLease, 'supplyTargetId'> & { readonly supplyTargetId: number })[]
}

export interface RawAnnouncementSupplyRow {
  /** 이 행이 모집하는 단지 전부. 매입임대는 한 행이 건물 여러 곳을 모집한다. */
  readonly complexes?: readonly RawAnnouncementSupplyComplex[]
  /** 집마다 면적과 금액이 다른 공고(매입임대)에만 있다. */
  readonly homes?: readonly RawAnnouncementHome[]
  /** homes가 있을 때만 있다. true면 집들을 묶어 신청받는 주택군, false면 집 한 채에 따로 신청한다. */
  readonly homesGrouped?: boolean
  readonly displayHousingTypeName?: string | null
  readonly corrected?: boolean
  readonly exclusiveArea?: number | null
  readonly supplyArea?: number | null
  readonly sharedRecruitment?: { readonly id: number; readonly householdCount: number | null } | null
  readonly supplyRowId: number
  readonly sourceComplexName: string | null
  readonly sourceHousingTypeName: string | null
  readonly complex: RawAnnouncementSupplyComplex | null
  readonly housingType: RawAnnouncementHousingType | null
  readonly occupancyExpectedYearMonth: string | null
  readonly supplyType: string | null
  readonly totalSupplyHouseholdCount: number | null
  /** 이 줄의 전용면적으로 나눈 한 달 공용관리비 */
  readonly maintenanceFee?: number | null
  readonly targets: readonly RawAnnouncementSupplyTarget[]
}

export interface RawAnnouncementCompetition {
  readonly actualRate: number | null
  readonly predictedRate: number | null
}

/** 공고가 보이는 공고 목록 탭. 백엔드가 목록과 같은 기준으로 판정한다. */
export type AnnouncementListPhase = 'RECRUITING' | 'CLOSED' | 'NONE'

export interface RawAnnouncementDetail {
  readonly listPhase?: AnnouncementListPhase
  readonly announcementId: number
  readonly publicationType: string | null
  readonly correctionOrCancellationReason: string | null
  readonly applicationStatus: string | null
  readonly rentalType: string | null
  readonly recruitmentType: string | null
  readonly title: string | null
  readonly regionNames: readonly string[]
  readonly agency: HousingAgency | null
  readonly publishedAt: string | null
  readonly applicationStartAt: string | null
  readonly applicationEndAt: string | null
  readonly dDay: number | null
  readonly winnerAnnouncementAt: string | null
  readonly viewCount: number
  readonly targets: readonly string[]
  readonly supplyComplexCount: number
  readonly supplyHouseholdCount: number | null
  readonly documentLinkUrl: string | null
  readonly receptionPlaces: readonly RawAnnouncementReceptionPlace[]
  readonly schedules: readonly RawAnnouncementSchedule[]
  readonly applicationSchedules?: readonly RawAnnouncementApplicationSchedule[]
  readonly attachments: readonly RawAnnouncementAttachment[]
  readonly supplyRows: readonly RawAnnouncementSupplyRow[]
  readonly competition: RawAnnouncementCompetition | null
  /** false면 공고문 확인 전이라 공급정보(주택형·대상·세대수)가 없다. 이전 API 응답에는 없다. */
  readonly supplyConfirmed?: boolean
}

export type AnnouncementReceptionPlace = RawAnnouncementReceptionPlace

export interface AnnouncementSchedule {
  readonly scheduleId: string
  readonly complexName?: string | null
  readonly type: string | null
  readonly name: string | null
  readonly startAt: string | null
  readonly endAt: string | null
}

export interface AnnouncementAttachment {
  readonly attachmentId: string
  readonly fileName: string | null
  readonly fileType: string | null
  readonly fileUrl: string | null
}

export interface AnnouncementSupplyComplex {
  readonly complexId: string
  readonly name: string | null
  readonly address: string | null
  readonly latitude?: number | null
  readonly longitude?: number | null
  readonly totalHouseholdCount: number | null
  readonly overviewImageUrl: string | null
  /** 관리비를 아는 단지에만 있다. */
  readonly maintenance?: ComplexMaintenance | null
}

export interface AnnouncementHousingType {
  readonly housingTypeId: string
  readonly name: string | null
  readonly exclusiveArea: number | null
  readonly supplyArea: number | null
  readonly floorPlanImageUrl: string | null
  readonly floorPlan3dImageUrl: string | null
}

export interface AnnouncementSupplyTarget {
  readonly supplyTargetId: string
  readonly target: string | null
  readonly priority: string | null
  readonly supplyHouseholdCount: number | null
  readonly waitlistCount: number | null
  readonly deposit: number | null
  readonly monthlyRent: number | null
  readonly convertibleDeposit: number | null
  readonly applicationCondition: string | null
  readonly sharedSupplyHouseholdCount?: SharedTargetCount | null
  readonly sharedWaitlistCount?: SharedTargetCount | null
}

export interface AnnouncementSupplyRow {
  readonly complexes?: readonly AnnouncementSupplyComplex[]
  /** 이 행으로 모집하는 집. 있으면 면적과 금액은 이 집들의 값이고 행과 대상의 값은 비어 있다. */
  readonly homes?: readonly AnnouncementHome[]
  readonly homesGrouped?: boolean
  readonly displayHousingTypeName?: string | null
  readonly corrected?: boolean
  readonly exclusiveArea?: number | null
  readonly supplyArea?: number | null
  readonly sharedRecruitment?: { readonly id: number; readonly householdCount: number | null } | null
  readonly supplyRowId: string
  readonly sourceComplexName: string | null
  readonly sourceHousingTypeName: string | null
  readonly complex: AnnouncementSupplyComplex | null
  readonly housingType: AnnouncementHousingType | null
  readonly occupancyExpectedYearMonth: string | null
  readonly supplyType: string | null
  readonly totalSupplyHouseholdCount: number | null
  /** 이 줄의 전용면적으로 나눈 한 달 공용관리비 */
  readonly maintenanceFee?: number | null
  readonly targets: readonly AnnouncementSupplyTarget[]
}

export type AnnouncementCompetition = RawAnnouncementCompetition

export interface AnnouncementDetail {
  readonly announcementId: string
  readonly publicationType: string | null
  readonly correctionOrCancellationReason: string | null
  readonly applicationStatus: string | null
  readonly rentalType: string | null
  readonly recruitmentType: string | null
  readonly title: string | null
  readonly regionNames: readonly string[]
  readonly agency: HousingAgency | null
  readonly publishedAt: string | null
  readonly applicationStartAt: string | null
  readonly applicationEndAt: string | null
  readonly dDay: number | null
  readonly winnerAnnouncementAt: string | null
  readonly viewCount: number
  readonly targets: readonly string[]
  readonly supplyComplexCount: number
  readonly supplyHouseholdCount: number | null
  readonly documentLinkUrl: string | null
  readonly receptionPlaces: readonly AnnouncementReceptionPlace[]
  readonly schedules: readonly AnnouncementSchedule[]
  readonly applicationSchedules?: readonly AnnouncementApplicationSchedule[]
  readonly attachments: readonly AnnouncementAttachment[]
  readonly supplyRows: readonly AnnouncementSupplyRow[]
  readonly competition: AnnouncementCompetition | null
  /** false면 공고문 확인 전이라 공급정보가 없다. 값이 없는 이전 응답은 확인한 정보로 본다. */
  readonly supplyConfirmed: boolean
  /** 없으면 어느 탭에도 없는 것으로 본다. */
  readonly listPhase?: AnnouncementListPhase
  readonly raw: RawAnnouncementDetail
}
