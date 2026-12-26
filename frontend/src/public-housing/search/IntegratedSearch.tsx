import { readableAnnouncementTitle } from '../../housing/announcementTitle.ts'
import { agencyLabel } from '../../housing/agencyLabel.ts'
import { shortRegionName } from '../../housing/regionLabel.ts'
import { momentLabel } from '../announcements/schedulePhrases.ts'
import { yearPrefix } from '../../housing/yearPrefix.ts'
import { toHousingAnnouncementCardData } from '../announcements/announcementPresentation.ts'
import type { AnnouncementListItem } from '../../housing/publicHousing.ts'
import { RequestError } from '../../design-system/components/RequestError'
import { captureProductEvent, createAnalyticsId } from '../../analytics/productAnalytics'
import { createSearchMeasurement, type SearchMeasurement } from './searchMeasurement'
import { type ReactNode, useCallback, useEffect, useId, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { AnnouncementStatusBadge } from '../../design-system/components/AnnouncementStatusBadge.tsx'
import { Icon } from '../../design-system/components/Icon.tsx'
import { useBackToClose } from '../../design-system/useBackToClose.ts'
import { isMobileViewport } from '../../design-system/useMobileViewport'
import { DetailCloseButton } from '../detail/DetailPrimitives.tsx'
import {
  integratedSearchRepository,
  type IntegratedSearchRepository,
  type IntegratedSearchResponse,
  type SearchResultItem,
  type SearchType,
} from './integratedSearchRepository.ts'
import styles from './IntegratedSearch.module.css'
import { findRegionBounds } from '../../housing/regionBoundaryCatalog.ts'
import { NotificationInterestButton } from '../../notifications/interest/NotificationInterest'
import { useSearchSuggestionsKeyboard } from './useSearchSuggestionsKeyboard.ts'

interface GroupState {
  readonly items: readonly SearchResultItem[]
  readonly hasNext: boolean
  readonly totalCount: number | null
  readonly kind: 'loading' | 'ready' | 'error'
  readonly error: string | null
}

interface Search {
  readonly query: string
  readonly measurement: SearchMeasurement
}

const searchTypes: readonly SearchType[] = ['REGION', 'SUBWAY_STATION', 'ANNOUNCEMENT', 'COMPLEX']
/** 한 묶음이 늦어도 이만큼만 기다리고 온 것부터 보인다. */
const LONGEST_WAIT_MS = 1_000

export interface IntegratedSearchProps {
  readonly onActiveChange?: (active: boolean) => void
  readonly onSelect: (item: SearchResultItem) => void
  /** 옆이나 위에 열어 둔 단지·공고. 결과에서 고른 줄을 표시하고, 뒤로 가기는 상세가 먼저 받는다. */
  readonly openedResult?: { readonly type: 'COMPLEX' | 'ANNOUNCEMENT'; readonly id: string } | null
  /** 고른 지역의 목록을 기다리는 동안. 준비되면 결과를 목록으로 한 번에 바꾼다. */
  readonly awaitingRegion?: boolean
  /** 지역이나 역을 골라 떠났던 자리로 뒤로 올 때마다 늘어난다. 떠나기 전 결과를 다시 보인다. */
  readonly returns?: number
  readonly repository?: IntegratedSearchRepository
  /** 모집중인 공고. 검색 응답에 없는 D-day, 접수기간, 지역·유형을 이 자료로 채운다. */
  readonly recruitingAnnouncements?: readonly AnnouncementListItem[]
  readonly selectionControl?: ReactNode
}

export function IntegratedSearch({
  onActiveChange,
  onSelect,
  openedResult = null,
  awaitingRegion = false,
  returns = 0,
  repository = integratedSearchRepository,
  recruitingAnnouncements,
  selectionControl,
}: IntegratedSearchProps) {
  const [query, setQuery] = useState('')
  const suggestionsId = useId()
  const typedQuery = normalizeQuery(query)
  // 고치느라 다 지웠거나 한 글자만 남았거나 아직 자음만 친 동안에는 앞 검색을 그대로 둔다. 닫거나, 다 지운 채 검색창을 떠나야 닫힌다.
  const [normalizedQuery, setNormalizedQuery] = useState('')
  const complete = typedQuery.replace(/[ㄱ-ㅎㅏ-ㅣ]+$/, '').trimEnd()
  const nextQuery = complete.replaceAll(' ', '').length >= 2 ? complete : normalizedQuery
  if (nextQuery !== normalizedQuery) setNormalizedQuery(nextQuery)
  const active = normalizedQuery !== ''
  /** 지역이나 역을 골라 떠난 검색. 뒤로 오면 다시 묻지 않고 보던 자리에서 잇도록 결과를 숨겨 둔다. */
  const [left, setLeft] = useState<{ readonly query: string; readonly search: Search } | null>(null)
  const leftScroll = useRef(0)
  const close = () => {
    setQuery('')
    setNormalizedQuery('')
  }
  const { inputRef, suggestionsRef, onKeyDown } = useSearchSuggestionsKeyboard(close)
  /** 검색창을 떠나 결과를 누르고 있는지. Safari는 버튼을 눌러도 초점이 옮겨 가지 않아 초점만으로는 알 수 없다. */
  const usingResults = useRef(false)
  /** 지역이나 역을 골라 검색을 마쳤다. */
  const [leaving, setLeaving] = useState(false)
  const inputLabel = '지역, 지하철역, 단지, 공고 검색'
  const typed = useMemo<Search>(() => ({ query: normalizedQuery, measurement: createSearchMeasurement('main_search', normalizedQuery, searchTypes) }), [normalizedQuery])
  // 검색어를 고치는 동안에는 앞 검색의 결과를 그대로 두고, 새 결과가 다 오면 한 번에 바꾼다.
  const [shown, setShown] = useState<Search | null>(null)
  if (leaving && !awaitingRegion) {
    setLeaving(false)
    if (shown) setLeft({ query, search: shown })
    close()
  }
  if (!active && shown) setShown(null)
  const [returned, setReturned] = useState(returns)
  if (returned !== returns) {
    setReturned(returns)
    if (left && !active) {
      setQuery(left.query)
      setNormalizedQuery(left.search.query)
      setShown(left.search)
    }
  }
  const current = shown?.query === normalizedQuery ? shown : typed
  const measurement = current.measurement
  const activeSearch = useRef<SearchMeasurement | null>(null)
  const recruiting = useMemo(() => new Map(recruitingAnnouncements?.map((item) => [item.announcementId, item])), [recruitingAnnouncements])
  useEffect(() => {
    if (active) activeSearch.current = measurement
    else if (activeSearch.current) {
      captureProductEvent('search_closed', { ...activeSearch.current.properties, reason: 'manual' })
      activeSearch.current = null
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

  useBackToClose(active && openedResult === null, close)

  useLayoutEffect(() => {
    if (!shown || !suggestionsRef.current) return
    suggestionsRef.current.scrollTop = shown === left?.search ? leftScroll.current : 0
    if (left) setLeft(null)
  }, [shown, left, suggestionsRef])

  // 그린 뒤에 알리면 '검색 결과' 제목이 아직 남은 목록 위에 한순간 겹친다.
  // 지역 목록을 기다리는 사이 새로 검색하면 목록이 와도 검색을 이어 간다.
  useLayoutEffect(() => {
    onActiveChange?.(active)
  }, [active, awaitingRegion, onActiveChange])

  return (
    <section className={`integrated-search${active ? ' is-active' : ''}`} aria-label="통합 검색" onKeyDown={onKeyDown}
      onPointerDown={() => { usingResults.current = true }}
      onBlur={(event) => {
        // 다른 창으로 갔을 때도 초점을 잃었다고 알려 오지만, 그때는 검색창이 여전히 초점을 쥐고 있다.
        if (active && typedQuery === '' && event.target === inputRef.current && document.activeElement !== inputRef.current
          && !usingResults.current && !event.currentTarget.contains(event.relatedTarget)) close()
      }}>
      <div className={selectionControl ? `${styles.top} ${styles.withSelection}` : styles.top}>
        <label className="integrated-search__input">
          <span className="visually-hidden">{inputLabel}</span>
          <Icon name="search" className="integrated-search__icon" />
          <input
            ref={inputRef}
            type="search"
            autoComplete="off"
            aria-autocomplete="list"
            aria-controls={active ? suggestionsId : undefined}
            value={query}
            onFocus={() => { usingResults.current = false }}
            placeholder={inputLabel}
            onChange={(event) => {
              setLeaving(false)
              if (!active) setLeft(null)
              setQuery(event.target.value)
            }}
          />
        </label>
        {selectionControl}
        {active && (
          <div className={styles.header}>
            <h2>검색 결과</h2>
            <DetailCloseButton
              label="검색 결과 닫기"
              onClose={() => {
                close()
                inputRef.current?.focus({ preventScroll: true })
              }}
            />
          </div>
        )}
      </div>
      {(active || left) && (
        <div className="integrated-search__body" ref={active ? suggestionsRef : undefined} id={suggestionsId} hidden={!active} aria-busy={current !== shown}
          data-outdated={typedQuery !== normalizedQuery || undefined}>
          {active && shown === null && <p className={styles.message} role="status">검색 중이에요.</p>}
          {(!active && left ? [left.search] : shown === null || shown === current ? [current] : [shown, current]).map((search) => (
            <SearchResults
              key={search.measurement.properties.search_id}
              hidden={search !== shown}
              onReady={setShown}
              onSelect={(item) => {
                if (activeSearch.current) captureProductEvent('search_closed', { ...activeSearch.current.properties, reason: 'selection' })
                activeSearch.current = null
                // 단지와 공고는 결과를 둔 채 상세만 연다. 닫으면 보던 결과에서 이어 본다.
                if (item.type === 'REGION' || item.type === 'SUBWAY_STATION') {
                  setLeaving(true)
                  leftScroll.current = suggestionsRef.current?.scrollTop ?? 0
                  // 휴대폰에서는 자판이 올라와 새로 나온 목록을 가린다.
                  if (!isMobileViewport()) inputRef.current?.focus({ preventScroll: true })
                }
                onSelect(item)
              }}
              recruiting={recruiting}
              repository={repository}
              search={search}
              openedResult={openedResult}
            />
          ))}
        </div>
      )}
    </section>
  )
}

/** 한 검색어의 결과. 묶음마다 따로 도착하므로 모두 올 때까지 숨겨 두고, 하나가 늦으면 온 것부터 보인다. */
function SearchResults({ hidden, onReady, onSelect, openedResult, recruiting, repository, search }: {
  readonly openedResult: IntegratedSearchProps['openedResult']
  readonly hidden: boolean
  readonly onReady: (search: Search) => void
  readonly onSelect: (item: SearchResultItem) => void
  readonly recruiting: ReadonlyMap<string, AnnouncementListItem>
  readonly repository: IntegratedSearchRepository
  readonly search: Search
}) {
  const [emptyByType, setEmptyByType] = useState<ReadonlyMap<SearchType, boolean>>(() => new Map())
  const settle = useCallback((type: SearchType, empty: boolean) => {
    setEmptyByType((current) => current.get(type) === empty ? current : new Map(current).set(type, empty))
  }, [])
  const allSettled = emptyByType.size === searchTypes.length
  useEffect(() => {
    if (allSettled) {
      onReady(search)
      return
    }
    const timer = window.setTimeout(() => onReady(search), LONGEST_WAIT_MS)
    return () => window.clearTimeout(timer)
  }, [allSettled, onReady, search])
  const emptyLabels = searchTypes.filter((type) => emptyByType.get(type)).map(typeLabel)
  return (
    <div className="integrated-search__results" hidden={hidden}>
      {searchTypes.map((type) => (
        <SearchGroup
          key={type}
          measurement={search.measurement}
          onSelect={onSelect}
          onSettle={settle}
          query={search.query}
          repository={repository}
          recruiting={type === 'ANNOUNCEMENT' ? recruiting : undefined}
          type={type}
          openedId={openedResult?.type === type ? openedResult.id : null}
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
  )
}

export function SearchGroup({
  onSettle,
  onSelect,
  query,
  repository,
  type,
  recruiting,
  measurement: suppliedMeasurement,
  openedId = null,
}: {
  readonly openedId?: string | null
  /** 모집중인 공고의 자료. 공고 번호로 찾는다. */
  readonly recruiting?: ReadonlyMap<string, AnnouncementListItem>
  /** 지정하면 결과가 없는 그룹을 숨기고 부모가 한 줄로 모아 안내한다. */
  readonly onSettle?: (type: SearchType, empty: boolean) => void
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
              ? type === 'REGION' ? namedFirst(responseItems(response, type), query) : recruitingFirst(responseItems(response, type))
              : appendUnique(current.items, recruitingFirst(responseItems(response, type))),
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
  const settled = state.kind !== 'loading'
  useEffect(() => {
    if (settled) onSettle?.(type, empty)
  }, [empty, onSettle, settled, type])
  // 상태와 요청은 유지한 채 빈 그룹만 화면에서 뺀다.
  if (empty && onSettle) return null

  return (
    <section className={styles.group} aria-labelledby={headingId} aria-busy={state.kind === 'loading'}>
      <h3 className={styles.groupHeading} id={headingId}>{label}</h3>
      <ul>
        {state.items.map((item, index) => {
          const known = recruiting?.get(item.id)
          const announcement = known ? toHousingAnnouncementCardData(known) : null
          const missingCoordinates = item.latitude === null || item.longitude === null
          const unavailable = missingCoordinates && (item.type === 'SUBWAY_STATION'
            || (item.type === 'REGION' && !findRegionBounds(item.regionCode ?? item.id)))
          return (
            <li key={`${item.type}-${item.id}`} className={item.type === 'REGION' && item.regionCode ? styles.regionRow : undefined}>
              <button
                type="button"
                data-search-suggestion
                aria-current={item.id === openedId || undefined}
                className={styles.result}
                onClick={(event) => {
                  captureProductEvent('select_search_result', { ...measurement.properties, result_type: item.type.toLowerCase(), result_id: item.id, rank: index + 1, method: event.detail === 0 ? 'keyboard' : 'pointer' })
                  if (item.type === 'REGION') captureProductEvent('region_selected', { surface: measurement.properties.surface, region_code: item.regionCode ?? item.id, entry_point: 'search' })
                  onSelect(item)
                }}
              >
                {item.applicationStatus && (
                  <span className={styles.status}>
                    <AnnouncementStatusBadge label={item.pastAnnouncement ? '과거 공고' : statusLabel(item.applicationStatus)} tone={statusTone(item.applicationStatus)} countdown={announcement?.status?.countdown ?? null} />
                  </span>
                )}
                <strong>{item.type === 'ANNOUNCEMENT' ? readableAnnouncementTitle(item.title) : item.type === 'REGION' ? shortRegionName(item.title) : item.title}</strong>
                {item.subtitle && item.type !== 'REGION' && <span>{item.type === 'COMPLEX' ? shortRegionName(item.subtitle) : item.type === 'ANNOUNCEMENT' ? [announcement?.regionLabel, announcement?.rentalTypeLabel, agencyLabel(null, item.subtitle)].filter(Boolean).join(' · ') : item.subtitle}</span>}
                {announcement ? <span className={styles.period}>접수기간 <b>{announcement.applicationPeriod ?? '공고문에서 확인'}</b></span>
                  : item.publishedAt && <time dateTime={item.publishedAt}>{yearPrefix(item.publishedAt)}{momentLabel(item.publishedAt)} 공고</time>}
                {unavailable && <span>위치 정보 준비 중</span>}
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
          <Icon name="down" />
        </button>
      )}
      {page === 100 && state.kind === 'ready' && (
        <p className={styles.message}>더 많은 결과를 찾으려면 검색어를 구체적으로 입력해 주세요.</p>
      )}
    </section>
  )
}

/** 자기 이름이 검색어로 시작하는 지역을 큰 지역부터 앞에 둔다. '수원'에서 '가수원동'이 '수원시'보다 먼저 나오지 않게 한다. */
function namedFirst(items: readonly SearchResultItem[], query: string) {
  const name = query.split(' ').at(-1)!
  const order = ({ id, regionCode, title }: SearchResultItem) => title.replace(/ 전체$/, '').split(' ').at(-1)!.startsWith(name) ? (regionCode ?? id).length : Infinity
  return [...items].sort((a, b) => order(a) === order(b) ? 0 : order(a) - order(b))
}

/** 지금 신청할 수 있는 공고를 끝난 공고보다 먼저 보인다. 그 안의 순서는 검색 순서 그대로 둔다. */
function recruitingFirst(items: readonly SearchResultItem[]) {
  const open = ({ applicationStatus }: SearchResultItem) => applicationStatus === 'APPLYING' || applicationStatus === 'BEFORE_APPLICATION'
  return [...items.filter(open), ...items.filter((item) => !open(item))]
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
    CLOSED: '접수 마감',
  }[status] ?? status
}
