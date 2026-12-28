import { getApiBaseUrl } from '../../api/apiBaseUrl'
import { adminFetch } from '../auth/adminSessionActivity'
export type DataPipelineType =
  | 'COMPLEX_REGISTRATION'
  | 'COMPLEX_COLLECTION'
  | 'COMPLEX_REFINEMENT'
  | 'ANNOUNCEMENT_COLLECTION'
  | 'ANNOUNCEMENT_REFINEMENT'
  | 'COMPLEX_SYNC'
  | 'ANNOUNCEMENT_SYNC'
  | 'ANNOUNCEMENT_REGISTRATION'
  | 'SH_ANNOUNCEMENT_COLLECTION'
  | 'GH_ANNOUNCEMENT_COLLECTION'
  | 'FLOOR_PLAN_COLLECTION'
  | 'RECRUITMENT_RESULT_COLLECTION'
  | 'MAINTENANCE_FEE_COLLECTION'

export type DataPipelineExecutionStatus =
  | 'IDLE'
  | 'RUNNING'
  | 'COMPLETED'
  | 'COMPLETED_WARNINGS'
  | 'COMPLETED_WITH_SKIPS'
  | 'FAILED'
  | 'STOPPED'

export type DataPipelineSkippedStep = {
  stepName: string
  reason: string
  serverResponse: unknown
}

export type DataPipelineWarningStep = {
  step: string
  stepName: string
  report: unknown
}

/**
 * TRANSIENT는 잠시 뒤 다시 실행, PARTIAL은 일부 대상 실패, ALL_TARGETS_FAILED는 실패한 단계의 대상 전부 실패,
 * INTERNAL은 서버 내부 오류다. 원인을 남기기 전의 실패는 null이다.
 */
export type DataPipelineFailureCause = 'TRANSIENT' | 'PARTIAL' | 'ALL_TARGETS_FAILED' | 'INTERNAL'

export type DataPipelineFailure = {
  stepName: string | null
  message: string
  serverResponse: unknown
  cause?: DataPipelineFailureCause | null
  /** 원인 요약. 외부 기관 오류면 비밀값을 가린 메시지, 내부 오류면 예외 종류다. */
  detail?: string | null
}

export type DataPipelineWorkProgress = {
  label: string
  unit: string
  completedCount: number
  totalCount: number
  startedAt: string
  updatedAt: string
}

export type DataPipelineExecution = {
  executionId: string | null
  type: DataPipelineType
  trigger?: 'MANUAL' | 'SCHEDULED' | 'RECOVERY' | null
  collectionScope?: 'FULL' | 'INCREMENTAL' | null
  status: DataPipelineExecutionStatus
  currentStepName: string | null
  currentStepIndex: number
  totalStepCount: number
  completedSteps: readonly string[]
  skippedSteps: readonly DataPipelineSkippedStep[]
  partiallyFailedSteps: readonly DataPipelineWarningStep[]
  failure: DataPipelineFailure | null
  startedAt?: string | null
  finishedAt?: string | null
  stopRequested?: boolean
  externalRequestCount?: number
  lastRequestDescription?: string | null
  lastProgressAt?: string | null
  workProgress?: DataPipelineWorkProgress | null
  completedStepResults?: readonly DataPipelineWarningStep[]
  targetAnnouncementIdentifier?: string | null
}

export type LhQualityCoverage = { total: number; fulfilled: number }
export type LhQualityCollectionCoverage = {
  totalRequests: number
  collectedRequests: number
  latestCollectedAt: string | null
}
export type LhAnnouncementQuality = {
  observedAt: string
  connection: {
    total: number
    complexLinked: number
    housingTypeLinked: number
    unlinkedReasons: Record<string, number>
  }
  amounts: LhQualityCoverage
  schedules: { total: number; reviewed: number; withApplicationSchedule: number }
  detailCollection: LhQualityCollectionCoverage
  unlinkedLhLeaseCatalogCount: number
  unlinkedLhCandidates: readonly { panId: string; sourceKey: string; changedAt: string }[]
}

export async function getLhAnnouncementQuality(): Promise<LhAnnouncementQuality> {
  const response = await adminFetch(`${apiBaseUrl}/api/admin/ingest/quality/lh-announcements`, {
    credentials: 'include',
  })
  const body = await readJson(response)
  if (!response.ok) throw apiError(response.status, body)
  if (!isLhAnnouncementQuality(body)) throw new Error('LH 데이터 품질 응답 형식이 올바르지 않습니다.')
  return body
}

