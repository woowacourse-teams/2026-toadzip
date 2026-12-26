import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react'
import type {
  ComplexSearchFilters,
} from '../../housing/publicHousingRepository.ts'
import type {
  HousingMapQuery,
  HousingMapRepository,
  MapClusteringProfile,
} from '../../housing/housingMapRepository.ts'
import {
  hasSearchFilters,
  searchFiltersSignature,
} from '../filters/searchFilterLocation.ts'
import type { HousingMapResult } from '../../housing/housingMap.ts'
import {
  evaluateServerMapRequest,
  type ViewportSnapshot,
} from '../../maps/viewportPolicy.ts'

export type HousingMapRequestStatus =
  | 'idle'
  | 'loading'
  | 'ready'
  | 'error'

export interface AppliedHousingMapResult {
  readonly query: HousingMapQuery
  readonly result: HousingMapResult
}

export interface HousingMapResultsState {
  readonly applied: AppliedHousingMapResult | null
  readonly errorMessage: string | null
  readonly status: HousingMapRequestStatus
}

export type HousingMapRequestOutcome =
  | 'applied'
  | 'ignored'
  | 'pending'
  | 'started'

const INITIAL_STATE: HousingMapResultsState = {
  applied: null,
  errorMessage: null,
  status: 'idle',
}

interface PendingRequest {
  readonly controller: AbortController
  readonly signature: string
}

interface RequestCandidate {
  readonly baseSignature: string
  readonly query: HousingMapQuery
  /** 화면에 보이는 범위와 고른 필터 그대로의 조건 */
  readonly viewQuery: HousingMapQuery
  readonly signature: string
}

// 서버가 시·군·구로 묶기 시작하는 배율(10.0)에 이전 단계 유지 폭(0.2)을 더해도 넘는 값
const DISTRICT_STAGE_ZOOM = 10.5
// 고른 시·도를 보는 배율. 이보다 멀리서 보면 전국을 둘러보는 것이므로 다른 시·도도 보여 준다.
const PROVINCE_VIEW_MIN_ZOOM = 7
// 이보다 멀리서 보면 시·군·구 표시가 너무 붙어 시·도 하나로 둔다. 좁은 화면에 경기 전체를 맞춘 배율(약 7.5)은 넘지 않는다.
export const PROVINCE_DISTRICT_MIN_ZOOM = 7.4

// Keep recent views during exploration without retaining old counts indefinitely.
const RESULT_CACHE_LIMIT = 20
const RESULT_CACHE_TTL_MS = 5 * 60 * 1000

interface CachedResult {
  readonly applied: AppliedHousingMapResult
  readonly expiresAt: number
  readonly signatures: readonly string[]
}

