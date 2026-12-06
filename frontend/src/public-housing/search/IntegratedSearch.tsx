import { RequestError } from '../../design-system/components/RequestError'
import { captureProductEvent, createAnalyticsId } from '../../analytics/productAnalytics'
import { createSearchMeasurement, type SearchMeasurement } from './searchMeasurement'
import { type ReactNode, useCallback, useEffect, useId, useMemo, useRef, useState } from 'react'
import { AnnouncementStatusBadge } from '../../design-system/components/AnnouncementStatusBadge.tsx'
import { DetailCloseButton } from '../detail/DetailPrimitives.tsx'
import {
  integratedSearchRepository,
  type IntegratedSearchRepository,
  type IntegratedSearchResponse,
  type SearchResultItem,
  type SearchType,
} from './integratedSearchRepository.ts'
import styles from './IntegratedSearch.module.css'
import { findRegionBoundaryMetadata } from '../../housing/regionBoundaryCatalog.ts'
import { NotificationInterestButton } from '../../notifications/interest/NotificationInterest'
import { useSearchSuggestionsKeyboard } from './useSearchSuggestionsKeyboard.ts'

interface GroupState {
  readonly items: readonly SearchResultItem[]
  readonly hasNext: boolean
  readonly totalCount: number | null
  readonly kind: 'loading' | 'ready' | 'error'
  readonly error: string | null
}

const searchTypes: readonly SearchType[] = ['REGION', 'SUBWAY_STATION', 'ANNOUNCEMENT', 'COMPLEX']

export interface IntegratedSearchProps {
  readonly onActiveChange?: (active: boolean) => void
  readonly onSelect: (item: SearchResultItem) => void
  readonly repository?: IntegratedSearchRepository
  readonly selectionControl?: ReactNode
}

export function IntegratedSearch({
  onActiveChange,
  onSelect,
  repository = integratedSearchRepository,
  selectionControl,
}: IntegratedSearchProps) {
  const [query, setQuery] = useState('')
  const closeReason = useRef<'manual' | 'selection' | 'navigation'>('manual')
  const { inputRef, suggestionsRef, onKeyDown } = useSearchSuggestionsKeyboard(() => setQuery(''))
  const suggestionsId = useId()
  const normalizedQuery = normalizeQuery(query)
  const active = normalizedQuery.replaceAll(' ', '').length >= 2
  const inputLabel = '지역, 지하철역, 단지, 공고 검색'
  const measurement = useMemo(() => createSearchMeasurement('main_search', normalizedQuery, searchTypes), [normalizedQuery])
  const activeSearch = useRef<SearchMeasurement | null>(null)
  const [emptyTypes, setEmptyTypes] = useState<ReadonlySet<SearchType>>(() => new Set())
  const changeEmpty = useCallback((type: SearchType, empty: boolean) => {
    setEmptyTypes((current) => {
      if (current.has(type) === empty) return current
      const next = new Set(current)
      if (empty) next.add(type)
      else next.delete(type)
      return next
    })
  }, [])
  const emptyLabels = searchTypes.filter((type) => emptyTypes.has(type)).map(typeLabel)
  useEffect(() => {
    if (active) activeSearch.current = measurement
    else if (activeSearch.current) {
      captureProductEvent('search_closed', { ...activeSearch.current.properties, reason: closeReason.current })
      activeSearch.current = null
      closeReason.current = 'manual'
    }
  }, [active, measurement])
  useEffect(() => {
    let mounted = true
    const generation = activeSearch
    const input = inputRef.current
    return () => {
      mounted = false
      queueMicrotask(() => {
        if (!mounted && generation.current && !input?.isConnected) {
          captureProductEvent('search_closed', { ...generation.current.properties, reason: 'navigation' })
          generation.current = null
        }
      })
    }
  }, [inputRef])

  useEffect(() => {
    onActiveChange?.(active)
  }, [active, onActiveChange])

  return (
    <section className={`integrated-search${active ? ' is-active' : ''}`} aria-label="통합 검색" onKeyDown={onKeyDown}>
      <div className={selectionControl ? `${styles.top} ${styles.withSelection}` : styles.top}>
        <label className="integrated-search__input">
          <span className="visually-hidden">{inputLabel}</span>
          <svg
            className="integrated-search__icon"
            aria-hidden="true"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="1.8"
            strokeLinecap="round"
          >
            <circle cx="10.5" cy="10.5" r="7" />
            <path d="m16 16 5 5" />
          </svg>
          <input
            ref={inputRef}
            type="search"
            autoComplete="off"
            aria-autocomplete="list"
            aria-controls={active ? suggestionsId : undefined}
            value={query}
            placeholder={inputLabel}
            onChange={(event) => setQuery(event.target.value)}
          />
        </label>
        {selectionControl}
        {active && (
          <div className={styles.header}>
            <h2>검색 결과</h2>
            <DetailCloseButton
              label="검색 결과 닫기"
              onClose={() => {
                setQuery('')
                inputRef.current?.focus({ preventScroll: true })
              }}
            />
          </div>
        )}
      </div>
      {active && (
        <div className="integrated-search__body" ref={suggestionsRef} id={suggestionsId}>
          <div className="integrated-search__results" key={normalizedQuery}>
            {searchTypes.map((type) => (
              <SearchGroup
                key={type}
                measurement={measurement}
                onSelect={(item) => {
                  closeReason.current = 'selection'
                  setQuery('')
                  onActiveChange?.(false)
                  inputRef.current?.focus({ preventScroll: true })
                  onSelect(item)
                }}
                onEmptyChange={changeEmpty}
                query={normalizedQuery}
                repository={repository}
                type={type}
              />
            ))}
            {emptyLabels.length > 0 && (
              <p className={`${styles.message} ${styles.emptySummary}`} role="status">
                {emptyLabels.length === searchTypes.length
                  ? '검색 결과가 없어요.'
                  : `${emptyLabels.join('·')} 검색 결과가 없어요.`}
              </p>
            )}
          </div>
        </div>
      )}
    </section>
  )
}