function isLhAnnouncementQuality(value: unknown): value is LhAnnouncementQuality {
  if (!isRecord(value) || !isRecord(value.connection) || !isRecord(value.amounts)
    || !isRecord(value.schedules) || !isRecord(value.detailCollection)
    || !Array.isArray(value.unlinkedLhCandidates)) return false
  const count = (input: unknown) => typeof input === 'number' && Number.isSafeInteger(input) && input >= 0
  const counts = (input: unknown) => isRecord(input) && Object.values(input).every(count)
  const collectionCoverage = (input: Record<string, unknown>) => count(input.totalRequests)
    && count(input.collectedRequests)
    && (input.latestCollectedAt === null || typeof input.latestCollectedAt === 'string')
  return typeof value.observedAt === 'string'
    && count(value.connection.total) && count(value.connection.complexLinked)
    && count(value.connection.housingTypeLinked) && counts(value.connection.unlinkedReasons)
    && count(value.amounts.total) && count(value.amounts.fulfilled)
    && count(value.schedules.total) && count(value.schedules.reviewed)
    && count(value.schedules.withApplicationSchedule)
    && collectionCoverage(value.detailCollection)
    && count(value.unlinkedLhLeaseCatalogCount)
    && value.unlinkedLhCandidates.every((candidate) => isRecord(candidate)
      && typeof candidate.panId === 'string' && typeof candidate.sourceKey === 'string'
      && typeof candidate.changedAt === 'string')
}

type CsrfToken = {
  token: string
  headerName: string
}

const apiBaseUrl = getApiBaseUrl()

/** 로그인이 풀리면 상태를 되풀이해 조회하지 않는다. 다시 로그인하면 화면이 새로 조회한다. */
export function isLoggedOut(error: unknown) {
  return error instanceof DataPipelineApiError && error.status === 401
}

export class DataPipelineApiError extends Error {
  readonly status: number
  readonly serverResponse: unknown

  constructor(status: number, message: string, serverResponse: unknown = null) {
    super(message)
    this.name = 'DataPipelineApiError'
    this.status = status
    this.serverResponse = serverResponse
  }
}

export type ExternalDataCollectionReport = {
  operation: string
  storedRowCount: number
  failedRequestCount: number
  externalApiCallCount: number
  skippedRequestCount: number
  rateLimitedRequestCount: number
  successfulRequestCount: number
  selectionFailedRequestCount: number
}

export function isExternalDataCollectionReport(value: unknown): value is ExternalDataCollectionReport {
  return isRecord(value) && typeof value.operation === 'string' && value.operation.trim().length > 0
    && ['storedRowCount', 'failedRequestCount', 'externalApiCallCount', 'skippedRequestCount',
      'rateLimitedRequestCount', 'successfulRequestCount', 'selectionFailedRequestCount'].every(
      (key) => typeof value[key] === 'number' && Number.isSafeInteger(value[key]) && value[key] >= 0,
    )
}

export async function startDataPipeline(type: DataPipelineType): Promise<DataPipelineExecution> {
  const csrfToken = await requestCsrfToken()
  const response = await adminFetch(`${apiBaseUrl}${pipelinePath(type)}`, {
    method: 'POST',
    credentials: 'include',
    headers: { [csrfToken.headerName]: csrfToken.token },
  })
  return readExecutionResponse(response)
}

/** 서버가 공공데이터포털 수집 키를 설정했는지 알려 준다. 키 값은 받지 않는다. */
export async function getDataPipelineReadiness(): Promise<{ serviceKeyConfigured: boolean }> {
  const response = await adminFetch(`${apiBaseUrl}/api/admin/ingest/pipelines/readiness`, { credentials: 'include' })
  const body = await readJson(response)
  if (!response.ok) throw apiError(response.status, body)
  if (!isRecord(body) || typeof body.serviceKeyConfigured !== 'boolean') {
    throw new Error('수집 준비 상태 응답 형식이 올바르지 않습니다.')
  }
  return { serviceKeyConfigured: body.serviceKeyConfigured }
}

export async function getDataPipelineStatus(
  type: DataPipelineType,
): Promise<DataPipelineExecution> {
  const response = await adminFetch(`${apiBaseUrl}${pipelinePath(type)}`, {
    credentials: 'include',
  })
  return readExecutionResponse(response)
}

