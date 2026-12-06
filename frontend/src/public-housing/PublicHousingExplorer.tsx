import { clearMyPageReturnState, myPageReturnPath } from '../user/mypage/mypageNavigation'
import { RequestError } from '../design-system/components/RequestError'
import { MyPageView } from '../user/mypage/MyPageView'
import { lastExplorerPath } from '../user/auth/loginReturn'
import { useExplorerReturn } from '../explorer-location/ExplorerReturnContext'
import { MobileInstallCard } from '../install/MobileInstall'
import { useListMeasurement } from './results/useListMeasurement'
import { captureProductEvent } from '../analytics/productAnalytics'
import { useMarkerHoverAnalytics, type MarkerHoverAttribution } from '../analytics/markerHoverAnalytics'
import { useProductDetailAnalytics } from './detail/useProductDetailAnalytics'
import { findCatalogRegion } from '../housing/publicHousingRegion'
import { rentalTypeLabel } from '../housing/rentalTypeLabel.ts'
import {
  clearDetailHistoryState,
  popDetailHistoryState,
  readDetailReturnFocusStack,
  sameDetailLocation,
  toDetailReturnFocusLocation,
  withDetailHistoryState,
  type DetailReturnFocus,
} from './navigation/detailHistory.ts'
import { HousingDetailStatePanel, type DetailStatus } from './detail/HousingDetailStatePanel.tsx'
import { useDelayedLoadingView } from './results/useDelayedIndicator.ts'
import { toHousingComplexCardData } from './complexes/complexPresentation.ts'
import { MISSING_DATA_LABEL } from '../housing/missingData.ts'
import {
  useCallback,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
} from 'react'
import { useNavigationType } from 'react-router'
import { useExplorerLocation, useExplorerNavigate } from './navigation/useExplorerLocation.ts'
import { useStreetView, type StreetViewController } from '../street-view/useStreetView'
import { StreetViewPanel } from '../street-view/StreetViewPanel'
import { isMobileViewport, useMobileViewport } from '../design-system/useMobileViewport'
import { COMPLEX_MARKER_HEIGHT } from '../maps/naver/complexMarkerButton'
import type { DetailEntryPoint } from './detail/useProductDetailAnalytics'
import NaverMap, {
  type NaverMapAggregateMarker,
  type NaverMapCameraTarget,
  type NaverMapMarker,
  type NaverMapProps,
} from '../maps/naver/NaverMap.tsx'
import { defaultPublicHousingRepository } from '../housing/defaultPublicHousingRepository.ts'
import type { HousingMapRepository } from '../housing/housingMapRepository.ts'
import {
  type PublicHousingRegionRepository,
  publicHousingRegionRepository,
} from '../housing/publicHousingRegionRepository.ts'
import {
  type AnnouncementSearchFilters,
  type ComplexSearchFilters,
  PublicHousingHttpError,
  type PublicHousingRepository,
} from '../housing/publicHousingRepository.ts'
import {
  type AnnouncementResultsState,
  useAnnouncementResults,
} from './announcements/useAnnouncementResults.ts'
import { HousingAnnouncementDetailPanel } from './announcements/HousingAnnouncementDetailPanel.tsx'
import { HousingAnnouncementCard } from './announcements/HousingAnnouncementCard.tsx'
import {
  HousingComplexCard,
} from './complexes/HousingComplexCard.tsx'
import { HousingComplexDetailPanel } from './complexes/HousingComplexDetailPanel.tsx'
import { HousingResultsPanel } from './results/HousingResultsPanel.tsx'
import { HousingDetailOverlay } from './detail/HousingDetailOverlay.tsx'
import { HousingComplexSummarySheet } from './complexes/HousingComplexSummarySheet.tsx'
import { readRecentComplexPreview, withRecentComplexPreview } from './navigation/mobileDetailHistory.ts'
import { ComplexFilterToolbar } from './filters/ComplexFilterToolbar.tsx'
import { AnnouncementFilterPanel } from './filters/AnnouncementFilterPanel.tsx'
import { ConditionListBanner } from './announcements/ConditionListBanner'
import { AnnouncementPhaseTabs } from './announcements/AnnouncementPhaseTabs'
import { useConditionListResults } from './announcements/useConditionListResults'
import { listResultText } from './announcements/comparisonPresentation'
import { useConditions } from '../user/conditions/ConditionsContext'
import type { ListConditionResult } from '../user/conditions/conditionsModel'
import { Button } from '../design-system/components/Button'
import {
  parseAnnouncementSearchFilters,
  parseComplexSearchFilters,
  searchFiltersSignature,
  setAnnouncementSearchFilters,
  setComplexSearchFilters,
} from './filters/searchFilterLocation.ts'
import {
  createBoundsSignature,
  evaluateServerMapRequest,
  type ViewportSnapshot,
} from '../maps/viewportPolicy.ts'
import { useHousingMapResults } from './map/useHousingMapResults.ts'
import { useCurrentLocation } from './map/useCurrentLocation.ts'
import { CurrentLocationControl } from './map/CurrentLocationControl.tsx'
import type {
  AnnouncementDetail,
  AnnouncementListItem,
  ComplexDetail,
  MapComplex,
} from '../housing/publicHousing.ts'
import type { HousingMapResult } from '../housing/housingMap.ts'
import {
  clearDetailQuery,
  parseDetailLocation,
  setAnnouncementIdQuery,
  setComplexIdQuery,
  toDetailPathLocation,
} from '../explorer-location/detailLocation.ts'
import {
  clearMapLocationQuery,
  parseMapLocation,
} from './navigation/mapLocation.ts'
import { toHousingAnnouncementDetailData } from './announcements/announcementDetailPresentation.ts'
import { toHousingComplexDetailData } from './complexes/complexDetailPresentation.ts'
import { toHousingAnnouncementCardData } from './announcements/announcementPresentation.ts'
import {
  presentComplexDetailMarker,
  presentMapComplexMarker,
} from '../maps/mapMarkerPresentation.ts'
import { enrichRecentComplexes, readRecentComplexes, rememberComplex } from './navigation/recentComplexes.ts'
import { IntegratedSearch } from './search/IntegratedSearch.tsx'
import { useRegionComplexResults, type ComplexResultsState } from './complexes/useRegionComplexResults'
import { FirstVisitWelcome } from './onboarding/FirstVisitWelcome.tsx'
import type { StarterPlace } from './onboarding/starterPlaces.ts'
import {
  integratedSearchRepository,
  type IntegratedSearchRepository,
  type SearchResultItem,
} from './search/integratedSearchRepository.ts'
import { parseRegionBoundaryCode, setRegionBoundaryCode } from './navigation/regionBoundaryLocation.ts'
import { findRegionBoundaryMetadata, findRegionBoundaryName, regionBoundaryRepository } from '../housing/regionBoundaryCatalog.ts'
import type { RegionBoundaryRepository } from '../housing/regionBoundaryRepository.ts'
import { useRegionBoundary } from './regions/useRegionBoundary.ts'
import { RegionBoundaryControl } from './regions/RegionBoundaryControl.tsx'

const EMPTY_MAP_ITEMS: readonly MapComplex[] = []
// 목록 끝 몇 장 전에 다음 페이지를 요청해 스크롤이 로딩 문구에서 멈추지 않게 한다.
const LIST_PREFETCH_ROOT_MARGIN = '0px 0px 600px 0px'
// Match the BASIC_REGION → INDIVIDUAL expansion in the map policy.
const REGION_FOCUS_ZOOM = 12.6
const COMPLEX_FOCUS_ZOOM = 12.7
const DEFAULT_MAP_LOCATION = {
  center: {
    latitude: 37.5666103,
    longitude: 126.9783882,
  },
  zoom: 14,
}

type ResultTab = 'complexes' | 'announcements'
type ResultList = ResultTab | 'recent' | 'mypage'

interface ComplexDetailState {
  readonly complexId: string | null
  readonly detail: ComplexDetail | null
  readonly errorMessage: string | null
  readonly status: DetailStatus
}

interface AnnouncementDetailState {
  readonly announcementId: string | null
  readonly detail: AnnouncementDetail | null
  readonly errorMessage: string | null
  readonly status: DetailStatus
}

interface PendingListFocus {
  readonly announcementId: string | null
  readonly announcementOpener: HTMLElement | null
  readonly complexId: string | null
  readonly complexOpener: HTMLElement | null
  readonly detailKind: ResultTab
  readonly openerWasMarker: boolean
  readonly resultTab: ResultList
}

export interface PublicHousingExplorerProps {
  showWelcome?: boolean
  boundaryRepository?: RegionBoundaryRepository
  mapRepository: HousingMapRepository
  regionRepository?: PublicHousingRegionRepository
  repository?: PublicHousingRepository
  searchRepository?: IntegratedSearchRepository
  streetViewSupported?: boolean
}

const INITIAL_COMPLEX_DETAIL: ComplexDetailState = {
  complexId: null,
  detail: null,
  errorMessage: null,
  status: 'closed',
}

const INITIAL_ANNOUNCEMENT_DETAIL: AnnouncementDetailState = {
  announcementId: null,
  detail: null,
  errorMessage: null,
  status: 'closed',
}

