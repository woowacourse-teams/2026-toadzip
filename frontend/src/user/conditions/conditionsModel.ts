// 사용자 입력과 최신 eligibility API의 상태를 보존한다. legacy MATCHED는 사용하지 않는다.

export const PROFILE_FIELDS = [
  'BIRTH_DATE',
  'RESIDENCE_REGION',
  'CURRENT_REGION_RESIDENCE_MONTHS',
  'CURRENT_LEASE_END_DATE',
  'IS_UNIVERSITY_STUDENT',
  'IS_JOB_SEEKER',
  'APPLICANT_OWNS_HOUSE',
  'APPLICANT_OWNS_CAR',
  'APPLICANT_CAR_VALUE',
  'APPLICANT_ASSETS',
  'APPLICANT_MONTHLY_INCOME',
  'FAMILY_TYPE',
  'IS_HOUSEHOLD_SEPARATED',
  'PARENTS_MONTHLY_INCOME',
  'REGISTERED_FAMILY_COUNT',
  'MARRIAGE_EVENT',
  'HAS_CHILDREN_OR_PREGNANCY',
  'CHILDREN_COUNT_INCLUDING_FETUS',
  'YOUNGEST_CHILD',
  'IS_DUAL_INCOME',
  'FAMILY_OWNS_HOUSE',
  'FAMILY_OWNS_CAR',
  'FAMILY_CAR_VALUE',
  'FAMILY_TOTAL_ASSETS',
  'HOUSEHOLD_MONTHLY_INCOME',
] as const

export type ProfileField = typeof PROFILE_FIELDS[number]
export type FamilyType = 'UNMARRIED' | 'SINGLE_PARENT' | 'COUPLE_OR_ENGAGED'
export type DateEventKind = 'REGISTERED' | 'PLANNED' | 'BORN' | 'EXPECTED'
export interface DateEvent { readonly kind: DateEventKind; readonly date: string }
export type FactValue = boolean | number | string | DateEvent
export interface Fact { readonly state: 'PROVIDED' | 'UNKNOWN' | 'NOT_APPLICABLE'; readonly value?: FactValue }
export type FamilyDetailsState = 'NOT_STARTED' | 'PROVIDED' | 'SKIPPED'

export interface ConditionProfile {
  readonly familyDetailsState: FamilyDetailsState
  readonly facts: Partial<Record<ProfileField, Fact>>
}

export interface StoredConditionProfile {
  readonly version: number
  readonly savedAt: string | null
  readonly profile: ConditionProfile
  readonly reevaluationState?: ProcessingState
}

export type CheckStatus = 'SATISFIED' | 'NOT_SATISFIED' | 'INPUT_NEEDED' | 'DIRECT_CHECK_REQUIRED'
export type TypeStatus = 'ELIGIBLE' | 'INELIGIBLE' | 'UNDETERMINED' | 'NOT_EVALUATED'
/** 지원 가능한 유형을 앞에 둔다. */
export const TYPE_STATUS_ORDER: Record<TypeStatus, number> = { ELIGIBLE: 0, UNDETERMINED: 1, INELIGIBLE: 2, NOT_EVALUATED: 3 }
export const CHECK_STATUS_ORDER: Record<CheckStatus, number> = { NOT_SATISFIED: 0, INPUT_NEEDED: 1, DIRECT_CHECK_REQUIRED: 2, SATISFIED: 3 }
export type MissingReason = 'LATER' | 'FAMILY_SKIPPED' | 'UNANSWERED'

export interface EvidenceRef {
  readonly page: number
  readonly location: string | null
  readonly fileName: string | null
}

export interface CheckView {
  readonly id: string
  readonly label: string
  readonly status: CheckStatus
  /** 내 값 문구. 입력 필요·공고문 확인이면 null */
  readonly mine: string | null
  /** 공고 기준 명사구('4,542만 원 이하', '세대원 모두 무주택'). 화면이 상태와 관계없이 앞에 '기준 '을 붙인다. */
  readonly criterion: string
  readonly basis: string | null
  readonly evidence: EvidenceRef | null
  /** 이 항목을 고치거나 채울 때 여는 입력 */
  readonly fields: readonly ProfileField[]
  readonly missingReason: MissingReason | null
}

export type GuidanceKind = 'REQUIRED_QUALIFICATION' | 'APPLICATION_EXCLUSION' | 'REQUIRED_CHECK' | 'OTHER_ROUTE' | 'PRIORITY_OPPORTUNITY' | 'PROCEDURE'