export function SearchGroup({
  onEmptyChange,
  onSelect,
  query,
  repository,
  type,
  measurement: suppliedMeasurement,
}: {
  /** 지정하면 결과가 없는 그룹을 숨기고 부모가 한 줄로 모아 안내한다. */
  readonly onEmptyChange?: (type: SearchType, empty: boolean) => void
  readonly onSelect: (item: SearchResultItem) => void
  readonly query: string
  readonly repository: IntegratedSearchRepository
  readonly type: SearchType
  readonly measurement?: SearchMeasurement
}) {
  const fallbackMeasurement = useMemo(() => createSearchMeasurement('welcome', query, [type]), [query, type])
  const measurement = suppliedMeasurement ?? fallbackMeasurement
  const [page, setPage] = useState(0)
  const [retryRevision, setRetryRevision] = useState(0)
  const [state, setState] = useState<GroupState>({
    error: null, hasNext: false, items: [], kind: 'loading', totalCount: null,
  })
  const headingId = useId()
  const label = typeLabel(type)

  useEffect(() => {
    const controller = new AbortController()
    setState((current) => ({ ...current, error: null, kind: 'loading' }))
    const requestId = createAnalyticsId()
    const timer = window.setTimeout(() => {
      if (page === 0) measurement.start(type)
      else captureProductEvent('search_more_requested', { ...measurement.properties, result_type: type.toLowerCase(), request_id: requestId, page })
      repository.search(query, false, page, controller.signal, type)
        .then((response) => {
          // Some repositories can finish after abort; never apply their stale result.
          if (controller.signal.aborted) {
            return
          }
          const failure = response.failures.find((candidate) => candidate.type === type)
          if (failure) {
            if (page === 0) measurement.settle(type, 0, true)
            else captureProductEvent('search_more_failed', { ...measurement.properties, result_type: type.toLowerCase(), request_id: requestId, page })
            setState((current) => ({ ...current, error: '검색 결과를 불러오지 못했어요. 잠시 후 다시 시도해 주세요.', kind: 'error' }))
            return
          }
          if (page === 0) measurement.settle(type, responseItems(response, type).length, false)
          else captureProductEvent('search_more_succeeded', { ...measurement.properties, result_type: type.toLowerCase(), request_id: requestId, page, result_count: responseItems(response, type).length })
          setState((current) => ({
            error: null,
            hasNext: response.hasNext,
            totalCount: response.totalCount,
            items: page === 0
              ? responseItems(response, type)
              : appendUnique(current.items, responseItems(response, type)),
            kind: 'ready',
          }))
        })
        .catch(() => {
          if (!controller.signal.aborted) {
            if (page === 0) measurement.settle(type, 0, true)
            else captureProductEvent('search_more_failed', { ...measurement.properties, result_type: type.toLowerCase(), request_id: requestId, page })
            setState((current) => ({
              ...current,
              error: `${label} 검색 결과를 불러오지 못했어요.`,
              kind: 'error',
            }))
          }
        })
    }, page === 0 && retryRevision === 0 ? 200 : 0)
    return () => {
      window.clearTimeout(timer)
      controller.abort()
    }
  }, [label, page, query, repository, retryRevision, type, measurement])

  const empty = state.kind === 'ready' && state.items.length === 0
  useEffect(() => {
    onEmptyChange?.(type, empty)
  }, [empty, onEmptyChange, type])
  // 상태와 요청은 유지한 채 빈 그룹만 화면에서 뺀다.
  if (empty && onEmptyChange) return null

  return (
    <section className={styles.group} aria-labelledby={headingId} aria-busy={state.kind === 'loading'}>
      <h3 className={styles.groupHeading} id={headingId}>{label}</h3>
      <ul>
        {state.items.map((item, index) => {
          const missingCoordinates = item.latitude === null || item.longitude === null
          const unavailable = missingCoordinates && (item.type === 'SUBWAY_STATION'
            || (item.type === 'REGION' && !findRegionBoundaryMetadata(item.regionCode ?? item.id)))
          return (
            <li key={`${item.type}-${item.id}`} className={item.type === 'REGION' && item.regionCode ? styles.regionRow : undefined}>
              <button
                type="button"
                data-search-suggestion
                className={styles.result}
                onClick={(event) => {
                  captureProductEvent('select_search_result', { ...measurement.properties, result_type: item.type.toLowerCase(), result_id: item.id, rank: index + 1, method: event.detail === 0 ? 'keyboard' : 'pointer' })
                  if (item.type === 'REGION') captureProductEvent('region_selected', { surface: measurement.properties.surface, region_code: item.regionCode ?? item.id, entry_point: 'search' })
                  onSelect(item)
                }}
              >
                {item.applicationStatus && (
                  <span className={styles.status}>
                    <AnnouncementStatusBadge label={item.pastAnnouncement ? '과거 공고' : statusLabel(item.applicationStatus)} tone={statusTone(item.applicationStatus)} countdown={null} />
                  </span>
                )}
                <strong>{item.title}</strong>
                {item.subtitle && <span>{item.subtitle}</span>}
                {item.publishedAt && <time dateTime={item.publishedAt}>{formatPublishedDate(item.publishedAt)}</time>}
                {unavailable && <span className={styles.unavailable}>위치 정보 준비 중</span>}
              </button>
              {item.type === 'REGION' && item.regionCode && (
                <NotificationInterestButton
                  target={{ type: 'REGION', id: item.regionCode, name: item.title }}
                  source="REGION_SEARCH"
                  iconOnly
                />
              )}
            </li>
          )
        })}
      </ul>
      {state.kind === 'loading' && (
        <p className={styles.message} role="status">
          {label} {page === 0 ? '검색 중이에요.' : '결과를 더 불러오는 중이에요.'}
        </p>
      )}
      {state.kind === 'ready' && state.items.length === 0 && (
        <p className={styles.message} role="status">{label} 검색 결과가 없어요.</p>
      )}
      {state.kind === 'error' && (
        <RequestError title={`${label} 검색 결과를 불러오지 못했어요.`} retryLabel={`${label} 다시 시도`}
          onRetry={() => { captureProductEvent('exploration_retry_clicked', { surface: measurement.properties.surface, result_type: type.toLowerCase() }); setRetryRevision(current => current + 1) }} />
      )}
      {state.hasNext && state.kind !== 'error' && (
        <button
          className={`housing-results__more ${styles.more}`}
          type="button"
          aria-label={`${label} 더보기, 현재 ${state.items.length}개, 전체 ${state.totalCount === null ? '확인 중' : `${state.totalCount}개`}`}
          disabled={state.kind === 'loading'}
          onClick={() => setPage((current) => current + 1)}
        >
          <span>{state.kind === 'loading' ? '불러오는 중' : '더보기'}</span>
          <span className="housing-results__progress">
            ({state.items.length.toLocaleString('ko-KR')} | {state.totalCount?.toLocaleString('ko-KR') ?? '—'})
          </span>
          <svg aria-hidden="true" viewBox="0 0 12 12" fill="none" stroke="currentColor" strokeWidth="1.5">
            <path d="m3 4.5 3 3 3-3" />
          </svg>
        </button>
      )}
      {page === 100 && state.kind === 'ready' && (
        <p className={styles.message}>더 많은 결과를 찾으려면 검색어를 구체적으로 입력해 주세요.</p>
      )}
    </section>
  )
}