export function PublicHousingExplorer({
  showWelcome = true,
  boundaryRepository = regionBoundaryRepository,
  mapRepository,
  regionRepository = publicHousingRegionRepository,
  repository = defaultPublicHousingRepository,
  searchRepository,
  streetViewSupported = true,
}: PublicHousingExplorerProps) {
  const location = useExplorerLocation()
  const mypageReturn = myPageReturnPath(location.state)
  const markerHoverAnalytics = useMarkerHoverAnalytics()
  const navigate = useExplorerNavigate()
  const navigationType = useNavigationType()
  const mobile = useMobileViewport()
  const [mapCameraTarget, setMapCameraTarget] = useState<NaverMapCameraTarget>(
    () => {
      const initialMapLocation = parseMapLocation(
        new URLSearchParams(location.search),
      )
      if (initialMapLocation.kind === 'valid') {
        return {
          latitude: initialMapLocation.center.latitude,
          longitude: initialMapLocation.center.longitude,
          zoom: initialMapLocation.zoom,
        }
      }
      return {
        latitude: DEFAULT_MAP_LOCATION.center.latitude,
        longitude: DEFAULT_MAP_LOCATION.center.longitude,
        zoom: DEFAULT_MAP_LOCATION.zoom,
      }
    },
  )
  const [viewport, setViewport] = useState<ViewportSnapshot | null>(null)
  const explorerReturn = useExplorerReturn()
  useEffect(() => {
    if (!explorerReturn) return
    const params = new URLSearchParams(location.search)
    params.set('mapLat', String(viewport?.center.latitude ?? mapCameraTarget.latitude))
    params.set('mapLng', String(viewport?.center.longitude ?? mapCameraTarget.longitude))
    params.set('mapZoom', String(viewport?.zoom ?? mapCameraTarget.zoom))
    const publicLocation = toDetailPathLocation({ pathname: location.pathname, search: `?${params}` })
    explorerReturn.current = publicLocation.pathname + publicLocation.search + location.hash
  }, [explorerReturn, location.pathname, location.search, location.hash, viewport, mapCameraTarget])
  const viewportRef = useRef<ViewportSnapshot | null>(null)
  const viewportRevisionRef = useRef(0)
  const viewportTimerRef = useRef<number | null>(null)
  const mapWorkspaceRef = useRef<HTMLElement>(null)
  const searchOverlayRef = useRef<HTMLDivElement>(null)
  const initialDetail = parseDetailLocation(new URLSearchParams(location.search))
  const pendingDetailCameraRef = useRef<{ id: string; revision: number } | null>(
    initialDetail.kind === 'complex'
      ? { id: initialDetail.complexId, revision: 0 }
      : null,
  )
  const [recentComplexes, setRecentComplexes] = useState(readRecentComplexes)
  const [clusterTransitioning, setClusterTransitioning] = useState(false)
  const [cameraRequestId, setCameraRequestId] = useState(0)
  const welcomeVisible = showWelcome && !['required', 'failed'].includes(new URLSearchParams(location.search).get('login') ?? '')
  const [welcomeReady, setWelcomeReady] = useState(!welcomeVisible)
  const markWelcomeReady = useCallback(() => setWelcomeReady(true), [])
  const [autoLocationAllowed] = useState(() => {
    const query = new URLSearchParams(location.search)
    const detail = parseDetailLocation(query)
    return parseMapLocation(query).kind !== 'valid'
      && detail.kind !== 'complex' && detail.kind !== 'announcement'
      && parseRegionBoundaryCode(query) === null
      && !parseComplexSearchFilters(query).regionCode
      && !parseAnnouncementSearchFilters(query).regionCode
  })
  const applyCurrentLocation = useCallback((center: { latitude: number; longitude: number }) => {
    pendingDetailCameraRef.current = null
    const padding = boundaryScreenPadding(mapWorkspaceRef.current, true)
    setMapCameraTarget({
      ...center,
      zoom: DEFAULT_MAP_LOCATION.zoom,
      screenOffset: { x: (padding.left - padding.right) / 2, y: (padding.top - padding.bottom) / 2 },
    })
    setCameraRequestId(current => current + 1)
  }, [])
  const { cancel: cancelCurrentLocation, locate: locateCurrentPosition,
    position: currentPosition, state: currentLocationState } =
    useCurrentLocation(welcomeReady && autoLocationAllowed, applyCurrentLocation)
  const [detailCameraRevision, setDetailCameraRevision] = useState(0)
  const [selectedSearchComplex, setSelectedSearchComplex] =
    useState<SearchResultItem | null>(null)
  const [integratedSearchActive, setIntegratedSearchActive] = useState(false)
  const [searchRevision, setSearchRevision] = useState(0)
  const pendingListTriggerFocusRef = useRef<ResultList | null>(null)
  useLayoutEffect(() => {
    const overlay = searchOverlayRef.current
    const explorer = overlay?.closest<HTMLElement>('.housing-explorer')
    if (!overlay || !explorer) return
    const measureSearch = () => {
      const anchor = overlay.querySelector('[aria-label="검색 지역 표시"]')
        ?? overlay.querySelector('.integrated-search__input')
      const rect = anchor?.getBoundingClientRect()
      if (rect && rect.height > 0) {
        explorer.style.setProperty('--explorer-search-bottom', `${rect.bottom - explorer.getBoundingClientRect().top}px`)
      }
    }
    measureSearch()
    const observer = typeof ResizeObserver === 'undefined' ? null : new ResizeObserver(measureSearch)
    observer?.observe(overlay)
    window.addEventListener('resize', measureSearch)
    return () => {
      observer?.disconnect()
      window.removeEventListener('resize', measureSearch)
    }
  }, [])
  const [activeResultTab, setActiveResultTab] =
    useState<ResultList>(() => location.pathname.startsWith('/mypage') ? 'mypage' : mobile && readRecentComplexPreview(location.state) ? 'recent' : 'complexes')
  const [announcementListRequested, setAnnouncementListRequested] = useState(false)
  const [listPanelMode, setListPanelMode] = useState<'auto' | 'open' | 'collapsed'>(() => location.pathname.startsWith('/mypage') ? 'open' : (
    (initialDetail.kind === 'complex' || initialDetail.kind === 'announcement')
      && (isMobileViewport() || window.matchMedia?.('(max-width: 1023px)').matches) ? 'collapsed' : 'auto'
  ))
  useLayoutEffect(() => {
    if (pendingListTriggerFocusRef.current === null) return
    focusListTrigger(pendingListTriggerFocusRef.current)
    pendingListTriggerFocusRef.current = null
  }, [searchRevision, listPanelMode])
  const mobileDetailListModeRef = useRef<typeof listPanelMode | null>(
    listPanelMode === 'collapsed' ? 'auto' : null,
  )
  const {
    cancel: cancelServerMapRequest,
    request: requestServerMap,
    retry: retryServerMap,
    state: serverMapState,
  } = useHousingMapResults(mapRepository, mobile ? 'MOBILE' : 'DEFAULT')
  const clusterTransitionRef = useRef(false)
  const transitionWaitingForIdleRef = useRef(false)
  const activeResultTabRef = useRef<ResultList>(activeResultTab)
  activeResultTabRef.current = activeResultTab
  const locationSearchRef = useRef(location.search)
  locationSearchRef.current = location.search
  const locationStateRef = useRef(location.state)
  locationStateRef.current = location.state
  const [selectedComplexId, setSelectedComplexId] = useState<string | null>(
    null,
  )
  const [cardHighlightedComplexId, setCardHighlightedComplexId] =
    useState<string | null>(null)
  const [markerHighlightedComplexId, setMarkerHighlightedComplexId] =
    useState<string | null>(null)
  const [complexDetail, setComplexDetail] =
    useState<ComplexDetailState>(INITIAL_COMPLEX_DETAIL)
  const [announcementDetail, setAnnouncementDetail] =
    useState<AnnouncementDetailState>(INITIAL_ANNOUNCEMENT_DETAIL)
  const [detailRetryRevision, setDetailRetryRevision] = useState(0)
  const complexResultsScrollRef = useRef<HTMLDivElement | null>(null)
  const announcementResultsScrollRef = useRef<HTMLDivElement | null>(null)
  const complexListEndRef = useRef<HTMLDivElement>(null)
  const announcementListEndRef = useRef<HTMLDivElement | null>(null)
  const previousDetailKindRef = useRef<ResultTab | null>(null)
  const complexDetailOpenerRef = useRef<HTMLElement | null>(null)
  const complexDetailOpenerIdRef = useRef<string | null>(null)
  const complexDetailOpenerWasMarkerRef = useRef(false)
  const announcementDetailOpenerRef = useRef<HTMLElement | null>(null)
  const announcementDetailOpenerIdRef = useRef<string | null>(null)
  const detailReturnFocusStack = useMemo(
    () => readDetailReturnFocusStack(location.state),
    [location.state],
  )
  const previousDetailReturnFocusStackRef = useRef(detailReturnFocusStack)
  const pendingDetailReturnFocusRef = useRef<DetailReturnFocus | null>(null)
  const pendingListFocusRef = useRef<PendingListFocus | null>(null)
  const complexCardRefsRef = useRef(new Map<string, HTMLElement>())
  const announcementCardRefsRef = useRef(new Map<string, HTMLElement>())
  const detailLocationSearch = useMemo(
    () => pickDetailLocationQuery(location.search),
    [location.search],
  )
  const detailLocation = useMemo(
    () => parseDetailLocation(new URLSearchParams(detailLocationSearch)),
    [detailLocationSearch],
  )
  const recentPreview = readRecentComplexPreview(location.state)
  const showingRecentComplex = mobile && recentPreview !== null
    && detailLocation.kind === 'complex' && detailLocation.complexId === recentPreview.complexId
  const showingComplexSummary = showingRecentComplex && !recentPreview.expanded
  useLayoutEffect(() => {
    if (!mobile || (detailLocation.kind !== 'complex' && detailLocation.kind !== 'announcement')) return
    mobileDetailListModeRef.current ??= listPanelMode
    setListPanelMode('collapsed')
  }, [mobile, detailLocation, listPanelMode])
  useLayoutEffect(() => {
    if (showingComplexSummary && detailLocation.kind === 'complex') {
      setActiveResultTab('recent')
      setSelectedComplexId(detailLocation.complexId)
      pendingDetailCameraRef.current ??= { id: detailLocation.complexId, revision: viewportRevisionRef.current }
    }
  }, [detailLocation, showingComplexSummary])
  const streetView = useStreetView({
    target: detailLocation.kind === 'complex' && complexDetail.status === 'ready'
      && detailLocation.complexId === complexDetail.complexId && complexDetail.detail
      ? { complexId: complexDetail.detail.complexId, name: complexDetail.detail.name ?? MISSING_DATA_LABEL }
      : null,
    mobile,
    supported: streetViewSupported,
  })
  const closeStreetView = streetView.close
  const previousLocationKey = useRef(location.key)
  useLayoutEffect(() => {
    if (previousLocationKey.current === location.key) return
    previousLocationKey.current = location.key
    // Browser navigation leaves this temporary view; map URL synchronization does not.
    if (navigationType === 'POP') {
      cancelCurrentLocation()
      closeStreetView('USER_CLOSED', false)
    }
  }, [location.key, navigationType, closeStreetView, cancelCurrentLocation])

  const handleSearchActiveChange = useCallback((active: boolean) => {
    if (active) {
      cancelCurrentLocation()
      closeStreetView('USER_CLOSED', false)
    }
    setIntegratedSearchActive(active)
  }, [closeStreetView, cancelCurrentLocation])
  const { prepare: prepareProductDetail, action: trackDetailAction } = useProductDetailAnalytics({
    detailLocation,
    readyComplexId: !showingComplexSummary && complexDetail.status === 'ready'
      && complexDetail.detail?.complexId === complexDetail.complexId
      ? complexDetail.complexId : null,
    readyAnnouncementId: announcementDetail.status === 'ready'
      && announcementDetail.detail?.announcementId === announcementDetail.announcementId
      ? announcementDetail.announcementId : null,
  })
  const mapLocation = useMemo(
    () => parseMapLocation(new URLSearchParams(location.search)),
    [location.search],
  )
  const boundaryRegionCode = parseRegionBoundaryCode(new URLSearchParams(location.search))
  const boundaryMetadata = boundaryRegionCode ? findRegionBoundaryMetadata(boundaryRegionCode) : null
  const [selectedSearchRegion, setSelectedSearchRegion] = useState<SearchResultItem | null>(null)
  const boundarySelectionRef = useRef<Pick<SearchResultItem, 'id' | 'regionCode' | 'latitude' | 'longitude'> | null>(null)
  const handledBoundaryCodeRef = useRef<string | null>(null)
  const boundaryRestoreRevisionRef = useRef(0)
  const pendingBoundaryCameraRef = useRef<{ code: string; zoom: number } | null>(null)
  const explicitCameraBoundaryRef = useRef<string | null>(null)
  const boundaryState = useRegionBoundary(boundaryMetadata?.regionCode ?? null, boundaryRepository)
  const selectedBoundarySearchItem = selectedSearchRegion
    && (selectedSearchRegion.regionCode ?? selectedSearchRegion.id) === boundaryRegionCode
      ? selectedSearchRegion : null

  const requestCurrentLocation = useCallback(() => {
    pendingDetailCameraRef.current = null
    pendingBoundaryCameraRef.current = null
    boundaryRestoreRevisionRef.current += 1
    locateCurrentPosition()
  }, [locateCurrentPosition])

  const focusBoundary = useCallback((code: string) => {
    explicitCameraBoundaryRef.current = null
    cancelCurrentLocation()
    const metadata = findRegionBoundaryMetadata(code)
    const item = boundarySelectionRef.current
    const regionFocusZoom = isMobileViewport() ? 12.1 : REGION_FOCUS_ZOOM
    const zoom = pendingBoundaryCameraRef.current?.zoom ?? regionFocusZoom
    pendingBoundaryCameraRef.current = null
    pendingDetailCameraRef.current = null
    const selectedPoint = item && (item.regionCode ?? item.id) === code
      && item.latitude !== null && item.longitude !== null ? item : null
    const bounds = metadata?.bounds
    const latitude = selectedPoint?.latitude ?? metadata?.representativePoint?.latitude ?? (bounds ? (bounds.southWestLat + bounds.northEastLat) / 2 : null)
    const longitude = selectedPoint?.longitude ?? metadata?.representativePoint?.longitude ?? (bounds ? (bounds.southWestLng + bounds.northEastLng) / 2 : null)
    if (latitude !== null && longitude !== null) {
      const padding = boundaryScreenPadding(mapWorkspaceRef.current)
      // A region's area must not push the camera back below the individual-marker threshold.
      setMapCameraTarget({
        latitude,
        longitude,
        zoom: code.length === 2 ? 11 : code.length === 10 ? 14 : Math.max(regionFocusZoom, zoom),
        screenOffset: { x: (padding.left - padding.right) / 2, y: (padding.top - padding.bottom) / 2 },
      })
      setCameraRequestId((current) => current + 1)
    }
  }, [cancelCurrentLocation])

  useLayoutEffect(() => {
    // Read padding after search/list visibility commits, including reselecting the same region.
    if (pendingBoundaryCameraRef.current && pendingBoundaryCameraRef.current.code !== boundaryRegionCode) {
      return
    }
    if (handledBoundaryCodeRef.current === boundaryRegionCode) {
      return
    }
    handledBoundaryCodeRef.current = boundaryRegionCode
    if (mobile && mapLocation.kind === 'valid') {
      explicitCameraBoundaryRef.current = boundaryRegionCode
      return
    }
    if (boundaryRegionCode !== null) {
      focusBoundary(boundaryRegionCode)
    }
  })

  useEffect(() => {
    if (boundaryRegionCode?.length !== 10 || selectedBoundarySearchItem) return
    const region = findCatalogRegion(boundaryRegionCode)
    if (!region) return
    const controller = new AbortController()
    const repository = searchRepository ?? integratedSearchRepository
    const revision = boundaryRestoreRevisionRef.current
    const restoreRegion = async () => {
      let page = 0
      while (!controller.signal.aborted) {
        const response = await repository.search(region.displayName, false, page, controller.signal, 'REGION')
        if (controller.signal.aborted) return
        const item = response.regions.find((candidate) => candidate.regionCode === boundaryRegionCode)
        if (item) {
          boundarySelectionRef.current = item
          setSelectedSearchRegion(item)
          if (revision === boundaryRestoreRevisionRef.current && explicitCameraBoundaryRef.current !== boundaryRegionCode) focusBoundary(boundaryRegionCode)
          return
        }
        if (!response.hasNext) return
        page += 1
      }
    }
    void restoreRegion()
      .catch(() => { /* The selected region and its list remain usable without a camera point. */ })
    return () => controller.abort()
  }, [boundaryRegionCode, selectedBoundarySearchItem, searchRepository, focusBoundary])

  const changeBoundarySelection = useCallback((code: string | null) => {
    closeStreetView('USER_CLOSED', false)
    const query = setRegionBoundaryCode(new URLSearchParams(location.search), code)
    navigate({ pathname: location.pathname, hash: location.hash, search: toSearchString(query) }, { state: location.state })
  }, [location.hash, location.pathname, location.search, location.state, navigate, closeStreetView])

  const complexFilters = useMemo(
    () => parseComplexSearchFilters(new URLSearchParams(location.search)),
    [location.search],
  )
  const announcementFilters = useMemo(
    () => parseAnnouncementSearchFilters(new URLSearchParams(location.search)),
    [location.search],
  )
  const complexFiltersKey = useMemo(
    () => searchFiltersSignature(complexFilters),
    [complexFilters],
  )
  const regionResults = useRegionComplexResults(repository, boundaryRegionCode, complexFilters)
  const complexResults = regionResults.state
  const loadMore = regionResults.loadMore
  const retryComplexResults = regionResults.retry
  useLayoutEffect(() => {
    if (complexResultsScrollRef.current) complexResultsScrollRef.current.scrollTop = 0
    setCardHighlightedComplexId(null)
    setMarkerHighlightedComplexId(null)
  }, [regionResults.key])
  const announcementFiltersKey = useMemo(
    () => searchFiltersSignature(announcementFilters),
    [announcementFilters],
  )

  useLayoutEffect(() => {
    if (announcementResultsScrollRef.current) {
      announcementResultsScrollRef.current.scrollTop = 0
    }
  }, [announcementFiltersKey])
  const showListPage = !streetView.active && !integratedSearchActive && listPanelMode !== 'collapsed'
    && (activeResultTab === 'recent' || activeResultTab === 'mypage' || (activeResultTab === 'announcements' ? announcementListRequested : boundaryRegionCode !== null))
  const prepareListEntry = useListMeasurement(showListPage && activeResultTab !== 'mypage', activeResultTab === 'complexes' ? 'region_complex' : activeResultTab === 'announcements' ? 'announcement' : 'recent', activeResultTab === 'complexes' ? regionResults.key : activeResultTab === 'announcements' ? announcementFiltersKey : 'recent')

  const announcementResults = useAnnouncementResults(
    repository,
    announcementListRequested && activeResultTab === 'announcements',
    announcementFilters,
    announcementFiltersKey,
  )
  const conditions = useConditions()
  // 접수마감 공고는 지원할 수 없으니 내 조건과 비교하지 않는다.
  const announcementClosed = announcementFilters.closed === true
  const conditionList = useConditionListResults(
    announcementClosed ? NO_ANNOUNCEMENTS : announcementResults.state.items, announcementFilters.regionCode, announcementFiltersKey)
  const conditionsCompared = conditions.mode === 'member' && conditions.hasProfile

  // 데스크톱에서 공고 상세 주소로 처음 들어오면 그 공고가 보이는 목록 탭(모집 중·접수마감)을 펼친다.
  // 탭은 상세 응답의 listPhase(백엔드가 목록과 같은 기준으로 판정)를 따르고, 응답 뒤에 한 번만 적용한다.
  const entryAnnouncementRef = useRef(initialDetail.kind === 'announcement' && listPanelMode !== 'collapsed'
    ? initialDetail.announcementId
    : null)
  const scrollToSelectedAnnouncementRef = useRef(false)
  const entryTabAppliedRef = useRef(false)
  useEffect(() => {
    const entryId = entryAnnouncementRef.current
    if (entryId === null) return
    if (detailLocation.kind !== 'announcement' || detailLocation.announcementId !== entryId) {
      entryAnnouncementRef.current = null
      return
    }
    if (announcementDetail.announcementId !== entryId || announcementDetail.status === 'loading') return
    const phase = announcementDetail.detail?.listPhase ?? 'NONE'
    // 그사이 사용자가 목록을 직접 열었거나 접었으면 건드리지 않는다.
    if (announcementDetail.status !== 'ready' || phase === 'NONE'
      || announcementListRequested || listPanelMode === 'collapsed') {
      entryAnnouncementRef.current = null
      return
    }
    const closed = phase === 'CLOSED'
    if (announcementClosed !== closed) {
      // 탭을 주소에 먼저 반영하고 다음 렌더에서 목록을 연다. 다른 탭을 먼저 불러오지 않게 한다.
      // 반영되지 않으면(다시 이 분기에 오면) 한 번만 시도하고 멈춘다.
      if (entryTabAppliedRef.current) {
        entryAnnouncementRef.current = null
        return
      }
      entryTabAppliedRef.current = true
      const nextSearch = setAnnouncementSearchFilters(new URLSearchParams(location.search),
        withAnnouncementPhase(announcementFilters, closed))
      navigate({ hash: location.hash, pathname: location.pathname, search: toSearchString(nextSearch) },
        { replace: true, state: location.state })
      return
    }
    entryAnnouncementRef.current = null
    setActiveResultTab('announcements')
    setAnnouncementListRequested(true)
    setListPanelMode('open')
    scrollToSelectedAnnouncementRef.current = true
  }, [announcementClosed, announcementDetail, announcementFilters, announcementListRequested, detailLocation,
    listPanelMode, location.hash, location.pathname, location.search, location.state, navigate])
  // 첫 페이지에 그 공고가 있으면 선택된 카드로 스크롤한다. 뒤 페이지는 이어 불러오지 않는다.
  useEffect(() => {
    if (!scrollToSelectedAnnouncementRef.current || announcementResults.state.status !== 'ready') return
    scrollToSelectedAnnouncementRef.current = false
    announcementResultsScrollRef.current?.querySelector('[aria-current="true"]')
      ?.scrollIntoView?.({ block: 'nearest' })
  }, [announcementResults.state.status, announcementResults.state.items])
  const [onlyMatched, setOnlyMatched] = useState(false)
  const filteringMatched = onlyMatched && conditionsCompared && !announcementClosed
  const toggleMatched = useCallback(() => {
    if (conditionsCompared) setOnlyMatched((current) => !current)
    else conditions.openNudge('list')
  }, [conditions, conditionsCompared])
  const updateAnnouncementViewCount = announcementResults.updateViewCount
  const loadMoreAnnouncements = announcementResults.loadMore

  useEffect(() => {
    if (!mobile || !showListPage || activeResultTab !== 'complexes'
      || complexResults.status !== 'ready' || !complexResults.hasNext || !complexResults.nextCursor
      || typeof IntersectionObserver === 'undefined') return
    const root = complexResultsScrollRef.current
    const end = complexListEndRef.current
    if (!root || !end) return
    let active = true
    const observer = new IntersectionObserver(entries => {
      if (active && entries.some(entry => entry.isIntersecting)) loadMore()
    }, { root, rootMargin: LIST_PREFETCH_ROOT_MARGIN })
    observer.observe(end)
    return () => { active = false; observer.disconnect() }
  }, [mobile, showListPage, activeResultTab, complexResults.status, complexResults.hasNext,
    complexResults.nextCursor, loadMore])

  useEffect(() => {
    if (
      !showListPage
      || activeResultTab !== 'announcements'
      || announcementResults.state.status !== 'ready'
      || !announcementResults.state.hasNext
      || !announcementResults.state.nextCursor
      || typeof IntersectionObserver === 'undefined'
    ) return
    const root = announcementResultsScrollRef.current
    const end = announcementListEndRef.current
    if (!root || !end) return

    let active = true
    const observer = new IntersectionObserver((entries) => {
      if (active && entries.some((entry) => entry.isIntersecting)) {
        loadMoreAnnouncements()
      }
    }, { root, rootMargin: LIST_PREFETCH_ROOT_MARGIN })
    observer.observe(end)
    return () => {
      active = false
      observer.disconnect()
    }
  }, [activeResultTab, loadMoreAnnouncements, announcementResults.state.hasNext,
    announcementResults.state.nextCursor, announcementResults.state.status, showListPage])

  useEffect(() => {
    setRecentComplexes((current) => enrichRecentComplexes(current, complexResults.items.map((item) => ({
      complexId: item.complexId,
      agencyCode: item.agency?.code ?? null,
      agencyName: item.agency?.name ?? null,
      rentalType: item.rentalType,
    }))))
  }, [complexResults.items])

  useLayoutEffect(() => {
    if (mobile && mapLocation.kind === 'valid') {
      explicitCameraBoundaryRef.current = boundaryRegionCode
      setMapCameraTarget({ ...mapLocation.center, zoom: mapLocation.zoom })
      setCameraRequestId(current => current + 1)
    }
  }, [mapLocation, mobile, boundaryRegionCode])

  useEffect(() => {
    if (mapLocation.kind === 'absent') {
      return
    }
    const nextSearch = clearMapLocationQuery(
      new URLSearchParams(location.search),
    )
    navigate({
      hash: location.hash,
      pathname: location.pathname,
      search: toSearchString(nextSearch),
    }, { replace: true, state: location.state })
  }, [
    location.hash,
    location.pathname,
    location.search,
    location.state,
    mapLocation,
    mobile,
    boundaryRegionCode,
    navigate,
  ])

  useEffect(() => {
    if (detailLocation.kind === 'none') {
      const previousListMode = mobileDetailListModeRef.current
      if (previousListMode !== null) {
        setListPanelMode((mode) => mode === 'collapsed' ? previousListMode : mode)
        mobileDetailListModeRef.current = null
      }
      const previousKind = previousDetailKindRef.current
      previousDetailKindRef.current = null
      setComplexDetail(INITIAL_COMPLEX_DETAIL)
      setAnnouncementDetail(INITIAL_ANNOUNCEMENT_DETAIL)
      const complexOpener = complexDetailOpenerRef.current
      const complexId = complexDetailOpenerIdRef.current
      const openerWasMarker = complexDetailOpenerWasMarkerRef.current
      const announcementOpener = announcementDetailOpenerRef.current
      const announcementId = announcementDetailOpenerIdRef.current
      const nextResultTab = activeResultTabRef.current
      setSelectedComplexId(null)
      setSelectedSearchComplex(null)
      setCardHighlightedComplexId(null)
      setMarkerHighlightedComplexId(null)
      pendingDetailReturnFocusRef.current = null
      pendingListFocusRef.current = previousKind === null
        ? null
        : {
            announcementId,
            announcementOpener,
            complexId,
            complexOpener,
            detailKind: previousKind,
            openerWasMarker,
        resultTab: nextResultTab,
          }
      clearDetailOpenerRefs({
        announcementDetailOpenerIdRef,
        announcementDetailOpenerRef,
        complexDetailOpenerIdRef,
        complexDetailOpenerRef,
        complexDetailOpenerWasMarkerRef,
      })
      return
    }

    if (detailLocation.kind === 'invalid') {
      previousDetailKindRef.current = null
      pendingDetailReturnFocusRef.current = null
      pendingListFocusRef.current = null
      setComplexDetail(INITIAL_COMPLEX_DETAIL)
      setAnnouncementDetail(INITIAL_ANNOUNCEMENT_DETAIL)
      clearDetailOpenerRefs({
        announcementDetailOpenerIdRef,
        announcementDetailOpenerRef,
        complexDetailOpenerIdRef,
        complexDetailOpenerRef,
        complexDetailOpenerWasMarkerRef,
      })
      const nextSearch = clearDetailQuery(
        new URLSearchParams(locationSearchRef.current),
      )
      navigate({
        hash: location.hash,
        pathname: location.pathname,
        search: toSearchString(nextSearch),
      }, { replace: true, state: locationStateRef.current })
      return
    }

    const controller = new AbortController()
    let active = true
    if (detailLocation.kind === 'complex') {
      const complexId = detailLocation.complexId
      previousDetailKindRef.current = 'complexes'
      setSelectedComplexId(complexId)
      setAnnouncementDetail(INITIAL_ANNOUNCEMENT_DETAIL)
      setComplexDetail({
        complexId,
        detail: null,
        errorMessage: null,
        status: 'loading',
      })
      repository
        .findComplexDetail(complexId, controller.signal)
        .then((detail) => {
          if (!active) {
            return
          }
          setRecentComplexes((current) => rememberComplex(current, {
            complexId,
            name: detail.name ?? MISSING_DATA_LABEL,
            address: detail.address?.roadAddress ?? null,
            agencyCode: detail.agency?.code ?? null,
            agencyName: detail.agency?.name ?? null,
            rentalType: detail.rentalType,
          }))
          setComplexDetail({
            complexId,
            detail,
            errorMessage: null,
            status: 'ready',
          })
        })
        .catch((error: unknown) => {
          if (!active || isAbortError(error)) {
            return
          }
          setComplexDetail({
            complexId,
            detail: null,
            errorMessage: detailErrorMessage(error),
            status: isNotFoundError(error) ? 'not-found' : 'error',
          })
        })
    }

    if (detailLocation.kind === 'announcement') {
      const announcementId = detailLocation.announcementId
      previousDetailKindRef.current = 'announcements'
      setComplexDetail(INITIAL_COMPLEX_DETAIL)
      setSelectedComplexId(null)
      setSelectedSearchComplex(null)
      setAnnouncementDetail({
        announcementId,
        detail: null,
        errorMessage: null,
        status: 'loading',
      })
      repository
        .findAnnouncementDetail(announcementId, controller.signal)
        .then((detail) => {
          if (!active) {
            return
          }
          updateAnnouncementViewCount(announcementId, detail.viewCount)
          setAnnouncementDetail({
            announcementId,
            detail,
            errorMessage: null,
            status: 'ready',
          })
        })
        .catch((error: unknown) => {
          if (!active || isAbortError(error)) {
            return
          }
          setAnnouncementDetail({
            announcementId,
            detail: null,
            errorMessage: detailErrorMessage(error),
            status: isNotFoundError(error) ? 'not-found' : 'error',
          })
        })
    }

    return () => {
      active = false
      controller.abort()
    }
  }, [
    detailLocation,
    detailRetryRevision,
    location.hash,
    location.pathname,
    navigate,
    repository,
    updateAnnouncementViewCount,
  ])

  useEffect(() => {
    const pending = pendingListFocusRef.current
    if (detailLocation.kind !== 'none'
      || pending === null
      || pending.resultTab !== activeResultTab) {
      return
    }
    const timeout = window.setTimeout(() => {
      restoreDetailListFocus({
        resultTab: pending.resultTab,
        announcementCards: announcementCardRefsRef.current,
        announcementId: pending.announcementId,
        announcementOpener: pending.announcementOpener,
        complexCards: complexCardRefsRef.current,
        complexId: pending.complexId,
        complexOpener: pending.complexOpener,
        kind: pending.detailKind,
        openerWasMarker: pending.openerWasMarker,
      })
      pendingListFocusRef.current = null
    }, 0)
    return () => window.clearTimeout(timeout)
  }, [activeResultTab, detailLocation])

  useEffect(() => {
    const previousStack = previousDetailReturnFocusStackRef.current
    previousDetailReturnFocusStackRef.current = detailReturnFocusStack
    if (previousStack.length <= detailReturnFocusStack.length) {
      pendingDetailReturnFocusRef.current = null
      return
    }
    const currentDetail = toDetailReturnFocusLocation(detailLocation)
    pendingDetailReturnFocusRef.current = currentDetail === null
      ? null
      : previousStack
        .slice(detailReturnFocusStack.length)
        .reverse()
        .find((entry) => sameDetailLocation(entry, currentDetail)) ?? null
  }, [detailLocation, detailReturnFocusStack])

  const openDetail = useCallback((kind: ResultTab, id: string, entryPoint: DetailEntryPoint, hover?: MarkerHoverAttribution) => {
    cancelCurrentLocation()
    closeStreetView('TARGET_CHANGED', false)
    if (isMobileViewport() || window.matchMedia?.('(max-width: 1023px)').matches) {
      mobileDetailListModeRef.current ??= listPanelMode
      setListPanelMode('collapsed')
    }
    const leavingMyPage = mypageReturn !== null && entryPoint !== 'detail'
    const originState = leavingMyPage
      ? clearMyPageReturnState(clearDetailHistoryState(location.state)) : location.state
    const currentSearch = new URLSearchParams(location.search)
    const activeElement = document.activeElement
    const opener = activeElement instanceof HTMLElement
      && activeElement !== document.body
      ? activeElement
      : null
    const currentDetail = toDetailReturnFocusLocation(detailLocation)
    const actionKey = opener?.dataset.detailReturnFocus ?? null
    const returnFocus = !leavingMyPage && currentDetail
      && currentDetail.kind !== detailKind(kind)
      && actionKey
      ? { ...currentDetail, actionKey }
      : null
    if (kind === 'complexes' && currentDetail === null) {
      complexDetailOpenerRef.current = opener
      complexDetailOpenerIdRef.current = id
      complexDetailOpenerWasMarkerRef.current = Boolean(
        opener?.classList.contains('housing-map-marker'),
      )
      setSelectedComplexId(id)
    }
    if (kind === 'announcements' && currentDetail === null) {
      announcementDetailOpenerRef.current = opener
      announcementDetailOpenerIdRef.current = id
    }
    const currentKind = detailResultTab(detailLocation)
    const replace = currentKind === kind
    const detailState = replace
      ? originState
      : withDetailHistoryState(originState, returnFocus)
    const internalState = withRecentComplexPreview(detailState,
      mobile && entryPoint === 'recent' && kind === 'complexes' ? { complexId: id, expanded: false }
        : entryPoint === 'detail' ? readRecentComplexPreview(location.state) : null)
    const nextSearch = kind === 'complexes'
      ? setComplexIdQuery(currentSearch, id)
      : setAnnouncementIdQuery(currentSearch, id)
    prepareProductDetail(kind === 'complexes' ? 'complex' : 'announcement', id, entryPoint, hover)
    navigate({
      hash: location.hash,
      pathname: location.pathname,
      search: toSearchString(nextSearch),
    }, {
      replace,
      state: internalState,
    })
  }, [
    detailLocation,
    location.hash,
    location.pathname,
    location.search,
    location.state,
    navigate,
    mypageReturn,
    prepareProductDetail,
    listPanelMode,
    mobile,
    closeStreetView,
    cancelCurrentLocation,
  ])


  const applyComplexFilters = useCallback((filters: ComplexSearchFilters) => {
    cancelCurrentLocation()
    const currentSearch = new URLSearchParams(location.search)
    const nextSearch = setComplexSearchFilters(currentSearch, filters)
    if (nextSearch.toString() === currentSearch.toString()) {
      return
    }
    navigate({
      hash: location.hash,
      pathname: location.pathname,
      search: toSearchString(nextSearch),
    }, { state: location.state })
  }, [
    cancelCurrentLocation,
    location.hash,
    location.pathname,
    location.search,
    location.state,
    navigate,
  ])

  const applyAnnouncementFilters = useCallback((
    filters: AnnouncementSearchFilters,
  ) => {
    const currentSearch = new URLSearchParams(location.search)
    const nextSearch = setAnnouncementSearchFilters(currentSearch, filters)
    if (nextSearch.toString() === currentSearch.toString()) {
      return
    }
    navigate({
      hash: location.hash,
      pathname: location.pathname,
      search: toSearchString(nextSearch),
    }, { state: location.state })
  }, [
    location.hash,
    location.pathname,
    location.search,
    location.state,
    navigate,
  ])

  const openComplexDetail = useCallback((complexId: string, entryPoint: DetailEntryPoint = 'list') => {
    pendingDetailCameraRef.current = {
      id: complexId,
      revision: viewportRevisionRef.current,
    }
    setDetailCameraRevision((current) => current + 1)
    openDetail('complexes', complexId, entryPoint)
  }, [openDetail])

  const openComplexMarker = useCallback((complexId: string, hover?: MarkerHoverAttribution) => {
    pendingDetailCameraRef.current = null
    captureProductEvent('map_marker_selected', { marker_type: 'complex', complex_id: complexId })
    openDetail('complexes', complexId, 'map', hover)
  }, [openDetail])

  const openAnnouncementDetail = useCallback((announcementId: string, entryPoint: DetailEntryPoint = 'list') => {
    pendingDetailCameraRef.current = null
    openDetail('announcements', announcementId, entryPoint)
  }, [openDetail])

  const closeDetail = useCallback(() => {
    trackDetailAction('detail_closed')
    closeStreetView('USER_CLOSED', false)
    pendingDetailCameraRef.current = null
    setSelectedComplexId(null)
    setSelectedSearchComplex(null)
    setCardHighlightedComplexId(null)
    setMarkerHighlightedComplexId(null)

    if (mypageReturn) {
      navigate(mypageReturn, { replace: true })
      return
    }

    const nextSearch = clearDetailQuery(
      new URLSearchParams(location.search),
    )
    navigate({
      hash: location.hash,
      pathname: location.pathname,
      search: toSearchString(nextSearch),
    }, { replace: true, state: withRecentComplexPreview(clearDetailHistoryState(location.state), null) })
  }, [
    location.hash,
    location.pathname,
    location.search,
    location.state,
    navigate,
    closeStreetView,
    trackDetailAction,
    mypageReturn,
  ])

  const onMyPageRoute = location.pathname.startsWith('/mypage')
  useEffect(() => {
    if (!onMyPageRoute) return
    setIntegratedSearchActive(false)
    setListPanelMode('open')
    setActiveResultTab('mypage')
  }, [onMyPageRoute])
  // 로고·뒤로가기처럼 페이지 밖에서 /mypage를 벗어나도 마이페이지 화면을 닫는다.
  useEffect(() => {
    if (onMyPageRoute || activeResultTab !== 'mypage') return
    setActiveResultTab('complexes')
    setListPanelMode('collapsed')
  }, [onMyPageRoute, activeResultTab])
  // 마이페이지에서 연 상세는 마지막 지도 위치 위에 열고, 닫기 버튼이 출발한 마이페이지 화면으로 돌아가게 한다.
  // 단지는 최근 본 단지와 같이 지도를 단지로 옮기고, 모바일에서는 요약 미리보기부터 보여준다.
  function openDetailFromMyPage(kind: ResultTab, id: string) {
    const mapPath = new URL(lastExplorerPath(), window.location.origin)
    const search = kind === 'complexes'
      ? setComplexIdQuery(clearDetailQuery(mapPath.searchParams), id)
      : setAnnouncementIdQuery(clearDetailQuery(mapPath.searchParams), id)
    const state = { mypageReturn: location.pathname + location.search }
    setListPanelMode('collapsed')
    if (kind === 'complexes') {
      pendingDetailCameraRef.current = { id, revision: viewportRevisionRef.current }
      setDetailCameraRevision((current) => current + 1)
    }
    navigate({ pathname: '/explore', search: toSearchString(search) }, {
      state: kind === 'complexes' && mobile ? withRecentComplexPreview(state, { complexId: id, expanded: false }) : state,
    })
  }

  // 마이페이지 패널에서 다른 패널로 바꾸면 /mypage 주소를 지도 주소로 돌린다.
  const previousResultTabRef = useRef(activeResultTab)
  useEffect(() => {
    const previous = previousResultTabRef.current
    previousResultTabRef.current = activeResultTab
    if (onMyPageRoute && previous === 'mypage' && activeResultTab !== 'mypage') navigate({ pathname: '/explore' }, { replace: true })
  }, [onMyPageRoute, activeResultTab, navigate])

  const selectResultTab = useCallback((tab: ResultList) => {
    closeStreetView('USER_CLOSED', false)
    mobileDetailListModeRef.current = null
    if (showingComplexSummary) closeDetail()
    setListPanelMode('open')
    if (integratedSearchActive) {
      pendingListTriggerFocusRef.current = tab
      setSearchRevision((revision) => revision + 1)
    }
    setIntegratedSearchActive(false)
    if (tab === 'announcements') setAnnouncementListRequested(true)
    setActiveResultTab(tab)
  }, [integratedSearchActive, closeStreetView, showingComplexSummary, closeDetail])

  const returnToDetail = useCallback(() => {
    trackDetailAction('detail_back_used')
    const previous = detailReturnFocusStack.at(-1)
    if (!previous) {
      return
    }
    closeStreetView('TARGET_CHANGED', false)
    pendingDetailCameraRef.current = null
    const query = new URLSearchParams(location.search)
    const nextSearch = previous.kind === 'complex'
      ? setComplexIdQuery(query, previous.id)
      : setAnnouncementIdQuery(query, previous.id)
    prepareProductDetail(previous.kind, previous.id, 'history')
    navigate({ pathname: location.pathname, hash: location.hash, search: toSearchString(nextSearch) }, {
      replace: true,
      state: popDetailHistoryState(location.state),
    })
  }, [detailReturnFocusStack, location, navigate, prepareProductDetail, closeStreetView, trackDetailAction])

  function expandComplexSummary() {
    if (!recentPreview || !showingComplexSummary) return
    navigate({ pathname: location.pathname, hash: location.hash, search: location.search }, {
      state: withRecentComplexPreview(location.state, { ...recentPreview, expanded: true }),
    })
  }

  function returnToComplexSummary() {
    if (!recentPreview) return
    trackDetailAction('detail_back_used')
    navigate({ pathname: location.pathname, hash: location.hash, search: location.search }, {
      replace: true,
      state: withRecentComplexPreview(location.state, { ...recentPreview, expanded: false }),
    })
  }

  useEffect(() => {
    if (!showingComplexSummary || detailLocation.kind !== 'complex') return
    let frame = 0
    const reposition = () => {
      window.cancelAnimationFrame(frame)
      const revision = viewportRevisionRef.current
      frame = window.requestAnimationFrame(() => {
        // Let the map's ResizeObserver update the SDK projection before applying the offset.
        frame = window.requestAnimationFrame(() => {
          if (!isMobileViewport() || revision !== viewportRevisionRef.current) return
          pendingDetailCameraRef.current = { id: detailLocation.complexId, revision }
          setDetailCameraRevision((current) => current + 1)
        })
      })
    }
    reposition()
    window.addEventListener('resize', reposition)
    return () => {
      window.cancelAnimationFrame(frame)
      window.removeEventListener('resize', reposition)
    }
  }, [detailLocation, showingComplexSummary])

  useLayoutEffect(() => {
    const pending = pendingDetailCameraRef.current
    if (!pending || pending.id !== complexDetail.complexId) {
      return
    }
    if (pending.revision !== viewportRevisionRef.current) {
      pendingDetailCameraRef.current = null
      return
    }
    const searchItem = selectedSearchComplex?.id === pending.id ? selectedSearchComplex : null
    const target = searchItem?.latitude != null && searchItem.longitude !== null
      ? { latitude: searchItem.latitude, longitude: searchItem.longitude }
      : toDetailMapTarget(complexDetail.detail)
    if (!target) {
      return
    }
    pendingDetailCameraRef.current = null
    setMapCameraTarget({
      ...target,
      zoom: Math.max(isMobileViewport() ? 12.2 : COMPLEX_FOCUS_ZOOM, viewportRef.current?.zoom ?? 0),
      screenOffset: detailScreenOffset(mapWorkspaceRef.current),
    })
    setCameraRequestId((current) => current + 1)
  }, [complexDetail, detailCameraRevision, selectedSearchComplex, showingComplexSummary])

  // 필터를 바꾸면 같은 화면의 마커를 다시 거르는 것이므로, 남는 마커는 그대로 두고 새 마커도 등장 효과 없이 바꾼다.
  const [animateMarkerEntry, setAnimateMarkerEntry] = useState(true)
  const mapRequestContextKey = `${mobile ? 'MOBILE' : 'DEFAULT'}|${complexFiltersKey}`
  const previousMapFiltersKeyRef = useRef(mapRequestContextKey)
  useLayoutEffect(() => {
    if (previousMapFiltersKeyRef.current === mapRequestContextKey) return
    previousMapFiltersKeyRef.current = mapRequestContextKey
    setAnimateMarkerEntry(false)
    if (viewportTimerRef.current !== null) {
      window.clearTimeout(viewportTimerRef.current)
      viewportTimerRef.current = null
    }
    if (viewport !== null && !(clusterTransitionRef.current && transitionWaitingForIdleRef.current)) {
      cancelServerMapRequest()
      viewportTimerRef.current = window.setTimeout(() => {
        viewportTimerRef.current = null
        requestServerMap(viewport, complexFilters)
      }, 100)
    }
  }, [mapRequestContextKey, complexFilters, viewport, requestServerMap, cancelServerMapRequest])

  const finishClusterTransition = useCallback(() => {
    clusterTransitionRef.current = false
    transitionWaitingForIdleRef.current = false
    setClusterTransitioning(false)
  }, [])

  useEffect(() => {
    if (!clusterTransitionRef.current
      || transitionWaitingForIdleRef.current) {
      return
    }
    if (serverMapState.status === 'ready'
      || serverMapState.status === 'error') {
      finishClusterTransition()
    }
  }, [finishClusterTransition, serverMapState])

  const selectAggregateMarker = useCallback((
    marker: NaverMapAggregateMarker,
  ) => {
    cancelCurrentLocation()
    if (clusterTransitionRef.current) {
      return
    }
    captureProductEvent('map_marker_selected', { marker_type: 'aggregate', stage: marker.groupKey.split(':')[0], result_count: marker.uniqueComplexCount })
    clusterTransitionRef.current = true
    transitionWaitingForIdleRef.current = true
    setClusterTransitioning(true)
    cancelServerMapRequest()
    const code = /^BASIC_REGION:(\d{5})$/.exec(marker.groupKey)?.[1]
    if (code && findRegionBoundaryMetadata(code)) {
      captureProductEvent('region_selected', { entry_point: 'aggregate', region_code: code, region_level: 'district' })
      prepareListEntry('aggregate')
      pendingBoundaryCameraRef.current = { code, zoom: marker.expansionZoom }
      handledBoundaryCodeRef.current = null
      boundarySelectionRef.current = { id: code, regionCode: code, latitude: marker.latitude, longitude: marker.longitude }
      setSelectedSearchRegion(null)
      setListPanelMode('auto')
      setActiveResultTab('complexes')
      const query = setRegionBoundaryCode(clearDetailQuery(new URLSearchParams(location.search)), code)
      navigate({ pathname: location.pathname, hash: location.hash, search: toSearchString(query) }, {
        replace: code === boundaryRegionCode,
        state: clearDetailHistoryState(location.state),
      })
      return
    }
    pendingDetailCameraRef.current = null
    setMapCameraTarget({
      latitude: marker.latitude,
      longitude: marker.longitude,
      zoom: marker.expansionZoom,
    })
    setCameraRequestId((current) => current + 1)
  }, [boundaryRegionCode, cancelServerMapRequest, location, navigate, prepareListEntry, cancelCurrentLocation])

  const interruptClusterTransition = useCallback(() => {
    if (!clusterTransitionRef.current) {
      return
    }
    transitionWaitingForIdleRef.current = true
    cancelServerMapRequest()
  }, [cancelServerMapRequest])

  const handleViewportChange = useCallback((nextViewport: ViewportSnapshot) => {
    const previous = viewportRef.current
    if (previous !== null
      && createBoundsSignature(previous.bounds) === createBoundsSignature(nextViewport.bounds)
      && previous.zoom === nextViewport.zoom
      && !transitionWaitingForIdleRef.current) {
      return
    }
    if (previous !== null) {
      setAnimateMarkerEntry(true)
    }
    if (viewportRef.current !== null) {
      viewportRevisionRef.current += 1
    }
    viewportRef.current = nextViewport
    if (clusterTransitionRef.current) {
      transitionWaitingForIdleRef.current = false
    }
    setViewport(nextViewport)
    if (viewportTimerRef.current !== null) {
      window.clearTimeout(viewportTimerRef.current)
    }
    cancelServerMapRequest()
    viewportTimerRef.current = window.setTimeout(() => {
      viewportTimerRef.current = null
      if (clusterTransitionRef.current) {
        transitionWaitingForIdleRef.current = false
      }
      const outcome = requestServerMap(nextViewport, complexFilters)
      if (outcome === 'applied') {
        setAnimateMarkerEntry(false)
      }
      if (clusterTransitionRef.current && (outcome === 'applied' || outcome === 'ignored')) {
        finishClusterTransition()
      }
      // 지도가 멈추면(idle) 기다리지 않고 바로 핀을 받는다. 이어서 또 움직이면 앞 요청은 위에서 취소된다.
    }, 0)
  }, [cancelServerMapRequest, complexFilters, finishClusterTransition, requestServerMap])

  const handleStarterPlaceSelect = useCallback((place: StarterPlace) => {
    cancelCurrentLocation()
    closeStreetView('USER_CLOSED', false)
    setListPanelMode('auto')
    pendingDetailCameraRef.current = null
    boundarySelectionRef.current = null
    setSelectedSearchRegion(null)
    setActiveResultTab('complexes')
    setMapCameraTarget({ ...place.center, zoom: place.zoom })
    setCameraRequestId((current) => current + 1)
    const query = setRegionBoundaryCode(clearDetailQuery(new URLSearchParams(location.search)), null)
    navigate({ pathname: location.pathname, hash: location.hash, search: toSearchString(query) }, {
      state: clearDetailHistoryState(location.state),
    })
  }, [location, navigate, closeStreetView, cancelCurrentLocation])

  const handleIntegratedSearchSelect = useCallback((item: SearchResultItem) => {
    cancelCurrentLocation()
    if (item.type === 'SUBWAY_STATION' || (item.type === 'REGION' && item.regionCode === null)) {
      if (item.latitude !== null && item.longitude !== null) {
        pendingDetailCameraRef.current = null
        boundarySelectionRef.current = null
        setSelectedSearchRegion(null)
        closeStreetView('USER_CLOSED', false)
        const query = setRegionBoundaryCode(clearDetailQuery(new URLSearchParams(location.search)), null)
        navigate({ pathname: location.pathname, hash: location.hash, search: toSearchString(query) }, {
          state: clearDetailHistoryState(location.state),
        })
        setMapCameraTarget({ latitude: item.latitude, longitude: item.longitude, zoom: 14 })
        setCameraRequestId((current) => current + 1)
      }
      return
    }
    if (item.type === 'REGION') {
      prepareListEntry('search')
      closeStreetView('USER_CLOSED', false)
      setListPanelMode('auto')
      setActiveResultTab('complexes')
      const code = item.regionCode ?? item.id
      pendingDetailCameraRef.current = null
      setSelectedComplexId(null)
      setSelectedSearchComplex(null)
      setCardHighlightedComplexId(null)
      setMarkerHighlightedComplexId(null)
      boundarySelectionRef.current = item
      setSelectedSearchRegion(item)
      if (code === boundaryRegionCode) {
        handledBoundaryCodeRef.current = null
      }
      const query = setRegionBoundaryCode(clearDetailQuery(new URLSearchParams(location.search)), code)
      navigate({ pathname: location.pathname, hash: location.hash, search: toSearchString(query) }, {
        replace: code === boundaryRegionCode,
        state: clearDetailHistoryState(location.state),
      })
      return
    }
    if (item.type === 'ANNOUNCEMENT') {
      if (item.latitude !== null && item.longitude !== null) {
        setMapCameraTarget({ latitude: item.latitude, longitude: item.longitude, zoom: 14 })
        setCameraRequestId((current) => current + 1)
      }
      openAnnouncementDetail(item.id, 'search')
      return
    }
    setSelectedSearchComplex(item)
    openComplexDetail(item.id, 'search')
  }, [boundaryRegionCode, location, navigate, openAnnouncementDetail, openComplexDetail, closeStreetView, prepareListEntry, cancelCurrentLocation])

  useEffect(() => {
    return () => {
      if (viewportTimerRef.current !== null) {
        window.clearTimeout(viewportTimerRef.current)
      }
    }
  }, [])

  const serverMapResult = serverMapState.applied?.result ?? null
  const aggregateMapResult = serverMapResult?.representation === 'AGGREGATE'
    ? serverMapResult
    : null
  const mapItems = serverMapResult?.representation === 'INDIVIDUAL'
    ? serverMapResult.nodes
    : EMPTY_MAP_ITEMS
  const aggregateMapActive = aggregateMapResult !== null
  const viewportDecision = viewport
    ? evaluateServerMapRequest(viewport)
    : null
  const requestBlocked = viewportDecision !== null && !viewportDecision.allowed
  const highlightedComplexIds = useMemo(() => new Set([
    cardHighlightedComplexId,
    markerHighlightedComplexId,
  ].filter((complexId): complexId is string => complexId !== null)), [
    cardHighlightedComplexId,
    markerHighlightedComplexId,
  ])
  const markers = useMemo(
    () => requestBlocked
      ? []
      : toNaverMapMarkers(
          mapItems,
          selectedComplexId,
          highlightedComplexIds,
          complexDetail.detail,
          selectedSearchComplex,
        ),
    [
      complexDetail.detail,
      highlightedComplexIds,
      mapItems,
      requestBlocked,
      selectedComplexId,
      selectedSearchComplex,
    ],
  )
  const baseResultCount = resultCountLabel(
    activeResultTab,
    complexResults,
    announcementResults.state,
    recentComplexes.length,

  )
  const comparingList = conditionsCompared && (conditionList.status === 'loading' || conditionList.rechecking)
  const resultCount = filteringMatched && activeResultTab === 'announcements'
    ? conditionList.status === 'error'
      ? { accessibleLabel: '신청자격 조회 실패', visibleLabel: '신청자격 조회 실패' }
      : comparingList
      ? { accessibleLabel: '지원 가능 공고 확인 중', visibleLabel: '지원 가능 확인 중' }
      : { accessibleLabel: `불러온 공고 중 지원 가능 ${conditionList.matchedIds.size}건`, visibleLabel: `불러온 공고 중 지원 가능 ${conditionList.matchedIds.size}건` }
    : baseResultCount
  const complexFilterResultCountLabel = mapFilterResultCountLabel({
    aggregateMapActive,
    requestBlocked,
    serverMapResult,
  })
  const naverMapProps: NaverMapProps = aggregateMapResult !== null
    ? {
        markerHoverAnalytics,
        aggregateMarkers: aggregateMapResult.nodes,
        animateMarkerEntry,
        cameraRequestId,
        cameraTarget: mapCameraTarget,
        dataBusy: serverMapState.status === 'loading',
        onAggregateMarkerSelect: selectAggregateMarker,
        onTransitionInterrupt: interruptClusterTransition,
        onUserInteraction: cancelCurrentLocation,
        onViewportChange: handleViewportChange,
        representation: 'AGGREGATE',
        transitioning: clusterTransitioning,
      }
    : {
        markerHoverAnalytics,
        animateMarkerEntry,
        cameraRequestId,
        cameraTarget: mapCameraTarget,
        dataBusy: serverMapState.status === 'loading',
        markers,
        onMarkerHighlight: setMarkerHighlightedComplexId,
        onMarkerSelect: openComplexMarker,
        onTransitionInterrupt: interruptClusterTransition,
        onUserInteraction: cancelCurrentLocation,
        onViewportChange: handleViewportChange,
        representation: 'INDIVIDUAL',
        transitioning: clusterTransitioning,
      }
  // 상세 영역은 로딩 문구를 띄우기 전까지 직전 화면을 유지한다. 단지↔공고 전환도 한 화면으로 다룬다.
  const detailState = useMemo(
    () => ({ complexDetail, announcementDetail }),
    [announcementDetail, complexDetail],
  )
  const detailView = useDelayedLoadingView(
    detailState,
    complexDetail.status === 'loading' || announcementDetail.status === 'loading',
    complexDetail.status !== 'closed' || announcementDetail.status !== 'closed',
  )
  const hasDetail = detailView.complexDetail.status !== 'closed'
    || detailView.announcementDetail.status !== 'closed'

  useEffect(() => {
    const pending = pendingDetailReturnFocusRef.current
    if (!pending || !isReadyDetailReturnTarget({
      announcementDetail: detailView.announcementDetail,
      complexDetail: detailView.complexDetail,
      location: detailLocation,
      pending,
    })) {
      return
    }
    const timeout = window.setTimeout(() => {
      const target = findDetailReturnFocusTarget(pending.actionKey)
      if (!isAvailableFocusTarget(target)) {
        return
      }
      target.focus({ preventScroll: true })
      pendingDetailReturnFocusRef.current = null
    }, 0)
    return () => window.clearTimeout(timeout)
  }, [detailView, detailLocation])

  const selectedRegionName = findRegionBoundaryName(boundaryRegionCode ?? '') ?? selectedBoundarySearchItem?.title ?? '선택한 지역'
  const mobileRegionTitle = <span className="housing-results__region-title">
    <span title={selectedRegionName}>{selectedRegionName.split(' ').at(-1)}</span>
    <span>{complexResults.totalCount === null ? ' · 단지 목록' : ` · 단지 ${complexResults.totalCount.toLocaleString('ko-KR')}개`}</span>
  </span>
  const regionControl = (presentation: 'desktop' | 'mobile-header' | 'mobile-collapsed') => boundaryRegionCode !== null && (
              <RegionBoundaryControl presentation={presentation}
                listExpanded={showListPage && activeResultTab === 'complexes'}
                onOpenList={() => { prepareListEntry('region_label'); selectResultTab('complexes') }}
                name={findRegionBoundaryName(boundaryRegionCode) ?? selectedBoundarySearchItem?.title ?? `지역 ${boundaryRegionCode}`}
                status={boundaryState.status}
                supported={boundaryMetadata !== null}
                canRecenter={boundaryMetadata !== null || (selectedBoundarySearchItem?.latitude != null && selectedBoundarySearchItem?.longitude != null)}
                onRecenter={() => { captureProductEvent('region_boundary_action', { operation: 'recenter' }); focusBoundary(boundaryRegionCode) }}
                onClear={() => { captureProductEvent('region_boundary_action', { operation: 'clear' }); changeBoundarySelection(null) }}
                onRetry={() => { captureProductEvent('exploration_retry_clicked', { surface: 'region_boundary' }); boundaryState.retry() }}
              />
  )
  const selectedAnnouncementId = detailLocation.kind === 'announcement'
    ? detailLocation.announcementId
    : null
  const resultSummary = (
    <>
      {activeResultTab !== 'announcements' && <span>조회 결과</span>}
      <span
        className="housing-results__count"
        aria-label={resultCount.accessibleLabel}
      >
        {resultCount.visibleLabel}
      </span>
    </>
  )
  const listHeader = (
    <div className="housing-results__list-header">
      {resultSummary}

    </div>
  )

  const showResultPage = !streetView.active && (integratedSearchActive || showListPage)

  function collapseResults() {
    mobileDetailListModeRef.current = null
    pendingListTriggerFocusRef.current = activeResultTab
    setListPanelMode('collapsed')
    if (onMyPageRoute) navigate({ pathname: '/explore' }, { replace: true })
  }

  const complexDetailLayer = <ComplexDetailLayer
    returnToMyPage={mypageReturn !== null}
    mobile={mobile}
    streetView={streetViewSupported && !mobile ? streetView : undefined}
    state={detailView.complexDetail}
    onClose={closeDetail}
    backTarget={detailReturnFocusStack.at(-1)}
    onBack={returnToDetail}
    onBackToSummary={mobile && recentPreview?.expanded && recentPreview.complexId === complexDetail.complexId
      && detailReturnFocusStack.length === 0 ? returnToComplexSummary : undefined}
    onOpenAnnouncement={(id) => openAnnouncementDetail(id, 'detail')}
    onRetry={() => { captureProductEvent('exploration_retry_clicked', { surface: 'detail' }); setDetailRetryRevision((current) => current + 1) }}
  />

  return (
    <div className={`housing-explorer${hasDetail ? ' has-detail' : ''}${showResultPage ? ' has-results-page' : ''}${integratedSearchActive ? ' is-searching' : ''}${streetView.active ? ' has-street-view' : ''}`}
      onPointerDownCapture={(event) => { event.currentTarget.dataset.focusInput = 'pointer' }}
      onKeyDownCapture={(event) => {
        if (!event.altKey && !event.ctrlKey && !event.metaKey && !['Shift', 'Control', 'Alt', 'Meta'].includes(event.key)) {
          event.currentTarget.dataset.focusInput = 'keyboard'
        }
      }}
      onKeyDown={(event) => {
        if (event.key !== 'Escape' || event.defaultPrevented || !streetView.active) return
        const dialog = event.target instanceof HTMLElement ? event.target.closest('dialog') : null
        if (dialog && !dialog.classList.contains('housing-detail-layer')) return
        event.preventDefault()
        event.stopPropagation()
        closeStreetView('USER_CLOSED', true, 'escape')
      }}>
      {welcomeVisible && (
        <FirstVisitWelcome onExploreReady={markWelcomeReady} onPlaceSelect={handleStarterPlaceSelect} onRegionSelect={handleIntegratedSearchSelect} repository={searchRepository} />
      )}
      <nav className="housing-navigation" aria-label="주요 메뉴">
        <div className="housing-results__tabs">
          <button id="announcement-list-trigger" type="button"
            aria-controls="announcement-results-panel"
            aria-expanded={showListPage && activeResultTab === 'announcements'}
            className={showListPage && activeResultTab === 'announcements' ? 'is-active' : undefined}
            onClick={() => {
              if (showListPage && activeResultTab === 'announcements') collapseResults()
              else { prepareListEntry('navigation'); selectResultTab('announcements') }
            }}>
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" aria-hidden="true"><path d="M5 2h10l4 4v16H5ZM14 2v6h5M8 12h8M8 16h8" /></svg>
            <span aria-hidden="true">공고</span><span className="visually-hidden">공고 목록</span>
          </button>
          <button id="recent-list-trigger" type="button" aria-label="최근 본 단지" aria-controls="recent-results-panel"
            aria-expanded={showListPage && activeResultTab === 'recent'}
            className={showListPage && activeResultTab === 'recent' ? 'is-active' : undefined}
            onClick={() => {
              if (showListPage && activeResultTab === 'recent') collapseResults()
              else { prepareListEntry('navigation'); selectResultTab('recent') }
            }}>
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" aria-hidden="true">
              <circle cx="12" cy="12" r="9" /><path d="M12 6v6l4 2" />
            </svg>
            <span className="housing-navigation__multiline-label">최근 본<span className="housing-navigation__label-break" /> 단지</span>
          </button>
        </div>
      </nav>
      {onMyPageRoute && showListPage && activeResultTab === 'mypage' && <MyPageView
        onOpenComplex={(id) => openDetailFromMyPage('complexes', id)}
        onOpenAnnouncement={(id) => openDetailFromMyPage('announcements', id)}
        onBrowseAnnouncements={() => selectResultTab('announcements')}
        onClose={() => { setListPanelMode('collapsed'); navigate(lastExplorerPath()) }} />}
      <div className="housing-browse-panel">
        <div className="housing-search-overlay" ref={searchOverlayRef}>
          <IntegratedSearch
            key={searchRevision}
            onActiveChange={handleSearchActiveChange}
            onSelect={handleIntegratedSearchSelect}
            repository={searchRepository}
            selectionControl={!mobile && regionControl('desktop')}
          />
        </div>
        <HousingResultsPanel visible={showListPage && activeResultTab !== 'mypage'} onCollapse={collapseResults}
          initialMobileHeightPercent={activeResultTab === 'complexes' && complexResults.status !== 'error' ? 25 : 50}
          headerActions={mobile && activeResultTab === 'complexes' ? regionControl('mobile-header') : undefined}
          title={mobile && activeResultTab === 'complexes' ? mobileRegionTitle : activeResultTab === 'recent' ? '최근 본 단지' : activeResultTab === 'complexes' ? '단지 목록' : '공고 목록'}>
          <div className="housing-results__browse">

            <div
              className="housing-results__panel"
              id="complex-results-panel"
              role="region"
              aria-label="단지 목록"
              hidden={activeResultTab !== 'complexes'}
            >
              {!mobile && activeResultTab === 'complexes' && boundaryRegionCode !== null && <>
                <p className="housing-results__region-notice">
                  <strong>{findRegionBoundaryName(boundaryRegionCode ?? '') ?? selectedBoundarySearchItem?.title ?? '검색한 지역'}</strong>
                  내 단지만 표시합니다. 지도에는 현재 화면에 보이는 단지도 함께 표시됩니다.
                </p>
                {listHeader}
              </>}
              <div
                ref={complexResultsScrollRef}
                className="housing-results__scroll"
                aria-busy={complexResults.status === 'loading' || complexResults.status === 'loading-more'}
              >
                {boundaryRegionCode === null && (
                  <div className="housing-results__empty-region">
                    <strong>어느 지역의 단지를 찾으세요?</strong>
                    <p>지역을 검색하면 해당 지역의 단지를 볼 수 있어요.</p>
                    <button type="button" onClick={() => searchOverlayRef.current?.querySelector<HTMLInputElement>('input[type="search"]')?.focus()}>지역 검색하기</button>
                  </div>
                )}
                {boundaryRegionCode !== null && (!mobile || complexResults.items.length === 0) && <ComplexRequestFeedback state={complexResults} onRetry={() => { captureProductEvent('exploration_retry_clicked', { surface: 'region_complex_list' }); retryComplexResults() }} />}
                {boundaryRegionCode !== null && <ComplexResultContent
                  state={complexResults}
                  selectedComplexId={selectedComplexId}
                  highlightedComplexIds={highlightedComplexIds}
                  onSelect={openComplexDetail}
                  onOpenAnnouncement={openAnnouncementDetail}
                  onHover={setCardHighlightedComplexId}
                  onCardRef={(complexId, node) => {
                    setComplexCardRef(complexCardRefsRef.current, complexId, node)
                  }}
                />}
                {mobile && complexResults.items.length > 0 && <>
                  {complexResults.status === 'error'
                    ? <ComplexRequestFeedback state={complexResults} onRetry={() => { captureProductEvent('exploration_retry_clicked', { surface: 'region_complex_list' }); retryComplexResults() }} />
                    : <div ref={complexListEndRef} className="housing-results__list-end" role="status" aria-atomic="true">
                      {complexResults.status === 'loading-more' ? '다음 단지를 불러오고 있어요.'
                        : !complexResults.hasNext ? '모든 단지를 확인했어요.' : null}
                    </div>}
                </>}
              </div>

              {!mobile && complexResults.hasNext
                && (complexResults.status === 'ready'
                  || complexResults.status === 'loading-more') && (
                <button
                  className="housing-results__more"
                  type="button"
                  onClick={() => loadMore()}
                  disabled={complexResults.status === 'loading-more'}
                >
                  <span>{complexResults.status === 'loading-more'
                    ? '불러오는 중'
                    : '단지 더 보기'}</span>
                  <span className="housing-results__progress"
                    aria-label={`현재 표시 ${complexResults.items.length}곳, 전체 ${complexResults.totalCount ?? '집계 중'}${complexResults.totalCount === null ? '' : '곳'}`}>
                    ({complexResults.items.length.toLocaleString('ko-KR')} | {complexResults.totalCount?.toLocaleString('ko-KR') ?? '—'})
                  </span>
                  <svg aria-hidden="true" viewBox="0 0 12 12" fill="none" stroke="currentColor" strokeWidth="1.5">
                    <path d="m3 4.5 3 3 3-3" />
                  </svg>
                </button>
              )}
            </div>

            <div className="housing-results__panel" id="recent-results-panel" role="region"
              aria-label="최근 본 단지" hidden={activeResultTab !== 'recent'}>
              <div className="housing-results__scroll">
                {recentComplexes.length > 0 && (
                  <section className="housing-recent">
                    <ul id="recent-complexes">
                      {recentComplexes.map((recent) => {
                        const listed = complexResults.items.find((item) => item.complexId === recent.complexId)
                        const agencyCode = (recent.agencyCode ?? listed?.agency?.code)?.trim().toUpperCase() || null
                        const agency = agencyCode ?? recent.agencyName ?? listed?.agency?.name ?? MISSING_DATA_LABEL
                        const rental = rentalTypeLabel(recent.rentalType ?? listed?.rentalType ?? null) ?? MISSING_DATA_LABEL
                        return (
                          <li key={recent.complexId}>
                            <button type="button" aria-current={selectedComplexId === recent.complexId ? 'true' : undefined}
                              onClick={() => openComplexDetail(recent.complexId, 'recent')}>
                              <strong className="housing-recent__name">{recent.name}</strong>
                              <span className="housing-recent__meta" aria-label={`공급기관 ${agency}, 임대유형 ${rental}`}>
                                <strong data-agency={agencyCode}>{agency}</strong>
                                {!(agency === MISSING_DATA_LABEL && rental === MISSING_DATA_LABEL) && <>
                                  <i aria-hidden="true">·</i>
                                  <span>{rental}</span>
                                </>}
                              </span>
                              {recent.address && <span className="housing-recent__address">{recent.address}</span>}
                            </button>
                          </li>
                        )
                      })}
                    </ul>
                  </section>
                )}
                {recentComplexes.length === 0 && (
                  <div className="housing-results__empty-region">
                    <strong>최근 본 단지가 없어요.</strong>
                    <p>단지 상세를 확인하면 최근 본 순서로 최대 20개까지 표시돼요.</p>
                  </div>
                )}
              </div>
            </div>

            <div
              className="housing-results__panel"
              id="announcement-results-panel"
              role="region"
              aria-label="공고 목록"
              hidden={activeResultTab !== 'announcements'}
            >
              <div className="housing-results__body">
                <AnnouncementPhaseTabs
                  closed={announcementClosed}
                  panelId={ANNOUNCEMENT_LIST_PANEL_ID}
                  onChange={(closed) => applyAnnouncementFilters(withAnnouncementPhase(announcementFilters, closed))}
                />
                {!announcementClosed && <ConditionListBanner items={announcementResults.state.items} results={conditionList.results} loading={comparingList} error={conditionList.status === 'error'} onRetry={conditionList.retry}
                  filtering={filteringMatched} onToggleFilter={toggleMatched} />}
                <AnnouncementFilterPanel
                  filters={announcementFilters}
                  onApply={applyAnnouncementFilters}
                  regionRepository={regionRepository}
                  resultSummary={activeResultTab === 'announcements' ? resultSummary : null}
                  eligibilityFilter={conditions.mode === 'disabled' || announcementClosed ? undefined : { checked: filteringMatched, onToggle: toggleMatched }}
                />
                <div
                  ref={announcementResultsScrollRef}
                  id={ANNOUNCEMENT_LIST_PANEL_ID}
                  role="tabpanel"
                  aria-labelledby={`${ANNOUNCEMENT_LIST_PANEL_ID}-tab-${announcementClosed ? 'closed' : 'open'}`}
                  className="housing-results__scroll"
                  aria-busy={announcementResults.state.status === 'loading'
                    || announcementResults.state.status === 'loading-more'}
                >
                  <AnnouncementResultContent
                    state={announcementResults.state}
                    closed={announcementClosed}
                    conditionResults={conditionsCompared ? conditionList.results : null}
                    matchedIds={filteringMatched ? conditionList.matchedIds : null}
                    comparing={filteringMatched && comparingList}
                    comparisonError={filteringMatched && conditionList.status === 'error'}
                    onComparisonRetry={conditionList.retry}
                    selectedAnnouncementId={selectedAnnouncementId}
                    onSelect={openAnnouncementDetail}
                    onCardRef={(announcementId, node) => {
                      setAnnouncementCardRef(
                        announcementCardRefsRef.current,
                        announcementId,
                        node,
                      )
                    }}
                    onRetry={() => { captureProductEvent('exploration_retry_clicked', { surface: 'announcement_list' }); announcementResults.retry() }}
                  />
                  {filteringMatched && announcementResults.state.hasNext && <Button size="sm" variant="secondary" onClick={loadMoreAnnouncements}
                    disabled={announcementResults.state.status === 'loading-more'}>다음 공고도 불러와 확인하기</Button>}
                  {announcementResults.state.items.length > 0 && announcementResults.state.status !== 'error' && (
                    <div ref={announcementListEndRef} className="housing-results__list-end" role="status" aria-atomic="true">
                      {announcementResults.state.status === 'loading-more'
                        ? '다음 공고를 불러오고 있어요.'
                        : !announcementResults.state.hasNext ? '모든 공고를 확인했어요.' : null}
                    </div>
                  )}
                </div>
              </div>
            </div>
          </div>
        </HousingResultsPanel>
      </div>

      {mobile && !showListPage && !hasDetail && !integratedSearchActive && !streetView.active && regionControl('mobile-collapsed')}

      <main ref={mapWorkspaceRef} className="housing-map-workspace">
        {!hasDetail && !showResultPage && !integratedSearchActive && !streetView.active && <MobileInstallCard floating />}
        <div className="housing-map-filter" hidden={streetView.active} inert={streetView.active}>
          <ComplexFilterToolbar
            filters={complexFilters}
            onApply={applyComplexFilters}
            regionRepository={regionRepository}
            resultCountLabel={complexFilterResultCountLabel}
          />
        </div>
        <div className="housing-map-base" inert={streetView.active} aria-hidden={streetView.active || undefined}>
          <NaverMap {...naverMapProps} currentLocation={currentPosition} regionBoundary={boundaryState.boundary} />
          <CurrentLocationControl state={currentLocationState} onLocate={requestCurrentLocation} />
          <div className="housing-map-feedback" hidden={streetView.active}><HousingMapRequestFeedback errorMessage={serverMapState.errorMessage}
            onRetry={() => { captureProductEvent('exploration_retry_clicked', { surface: 'map_results' }); return retryServerMap() }} status={serverMapState.status} /></div>
          {boundaryState.boundary !== null && !streetView.active && (
            <a className="housing-map-credits" href="/map-data-credits.html" target="_blank" rel="noreferrer">저작권</a>
          )}
        </div>
        {showingRecentComplex ? <HousingComplexSummarySheet
          key={recentPreview.complexId}
          returnToMyPage={mypageReturn !== null}
          expanded={recentPreview.expanded}
          onBackToSummary={returnToComplexSummary}
          recent={recentComplexes.find((recent) => recent.complexId === recentPreview?.complexId)}
          detail={complexDetail.detail}
          status={complexDetail.status}
          onExpand={expandComplexSummary}
          onClose={closeDetail}
          onRetry={() => { captureProductEvent('exploration_retry_clicked', { surface: 'detail' }); setDetailRetryRevision((current) => current + 1) }}
        >{complexDetailLayer}</HousingComplexSummarySheet> : complexDetailLayer}
        <AnnouncementDetailLayer
          returnToMyPage={mypageReturn !== null}
          mobile={mobile}
          state={detailView.announcementDetail}
          onClose={closeDetail}
          backTarget={detailReturnFocusStack.at(-1)}
          onBack={returnToDetail}
          onOpenComplex={(id) => openComplexDetail(id, 'detail')}
          onRetry={() => { captureProductEvent('exploration_retry_clicked', { surface: 'detail' }); setDetailRetryRevision((current) => current + 1) }}
        />
        {streetView.active && <div className="housing-street-view-layer">
          <StreetViewPanel controller={streetView} />
        </div>}
      </main>
    </div>
  )
}