export async function getDataPipelineExecution(executionId: string): Promise<DataPipelineExecution> {
  const response = await adminFetch(
    `${apiBaseUrl}/api/admin/ingest/pipelines/executions/${encodeURIComponent(executionId)}`,
    { credentials: 'include' },
  )
  return readExecutionResponse(response)
}

async function requestCsrfToken(): Promise<CsrfToken> {
  const response = await adminFetch(`${apiBaseUrl}/api/admin/auth/csrf`, {
    credentials: 'include',
  })
  const body = await readJson(response)
  if (!response.ok) {
    throw apiError(response.status, body)
  }
  if (!isCsrfToken(body)) {
    throw new Error('CSRF 토큰 응답 형식이 올바르지 않습니다.')
  }
  return body
}

async function readExecutionResponse(response: Response): Promise<DataPipelineExecution> {
  const body = await readJson(response)
  if (!response.ok) {
    throw apiError(response.status, body)
  }
  if (!isDataPipelineExecution(body)) {
    throw new Error('데이터 수집·정제 상태 응답 형식이 올바르지 않습니다.')
  }
  return body
}

function apiError(status: number, body: unknown): DataPipelineApiError {
  const message = isRecord(body) && typeof body.message === 'string'
    ? body.message
    : '요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.'
  return new DataPipelineApiError(status, message, body)
}

async function readJson(response: Response): Promise<unknown> {
  try {
    return await response.json() as unknown
  } catch {
    return null
  }
}

function isWorkProgress(value: unknown): value is DataPipelineWorkProgress {
  return isRecord(value)
    && typeof value.label === 'string' && typeof value.unit === 'string'
    && typeof value.completedCount === 'number' && Number.isSafeInteger(value.completedCount) && value.completedCount >= 0
    && typeof value.totalCount === 'number' && Number.isSafeInteger(value.totalCount) && value.totalCount >= -1
    && typeof value.startedAt === 'string' && Number.isFinite(Date.parse(value.startedAt))
    && typeof value.updatedAt === 'string' && Number.isFinite(Date.parse(value.updatedAt))
}

function isDataPipelineExecution(value: unknown): value is DataPipelineExecution {
  if (!isRecord(value) || !isDataPipelineType(value.type) || !isExecutionStatus(value.status)) {
    return false
  }
  if (!Array.isArray(value.completedSteps)
    || !value.completedSteps.every((step) => typeof step === 'string')) {
    return false
  }
  if (!Array.isArray(value.skippedSteps)
    || !value.skippedSteps.every(isPipelineSkippedStep)) {
    return false
  }
  if (!Array.isArray(value.partiallyFailedSteps)
    || !value.partiallyFailedSteps.every(isPipelineWarningStep)) {
    return false
  }
  return (typeof value.executionId === 'string' || value.executionId === null)
    && (value.targetAnnouncementIdentifier === undefined || value.targetAnnouncementIdentifier === null
      || typeof value.targetAnnouncementIdentifier === 'string')
    && (typeof value.currentStepName === 'string' || value.currentStepName === null)
    && typeof value.currentStepIndex === 'number'
    && typeof value.totalStepCount === 'number'
    && (value.failure === null || isPipelineFailure(value.failure))
    && (value.stopRequested === undefined || typeof value.stopRequested === 'boolean')
    && (value.workProgress == null || isWorkProgress(value.workProgress))
    && (value.externalRequestCount === undefined
      || (typeof value.externalRequestCount === 'number' && value.externalRequestCount >= 0))
    && ['startedAt', 'finishedAt', 'lastProgressAt', 'lastRequestDescription'].every(
      (key) => value[key] === undefined || value[key] === null || typeof value[key] === 'string',
    )
    && (value.completedStepResults === undefined || (Array.isArray(value.completedStepResults)
      && value.completedStepResults.every(isPipelineWarningStep)))
}

function isPipelineSkippedStep(value: unknown): value is DataPipelineSkippedStep {
  return isRecord(value)
    && typeof value.stepName === 'string'
    && typeof value.reason === 'string'
    && 'serverResponse' in value
}

function isPipelineWarningStep(value: unknown): value is DataPipelineWarningStep {
  return isRecord(value)
    && typeof value.step === 'string'
    && typeof value.stepName === 'string'
    && 'report' in value
}

const failureCauses: readonly unknown[] = ['TRANSIENT', 'PARTIAL', 'ALL_TARGETS_FAILED', 'INTERNAL']