function responseItems(response: IntegratedSearchResponse, type: SearchType) {
  return {
    ANNOUNCEMENT: response.announcements,
    COMPLEX: response.complexes,
    REGION: response.regions,
    SUBWAY_STATION: response.subwayStations ?? [],
  }[type]
}

function appendUnique(current: readonly SearchResultItem[], next: readonly SearchResultItem[]) {
  const seen = new Set(current.map((item) => item.id))
  return [...current, ...next.filter((item) => !seen.has(item.id))]
}

function normalizeQuery(value: string) {
  return value.trim().replace(/\s+/g, ' ')
}

function typeLabel(type: SearchType) {
  return { ANNOUNCEMENT: '공고', COMPLEX: '단지', REGION: '지역', SUBWAY_STATION: '지하철역' }[type]
}

function formatPublishedDate(value: string) {
  return value.slice(0, 10).replaceAll('-', '.')
}

function statusTone(status: string) {
  return ({
    APPLYING: 'applying',
    BEFORE_APPLICATION: 'upcoming',
    CANCELLED: 'cancelled',
    CLOSED: 'closed',
  } as const)[status] ?? 'unknown'
}

function statusLabel(status: string) {
  return {
    APPLYING: '접수중',
    BEFORE_APPLICATION: '공고중',
    CANCELLED: '공고취소',
    CLOSED: '접수마감',
  }[status] ?? status
}