interface DetailBackProps {
  readonly backTarget?: DetailReturnFocus
  readonly onBack: () => void
}

function DetailBackButton({ backTarget, onBack }: DetailBackProps) {
  if (!backTarget) {
    return null
  }
  return (
    <button type="button" className="housing-detail-back" onClick={onBack}
      aria-label={`← ${backTarget.kind === 'announcement' ? '공고' : '단지'}로 돌아가기`}>
      <span aria-hidden="true">←</span>
    </button>
  )
}

function ComplexDetailLayer({ returnToMyPage, state, onClose, onOpenAnnouncement, onRetry, backTarget, onBack, streetView, mobile, onBackToSummary }: {
  state: ComplexDetailState
  returnToMyPage: boolean
  mobile: boolean
  streetView?: StreetViewController
  onClose: () => void
  onOpenAnnouncement: (announcementId: string) => void
  onRetry: () => void
  onBackToSummary?: () => void
} & DetailBackProps) {
  if (state.status === 'closed') {
    return null
  }
  const backButton = onBackToSummary
    ? <button type="button" className="housing-detail-back" onClick={onBackToSummary} aria-label="단지 요약으로 돌아가기">
        <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true"><path d="m14 5-7 7 7 7" /></svg>
      </button>
    : <DetailBackButton backTarget={backTarget} onBack={onBack} />
  return (
    <HousingDetailOverlay label="단지 상세" mobile={mobile} onClose={onClose}>
      {state.status === 'ready' && state.detail
        ? <HousingComplexDetailPanel
            returnToMyPage={returnToMyPage}
            key={state.detail.complexId}
            mobile={mobile}
            streetView={streetView}
            onEscape={streetView?.active ? () => streetView.close('USER_CLOSED', true, 'escape') : undefined}
            backButton={backButton}
            detail={toHousingComplexDetailData(state.detail)}
            onClose={onClose} onOpenAnnouncement={onOpenAnnouncement} />
        : <HousingDetailStatePanel returnToMyPage={returnToMyPage} kind="complex" id={state.complexId} backButton={backButton}
            status={state.status} errorMessage={state.errorMessage}
            onClose={onClose} onRetry={onRetry} />}
    </HousingDetailOverlay>
  )
}