export function useHousingMapResults(
  repository: HousingMapRepository,
  profile: MapClusteringProfile = 'DEFAULT',
) {
  const [state, setState] = useState<HousingMapResultsState>(INITIAL_STATE)
  const resultCacheRef = useRef<CachedResult[]>([])
  const failedRequestRef = useRef<RequestCandidate | null>(null)
  const pendingRequestRef = useRef<PendingRequest | null>(null)
  const requestRevisionRef = useRef(0)
  const resolvedStageRef = useRef<HousingMapResult['resolvedStage'] | null>(null)
  const profileRef = useRef(profile)
  useLayoutEffect(() => {
    if (profileRef.current === profile) return
    profileRef.current = profile
    pendingRequestRef.current?.controller.abort()
    pendingRequestRef.current = null
    requestRevisionRef.current += 1
    resolvedStageRef.current = null
    failedRequestRef.current = null
    resultCacheRef.current = []
    setState(INITIAL_STATE)
  }, [profile])

  const startRequest = useCallback((candidate: RequestCandidate) => {
    pendingRequestRef.current?.controller.abort()
    const controller = new AbortController()
    const revision = requestRevisionRef.current + 1
    requestRevisionRef.current = revision
    pendingRequestRef.current = { controller, signature: candidate.signature }
    failedRequestRef.current = null
    setState((current) => ({
      ...current,
      errorMessage: null,
      status: 'loading',
    }))
    repository.findMap(candidate.query, controller.signal)
      .then((result) => acceptResult(candidate, controller, revision, result))
      .catch((error: unknown) => rejectResult(
        candidate,
        controller,
        revision,
        error,
      ))
    return true
  }, [repository])

  function acceptResult(
    candidate: RequestCandidate,
    controller: AbortController,
    revision: number,
    result: HousingMapResult,
  ) {
    if (!isCurrentRequest(controller, revision)) {
      return
    }
    pendingRequestRef.current = null
    const applied = { query: candidate.viewQuery, result }
    // The response stage becomes the next request's previous stage. Preserve
    // both keys, without sharing results across unobserved stage transitions.
    const signatures = [
      candidate.signature,
      requestSignature(candidate.baseSignature, result.resolvedStage),
    ]
    const now = Date.now()
    resultCacheRef.current = [{
      applied,
      expiresAt: now + RESULT_CACHE_TTL_MS,
      signatures,
    }, ...resultCacheRef.current.filter((cached) =>
      cached.expiresAt > now
      && cached.applied.result.policyVersion === result.policyVersion
      && cached.applied.result.regionDatasetVersion === result.regionDatasetVersion
      && !cached.signatures.some((signature) => signatures.includes(signature)),
    )].slice(0, RESULT_CACHE_LIMIT)
    resolvedStageRef.current = result.resolvedStage
    setState({
      applied,
      errorMessage: null,
      status: 'ready',
    })
  }

  function rejectResult(
    candidate: RequestCandidate,
    controller: AbortController,
    revision: number,
    error: unknown,
  ) {
    if (isAbortError(error) || !isCurrentRequest(controller, revision)) {
      return
    }
    pendingRequestRef.current = null
    failedRequestRef.current = candidate
    setState((current) => ({
      ...current,
      errorMessage: requestErrorMessage(error),
      status: 'error',
    }))
  }

  function isCurrentRequest(controller: AbortController, revision: number) {
    return !controller.signal.aborted
      && requestRevisionRef.current === revision
  }

  const request = useCallback((
    viewport: ViewportSnapshot,
    filters: ComplexSearchFilters = {},
    provinceCode: string | null = null,
  ): HousingMapRequestOutcome => {
    if (profileRef.current !== profile) return 'ignored'
    const candidate = requestCandidate(
      viewport,
      filters,
      resolvedStageRef.current,
      profile,
      provinceCode,
    )
    if (candidate === null) {
      return 'ignored' as const
    }
    if (pendingRequestRef.current?.signature === candidate.signature) {
      return 'pending' as const
    }
    if (restoreCachedResult(candidate.signature)) {
      return 'applied' as const
    }
    startRequest(candidate)
    return 'started'
  }, [startRequest, profile])

  function restoreCachedResult(signature: string) {
    const index = resultCacheRef.current.findIndex((cached) =>
      cached.expiresAt > Date.now() && cached.signatures.includes(signature),
    )
    if (index < 0) {
      return false
    }
    const [cached] = resultCacheRef.current.splice(index, 1)
    resultCacheRef.current.unshift(cached)
    const pendingRequest = pendingRequestRef.current
    if (pendingRequest !== null) {
      requestRevisionRef.current += 1
      pendingRequest.controller.abort()
      pendingRequestRef.current = null
    }
    failedRequestRef.current = null
    resolvedStageRef.current = cached.applied.result.resolvedStage
    setState({
      applied: cached.applied,
      errorMessage: null,
      status: 'ready',
    })
    return true
  }

  const retry = useCallback(() => {
    const failedRequest = failedRequestRef.current
    if (failedRequest === null) {
      return false
    }
    return startRequest(failedRequest)
  }, [startRequest])

  const cancel = useCallback(() => {
    const pendingRequest = pendingRequestRef.current
    if (pendingRequest === null) {
      return false
    }
    requestRevisionRef.current += 1
    pendingRequest.controller.abort()
    pendingRequestRef.current = null
    setState((current) => ({
      ...current,
      errorMessage: null,
      status: current.applied === null ? 'idle' : 'ready',
    }))
    return true
  }, [])

  useEffect(() => {
    return () => {
      pendingRequestRef.current?.controller.abort()
      pendingRequestRef.current = null
      requestRevisionRef.current += 1
    }
  }, [])

  return { cancel, request, retry, state }
}

function requestCandidate(
  viewport: ViewportSnapshot,
  filters: ComplexSearchFilters,
  previousResolvedStage: HousingMapResult['resolvedStage'] | null,
  profile: MapClusteringProfile,
  provinceCode: string | null,
): RequestCandidate | null {
  const decision = evaluateServerMapRequest(viewport)
  if (!decision.allowed) {
    return null
  }
  const filtersSignature = searchFiltersSignature(filters)
  const focused = provinceCode !== null && viewport.zoom >= PROVINCE_VIEW_MIN_ZOOM && viewport.zoom < DISTRICT_STAGE_ZOOM
  const baseSignature = [
    profile,
    focused ? provinceCode : '',
    decision.boundsSignature,
    viewport.zoom,
    filtersSignature,
  ].join('|')
  const viewQuery = {
    bounds: viewport.bounds,
    zoom: viewport.zoom,
    ...(profile === 'MOBILE' ? { clusteringProfile: profile } : {}),
    ...(previousResolvedStage === null ? {} : { previousResolvedStage }),
    ...(hasSearchFilters(filters) ? { filters } : {}),
  }
  // 시·도 전체를 보는 배율에서는 서버가 시·도 하나로 묶는다. 고른 시·도만 받아 시·군·구로 나눈다.
  const query = focused
    ? { ...viewQuery, zoom: viewport.zoom >= PROVINCE_DISTRICT_MIN_ZOOM ? DISTRICT_STAGE_ZOOM : viewport.zoom, filters: { ...filters, regionCode: filters.regionCode ?? provinceCode } }
    : viewQuery
  const signature = requestSignature(baseSignature, previousResolvedStage)
  return { baseSignature, query, viewQuery, signature }
}

function requestSignature(
  baseSignature: string,
  previousResolvedStage: HousingMapResult['resolvedStage'] | null,
) {
  return `${baseSignature}|${previousResolvedStage ?? 'NONE'}`
}

function requestErrorMessage(_error: unknown) {
  return '잠시 후 다시 시도해 주세요.'
}

function isAbortError(error: unknown) {
  return error instanceof DOMException && error.name === 'AbortError'
}