function isPipelineFailure(value: unknown): value is DataPipelineFailure {
  return isRecord(value)
    && (typeof value.stepName === 'string' || value.stepName === null)
    && typeof value.message === 'string'
    && 'serverResponse' in value
    && (value.cause === undefined || value.cause === null || failureCauses.includes(value.cause))
    && (value.detail === undefined || value.detail === null || typeof value.detail === 'string')
}

function isCsrfToken(value: unknown): value is CsrfToken {
  return isRecord(value)
    && typeof value.token === 'string'
    && typeof value.headerName === 'string'
}

function isDataPipelineType(value: unknown): value is DataPipelineType {
  return value === 'COMPLEX_REGISTRATION' || value === 'COMPLEX_COLLECTION'
    || value === 'COMPLEX_REFINEMENT'
    || value === 'ANNOUNCEMENT_COLLECTION'
    || value === 'ANNOUNCEMENT_REFINEMENT'
    || value === 'COMPLEX_SYNC'
    || value === 'ANNOUNCEMENT_SYNC'
    || value === 'ANNOUNCEMENT_REGISTRATION'
    || value === 'SH_ANNOUNCEMENT_COLLECTION'
    || value === 'GH_ANNOUNCEMENT_COLLECTION'
    || value === 'FLOOR_PLAN_COLLECTION'
    || value === 'RECRUITMENT_RESULT_COLLECTION'
    || value === 'MAINTENANCE_FEE_COLLECTION'
}

function isExecutionStatus(value: unknown): value is DataPipelineExecutionStatus {
  return value === 'IDLE'
    || value === 'RUNNING'
    || value === 'COMPLETED'
    || value === 'COMPLETED_WARNINGS'
    || value === 'COMPLETED_WITH_SKIPS'
    || value === 'FAILED'
    || value === 'STOPPED'
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null
}

function pipelinePath(type: DataPipelineType): string {
  const paths: Record<DataPipelineType, string> = {
    COMPLEX_REGISTRATION: 'complex-registration',
    COMPLEX_COLLECTION: 'complex-collection',
    COMPLEX_REFINEMENT: 'complex-refinement',
    ANNOUNCEMENT_COLLECTION: 'announcement-collection',
    ANNOUNCEMENT_REFINEMENT: 'announcement-refinement',
    COMPLEX_SYNC: 'complex-sync',
    ANNOUNCEMENT_SYNC: 'announcement-sync',
    ANNOUNCEMENT_REGISTRATION: 'announcement-registration',
    SH_ANNOUNCEMENT_COLLECTION: 'sh-announcement-collection',
    GH_ANNOUNCEMENT_COLLECTION: 'gh-announcement-collection',
    FLOOR_PLAN_COLLECTION: 'floor-plan-collection',
    RECRUITMENT_RESULT_COLLECTION: 'recruitment-result-collection',
    MAINTENANCE_FEE_COLLECTION: 'maintenance-fee-collection',
  }
  return `/api/admin/ingest/pipelines/${paths[type]}`
}


export async function stopDataPipeline(executionId: string): Promise<DataPipelineExecution> {
  const csrfToken = await requestCsrfToken()
  const response = await adminFetch(
    `${apiBaseUrl}/api/admin/ingest/pipelines/executions/${encodeURIComponent(executionId)}/stop`,
    {
      method: 'POST',
      credentials: 'include',
      headers: { [csrfToken.headerName]: csrfToken.token },
    },
  )
  return readExecutionResponse(response)
}

export const failureCategories = {
  collection: { label: '외부 API 수집' },
  refinement: { label: '기관 공고 정제' },
} as const
export type FailureCategory = keyof typeof failureCategories
export type IngestFailure = {
  target: string
  sourceKey: string
  reason: string
  detail: string
  status: string
  occurredAt: string
  occurrenceCount: number
  executionId: string | null
  source: string | null
  raw: Record<string, unknown>
}

export async function getPipelineHistory(page: number, domain?: 'complex' | 'announcement'): Promise<DataPipelineExecution[]> {
  const query = new URLSearchParams({ page: String(page), size: '20' })
  if (domain) query.set('domain', domain)
  const response = await adminFetch(`${apiBaseUrl}/api/admin/ingest/pipelines/history?${query}`, {credentials:'include'})
  const body = await readJson(response)
  if (!response.ok) throw apiError(response.status,body)
  if (!Array.isArray(body) || !body.every(isDataPipelineExecution)) throw new Error('실행 이력 응답 형식이 올바르지 않습니다.')
  return body
}