function AnnouncementDetailLayer({ returnToMyPage, state, onClose, onOpenComplex, onRetry, backTarget, onBack, mobile }: {
  state: AnnouncementDetailState
  returnToMyPage: boolean
  mobile: boolean
  onClose: () => void
  onOpenComplex: (complexId: string) => void
  onRetry: () => void
} & DetailBackProps) {
  if (state.status === 'closed') {
    return null
  }
  return (
    <HousingDetailOverlay label="공고 상세" mobile={mobile} onClose={onClose}>
      {state.status === 'ready' && state.detail
        ? <HousingAnnouncementDetailPanel
            returnToMyPage={returnToMyPage}
            key={state.detail.announcementId}
            backButton={<DetailBackButton backTarget={backTarget} onBack={onBack} />}
            detail={toHousingAnnouncementDetailData(state.detail)}
            onClose={onClose} onOpenComplex={onOpenComplex} />
        : <HousingDetailStatePanel returnToMyPage={returnToMyPage} kind="announcement" id={state.announcementId} backButton={<DetailBackButton backTarget={backTarget} onBack={onBack} />}
            status={state.status} errorMessage={state.errorMessage} onClose={onClose} onRetry={onRetry} />}
    </HousingDetailOverlay>
  )
}

function AnnouncementResultContent({
  state,
  closed,
  conditionResults,
  matchedIds,
  comparing,
  comparisonError,
  onComparisonRetry,
  selectedAnnouncementId,
  onSelect,
  onCardRef,
  onRetry,
}: {
  state: AnnouncementResultsState
  /** 접수마감 탭 */
  closed: boolean
  conditionResults: ReadonlyMap<string, ListConditionResult> | null
  /** 지원 가능 공고만 볼 때 남길 공고 */
  matchedIds: ReadonlySet<string> | null
  /** 지원 가능 공고만 보는 중 새 목록을 비교하는 중 */
  comparing: boolean
  comparisonError: boolean
  onComparisonRetry: () => void
  selectedAnnouncementId: string | null
  onSelect: (announcementId: string) => void
  onCardRef: (announcementId: string, node: HTMLElement | null) => void
  onRetry: () => void
}) {
  if (state.status === 'idle') {
    return (
      <div className="housing-results__state" role="status">
        <strong>공고 목록을 준비하고 있어요.</strong>
      </div>
    )
  }

  if (state.status === 'loading' && state.items.length === 0) {
    return (
      <div className="housing-results__state" role="status">
        <strong>공고를 불러오고 있어요.</strong>
        <span>현재 제공되는 최신 공고를 확인하고 있어요.</span>
      </div>
    )
  }

  if (state.status === 'error' && state.items.length === 0) {
    return (
      <RequestError title="공고 목록을 불러오지 못했어요." onRetry={onRetry} retryLabel="다시 시도" />
    )
  }

  if (state.status === 'ready' && state.items.length === 0) {
    return closed ? (
      <div className="housing-results__state" role="status">
        <strong>일정이 남은 마감 공고가 없어요.</strong>
        <span>마지막 일정 후 7일이 지난 공고는 검색에서 찾을 수 있어요.</span>
      </div>
    ) : (
      <div className="housing-results__state" role="status">
        <strong>현재 확인되는 공고가 없어요.</strong>
        <span>새 공고가 등록되면 이 목록에서 확인할 수 있어요.</span>
      </div>
    )
  }

  if (comparisonError) return <RequestError title="신청자격을 불러오지 못했어요" onRetry={onComparisonRetry} />

  if (comparing) {
    return (
      <div className="housing-results__state" role="status">
        <strong>내 조건과 비교하고 있어요.</strong>
        <span>지원 가능 공고를 찾고 있어요.</span>
      </div>
    )
  }
  const items = matchedIds ? state.items.filter((announcement) => matchedIds.has(announcement.announcementId)) : state.items
  if (matchedIds && items.length === 0 && state.status !== 'loading-more') return <NoMatchedAnnouncements />

  return (
    <>
      <ul className="housing-results__list">
        {items.map((announcement) => (
          <li key={announcement.announcementId}>
            <HousingAnnouncementCard
              announcement={toHousingAnnouncementCardData(announcement)}
              conditionLine={conditionLineOf(conditionResults?.get(announcement.announcementId))}
              selected={selectedAnnouncementId === announcement.announcementId}
              cardRef={(node) => onCardRef(announcement.announcementId, node)}
              onSelect={onSelect}
            />
          </li>
        ))}
      </ul>
      {state.status === 'error' && (
        <RequestError title="공고를 더 불러오지 못했어요." onRetry={onRetry} />
      )}
    </>
  )
}