export interface GuidanceView {
  readonly kind: GuidanceKind
  readonly title: string
  readonly body: string
  /** 안내 아래 따로 보일 항목. 한 줄에 하나씩 점 목록으로 보인다. */
  readonly items: readonly string[]
  readonly evidence: EvidenceRef | null
}

export interface TypeView {
  readonly key: string
  readonly label: string
  readonly status: TypeStatus
  readonly units: string
  readonly checks: readonly CheckView[]
  readonly guidances: readonly GuidanceView[]
  readonly qualifications?: readonly RequiredQualification[]
  readonly exclusions?: readonly GuidanceView[]
  readonly missingInputs?: readonly ProfileField[]
  readonly regionCodes?: readonly string[]
}

export interface RequiredQualification {
  readonly title: string
  readonly body: string
  readonly items: readonly string[]
  readonly evidence: EvidenceRef | null
}

export type ComparisonAvailability = 'AVAILABLE' | 'NOT_STRUCTURED' | 'NOT_PUBLISHED' | 'CANCELLED'
export type ResultFreshness = 'CURRENT' | 'RECHECKING' | 'NOT_AVAILABLE'
export type ProcessingState = 'PENDING' | 'RUNNING' | 'DONE'
export interface EligibilityProcessing {
  readonly profileVersion: number
  readonly requestedVersion: number
  readonly state: ProcessingState
  readonly failedAttempts: number
}
export interface EligibilityDiscovery {
  readonly eventId: string
  readonly rootAnnouncementId: string
  readonly announcementId: string
  readonly optionIds: readonly string[]
  readonly discoveredAt: string
}
export interface DiscoveryPage {
  readonly items: readonly EligibilityDiscovery[]
  readonly nextCursor: number
  readonly hasMore: boolean
}

export interface ComparisonView {
  readonly announcementId: string
  readonly availability: ComparisonAvailability
  readonly freshness: ResultFreshness
  readonly status: TypeStatus | null
  readonly profileVersion: number
  readonly evaluatedProfileVersion: number | null
  readonly eligibleOptionIdsInRegion: readonly string[]
  readonly scopeNote: string | null
  readonly referenceDate: string
  readonly types: readonly TypeView[]
  /** 이번에 모집하는지 공고문에서 확인하지 못해 비교하지 않은 유형의 이름 */
  readonly unconfirmedTypes: readonly string[]
}

export interface ListConditionResult {
  readonly announcementId: string
  readonly availability: ComparisonAvailability
  readonly best: { readonly label: string; readonly status: TypeStatus } | null
  /** 이번에 모집하는지 몰라 비교하지 않은 유형이 있는지 */
  readonly hasUnconfirmedTypes: boolean
  readonly freshness: ResultFreshness
  readonly eligibleInRegion: boolean
  readonly missingInputs: readonly ProfileField[]
}

export interface AnnouncementRef {
  readonly announcementId: string
  readonly title: string | null
  readonly rentalType: string | null
  readonly applicationStatus: string | null
  readonly targets: readonly string[]
  readonly region?: string | null
}

export interface ConditionsRepository {
  loadProfile(signal?: AbortSignal): Promise<StoredConditionProfile>
  saveProfile(request: { readonly expectedVersion: number; readonly profile: ConditionProfile }): Promise<StoredConditionProfile>
  loadComparison(ref: AnnouncementRef, signal?: AbortSignal): Promise<ComparisonView>
  loadListResults(refs: readonly AnnouncementRef[], signal?: AbortSignal): Promise<ReadonlyMap<string, ListConditionResult>>
  loadProcessing(signal?: AbortSignal): Promise<EligibilityProcessing>
  loadDiscoveries(afterAnnouncementId: number, signal?: AbortSignal): Promise<DiscoveryPage>
  acknowledgeDiscovery(discovery: EligibilityDiscovery): Promise<void>
}

export class ConditionsSessionError extends Error {
  constructor(message = '로그인이 필요해요.') {
    super(message)
    this.name = 'ConditionsSessionError'
  }
}

export class ConditionsConflictError extends Error {
  constructor(message = '다른 곳에서 내 조건이 바뀌었어요.') {
    super(message)
    this.name = 'ConditionsConflictError'
  }
}

export const EMPTY_PROFILE: ConditionProfile = { familyDetailsState: 'NOT_STARTED', facts: {} }