const ANNOUNCEMENT_LIST_PANEL_ID = 'announcement-list'
const NO_ANNOUNCEMENTS: readonly AnnouncementListItem[] = []

function withAnnouncementPhase(
  filters: AnnouncementSearchFilters,
  closed: boolean,
): AnnouncementSearchFilters {
  if (closed) return { ...filters, closed: true }
  const { closed: _closed, ...open } = filters
  return open
}

function conditionLineOf(result: ListConditionResult | undefined) {
  if (!result) return null
  const text = listResultText(result)
  if (!text) return null
  return { status: result.best?.status ?? 'NOT_EVALUATED' as const, text }
}

function NoMatchedAnnouncements() {
  return <div className="housing-results__state" role="status">
    <strong>불러온 공고에는 선택 지역의 지원 가능한 모집 선택지가 없어요</strong>
    <span>현재 불러온 목록에만 적용한 결과예요. 필터를 해제해 다른 공고도 확인해 주세요.</span>
  </div>
}

function resultCountLabel(
  activeTab: ResultList,
  complexes: ComplexResultsState,
  announcements: AnnouncementResultsState,
  recentCount: number,
) {
  if (activeTab === 'recent') {
    return { accessibleLabel: `최근 본 단지 ${recentCount}곳`, visibleLabel: `${recentCount}곳` }
  }
  if (
    activeTab === 'announcements'
    && (announcements.status === 'idle' || announcements.status === 'loading')
  ) {
    return {
      accessibleLabel: '공고 목록 불러오는 중',
      visibleLabel: '불러오는 중',
    }
  }
  if (
    activeTab === 'announcements'
    && announcements.status === 'error'
    && announcements.items.length === 0
  ) {
    return {
      accessibleLabel: '공고 목록 불러오기 실패',
      visibleLabel: '불러오기 실패',
    }
  }
  if (activeTab === 'announcements') {
    if (announcements.totalCount !== null) {
      const total = announcements.totalCount.toLocaleString('ko-KR')
      return {
        accessibleLabel: `전체 공고 ${total}건`,
        visibleLabel: (
          <>
            전체 <strong className="housing-results__total-count">{total}건</strong>
          </>
        ),
      }
    }
    return {
      accessibleLabel: '공고 전체 건수 확인 불가',
      visibleLabel: '전체 건수 확인 불가',
    }
  }
  if (complexes.status === 'idle' || (
    complexes.status === 'loading' && complexes.items.length === 0
  )) {
    return {
      accessibleLabel: '단지 목록 불러오는 중',
      visibleLabel: '불러오는 중',
    }
  }
  if (complexes.status === 'error' && complexes.items.length === 0) {
    return {
      accessibleLabel: '단지 목록 불러오기 실패',
      visibleLabel: '불러오기 실패',
    }
  }
  const count = `${complexes.items.length.toLocaleString('ko-KR')}곳${complexes.hasNext ? ' 이상' : ''}`
  if (complexes.status === 'loading') {
    return {
      accessibleLabel: `단지 목록 갱신 중, 이전 결과 ${count}`,
      visibleLabel: `${count} · 갱신 중`,
    }
  }
  return {
    accessibleLabel: `조회된 단지 ${count}`,
    visibleLabel: count,
  }
}

function mapFilterResultCountLabel({
  aggregateMapActive,
  requestBlocked,
  serverMapResult,
}: {
  aggregateMapActive: boolean
  requestBlocked: boolean
  serverMapResult: HousingMapResult | null
}) {
  if (requestBlocked || aggregateMapActive) {
    return undefined
  }
  return serverMapResult?.representation === 'INDIVIDUAL'
    ? `${serverMapResult.nodes.length}곳`
    : undefined
}

function HousingMapRequestFeedback({
  onRetry,
  status,
}: {
  errorMessage: string | null
  onRetry: () => boolean
  status: 'idle' | 'loading' | 'ready' | 'error'
}) {
  if (status !== 'error') {
    return null
  }
  return (
    <RequestError title="지도 정보를 불러오지 못했어요." onRetry={onRetry} />
  )
}

function ComplexRequestFeedback({
  state,
  onRetry,
}: {
  state: ComplexResultsState
  onRetry: () => void
}) {
  if (state.status === 'error') {
    return (
      <RequestError title="단지 목록을 불러오지 못했어요." onRetry={onRetry} retryLabel="다시 시도" />
    )
  }

  return (
    <p
      className="visually-hidden"
      role="status"
      aria-live="polite"
      aria-atomic="true"
    >
      {complexRequestStatusMessage(state)}
    </p>
  )
}

function complexRequestStatusMessage(state: ComplexResultsState) {
  if (state.status === 'idle') {
    return '지역 단지 목록을 준비하고 있어요.'
  }
  if (state.status === 'loading') {
    return state.items.length === 0
      ? '단지 목록을 불러오고 있어요.'
      : '기존 결과를 유지하면서 새 지역을 확인하고 있어요.'
  }
  if (state.status === 'loading-more') {
    return '단지 목록을 추가로 불러오고 있어요.'
  }
  const total = state.hasNext ? '더 보기 가능' : `전체 ${state.items.length.toLocaleString('ko-KR')}곳`
  return `단지 목록 갱신 완료, ${total}, 현재 ${state.items.length.toLocaleString('ko-KR')}곳 표시`
}

function ComplexResultContent({
  state,
  selectedComplexId,
  highlightedComplexIds,
  onSelect,
  onOpenAnnouncement,
  onHover,
  onCardRef,
}: {
  state: ComplexResultsState
  selectedComplexId: string | null
  highlightedComplexIds: ReadonlySet<string>
  onSelect: (complexId: string) => void
  onOpenAnnouncement: (announcementId: string) => void
  onHover: (complexId: string | null) => void
  onCardRef: (complexId: string, node: HTMLElement | null) => void
}) {
  if (state.status === 'idle' || (state.status === 'loading' && state.items.length === 0)) {
    return (
      <div className="housing-results__state">
        <strong>단지를 불러오고 있어요.</strong>
        <span>검색한 지역의 단지를 확인하고 있어요.</span>
      </div>
    )
  }

  if (state.status === 'error' && state.items.length === 0) {
    return null
  }

  if (state.status === 'ready' && state.items.length === 0) {
    return (
      <div className="housing-results__state">
        <strong>이 지역에서 확인되는 단지가 없어요.</strong>
        <span>다른 지역을 검색하거나 검색 조건을 변경해 주세요.</span>
      </div>
    )
  }

  return (
    <ul className="housing-results__list">
      {state.items.map((complex) => (
        <li key={complex.complexId}>
          <HousingComplexCard
            complex={toHousingComplexCardData(complex)}
            selected={selectedComplexId === complex.complexId}
            hovered={highlightedComplexIds.has(complex.complexId)}
            cardRef={(node) => onCardRef(complex.complexId, node)}
            onSelect={onSelect}
            onOpenAnnouncement={onOpenAnnouncement}
            onHover={onHover}
          />
        </li>
      ))}
    </ul>
  )
}

function toNaverMapMarkers(
  complexes: readonly MapComplex[],
  selectedComplexId: string | null,
  highlightedComplexIds: ReadonlySet<string>,
  detail: ComplexDetail | null,
  searchComplex: SearchResultItem | null,
): NaverMapMarker[] {
  const markers = complexes.map((complex) => ({
    ...presentMapComplexMarker(complex),
    highlighted: highlightedComplexIds.has(complex.complexId),
    id: complex.complexId,
    latitude: complex.latitude,
    longitude: complex.longitude,
    name: complex.name ?? MISSING_DATA_LABEL,
    selected: complex.complexId === selectedComplexId,
  }))
  const target = toDetailMapTarget(detail)
  const markersWithDetail = detail !== null
    && target !== undefined
    && !markers.some((marker) => marker.id === detail.complexId)
    ? [
        ...markers,
        {
          ...presentComplexDetailMarker(detail),
          highlighted: highlightedComplexIds.has(detail.complexId),
          id: detail.complexId,
          latitude: target.latitude,
          longitude: target.longitude,
          name: detail.name ?? MISSING_DATA_LABEL,
          selected: true,
        },
      ]
    : markers
  if (
    searchComplex?.type !== 'COMPLEX'
    || searchComplex.id !== selectedComplexId
    || searchComplex.latitude === null
    || searchComplex.longitude === null
    || markersWithDetail.some((marker) => marker.id === searchComplex.id)
  ) {
    return markersWithDetail
  }

  return [
    ...markersWithDetail,
    {
      agencyLabel: MISSING_DATA_LABEL,
      agencyName: MISSING_DATA_LABEL,
      deposit: null,
      highlighted: false,
      id: searchComplex.id,
      latitude: searchComplex.latitude,
      longitude: searchComplex.longitude,
      monthlyRent: null,
      name: searchComplex.title,
      rentalTypeLabel: MISSING_DATA_LABEL,
      rentalTypeName: MISSING_DATA_LABEL,
      selected: true,
    },
  ]
}

function toDetailMapTarget(
  detail: ComplexDetail | null,
): NaverMapCameraTarget | undefined {
  const latitude = detail?.address?.latitude
  const longitude = detail?.address?.longitude
  if (
    latitude === null ||
    latitude === undefined ||
    longitude === null ||
    longitude === undefined ||
    !Number.isFinite(latitude) ||
    !Number.isFinite(longitude) ||
    latitude < -90 ||
    latitude > 90 ||
    longitude < -180 ||
    longitude > 180
  ) {
    return undefined
  }
  return { latitude, longitude }
}

function detailErrorMessage(_error: unknown) {
  return '잠시 후 다시 시도해 주세요.'
}

function isNotFoundError(error: unknown) {
  return error instanceof PublicHousingHttpError && error.status === 404
}

function toSearchString(searchParams: URLSearchParams) {
  const search = searchParams.toString()
  return search ? `?${search}` : ''
}

function pickDetailLocationQuery(search: string) {
  const detailSearch = new URLSearchParams()
  new URLSearchParams(search).forEach((value, key) => {
    if (key === 'complexId' || key === 'announcementId') {
      detailSearch.append(key, value)
    }
  })
  return detailSearch.toString()
}

function boundaryScreenPadding(workspace: HTMLElement | null, includeMobileResults = false) {
  const padding = { top: 24, right: 24, bottom: 24, left: 24 }
  const map = workspace?.querySelector('.map-surface')?.getBoundingClientRect()
  if (!map || map.width <= 0 || map.height <= 0) {
    return padding
  }
  // Measure the anchored page shell, not the list's in-flight slide transform.
  const panels = workspace?.closest('.housing-explorer')?.querySelectorAll('.housing-browse-panel:has(.housing-results[aria-hidden="false"]), .housing-search-overlay, .housing-detail-layer, .housing-map-filter [role="toolbar"], .housing-map-filter [data-topic], .housing-map-filter [role="dialog"]'
    + (includeMobileResults ? ', .housing-results[aria-hidden="false"]' : '')) ?? []
  for (const panel of panels) {
    const style = window.getComputedStyle(panel)
    if (style.visibility === 'hidden' || style.display === 'none') {
      continue
    }
    const rect = panel.getBoundingClientRect()
    // A full-screen mobile list is temporary; fit for the map revealed when it is folded.
    if (panel.classList.contains('housing-browse-panel') && rect.width >= map.width * 0.8) {
      continue
    }
    if (rect.width <= 0 || rect.height <= 0 || rect.right <= map.left || rect.left >= map.right
      || rect.bottom <= map.top || rect.top >= map.bottom) {
      continue
    }
    // The mobile half sheet uses viewport height, including the footer. Its
    // top can be above the map's midpoint while it still covers the bottom.
    if (includeMobileResults && panel.classList.contains('housing-results')
      && rect.width >= map.width * 0.8) {
      padding.bottom = Math.max(padding.bottom, map.bottom - rect.top + 16)
    } else if (rect.height > map.height / 2 && rect.width < map.width * 0.8) {
      if (rect.left < map.left + map.width / 2) {
        padding.left = Math.max(padding.left, rect.right - map.left + 16)
      } else {
        padding.right = Math.max(padding.right, map.right - rect.left + 16)
      }
    } else if (rect.top < map.top + map.height / 2) {
      padding.top = Math.max(padding.top, rect.bottom - map.top + 16)
    } else {
      padding.bottom = Math.max(padding.bottom, map.bottom - rect.top + 16)
    }
  }
  // Only reduce padding when the overlays leave no usable map area.
  const horizontalScale = Math.min(1, Math.max(0, map.width - 48) / (padding.left + padding.right))
  const verticalScale = Math.min(1, Math.max(0, map.height - 48) / (padding.top + padding.bottom))
  padding.left *= horizontalScale
  padding.right *= horizontalScale
  padding.top *= verticalScale
  padding.bottom *= verticalScale
  return padding
}

function detailScreenOffset(workspace: HTMLElement | null) {
  if (isMobileViewport()) {
    const map = workspace?.querySelector('.map-surface')?.getBoundingClientRect()
    const summary = workspace?.querySelector('[data-complex-summary]')?.getBoundingClientRect()
    if (!map || !summary || map.height <= 0 || summary.height <= 0) return undefined
    const controls = workspace?.closest('.housing-explorer')?.querySelectorAll('.housing-search-overlay, .housing-map-filter [role="toolbar"]') ?? []
    let top = map.top + 24
    for (const control of controls) top = Math.max(top, control.getBoundingClientRect().bottom + 16)
    const bottom = Math.min(map.bottom - 24, summary.top - 16)
    if (bottom <= top) return undefined
    // The SDK anchors the marker at its bottom; center the visible card, not its tip.
    return { x: 0, y: (top + bottom + COMPLEX_MARKER_HEIGHT) / 2 - (map.top + map.height / 2) }
  }
  const map = workspace?.querySelector('.map-surface')?.getBoundingClientRect()
  const panel = workspace?.querySelector('.housing-detail-layer')?.getBoundingClientRect()
  if (!map || !panel || map.width <= 0) {
    return undefined
  }
  const left = Math.max(0, panel.right - map.left + 16)
  const right = map.width - 24
  if (left >= right) {
    return undefined
  }
  return { x: (left + right - map.width) / 2, y: 0 }
}

function detailResultTab(
  detail: ReturnType<typeof parseDetailLocation>,
): ResultTab | null {
  if (detail.kind === 'complex') {
    return 'complexes'
  }
  if (detail.kind === 'announcement') {
    return 'announcements'
  }
  return null
}

function detailKind(tab: ResultTab) {
  return tab === 'complexes' ? 'complex' as const : 'announcement' as const
}

function isReadyDetailReturnTarget({
  announcementDetail,
  complexDetail,
  location,
  pending,
}: {
  announcementDetail: AnnouncementDetailState
  complexDetail: ComplexDetailState
  location: ReturnType<typeof parseDetailLocation>
  pending: DetailReturnFocus
}) {
  if (pending.kind === 'complex') {
    return location.kind === 'complex'
      && location.complexId === pending.id
      && complexDetail.status === 'ready'
      && complexDetail.complexId === pending.id
  }
  return location.kind === 'announcement'
    && location.announcementId === pending.id
    && announcementDetail.status === 'ready'
    && announcementDetail.announcementId === pending.id
}

function findDetailReturnFocusTarget(actionKey: string) {
  return [...document.querySelectorAll<HTMLElement>(
    '[data-detail-return-focus]',
  )].find((element) => element.dataset.detailReturnFocus === actionKey)
}

function setComplexCardRef(
  cards: Map<string, HTMLElement>,
  complexId: string,
  node: HTMLElement | null,
) {
  if (node === null) {
    cards.delete(complexId)
    return
  }
  cards.set(complexId, node)
}

function setAnnouncementCardRef(
  cards: Map<string, HTMLElement>,
  announcementId: string,
  node: HTMLElement | null,
) {
  if (node === null) {
    cards.delete(announcementId)
    return
  }
  cards.set(announcementId, node)
}

function clearDetailOpenerRefs(refs: {
  announcementDetailOpenerIdRef: { current: string | null }
  announcementDetailOpenerRef: { current: HTMLElement | null }
  complexDetailOpenerIdRef: { current: string | null }
  complexDetailOpenerRef: { current: HTMLElement | null }
  complexDetailOpenerWasMarkerRef: { current: boolean }
}) {
  refs.announcementDetailOpenerIdRef.current = null
  refs.announcementDetailOpenerRef.current = null
  refs.complexDetailOpenerIdRef.current = null
  refs.complexDetailOpenerRef.current = null
  refs.complexDetailOpenerWasMarkerRef.current = false
}

function restoreDetailListFocus({
  resultTab,
  announcementCards,
  announcementId,
  announcementOpener,
  complexCards,
  complexId,
  complexOpener,
  kind,
  openerWasMarker,
}: {
  resultTab: ResultList
  announcementCards: ReadonlyMap<string, HTMLElement>
  announcementId: string | null
  announcementOpener: HTMLElement | null
  complexCards: ReadonlyMap<string, HTMLElement>
  complexId: string | null
  complexOpener: HTMLElement | null
  kind: ResultTab
  openerWasMarker: boolean
}) {
  const opener = announcementOpener ?? complexOpener
  if (isAvailableFocusTarget(opener)) {
    opener.focus({ preventScroll: true })
    return
  }
  if (kind === 'announcements') {
    restoreAnnouncementFocus(
      announcementCards,
      announcementId,
      announcementOpener,
      resultTab,
    )
    return
  }
  restoreComplexFocus({
    cards: complexCards,
    complexId,
    opener: complexOpener,
    openerWasMarker,
    resultTab,
  })
}

function restoreAnnouncementFocus(
  cards: ReadonlyMap<string, HTMLElement>,
  announcementId: string | null,
  opener: HTMLElement | null,
  resultTab: ResultList,
) {
  if (isAvailableFocusTarget(opener)) {
    opener.focus({ preventScroll: true })
    return
  }
  const button = announcementId === null
    ? null
    : cards.get(announcementId)?.querySelector<HTMLButtonElement>(
        'button[data-announcement-detail-trigger]',
      )
  if (isAvailableFocusTarget(button)) {
    button.focus({ preventScroll: true })
    return
  }
  focusListTrigger(resultTab)
}

function restoreComplexFocus({
  resultTab,
  cards,
  complexId,
  opener,
  openerWasMarker,
}: {
  resultTab: ResultList
  cards: ReadonlyMap<string, HTMLElement>
  complexId: string | null
  opener: HTMLElement | null
  openerWasMarker: boolean
}) {
  if (isAvailableFocusTarget(opener)) {
    opener.focus({ preventScroll: true })
    return
  }
  if (complexId === null) {
    focusListTrigger(resultTab)
    return
  }
  if (openerWasMarker) {
    const marker = findComplexMarker(complexId)
    if (isAvailableFocusTarget(marker)) {
      marker.focus({ preventScroll: true })
      return
    }
  }
  if (focusComplexCard(cards.get(complexId))) {
    return
  }
  focusListTrigger(resultTab)
}

function findComplexMarker(complexId: string) {
  return [...document.querySelectorAll<HTMLButtonElement>(
    '[data-map-complex-marker][data-complex-id]',
  )].find((marker) => marker.dataset.complexId === complexId)
}

function focusComplexCard(card: HTMLElement | undefined) {
  const button = card?.querySelector<HTMLButtonElement>(
    'button[data-complex-detail-trigger]',
  )
  if (!isAvailableFocusTarget(button)) {
    return false
  }
  button.focus({ preventScroll: true })
  return true
}

function focusListTrigger(kind: ResultList) {
  const trigger = kind === 'mypage' ? document.querySelector<HTMLElement>('.service-rail-account .service-login-link') : document.getElementById(kind === 'recent' ? 'recent-list-trigger' : kind === 'complexes' ? 'region-complex-list-trigger' : 'announcement-list-trigger')
  const target = isAvailableFocusTarget(trigger) ? trigger
    : document.querySelector<HTMLInputElement>('.housing-search-overlay input[type="search"]')
  target?.focus({ preventScroll: true })
}

function isAvailableFocusTarget(
  element: HTMLElement | null | undefined,
): element is HTMLElement {
  return Boolean(element?.isConnected && !element.closest('[hidden], [inert], [aria-hidden="true"]'))
}

function isAbortError(error: unknown) {
  return error instanceof DOMException && error.name === 'AbortError'
}
