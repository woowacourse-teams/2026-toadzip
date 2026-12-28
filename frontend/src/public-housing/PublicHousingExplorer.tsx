import { clearMyPageReturnState, myPageReturnPath } from '../user/mypage/mypageNavigation'
import { RequestError } from '../design-system/components/RequestError'
import { MyPageView } from '../user/mypage/MyPageView'
import { lastExplorerPath } from '../user/auth/loginReturn'
import { useExplorerReturn } from '../explorer-location/ExplorerReturnContext'
import { clearInboxReturn, inboxReturn } from '../explorer-location/pageBehind.ts'
import { MobileInstallCard } from '../install/MobileInstall'
import { useListMeasurement } from './results/useListMeasurement'
import { captureProductEvent } from '../analytics/productAnalytics'
import { useMarkerHoverAnalytics, type MarkerHoverAttribution } from '../analytics/markerHoverAnalytics'
import { useProductDetailAnalytics } from './detail/useProductDetailAnalytics'
import { findCatalogRegion } from '../housing/publicHousingRegion'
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
import { recentComplexCardData, recentSnapshot, toHousingComplexCardData } from './complexes/complexPresentation.ts'
import { MISSING_DATA_LABEL } from '../housing/missingData.ts'
import type { ComplexListItem } from '../housing/publicHousing.ts'
import { districtOfAddress, shortRegionName } from '../housing/regionLabel.ts'
import {
  startTransition,
  Fragment,
  useCallback,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  type ReactNode,
} from 'react'
import { useNavigationType } from 'react-router'
import { useExplorerLocation, useExplorerNavigate } from './navigation/useExplorerLocation.ts'
import { useStreetView, type StreetViewController } from '../street-view/useStreetView'
import { StreetViewPanel } from '../street-view/StreetViewPanel'
import { useBackToClose } from '../design-system/useBackToClose'
import { isMobileViewport, useMobileViewport } from '../design-system/useMobileViewport'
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
import { HousingAnnouncementDetailPanel, type AnnouncementReadingPosition } from './announcements/HousingAnnouncementDetailPanel.tsx'
import { HousingAnnouncementCard } from './announcements/HousingAnnouncementCard.tsx'
import { AnnouncementDateGroupList } from './announcements/AnnouncementDateGroupList'
import type { AnnouncementGrouping } from './announcements/announcementDateGroups'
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
import { AnnouncementCalendarView, type CalendarPosition } from './announcements/AnnouncementCalendarView'
import { AnnouncementListToolbar } from './announcements/AnnouncementListToolbar'
import { RecruitingSummaryCard } from './home/RecruitingSummaryCard'
import { EmptyMapNotice } from './map/EmptyMapNotice'
import { NotificationInterestButton } from '../notifications/interest/NotificationInterest'
import { useRecruitingAnnouncements } from './announcements/useRecruitingAnnouncements'
import { ActionRow } from '../design-system/components/ActionRow'
import { AnnouncementRegionScope } from './announcements/AnnouncementRegionScope'
import { AnnouncementPhaseTabs } from './announcements/AnnouncementPhaseTabs'
import { useConditionListResults } from './announcements/useConditionListResults'
import { listResultText } from './announcements/comparisonPresentation'
import { useConditions } from '../user/conditions/ConditionsContext'
import type { ListConditionResult } from '../user/conditions/conditionsModel'
import { Button } from '../design-system/components/Button'
import { Icon } from '../design-system/components/Icon'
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
import { boundaryScreenPadding, detailScreenOffset, isMarkerCovered, visibleCenterOffset, zoomToFit } from './map/mapFraming.ts'
import { useAnnouncementCamera } from './map/useAnnouncementCamera.ts'
import { PROVINCE_DISTRICT_MIN_ZOOM, useHousingMapResults, type AppliedHousingMapResult } from './map/useHousingMapResults.ts'
import { useCurrentLocation } from './map/useCurrentLocation.ts'
import { CurrentLocationControl } from './map/CurrentLocationControl.tsx'
import type {
  AnnouncementDetail,
  AnnouncementCalendarEvent,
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
import { recruitingComplexes, type LocatedComplex } from './announcements/recruitingComplexes.ts'
import { IntegratedSearch } from './search/IntegratedSearch.tsx'
import { COMPLEX_RESULTS_LOADING, useRegionComplexResults, type ComplexResultsState } from './complexes/useRegionComplexResults'
import { FirstVisitWelcome } from './onboarding/FirstVisitWelcome.tsx'
import type { StarterPlace } from './onboarding/starterPlaces.ts'
import {
  integratedSearchRepository,
  type IntegratedSearchRepository,
  type SearchResultItem,
} from './search/integratedSearchRepository.ts'
import { parseRegionBoundaryCode, setRegionBoundaryCode } from './navigation/regionBoundaryLocation.ts'
import { findRegionBoundaryMetadata, findRegionBoundaryName, findRegionBounds, parentRegionCode, regionBoundaryRepository } from '../housing/regionBoundaryCatalog.ts'
import type { RegionBoundaryRepository } from '../housing/regionBoundaryRepository.ts'
import { useRegionBoundary } from './regions/useRegionBoundary.ts'
import { RegionBoundaryControl } from './regions/RegionBoundaryControl.tsx'

const EVERY_RECRUITING: AnnouncementSearchFilters = {}
const EMPTY_MAP_ITEMS: readonly MapComplex[] = []
// 목록 끝 몇 장 전에 다음 페이지를 요청해 스크롤이 로딩 문구에서 멈추지 않게 한다.
const LIST_PREFETCH_ROOT_MARGIN = '0px 0px 600px 0px'
// Match the BASIC_REGION → INDIVIDUAL expansion in the map policy.
const REGION_FOCUS_ZOOM = 12.6
const COMPLEX_FOCUS_ZOOM = 12.7
// 현재 위치로 옮기면 걸어갈 만한 동네의 단지를 하나씩 보인다.
const CURRENT_LOCATION_ZOOM = 14
// 처음 열 때 서울의 구별 단지 수가 보이는 배율. 더 가까우면 도심이라 단지가 하나도 안 보인다.
const DEFAULT_MAP_LOCATION = {
  center: {
    latitude: 37.5666103,
    longitude: 126.9783882,
  },
  zoom: 11,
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
  const route = useExplorerLocation()
  const mobile = useMobileViewport()
  const onMyPageRoute = route.pathname.startsWith('/mypage')
  const mypageReturn = myPageReturnPath(route.state)
  /** 마이페이지와 거기서 연 상세를 뺀, 마지막으로 보던 지도 화면의 주소 */
  const [browsed, setBrowsed] = useState(route)
  if (!onMyPageRoute && mypageReturn === null && browsed !== route) setBrowsed(route)
  // 마이페이지는 지도 화면을 덮을 뿐이다. 보는 동안 뒤 화면은 떠나기 전 주소에 머물러, 닫으면 지도·목록·상세가 보던 그대로다.
  // 모바일 상세는 다른 화면을 모두 막으므로 남겨 두지 않는다.
  const behindMyPage = onMyPageRoute && !browsed.pathname.startsWith('/mypage')
    && !(mobile && parseDetailLocation(new URLSearchParams(browsed.search)).kind !== 'none')
  const location = behindMyPage ? browsed : route
  const markerHoverAnalytics = useMarkerHoverAnalytics()
  const navigate = useExplorerNavigate()
  const navigationType = useNavigationType()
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
    const params = new URLSearchParams(route.search)
    params.set('mapLat', String(viewport?.center.latitude ?? mapCameraTarget.latitude))
    params.set('mapLng', String(viewport?.center.longitude ?? mapCameraTarget.longitude))
    params.set('mapZoom', String(viewport?.zoom ?? mapCameraTarget.zoom))
    const publicLocation = toDetailPathLocation({ pathname: route.pathname, search: `?${params}` })
    explorerReturn.current = publicLocation.pathname + publicLocation.search + route.hash
  }, [explorerReturn, route.pathname, route.search, route.hash, viewport, mapCameraTarget])
  const viewportRef = useRef<ViewportSnapshot | null>(null)
  /** 옮기라고 했지만 지도가 아직 도착을 알리지 않은 자리. 사용자가 지도를 직접 움직여도 null */
  const headingRef = useRef<NaverMapCameraTarget | null>(null)
  /** 나중에 돌아올 지도 자리. 옮겨 가는 중이면 옮기기 전 자리가 아니라 옮겨 갈 자리이고, 지도가 아직 뜨지 않았으면 null이다. */
  const settledCamera = useCallback((): NaverMapCameraTarget | null => viewportRef.current
    && (headingRef.current ?? { ...viewportRef.current.center, zoom: viewportRef.current.zoom }), [])
  const viewportRevisionRef = useRef(0)
  const viewportTimerRef = useRef<number | null>(null)
  const mapWorkspaceRef = useRef<HTMLElement>(null)
  const searchOverlayRef = useRef<HTMLDivElement>(null)
  const initialDetail = parseDetailLocation(new URLSearchParams(location.search))
  const aggregateMapShownRef = useRef(false)
  // 모바일 필터에서 고른 지역의 단지가 0곳이면, 지도에는 옆 동네 단지만 보이므로 목록을 열어 없다고 알린다.
  const openListWhenEmptyRef = useRef(false)
  /** `returns`는 상세를 닫으면 지금 자리로 돌아올지. 지도에서 고른 단지는 보던 지도에 머문다. */
  const pendingDetailCameraRef = useRef<{ id: string; revision: number; onlyIfCovered?: boolean; returns?: boolean } | null>(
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
    setMapCameraTarget({
      ...center,
      zoom: CURRENT_LOCATION_ZOOM,
      screenOffset: visibleCenterOffset(mapWorkspaceRef.current),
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
  const { items: recruitingInSearch } = useRecruitingAnnouncements(repository, integratedSearchActive ? EVERY_RECRUITING : null)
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
  const boundaryRegionCode = parseRegionBoundaryCode(new URLSearchParams(location.search))
  // PC에서 지역도 상세도 없이 들어오면 공고 목록부터 보인다.
  const startsWithAnnouncements = !mobile && boundaryRegionCode === null && initialDetail.kind === 'none'
  const [selectedResultTab, setActiveResultTab] =
    useState<ResultList>(() => location.pathname.startsWith('/mypage') ? 'mypage' : mobile && readRecentComplexPreview(location.state) ? 'recent' : startsWithAnnouncements ? 'announcements' : 'complexes')
  const [announcementListOpened, setAnnouncementListRequested] = useState(startsWithAnnouncements)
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
  const recentResultsScrollRef = useRef<HTMLDivElement>(null)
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
  const closeSearch = useCallback(() => {
    if (!integratedSearchActive) return
    setSearchRevision((revision) => revision + 1)
    setIntegratedSearchActive(false)
  }, [integratedSearchActive])
  // 지역을 풀면 보일 단지 목록이 없으므로 PC에서는 공고 목록으로 돌아간다. 모바일은 지도가 그 자리다.
  const leavesRegionList = !mobile && selectedResultTab === 'complexes' && boundaryRegionCode === null && detailLocation.kind === 'none'
  const activeResultTab = leavesRegionList ? 'announcements' : selectedResultTab
  const announcementListRequested = leavesRegionList || announcementListOpened
  const activeResultTabRef = useRef<ResultList>(activeResultTab)
  activeResultTabRef.current = activeResultTab
  const detailLocationRef = useRef(detailLocation)
  detailLocationRef.current = detailLocation
  const recentPreview = readRecentComplexPreview(location.state)
  const showingComplexSummary = mobile && recentPreview !== null && !recentPreview.expanded
    && detailLocation.kind === 'complex' && detailLocation.complexId === recentPreview.complexId
  useLayoutEffect(() => {
    if (!mobile || (detailLocation.kind !== 'complex' && detailLocation.kind !== 'announcement')) return
    if (activeResultTab !== 'recent' && !showingComplexSummary) return
    mobileDetailListModeRef.current ??= listPanelMode
    setListPanelMode('collapsed')
  }, [activeResultTab, mobile, detailLocation, listPanelMode, showingComplexSummary])
  useLayoutEffect(() => {
    if (showingComplexSummary && detailLocation.kind === 'complex') {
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
  useLayoutEffect(() => { headingRef.current = mapCameraTarget.bounds ? null : mapCameraTarget }, [mapCameraTarget, cameraRequestId])
  const handleMapInteraction = useCallback(() => {
    headingRef.current = null
    cancelCurrentLocation()
  }, [cancelCurrentLocation])
  const moveCamera = useCallback((target: NaverMapCameraTarget) => {
    setMapCameraTarget(target)
    setCameraRequestId((request) => request + 1)
  }, [])
  /** 검색에서 지역이나 역을 골라 떠난 자리. 뒤로 오면 보던 결과와 지도로 되돌린다. */
  const leftSearchRef = useRef<{ readonly key: string; readonly camera: NaverMapCameraTarget | null } | null>(null)
  const [searchReturns, setSearchReturns] = useState(0)
  const previousLocationKey = useRef(location.key)
  useLayoutEffect(() => {
    if (previousLocationKey.current === location.key) return
    previousLocationKey.current = location.key
    // Browser navigation leaves this temporary view; map URL synchronization does not.
    if (navigationType !== 'POP') return
    cancelCurrentLocation()
    closeStreetView('USER_CLOSED', false)
    const left = leftSearchRef.current
    if (left?.key !== location.key) return
    leftSearchRef.current = null
    setSearchReturns((current) => current + 1)
    if (left.camera) moveCamera(left.camera)
  }, [location.key, navigationType, closeStreetView, cancelCurrentLocation, moveCamera])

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

  /** 검색에서 고른 뒤 목록을 기다리는 지역 */
  const [awaitedRegion, setAwaitedRegion] = useState<string | null>(null)
  /** 목록과 상세가 밀려 들어오지 않고 바로 제자리에 놓이게 한다. */
  const [listInstant, setListInstant] = useState(false)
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
    const bounds = findRegionBounds(code)
    // 자기 위치를 모르는 읍·면·동은 속한 시·군·구 한가운데를 가까이 보이지 않고, 시·군·구가 다 보이게 연다.
    const ownsPoint = selectedPoint !== null || metadata !== null
    // 시·도는 전체가 보여야 하므로 대표 지점이 아니라 범위의 가운데에, 아래 목록까지 뺀 자리에 맞춘다.
    const wholeProvince = code.length === 2 && bounds ? bounds : null
    const latitude = wholeProvince ? (wholeProvince.southWestLat + wholeProvince.northEastLat) / 2 : selectedPoint?.latitude ?? metadata?.representativePoint?.latitude ?? (bounds ? (bounds.southWestLat + bounds.northEastLat) / 2 : null)
    const longitude = wholeProvince ? (wholeProvince.southWestLng + wholeProvince.northEastLng) / 2 : selectedPoint?.longitude ?? metadata?.representativePoint?.longitude ?? (bounds ? (bounds.southWestLng + bounds.northEastLng) / 2 : null)
    if (latitude !== null && longitude !== null) {
      const padding = boundaryScreenPadding(mapWorkspaceRef.current, wholeProvince !== null)
      // 좁은 화면에서는 시·군·구 표시가 덜 붙도록 좌우를 끝까지 쓴다.
      if (wholeProvince && isMobileViewport()) Object.assign(padding, { left: 8, right: 8 })
      // A region's area must not push the camera back below the individual-marker threshold.
      setMapCameraTarget({
        latitude,
        longitude,
        // 넓은 시·도는 끝이 조금 잘려도, 합친 수 하나가 아니라 시·군·구마다의 수가 보이게 한다.
        zoom: wholeProvince ? Math.max(PROVINCE_DISTRICT_MIN_ZOOM, zoomToFit(wholeProvince, mapWorkspaceRef.current, padding)) : code.length === 10 && ownsPoint ? 14 : Math.max(regionFocusZoom, zoom),
        screenOffset: { x: (padding.left - padding.right) / 2, y: (padding.top - padding.bottom) / 2 },
      })
      setCameraRequestId((current) => current + 1)
    }
  }, [cancelCurrentLocation])

  useLayoutEffect(() => {
    // Read padding after search/list visibility commits, including reselecting the same region.
    if (awaitedRegion !== null) return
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

  const complexFilters = useMemo(() => {
    const { regionCode: _legacyRegion, ...filters } = parseComplexSearchFilters(new URLSearchParams(location.search))
    return filters
  }, [location.search])
  // 도구모음의 '지역'은 검색이나 지역 고르기로 연 지역과 같은 것을 보이고 바꾼다.
  const toolbarFilters = useMemo<ComplexSearchFilters>(
    () => boundaryRegionCode === null ? complexFilters : { ...complexFilters, regionCode: boundaryRegionCode },
    [complexFilters, boundaryRegionCode],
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
  const loadMore = regionResults.loadMore
  // 단지와 이어지지 않은 공고는 지도에도 단지 목록에도 없으므로, 고른 지역에 있으면 단지 목록에서 따로 알린다.
  const unplacedFilters = useMemo<AnnouncementSearchFilters | null>(() => {
    if (boundaryRegionCode === null || activeResultTab !== 'complexes') return null
    const { rentalTypes, agencyCodes, recruitmentTypes } = complexFilters
    return { regionCode: boundaryRegionCode, rentalTypes, agencyCodes, recruitmentTypes }
  }, [boundaryRegionCode, activeResultTab, complexFilters])
  const { items: regionAnnouncements, settled: announcementsSettled } = useRecruitingAnnouncements(repository, unplacedFilters)
  // 단지 목록이 먼저 와도 모집 소식까지 함께 그린다. 나중에 끼어들면 누르려던 카드가 밀린다.
  const requestedComplexes = regionResults.state.status === 'ready' && !announcementsSettled ? COMPLEX_RESULTS_LOADING : regionResults.state
  const selectedRegionName = findRegionBoundaryName(boundaryRegionCode ?? '') ?? selectedBoundarySearchItem?.title ?? '선택한 지역'
  // 조건이나 지역을 바꿔도 새 목록이 곧 오면 앞 목록을 지역 이름과 함께 두었다가 한 번에 바꾼다.
  const requestedView = useMemo(() => ({
    state: requestedComplexes, regionCode: boundaryRegionCode, regionName: selectedRegionName, filters: complexFilters, announcements: regionAnnouncements, key: regionResults.key,
  }), [requestedComplexes, boundaryRegionCode, selectedRegionName, complexFilters, regionAnnouncements, regionResults.key])
  const heldView = useDelayedLoadingView(requestedView, requestedComplexes.status === 'loading', true)
  if (awaitedRegion !== null && boundaryRegionCode === awaitedRegion && heldView.regionCode === awaitedRegion) {
    // 검색 결과를 걷고 목록을 보이는 일을 한 번에 한다.
    setAwaitedRegion(null)
    setIntegratedSearchActive(false)
  }
  // 지역을 처음 고르거나 풀었을 때, 앞 지역을 아직 불러오던 때에는 이어 둘 목록이 없다.
  const keepsPreviousRegion = heldView.regionCode !== null && boundaryRegionCode !== null && heldView.state.status !== 'loading'
  const complexView = heldView.regionCode === boundaryRegionCode || keepsPreviousRegion ? heldView : requestedView
  const complexResults = complexView.state
  const unplacedAnnouncementCount = complexView.announcements.filter(({ supplyComplexCount }) => supplyComplexCount === 0).length
  const retryComplexResults = regionResults.retry
  useLayoutEffect(() => {
    // 지역을 풀면 목록은 보이던 모습 그대로 내려간다.
    if (complexView.regionCode !== null && complexResultsScrollRef.current) complexResultsScrollRef.current.scrollTop = 0
  }, [complexView.key, complexView.regionCode])
  useLayoutEffect(() => {
    setCardHighlightedComplexId(null)
    setMarkerHighlightedComplexId(null)
  }, [regionResults.key])
  const announcementFiltersKey = useMemo(
    () => searchFiltersSignature(announcementFilters),
    [announcementFilters],
  )

  const announcementFiltersWithoutChoices: AnnouncementSearchFilters = {
    regionCode: announcementFilters.regionCode, applicationStatuses: announcementFilters.applicationStatuses, closed: announcementFilters.closed, sort: announcementFilters.sort,
  }
  const announcementNarrowed = announcementFiltersKey !== searchFiltersSignature(announcementFiltersWithoutChoices)

  const showListPage = !streetView.active && !integratedSearchActive && listPanelMode !== 'collapsed'
    && (activeResultTab === 'recent' || activeResultTab === 'mypage' || (activeResultTab === 'announcements' ? announcementListRequested : boundaryRegionCode !== null))
  // PC에서 지역을 고르면 그 지역의 단지가 올 때까지 보던 목록을 두었다가 한 번에 바꾼다.
  const [frontList, setFrontList] = useState<ResultList | null>(null)
  const shownResultTab = !mobile && activeResultTab === 'complexes' && boundaryRegionCode !== null && heldView.regionCode !== boundaryRegionCode
    && (frontList === 'announcements' || frontList === 'recent') ? frontList : activeResultTab
  const nextFrontList = showListPage ? shownResultTab : null
  if (frontList !== nextFrontList) setFrontList(nextFrontList)
  const holdsFrontList = shownResultTab !== activeResultTab
  const [frontListInRegion, setFrontListInRegion] = useState(false)
  if (!holdsFrontList && frontListInRegion !== (boundaryRegionCode !== null)) setFrontListInRegion(boundaryRegionCode !== null)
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
  const [entryAnnouncementId, setEntryAnnouncementId] = useState(initialDetail.kind === 'announcement' && listPanelMode !== 'collapsed'
    ? initialDetail.announcementId
    : null)
  const scrollToSelectedAnnouncementRef = useRef(false)
  const entryTabAppliedRef = useRef(false)
  // 상세가 처음 그려지기 전에 목록을 함께 연다. 그린 뒤에 열면 상세가 옆 칸으로 밀려난다.
  useLayoutEffect(() => {
    if (entryAnnouncementId === null) return
    if (detailLocation.kind !== 'announcement' || detailLocation.announcementId !== entryAnnouncementId) {
      setEntryAnnouncementId(null)
      return
    }
    if (announcementDetail.announcementId !== entryAnnouncementId || announcementDetail.status === 'loading') return
    const phase = announcementDetail.detail?.listPhase ?? 'NONE'
    // 그사이 사용자가 목록을 직접 열었거나 접었으면 건드리지 않는다.
    if (announcementDetail.status !== 'ready' || phase === 'NONE'
      || announcementListRequested || listPanelMode === 'collapsed' || behindMyPage) {
      setEntryAnnouncementId(null)
      return
    }
    const closed = phase === 'CLOSED'
    if (announcementClosed !== closed) {
      // 탭을 주소에 먼저 반영하고 다음 렌더에서 목록을 연다. 다른 탭을 먼저 불러오지 않게 한다.
      // 반영되지 않으면(다시 이 분기에 오면) 한 번만 시도하고 멈춘다.
      if (entryTabAppliedRef.current) {
        setEntryAnnouncementId(null)
        return
      }
      entryTabAppliedRef.current = true
      const nextSearch = setAnnouncementSearchFilters(new URLSearchParams(location.search),
        withAnnouncementPhase(announcementFilters, closed))
      navigate({ hash: location.hash, pathname: location.pathname, search: toSearchString(nextSearch) },
        { replace: true, state: location.state })
      return
    }
    setEntryAnnouncementId(null)
    setListInstant(true)
    setActiveResultTab('announcements')
    setAnnouncementListRequested(true)
    setListPanelMode('open')
    scrollToSelectedAnnouncementRef.current = true
  }, [announcementClosed, announcementDetail, announcementFilters, announcementListRequested, behindMyPage, detailLocation,
    entryAnnouncementId, listPanelMode, location.hash, location.pathname, location.search, location.state, navigate])
  // 첫 페이지에 그 공고가 있으면 선택된 카드로 스크롤한다. 뒤 페이지는 이어 불러오지 않는다.
  useEffect(() => {
    if (!scrollToSelectedAnnouncementRef.current || announcementResults.state.status !== 'ready') return
    scrollToSelectedAnnouncementRef.current = false
    announcementResultsScrollRef.current?.querySelector('[aria-current="true"]')
      ?.scrollIntoView?.({ block: 'nearest' })
  }, [announcementResults.state.status, announcementResults.state.items])
  /** 'if-found'는 공고 상세에서 맞는 공고를 찾아온 때. 비교가 끝나 맞는 공고가 없으면 빈 목록 대신 모집 중인 공고를 모두 보인다. */
  const [onlyMatched, setOnlyMatched] = useState<boolean | 'if-found'>(false)
  const filteringMatched = onlyMatched !== false && conditionsCompared && !announcementClosed
  const toggleMatched = useCallback(() => {
    if (conditionsCompared) setOnlyMatched((current) => !current)
    else conditions.openNudge('list')
  }, [conditions, conditionsCompared])
  const updateAnnouncementViewCount = announcementResults.updateViewCount
  const loadMoreAnnouncements = announcementResults.loadMore
  // 탭이나 조건을 바꿔도 새 목록이 곧 오면 앞 목록을 두었다가 바로 바꾼다. 목록이 비었다 차면 화면이 깜빡인다.
  const announcementGrouping: AnnouncementGrouping | null = announcementClosed ? null
    : announcementFilters.sort === 'LATEST' || announcementFilters.sort === 'LATEST_ASC' ? 'published' : 'schedule'
  const [calendarOpen, setCalendarOpen] = useState(false)
  // 목록이나 접수 마감 탭에 다녀와도 보던 달과 날짜를 지킨다.
  const [calendarPosition, setCalendarPosition] = useState<CalendarPosition | null>(null)
  // 달력은 날짜마다 빠짐없이 놓아야 해서, 공고를 끝까지 받는 마감 임박순에서만 보인다.
  const announcementCalendar = calendarOpen && announcementGrouping === 'schedule'
  const announcementState = announcementResults.state
  const announcementView = useDelayedLoadingView(
    useMemo(() => ({ state: announcementState, closed: announcementClosed, grouping: announcementGrouping, calendar: announcementCalendar, narrowed: announcementNarrowed, filtersKey: announcementFiltersKey }), [announcementState, announcementClosed, announcementGrouping, announcementCalendar, announcementNarrowed, announcementFiltersKey]),
    announcementResults.loading, true)
  /** '모집중'과 '접수 마감'을 오갈 때 떠난 탭에서 보던 자리 */
  const leftPhaseScrollRef = useRef(new Map<string, number>())
  const changeAnnouncementPhase = (closed: boolean) => {
    leftPhaseScrollRef.current.set(announcementView.filtersKey, announcementResultsScrollRef.current?.scrollTop ?? 0)
    applyAnnouncementFilters(withAnnouncementPhase(announcementFilters, closed))
  }
  // 앞 목록을 둔 채 먼저 올리면 앞 목록이 맨 위로 튄 뒤에 바뀐다.
  useLayoutEffect(() => {
    const left = leftPhaseScrollRef.current
    if (announcementResultsScrollRef.current) announcementResultsScrollRef.current.scrollTop = left.get(announcementView.filtersKey) ?? 0
    left.delete(announcementView.filtersKey)
  }, [announcementView.filtersKey])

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
      || announcementView.state.status !== 'ready'
      || !announcementView.state.hasNext
      || !announcementView.state.nextCursor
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
  }, [activeResultTab, loadMoreAnnouncements, announcementView.state.hasNext,
    announcementView.state.nextCursor, announcementView.state.status, showListPage])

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
            snapshot: recentSnapshot(detail),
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
      || pending.resultTab !== activeResultTab
      // 모바일 상세가 덮고 있는 동안에는 뒤 목록이 초점을 받지 못한다.
      || complexDetail.status !== 'closed' || announcementDetail.status !== 'closed') {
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
  }, [activeResultTab, detailLocation, complexDetail.status, announcementDetail.status])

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
    // 모바일에서는 고른 목록을 그대로 두고 상세를 그 위로 올려, 닫으면 보던 자리에서 바로 이어 본다.
    const keepsListBehind = isMobileViewport() && (entryPoint === 'list' || entryPoint === 'detail' || activeResultTabRef.current === 'announcements')
    if (!keepsListBehind && (isMobileViewport() || window.matchMedia?.('(max-width: 1023px)').matches)) {
      mobileDetailListModeRef.current ??= listPanelMode
      setListPanelMode('collapsed')
    }
    const leavingMyPage = mypageReturn !== null && entryPoint !== 'detail'
    const currentState = entryPoint === 'detail' ? location.state : clearInboxReturn(location.state)
    const originState = leavingMyPage
      ? clearMyPageReturnState(clearDetailHistoryState(currentState)) : currentState
    const currentSearch = new URLSearchParams(location.search)
    const activeElement = document.activeElement
    const opener = activeElement instanceof HTMLElement
      && activeElement !== document.body
      ? activeElement
      : null
    const currentDetail = toDetailReturnFocusLocation(detailLocation)
    // 공고를 보며 지도의 단지를 눌러도, 공고의 단지 줄을 눌렀을 때처럼 공고로 돌아갈 수 있게 한다.
    // Safari는 버튼을 눌러도 초점을 주지 않아, 상세에서 연 것이면 초점이 없어도 돌아갈 자리를 남긴다.
    const actionKey = opener?.dataset.detailReturnFocus
      ?? (entryPoint === 'detail' || (entryPoint === 'map' && currentDetail?.kind === 'announcement') ? `${detailKind(kind)}:${id}` : null)
    const returnFocus = !leavingMyPage && currentDetail
      && currentDetail.kind !== detailKind(kind)
      && actionKey
      ? { ...currentDetail, actionKey }
      : null
    const currentKind = detailResultTab(detailLocation)
    // 상세를 연 채 목록에서 다른 것을 고르면, 닫을 때 마지막에 고른 자리로 돌아간다.
    const rememberOpener = currentDetail === null || (currentKind === kind && entryPoint !== 'detail'
      && (kind === 'complexes' ? complexDetailOpenerIdRef : announcementDetailOpenerIdRef).current !== null)
    if (kind === 'complexes' && rememberOpener) {
      complexDetailOpenerRef.current = opener
      complexDetailOpenerIdRef.current = id
      complexDetailOpenerWasMarkerRef.current = Boolean(
        opener?.classList.contains('housing-map-marker'),
      )
      setSelectedComplexId(id)
    }
    if (kind === 'announcements' && rememberOpener) {
      announcementDetailOpenerRef.current = opener
      announcementDetailOpenerIdRef.current = id
    }
    const replace = currentKind === kind
    const detailState = replace
      ? originState
      : withDetailHistoryState(originState, returnFocus)
    const internalState = withRecentComplexPreview(detailState,
      mobile && (entryPoint === 'recent' || entryPoint === 'map') && kind === 'complexes' ? { complexId: id, expanded: false }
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
    const { regionCode = null, ...conditions } = filters
    openListWhenEmptyRef.current = mobile && regionCode !== null
    if (regionCode !== (toolbarFilters.regionCode ?? null)) {
      // 지역을 고르면 검색에서 고른 것과 같이 지도를 옮기고 그 지역의 단지 목록을 연다.
      closeStreetView('USER_CLOSED', false)
      boundarySelectionRef.current = null
      setSelectedSearchRegion(null)
      if (regionCode !== null) {
        prepareListEntry('filter')
        // 모바일의 필터 창은 '지도에서 보기'로 닫히므로 목록 대신 지도를 남긴다.
        // 주소와 함께 바뀌어야 접힌 목록이 앞 목록이 아니라 고른 지역의 이름으로 펴진다.
        startTransition(() => {
          setListPanelMode(mobile ? 'collapsed' : 'auto')
          setActiveResultTab('complexes')
        })
      }
      const query = setRegionBoundaryCode(setComplexSearchFilters(clearDetailQuery(currentSearch), conditions), regionCode)
      navigate({ hash: location.hash, pathname: location.pathname, search: toSearchString(query) },
        { state: clearDetailHistoryState(location.state) })
      return
    }
    const nextSearch = setRegionBoundaryCode(setComplexSearchFilters(currentSearch, conditions), regionCode)
    if (nextSearch.toString() === currentSearch.toString()) {
      return
    }
    if (behindMyPage) {
      // 마이페이지는 그대로 두고 뒤 지도의 조건만 바꾼다. 닫으면 바꾼 조건으로 이어 본다.
      setBrowsed({ ...location, search: toSearchString(nextSearch) })
      return
    }
    navigate({
      hash: location.hash,
      pathname: location.pathname,
      search: toSearchString(nextSearch),
    }, { state: location.state })
  }, [
    behindMyPage,
    location,
    cancelCurrentLocation,
    closeStreetView,
    mobile,
    navigate,
    prepareListEntry,
    toolbarFilters,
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
      returns: true,
    }
    setDetailCameraRevision((current) => current + 1)
    openDetail('complexes', complexId, entryPoint)
  }, [openDetail])

  const openComplexMarker = useCallback((complexId: string, hover?: MarkerHoverAttribution) => {
    // 누른 마커가 보이면 지도를 그대로 두고, 상세 패널에 가려질 때만 비켜 준다.
    // 공고의 모집 단지는 넓은 배율에서도 낱개로 보이므로, 상세로 넘어가 지역 묶음으로 돌아가기 전에 그 단지로 다가간다.
    pendingDetailCameraRef.current = isMobileViewport() ? null
      : { id: complexId, revision: viewportRevisionRef.current, onlyIfCovered: !aggregateMapShownRef.current }
    captureProductEvent('map_marker_selected', { marker_type: 'complex', complex_id: complexId })
    openDetail('complexes', complexId, 'map', hover)
  }, [openDetail])

  const mapResultRef = useRef(serverMapState.applied)
  useLayoutEffect(() => { mapResultRef.current = serverMapState.applied }, [serverMapState.applied])
  /** 상세를 닫아 지도가 되돌아가는 동안 대신 보일, 열기 전의 자료. 새 자료가 오면 끝난다. */
  const [returningMap, setReturningMap] = useState<{ readonly shown: AppliedHousingMapResult; readonly until: AppliedHousingMapResult | null } | null>(null)
  const showMapBeforeDetail = useCallback((shown: AppliedHousingMapResult | null) => {
    const until = mapResultRef.current
    // 상세를 보는 동안 조건을 바꿨으면 열기 전 자료는 맞지 않는다.
    const sameFilters = searchFiltersSignature(shown?.query.filters ?? {}) === searchFiltersSignature(until?.query.filters ?? {})
    setReturningMap(shown && sameFilters ? { shown, until } : null)
  }, [])
  const { follow: followAnnouncement, showComplexes: showAnnouncementComplexes, remember: rememberMap, forget: forgetMapBefore, restore: returnMapBeforeDetail } = useAnnouncementCamera({
    initialAnnouncementId: initialDetail.kind === 'announcement' && parseMapLocation(new URLSearchParams(location.search)).kind !== 'valid'
      ? initialDetail.announcementId : null,
    openAnnouncementId: detailLocation.kind === 'announcement' ? detailLocation.announcementId : null,
    detailClosed: detailLocation.kind === 'none',
    ready: announcementDetail.status === 'ready' ? announcementDetail.detail : null,
    listOpening: entryAnnouncementId !== null,
    mobile, workspaceRef: mapWorkspaceRef, viewportRef, settledCamera, mapResultRef, moveCamera, onRestore: showMapBeforeDetail,
  })

  const openAnnouncementDetail = useCallback((announcementId: string, entryPoint: DetailEntryPoint = 'list') => {
    pendingDetailCameraRef.current = null
    // 단지 상세에서 넘어온 공고는 보고 있던 단지 위치를 지킨다.
    followAnnouncement(entryPoint === 'detail' ? null : announcementId)
    openDetail('announcements', announcementId, entryPoint)
  }, [followAnnouncement, openDetail])

  const closeDetail = useCallback(() => {
    trackDetailAction('detail_closed')
    if (!mypageReturn) returnMapBeforeDetail()
    closeStreetView('USER_CLOSED', false)
    pendingDetailCameraRef.current = null
    setSelectedComplexId(null)
    setSelectedSearchComplex(null)
    setCardHighlightedComplexId(null)
    setMarkerHighlightedComplexId(null)

    const inbox = inboxReturn(location.state)
    if (inbox) {
      // 보관함에서 바로 온 것이면 되돌아간다. 새로 쌓으면 보관함을 닫고 뒤로 갈 때 보관함이 또 열린다.
      const { idx } = (window.history.state ?? {}) as { idx?: number }
      if (inbox.index !== null && idx === inbox.index + 1) navigate(-1)
      else navigate(inbox.to, { replace: true })
      return
    }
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
    returnMapBeforeDetail,
  ])

  const closeSearchRef = useRef(closeSearch)
  useLayoutEffect(() => { closeSearchRef.current = closeSearch })
  /** 마이페이지에 들어가기 전에 보던 목록 */
  const beforeMyPageRef = useRef<{ readonly tab: ResultList; readonly mode: typeof listPanelMode } | null>(null)
  useLayoutEffect(() => {
    // 마이페이지에서 연 상세는 목록을 접어 두므로, 처음 들어갈 때 보던 목록을 그대로 둔다.
    if (onMyPageRoute || activeResultTab === 'mypage' || (mypageReturn !== null && listPanelMode === 'collapsed')) return
    beforeMyPageRef.current = { tab: activeResultTab, mode: listPanelMode }
  }, [onMyPageRoute, activeResultTab, listPanelMode, mypageReturn])
  useLayoutEffect(() => {
    if (!onMyPageRoute) return
    closeSearchRef.current()
    closeStreetView('USER_CLOSED', false)
    setListPanelMode('open')
    setActiveResultTab('mypage')
  }, [onMyPageRoute, closeStreetView])
  /** 마이페이지에서 단지를 열며 지도를 옮기기 전의 자리 */
  const beforeMyPageDetailRef = useRef<NaverMapCameraTarget | null>(null)
  useEffect(() => {
    const before = beforeMyPageDetailRef.current
    if (!before || mypageReturn !== null) return
    beforeMyPageDetailRef.current = null
    // 그 단지에서 지도를 더 둘러보러 나갔으면 되돌리지 않는다.
    if (onMyPageRoute) moveCamera(before)
  }, [onMyPageRoute, mypageReturn, moveCamera])
  // 마이페이지에서 연 상세는 마지막 지도 위치 위에 열고, 닫기 버튼이 출발한 마이페이지 화면으로 돌아가게 한다.
  // 단지는 최근 본 단지와 같이 지도를 단지로 옮기고, 모바일에서는 요약 미리보기부터 보여준다.
  function openDetailFromMyPage(kind: ResultTab, id: string) {
    const query = clearDetailQuery(new URLSearchParams(behindMyPage ? location.search : new URL(lastExplorerPath(), window.location.origin).search))
    const search = kind === 'complexes' ? setComplexIdQuery(query, id) : setAnnouncementIdQuery(query, id)
    const state = { mypageReturn: route.pathname + route.search }
    // 모바일 공고 상세는 마이페이지 위에 열리므로, 닫으면 누른 줄로 초점이 돌아간다.
    const pressed = document.activeElement
    if (mobile && kind === 'announcements' && pressed instanceof HTMLElement && pressed !== document.body) announcementDetailOpenerRef.current = pressed
    if (kind === 'complexes') {
      beforeMyPageDetailRef.current ??= settledCamera()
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

  /** 모바일에서 공고·최근 본 단지로 가기 전에 지역 단지 시트를 펴 두었는지 */
  const regionSheetOpenRef = useRef(false)
  const selectResultTab = useCallback((tab: ResultList) => {
    closeStreetView('USER_CLOSED', false)
    mobileDetailListModeRef.current = null
    if (showingComplexSummary) closeDetail()
    if (activeResultTab === 'complexes' || !showListPage) regionSheetOpenRef.current = showListPage
    setListPanelMode('open')
    if (integratedSearchActive) pendingListTriggerFocusRef.current = tab
    closeSearch()
    if (tab === 'announcements') setAnnouncementListRequested(true)
    setActiveResultTab(tab)
  }, [integratedSearchActive, closeStreetView, showingComplexSummary, closeDetail, closeSearch, activeResultTab, showListPage])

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
    // 검색 결과는 자리를 이미 알지만, 상세 패널이 나온 뒤에 옮겨야 마커가 패널 뒤로 숨지 않는다.
    if (!isMobileViewport() && complexDetail.status === 'loading') return
    const searchItem = selectedSearchComplex?.id === pending.id ? selectedSearchComplex : null
    const target = searchItem?.latitude != null && searchItem.longitude !== null
      ? { latitude: searchItem.latitude, longitude: searchItem.longitude }
      : toDetailMapTarget(complexDetail.detail)
    if (!target) {
      return
    }
    pendingDetailCameraRef.current = null
    if (pending.onlyIfCovered && !isMarkerCovered(mapWorkspaceRef.current, pending.id)) return
    const currentZoom = viewportRef.current?.zoom ?? 0
    const camera = {
      ...target,
      zoom: pending.onlyIfCovered ? currentZoom : Math.max(isMobileViewport() ? 12.2 : COMPLEX_FOCUS_ZOOM, currentZoom),
      screenOffset: detailScreenOffset(mapWorkspaceRef.current),
    }
    if (pending.returns) rememberMap(camera)
    setMapCameraTarget(camera)
    setCameraRequestId((current) => current + 1)
  }, [complexDetail, detailCameraRevision, selectedSearchComplex, showingComplexSummary, rememberMap])
  // 모바일 요약 카드에서는 지도를 함께 본다. 카드를 닫아도 보던 지도에 머문다.
  useLayoutEffect(() => { if (showingComplexSummary) forgetMapBefore() }, [showingComplexSummary, complexDetail, forgetMapBefore])

  // 필터를 바꾸면 같은 화면의 마커를 다시 거르는 것이므로, 남는 마커는 그대로 두고 새 마커도 등장 효과 없이 바꾼다.
  const [animateMarkerEntry, setAnimateMarkerEntry] = useState(true)
  const provinceCode = boundaryRegionCode?.length === 2 ? boundaryRegionCode : null
  const mapRequestContextKey = `${mobile ? 'MOBILE' : 'DEFAULT'}|${complexFiltersKey}|${provinceCode ?? ''}`
  const previousMapFiltersKeyRef = useRef(mapRequestContextKey)
  const previousMapRegionRef = useRef(boundaryRegionCode)
  useLayoutEffect(() => {
    // 지역을 고르면 지도가 곧 그리로 옮겨 가 새 자료를 받는다. 옮기기 전 범위로 먼저 받으면 더 넓은 지역의 수가 끼어들었다 사라진다.
    const mapWillMove = boundaryRegionCode !== null && previousMapRegionRef.current !== boundaryRegionCode
    previousMapRegionRef.current = boundaryRegionCode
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
        requestServerMap(viewport, complexFilters, provinceCode)
      }, mapWillMove ? 1_500 : 100)
    }
  }, [mapRequestContextKey, boundaryRegionCode, complexFilters, provinceCode, viewport, requestServerMap, cancelServerMapRequest])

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
      closeSearch()
      startTransition(() => {
        setListPanelMode('auto')
        setActiveResultTab('complexes')
      })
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
  }, [boundaryRegionCode, cancelServerMapRequest, location, navigate, prepareListEntry, cancelCurrentLocation, closeSearch])

  const interruptClusterTransition = useCallback(() => {
    if (!clusterTransitionRef.current) {
      return
    }
    transitionWaitingForIdleRef.current = true
    cancelServerMapRequest()
  }, [cancelServerMapRequest])

  const handleViewportChange = useCallback((nextViewport: ViewportSnapshot) => {
    headingRef.current = null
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
      const outcome = requestServerMap(nextViewport, complexFilters, provinceCode)
      if (outcome === 'applied') {
        setAnimateMarkerEntry(false)
      }
      if (clusterTransitionRef.current && (outcome === 'applied' || outcome === 'ignored')) {
        finishClusterTransition()
      }
      // 지도가 멈추면(idle) 기다리지 않고 바로 핀을 받는다. 이어서 또 움직이면 앞 요청은 위에서 취소된다.
    }, 0)
  }, [cancelServerMapRequest, complexFilters, provinceCode, finishClusterTransition, requestServerMap])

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
    const leaveSearch = () => {
      if (!integratedSearchActive) return
      leftSearchRef.current = { key: location.key, camera: settledCamera() }
    }
    if (item.type === 'SUBWAY_STATION' || (item.type === 'REGION' && item.regionCode === null)) {
      if (item.latitude !== null && item.longitude !== null) {
        leaveSearch()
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
      } else leaveSearch()
      const query = setRegionBoundaryCode(clearDetailQuery(new URLSearchParams(location.search)), code)
      if (integratedSearchActive) setAwaitedRegion(parseRegionBoundaryCode(query))
      navigate({ pathname: location.pathname, hash: location.hash, search: toSearchString(query) }, {
        replace: code === boundaryRegionCode,
        state: clearDetailHistoryState(location.state),
      })
      return
    }
    if (item.type === 'ANNOUNCEMENT') {
      openAnnouncementDetail(item.id, 'search')
      return
    }
    setSelectedSearchComplex(item)
    openComplexDetail(item.id, 'search')
  }, [boundaryRegionCode, location, navigate, openAnnouncementDetail, openComplexDetail, closeStreetView, prepareListEntry, cancelCurrentLocation, integratedSearchActive, settledCamera])
  useEffect(() => {
    return () => {
      if (viewportTimerRef.current !== null) {
        window.clearTimeout(viewportTimerRef.current)
      }
    }
  }, [])

  if (returningMap && returningMap.until !== serverMapState.applied) setReturningMap(null)
  const appliedMap = returningMap?.shown ?? serverMapState.applied
  const serverMapResult = appliedMap?.result ?? null
  const aggregateMapResult = serverMapResult?.representation === 'AGGREGATE'
    ? serverMapResult
    : null
  const mapItems = serverMapResult?.representation === 'INDIVIDUAL'
    ? serverMapResult.nodes
    : EMPTY_MAP_ITEMS
  const aggregateMapActive = aggregateMapResult !== null
  useEffect(() => { aggregateMapShownRef.current = aggregateMapActive }, [aggregateMapActive])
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
  // 공고를 보는 동안에는 지도에 그 공고가 모집하는 단지만 보인다. 넓게 흩어져 있어도 지역 묶음으로 뭉치지 않는다.
  const readyAnnouncementComplexes = useMemo(() => {
    const complexes = announcementDetail.status === 'ready' && announcementDetail.detail
      ? recruitingComplexes(announcementDetail.detail) : []
    return complexes.length > 0 ? complexes : null
  }, [announcementDetail])
  // 다른 공고로 바꾸는 동안에는 앞 공고의 단지를 그대로 둔다. 잠깐 모든 단지를 그렸다가 다시 지우지 않는다.
  const [shownAnnouncementComplexes, setAnnouncementComplexes] = useState(readyAnnouncementComplexes)
  if (announcementDetail.status !== 'loading' && shownAnnouncementComplexes !== readyAnnouncementComplexes) setAnnouncementComplexes(readyAnnouncementComplexes)
  // 단지를 보고 그 공고로 돌아올 때도, 자료가 다시 오기 전의 다른 마커가 끼어들지 않게 한다.
  const [lastRecruiting, setLastRecruiting] = useState<{ readonly announcementId: string; readonly complexes: readonly LocatedComplex[] } | null>(null)
  if (readyAnnouncementComplexes && announcementDetail.announcementId !== null && lastRecruiting?.complexes !== readyAnnouncementComplexes) {
    setLastRecruiting({ announcementId: announcementDetail.announcementId, complexes: readyAnnouncementComplexes })
  }
  const announcementComplexes = shownAnnouncementComplexes
    ?? (detailLocation.kind === 'announcement' && lastRecruiting?.announcementId === detailLocation.announcementId ? lastRecruiting.complexes : null)
  const markers = useMemo(
    () => requestBlocked && !announcementComplexes
      ? []
      : toNaverMapMarkers(
          announcementComplexes ?? mapItems,
          selectedComplexId,
          highlightedComplexIds,
          complexDetail.detail,
          selectedSearchComplex,
        ),
    [
      announcementComplexes,
      complexDetail.detail,
      highlightedComplexIds,
      mapItems,
      requestBlocked,
      selectedComplexId,
      selectedSearchComplex,
    ],
  )
  useEffect(() => {
    if (!openListWhenEmptyRef.current || complexResults.status !== 'ready') return
    openListWhenEmptyRef.current = false
    if (complexResults.totalCount === 0) setListPanelMode('open')
  }, [complexResults.status, complexResults.totalCount])
  // 공고가 오기 전의 빈 목록은 비교가 끝난 것이 아니다.
  const comparingList = conditionsCompared && (announcementResults.state.status === 'idle' || announcementResults.loading || conditionList.status === 'loading' || conditionList.rechecking)
  // 지역을 골랐으면 지도에 걸친 옆 지역 단지까지 세지 않고, 목록에 나올 그 지역의 단지 수를 쓴다.
  const complexFilterResultCountLabel = boundaryRegionCode !== null
    ? complexResults.totalCount === null ? undefined : `${complexResults.totalCount.toLocaleString('ko-KR')}곳`
    : mapFilterResultCountLabel({
        aggregateMapActive,
        requestBlocked,
        serverMapResult,
      })
  // 단지가 없는 지역은 '0곳'으로 자리를 차지하지 않게 뺀다.
  const aggregateMarkers = useMemo(() => (aggregateMapResult?.nodes ?? []).filter((node) => node.uniqueComplexCount > 0), [aggregateMapResult])
  // 지역을 골랐으면 단지 목록이 0곳임을 알린다. 지도만 보는 동안에는 비어 있는 까닭을 지도 위에서 알린다.
  const mapEmptiedByFilters = boundaryRegionCode === null && !announcementComplexes && !requestBlocked
    && complexFiltersKey !== searchFiltersSignature({}) && serverMapState.status !== 'error'
    && (aggregateMapResult ? aggregateMarkers.length === 0 : serverMapResult !== null && mapItems.length === 0)
  // 모바일에서는 카드나 목록 바깥의 지도를 누르면 닫힌다.
  const dismissMobileSheet = () => {
    if (!mobile) return
    if (showingComplexSummary) closeDetail()
    else if (showListPage && boundaryRegionCode !== null && activeResultTab === 'complexes') setListPanelMode('collapsed')
  }
  const naverMapProps: NaverMapProps = aggregateMapResult !== null && !announcementComplexes
    ? {
        markerHoverAnalytics,
        aggregateMarkers: aggregateMarkers,
        animateMarkerEntry,
        cameraRequestId,
        cameraTarget: mapCameraTarget,
        dataBusy: serverMapState.status === 'loading',
        onAggregateMarkerSelect: selectAggregateMarker,
        onTransitionInterrupt: interruptClusterTransition,
        onUserInteraction: handleMapInteraction,
        onBackgroundSelect: dismissMobileSheet,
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
        onUserInteraction: handleMapInteraction,
        onBackgroundSelect: dismissMobileSheet,
        onViewportChange: handleViewportChange,
        representation: 'INDIVIDUAL',
        transitioning: clusterTransitioning,
        visibleCenterOffset: () => visibleCenterOffset(mapWorkspaceRef.current),
      }
  // 상세 영역은 로딩 문구를 띄우기 전까지 직전 화면을 유지한다. 단지↔공고 전환도 한 화면으로 다룬다.
  // 주소로 바로 연 공고는 목록의 탭이 맞춰진 뒤에 목록과 함께 보인다. 먼저 보이면 목록이 열릴 때 상세가 옆 칸으로 밀려난다.
  const entryPhase = announcementDetail.announcementId === entryAnnouncementId ? announcementDetail.detail?.listPhase ?? 'NONE' : 'NONE'
  const awaitsEntryTab = entryPhase !== 'NONE' && announcementClosed !== (entryPhase === 'CLOSED')
  const detailState = useMemo(
    () => ({ complexDetail, announcementDetail: awaitsEntryTab ? { ...announcementDetail, detail: null, status: 'loading' as const } : announcementDetail }),
    [announcementDetail, awaitsEntryTab, complexDetail],
  )
  const detailView = useDelayedLoadingView(
    detailState,
    complexDetail.status === 'loading' || detailState.announcementDetail.status === 'loading',
    complexDetail.status !== 'closed' || announcementDetail.status !== 'closed',
  )
  // 주소가 가리키는 상세가 화면에 나온 뒤에, 닫을 때는 상세가 걷힌 뒤에 돌아가기 버튼을 바꾼다. 먼저 바꾸면 보이던 상세의 제목이 옆으로 밀린다.
  const shownComplex = detailView.complexDetail
  const shownAnnouncement = detailView.announcementDetail
  const showsLocationDetail = detailLocation.kind === 'complex' ? shownComplex.status !== 'closed' && shownComplex.complexId === detailLocation.complexId
    : detailLocation.kind === 'announcement' ? shownAnnouncement.status !== 'closed' && shownAnnouncement.announcementId === detailLocation.announcementId
      : shownComplex.status === 'closed' && shownAnnouncement.status === 'closed'
  const locationBackTarget = detailReturnFocusStack.at(-1)
  const [heldBackTarget, setHeldBackTarget] = useState(locationBackTarget)
  if (showsLocationDetail && heldBackTarget !== locationBackTarget) setHeldBackTarget(locationBackTarget)
  const shownBackTarget = showsLocationDetail ? locationBackTarget : heldBackTarget
  const [heldMyPageReturn, setHeldMyPageReturn] = useState(mypageReturn !== null)
  if (showsLocationDetail && heldMyPageReturn !== (mypageReturn !== null)) setHeldMyPageReturn(mypageReturn !== null)
  const returnsToMyPage = showsLocationDetail ? mypageReturn !== null : heldMyPageReturn
  const summary = detailView.complexDetail
  const hasDetail = detailView.complexDetail.status !== 'closed'
    || detailView.announcementDetail.status !== 'closed'
  // PC에서는 마이페이지에서 고른 상세가 준비될 때까지 마이페이지를 두었다가 한 번에 바꾼다.
  // 모바일 상세는 화면을 다 덮으므로 아래에 그대로 두고, 닫으면 보던 자리에서 바로 이어 본다.
  const leavingMyPage = !onMyPageRoute && mypageReturn !== null && activeResultTab === 'mypage'
    && (mobile ? detailLocation.kind !== 'none' && !showingComplexSummary : !(hasDetail && showsLocationDetail))
  // 로고·뒤로가기처럼 페이지 밖에서 /mypage를 벗어나도 마이페이지 화면을 닫고, 들어가기 전에 보던 목록을 다시 보인다.
  useLayoutEffect(() => {
    if (onMyPageRoute || leavingMyPage || activeResultTab !== 'mypage') return
    const before = mypageReturn === null ? beforeMyPageRef.current : null
    if (before || mypageReturn !== null) setListInstant(true)
    setActiveResultTab(before?.tab ?? 'complexes')
    setListPanelMode(before?.mode ?? 'collapsed')
  }, [onMyPageRoute, leavingMyPage, activeResultTab, mypageReturn])
  // 마이페이지는 한 번에 덮고 걷는다. 걷은 자리의 목록이나 상세가 옆에서 밀려 들어오지 않게 한다.
  useEffect(() => {
    if (!listInstant) return
    const timer = window.setTimeout(() => setListInstant(false), 100)
    return () => window.clearTimeout(timer)
  }, [listInstant])
  // 설치 안내는 단지나 공고를 한 번 열어 본 뒤에만 권한다. 그전에는 어디부터 볼지 알려 준다.
  const [announcementPosition, setAnnouncementPosition] = useState<AnnouncementReadingPosition | null>(null)
  if (!hasDetail && announcementPosition) setAnnouncementPosition(null)
  const [openedDetail, setOpenedDetail] = useState(false)
  if (hasDetail && !openedDetail) setOpenedDetail(true)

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

  const regionLabel = shortRegionName(selectedRegionName.replace(/ 전체$/, ''))
  // 단지 수와 나란히 적는 이름은 보이는 목록의 지역이다.
  const listedRegionLabel = shortRegionName(complexView.regionName.replace(/ 전체$/, ''))
  const announcementRegionName = announcementFilters.regionCode ? findRegionBoundaryName(announcementFilters.regionCode) : null
  const widerRegionCode = boundaryRegionCode === null ? null : parentRegionCode(boundaryRegionCode)
  const widerRegionName = widerRegionCode === null ? null : findRegionBoundaryName(widerRegionCode)
  const widerRegion = widerRegionCode === null || widerRegionName === null ? null
    : { name: shortRegionName(widerRegionName).split(' ').at(-1)!, open: () => changeBoundarySelection(widerRegionCode) }
  const regionTitle = <span className="housing-results__region-title">
    <span title={complexView.regionName}>{mobile ? listedRegionLabel.split(' ').at(-1) : listedRegionLabel}</span>
    {' '}
    <span>단지{complexResults.totalCount !== null && ` ${complexResults.totalCount.toLocaleString('ko-KR')}곳`}</span>
  </span>
  // 지도에서 고른 지역과 공고 필터에서 고른 지역. 같으면 한 번만 보인다.
  // 곧 단지 목록으로 바뀔 동안에는 없던 줄을 끼워 공고를 밀지 않는다.
  const announcementScopeRegions = [
    ...(boundaryRegionCode === null || (holdsFrontList && !frontListInRegion) ? [] : [{ code: boundaryRegionCode, name: regionLabel }]),
    ...(announcementRegionName === null || announcementFilters.regionCode === boundaryRegionCode ? []
      : [{ code: announcementFilters.regionCode!, name: shortRegionName(announcementRegionName) }]),
  ]
  // 넓은 화면은 목록 위에 두고, 작은 화면은 목록과 함께 올려 공고 카드를 가리지 않게 한다.
  const conditionBanner = !announcementView.closed && <ConditionListBanner items={announcementResults.state.items} results={conditionList.results} loading={comparingList} error={conditionList.status === 'error'} onRetry={conditionList.retry}
    hasMore={announcementResults.state.hasNext} filtering={filteringMatched} onToggleFilter={toggleMatched} quiet={!mobile && announcementDetail.status !== 'closed'} />
  // 기본 정렬(마감 임박순)은 주소에 남기지 않는다.
  const changeAnnouncementSort = (sort: AnnouncementSearchFilters['sort']) => {
    const { sort: _sort, ...rest } = announcementFilters
    applyAnnouncementFilters(sort === 'DEADLINE' ? rest : { ...rest, sort })
  }
  const changeAnnouncementView = (calendar: boolean) => {
    setCalendarOpen(calendar)
    if (calendar && announcementGrouping !== 'schedule') changeAnnouncementSort('DEADLINE')
  }
  const browseUnplacedAnnouncements = () => {
    if (unplacedFilters === null) return
    applyAnnouncementFilters({ ...unplacedFilters, sort: announcementFilters.sort })
    prepareListEntry('region_label')
    selectResultTab('announcements')
  }
  useEffect(() => {
    // 접수마감 목록에서 넘어오는 동안은 아직 비교하지 않은 목록이라 맞는 공고가 없다고 정하지 않는다.
    if (onlyMatched !== 'if-found' || announcementClosed || !conditionsCompared || comparingList || conditionList.status === 'error' || !announcementResults.state.items.length) return
    setOnlyMatched(announcementResults.state.items.some((item) => conditionList.results.get(item.announcementId)?.eligibleInRegion))
  }, [onlyMatched, announcementClosed, conditionsCompared, comparingList, conditionList, announcementResults.state.items])
  /** 공고 상세에서 맞는 유형이 없을 때, 상세를 닫고 내 조건에 맞는 공고만 남긴 목록을 연다. 뒤로 가면 보던 공고로 돌아온다. */
  const browseMatchedAnnouncements = () => {
    const query = setAnnouncementSearchFilters(clearDetailQuery(new URLSearchParams(location.search)), withAnnouncementPhase(announcementFilters, false))
    navigate({ hash: location.hash, pathname: location.pathname, search: toSearchString(query) }, { state: { ...withRecentComplexPreview(clearDetailHistoryState(location.state), null), browsedFromDetail: true } })
    setOnlyMatched('if-found')
    prepareListEntry('announcement_detail')
    selectResultTab('announcements')
  }
  const openRegionComplexes = () => { prepareListEntry('region_label'); selectResultTab('complexes') }
  const regionControl = (presentation: 'header' | 'collapsed') => boundaryRegionCode !== null && (
              <RegionBoundaryControl presentation={presentation} swipeable={mobile}
                listExpanded={showListPage && activeResultTab === 'complexes'}
                onOpenList={openRegionComplexes}
                name={listedRegionLabel}
                shortName={mobile ? listedRegionLabel.split(' ').at(-1)! : listedRegionLabel}
                complexCount={complexResults.totalCount}
                status={boundaryState.status}
                canRecenter={findRegionBounds(boundaryRegionCode) !== null || (selectedBoundarySearchItem?.latitude != null && selectedBoundarySearchItem?.longitude != null)}
                onRecenter={() => { captureProductEvent('region_boundary_action', { operation: 'recenter' }); focusBoundary(boundaryRegionCode) }}
                onClear={() => { captureProductEvent('region_boundary_action', { operation: 'clear' }); changeBoundarySelection(null) }}
                onRetry={() => { captureProductEvent('exploration_retry_clicked', { surface: 'region_boundary' }); boundaryState.retry() }}
              />
  )
  const selectedAnnouncementId = detailLocation.kind === 'announcement'
    ? detailLocation.announcementId
    : null
  const openedInSearch = useMemo(() => detailLocation.kind === 'complex' ? { type: 'COMPLEX', id: detailLocation.complexId } as const
    : detailLocation.kind === 'announcement' ? { type: 'ANNOUNCEMENT', id: detailLocation.announcementId } as const : null, [detailLocation])
  const mapTabActive = !(showListPage && activeResultTab !== 'complexes')
  const showResultPage = !streetView.active && (integratedSearchActive || showListPage)
  // 목록 옆에 열린 상세를 닫을 때만 필터 줄의 자리가 바뀐다.
  const [detailBesideList, setDetailBesideList] = useState(false)
  if (hasDetail && detailBesideList !== showResultPage) setDetailBesideList(showResultPage)
  const mapOnlyVisible = detailLocation.kind === 'none' && !hasDetail && !showResultPage && !streetView.active
  // 상세 주소로 바로 들어온 사람에게는 지도 카드가 쓸 공고를 미리 묻지 않는다.
  const [mapSeen, setMapSeen] = useState(false)
  if (mapOnlyVisible && !mapSeen) setMapSeen(true)

  /** 보고 있는 메뉴를 다시 눌렀을 때. PC는 옆 목록을 접고, 한 화면인 모바일은 맨 위로 올린다. */
  function pressCurrentTab(list: HTMLElement | null) {
    if (!mobile) return collapseResults()
    list?.scrollTo?.({ top: 0, behavior: window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth' })
  }

  function collapseResults() {
    mobileDetailListModeRef.current = null
    if (mobile && regionSheetOpenRef.current && boundaryRegionCode !== null && (activeResultTab === 'announcements' || activeResultTab === 'recent')) {
      setActiveResultTab('complexes')
      return
    }
    pendingListTriggerFocusRef.current = activeResultTab
    setListPanelMode('collapsed')
    if (!onMyPageRoute) return
    beforeMyPageRef.current = null
    navigate({ pathname: '/explore' }, { replace: true })
  }
  function backFromResults() {
    collapseResults()
    // 공고 상세에서 다른 공고를 찾아온 목록이면 지도에 멈추지 않고 보던 공고로 돌아간다.
    if (location.state?.browsedFromDetail) navigate(-1)
  }
  // 모바일의 공고와 최근 본 단지는 지도를 덮는 화면이다. 뒤로 가면 사이트를 떠나지 않고 지도로 돌아간다.
  useBackToClose(mobile && showListPage && detailLocation.kind === 'none' && (activeResultTab === 'announcements' || activeResultTab === 'recent'), backFromResults)

  const complexDetailLayer = <ComplexDetailLayer
    returnToMyPage={returnsToMyPage}
    mobile={mobile}
    streetView={streetViewSupported && !mobile ? streetView : undefined}
    state={detailView.complexDetail}
    chosenTarget={announcementPosition}
    onClose={closeDetail}
    backTarget={shownBackTarget}
    onBack={returnToDetail}
    onBackToSummary={mobile && recentPreview?.expanded && recentPreview.complexId === complexDetail.complexId
      && detailReturnFocusStack.length === 0 ? returnToComplexSummary : undefined}
    onOpenAnnouncement={(id) => {
      // 단지가 많은 공고에서도 보던 단지를 다시 찾지 않게, 그 단지의 시·군·구를 고른 채로 연다.
      const address = complexDetail.detail?.address
      const district = districtOfAddress(address?.roadAddress ?? address?.regionName ?? null)
      setAnnouncementPosition((current) => current?.announcementId === id ? current : { announcementId: id, target: null, district, scrollTop: 0,
        ...(complexDetail.complexId ? { fromComplexId: complexDetail.complexId } : {}) })
      openAnnouncementDetail(id, 'detail')
    }}
    onRetry={() => { captureProductEvent('exploration_retry_clicked', { surface: 'detail' }); setDetailRetryRevision((current) => current + 1) }}
  />

  return (
    <div className={`housing-explorer${hasDetail ? ' has-detail' : ''}${showResultPage ? ' has-results-page' : ''}${integratedSearchActive ? ' is-searching' : ''}${streetView.active ? ' has-street-view' : ''}${showListPage && activeResultTab === 'mypage' ? ' has-mypage' : ''}`}
      data-list-instant={listInstant || undefined} data-from-mypage={(!mobile && mypageReturn !== null) || undefined}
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
          {mobile && <button id="complexes-list-trigger" type="button" aria-label="지도"
            className={mapTabActive ? 'is-active' : undefined}
            aria-current={mapTabActive ? 'page' : undefined}
            onClick={() => { if (showListPage) collapseResults() }}>
            <Icon name="map" active={mapTabActive} />
            <span>지도</span>
          </button>}
          <button id="announcement-list-trigger" type="button"
            aria-controls="announcement-results-panel"
            aria-expanded={showListPage && shownResultTab === 'announcements'}
            className={showListPage && shownResultTab === 'announcements' ? 'is-active' : undefined}
            onClick={() => {
              if (showListPage && shownResultTab === 'announcements') pressCurrentTab(announcementResultsScrollRef.current)
              else { prepareListEntry('navigation'); selectResultTab('announcements') }
            }}>
            <Icon name="notice" active={showListPage && shownResultTab === 'announcements'} />
            <span aria-hidden="true">공고</span><span className="visually-hidden">공고 목록</span>
          </button>
          <button id="recent-list-trigger" type="button" aria-label="최근 본 단지" aria-controls="recent-results-panel"
            aria-expanded={showListPage && shownResultTab === 'recent'}
            className={showListPage && shownResultTab === 'recent' ? 'is-active' : undefined}
            onClick={() => {
              if (showListPage && shownResultTab === 'recent') pressCurrentTab(recentResultsScrollRef.current)
              else { prepareListEntry('navigation'); selectResultTab('recent') }
            }}>
            <Icon name="clock" active={showListPage && shownResultTab === 'recent'} />
            <span className="housing-navigation__multiline-label">최근 본<span className="housing-navigation__label-break" /> 단지</span>
          </button>
        </div>
      </nav>
      {(onMyPageRoute || leavingMyPage) && showListPage && activeResultTab === 'mypage' && <MyPageView
        onOpenComplex={(id) => openDetailFromMyPage('complexes', id)}
        onOpenAnnouncement={(id) => openDetailFromMyPage('announcements', id)}
        onBrowseAnnouncements={() => selectResultTab('announcements')}
        onClose={() => behindMyPage
          ? navigate({ pathname: location.pathname, hash: location.hash, search: location.search }, { state: location.state })
          : navigate(lastExplorerPath())} />}
      <div className="housing-browse-panel">
        <div className="housing-search-overlay" ref={searchOverlayRef}>
          <IntegratedSearch
            key={searchRevision}
            onActiveChange={handleSearchActiveChange}
            onSelect={handleIntegratedSearchSelect}
            openedResult={openedInSearch}
            awaitingRegion={awaitedRegion !== null}
            returns={searchReturns}
            repository={searchRepository}
            recruitingAnnouncements={recruitingInSearch}
            selectionControl={!mobile && !(showListPage && activeResultTab !== 'recent') && !integratedSearchActive && regionControl('collapsed')}
          />
        </div>
        <HousingResultsPanel visible={showListPage && activeResultTab !== 'mypage'} onCollapse={collapseResults}
          initialMobileHeightPercent={shownResultTab === 'complexes' && complexResults.status !== 'error' ? 38 : 50}
          mobilePage={shownResultTab !== 'complexes'}
          headerless={shownResultTab === 'announcements'}
          headerActions={shownResultTab === 'complexes' ? regionControl('header') : undefined}
          title={shownResultTab === 'recent' ? '최근 본 단지' : shownResultTab === 'complexes' ? regionTitle : '공고 목록'}>
          <div className="housing-results__browse">

            <div
              className="housing-results__panel"
              id="complex-results-panel"
              role="region"
              aria-label="단지 목록"
              hidden={shownResultTab !== 'complexes'}
            >
              <div
                ref={complexResultsScrollRef}
                className="housing-results__scroll"
                aria-busy={complexResults.status === 'loading' || complexResults.status === 'loading-more'}
              >
                {boundaryRegionCode !== null && (!mobile || complexResults.items.length === 0) && <ComplexRequestFeedback state={complexResults} onRetry={() => { captureProductEvent('exploration_retry_clicked', { surface: 'region_complex_list' }); retryComplexResults() }} />}
                {unplacedAnnouncementCount > 0 && complexResults.status !== 'loading' && <div className="housing-results__unplaced">
                  <ActionRow description="단지와 금액을 정리하고 있어 공고에서만 볼 수 있어요" onClick={browseUnplacedAnnouncements}>
                    모집 중인데 지도에 아직 없는 공고 {unplacedAnnouncementCount}건
                  </ActionRow>
                </div>}
                {boundaryRegionCode !== null && <ComplexResultContent
                  state={complexResults}
                  selectedComplexId={selectedComplexId}
                  highlightedComplexIds={highlightedComplexIds}
                  onSelect={openComplexDetail}
                  // 모바일은 목록과 지도를 번갈아 보므로, 목록에서 가리킨 단지를 지도에 펼치지 않는다.
                  onHover={mobile ? undefined : setCardHighlightedComplexId}
                  onCardRef={(complexId, node) => {
                    setComplexCardRef(complexCardRefsRef.current, complexId, node)
                  }}
                  regionName={complexView.regionName.replace(/ 전체$/, '')}
                  announcements={complexView.announcements}
                  widerRegion={widerRegion}
                  filters={complexView.filters}
                  onClearFilters={() => applyComplexFilters({ regionCode: boundaryRegionCode })}
                  notification={<NotificationInterestButton target={{ type: 'REGION', id: boundaryRegionCode, name: selectedRegionName.replace(/ 전체$/, '') }}
                    source="REGION_SEARCH" appearance="secondary" label={`${regionLabel} 새 공고 알림 받기`} />}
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
                    {complexResults.items.length.toLocaleString('ko-KR')}{complexResults.totalCount !== null && ` / ${complexResults.totalCount.toLocaleString('ko-KR')}`}곳
                  </span>
                  <Icon name="down" />
                </button>
              )}
            </div>

            <div className="housing-results__panel" id="recent-results-panel" role="region"
              aria-label="최근 본 단지" hidden={shownResultTab !== 'recent'}>
              <div ref={recentResultsScrollRef} className="housing-results__scroll">
                {recentComplexes.length > 0 && (
                  <ul id="recent-complexes" className="housing-results__list" data-flush>
                    {recentComplexes.map((recent) => <li key={recent.complexId}>
                      <HousingComplexCard complex={recentComplexCardData(recent)} selected={selectedComplexId === recent.complexId}
                        onSelect={(id) => openComplexDetail(id, 'recent')} />
                    </li>)}
                  </ul>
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
              hidden={shownResultTab !== 'announcements'}
            >
              <div className="housing-results__body">
                <AnnouncementFilterPanel
                  filters={announcementFilters}
                  onApply={applyAnnouncementFilters}
                  regionRepository={regionRepository}
                  resultCount={announcementResults.state.totalCount}
                  shownFiltersKey={announcementView.filtersKey}
                  tabs={<AnnouncementPhaseTabs
                    closed={announcementClosed}
                    panelId={ANNOUNCEMENT_LIST_PANEL_ID}
                    onChange={changeAnnouncementPhase}
                  />}
                />
                {announcementScopeRegions.length > 0 && <AnnouncementRegionScope regions={announcementScopeRegions}
                  selected={announcementFilters.regionCode ?? null}
                  onSelect={(regionCode) => applyAnnouncementFilters({ ...announcementFilters, regionCode })}
                  complexes={boundaryRegionCode === null ? null : { regionName: listedRegionLabel, count: complexResults.totalCount, onOpen: openRegionComplexes }} />}
                {!mobile && conditionBanner}
                <div
                  ref={announcementResultsScrollRef}
                  id={ANNOUNCEMENT_LIST_PANEL_ID}
                  role="tabpanel"
                  aria-labelledby={`${ANNOUNCEMENT_LIST_PANEL_ID}-tab-${announcementClosed ? 'closed' : 'open'}`}
                  className="housing-results__scroll"
                  aria-busy={announcementResults.state.status === 'loading'
                    || announcementResults.state.status === 'loading-more'}
                >
                  {mobile && conditionBanner && <div data-flush>{conditionBanner}</div>}
                  {announcementScopeNote(complexFilters, announcementFilters) && <p className="housing-results__note">{announcementScopeNote(complexFilters, announcementFilters)}</p>}
                  {!announcementView.closed && !(announcementView.state.status === 'ready' && announcementView.state.items.length === 0)
                    && <div data-flush><AnnouncementListToolbar calendar={announcementCalendar} sort={announcementFilters.sort}
                      onCalendarChange={changeAnnouncementView} onSortChange={changeAnnouncementSort} /></div>}
                  <AnnouncementResultContent
                    state={announcementView.state}
                    closed={announcementView.closed}
                    grouping={announcementView.grouping}
                    calendar={announcementView.calendar}
                    calendarPosition={calendarPosition}
                    onCalendarMove={setCalendarPosition}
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
                    onClearFilters={announcementView.narrowed ? () => applyAnnouncementFilters(announcementFiltersWithoutChoices) : null}
                  />
                  {filteringMatched && announcementView.state.hasNext && <Button size="sm" variant="secondary" onClick={loadMoreAnnouncements}
                    disabled={announcementView.state.status === 'loading-more'}>다음 공고도 불러와 확인하기</Button>}
                  {announcementView.state.items.length > 0 && announcementView.state.status !== 'error' && (
                    <div ref={announcementListEndRef} className="housing-results__list-end" role="status" aria-atomic="true">
                      {announcementView.state.status === 'loading-more'
                        ? '다음 공고를 불러오고 있어요.'
                        : !announcementView.state.hasNext && !announcementView.calendar ? '모든 공고를 확인했어요.' : null}
                      {!announcementView.state.hasNext && announcementFilters.regionCode
                        && <span>지역이 아직 적히지 않은 공고는 여기에 나오지 않아요.</span>}
                    </div>
                  )}
                  {announcementView.state.status === 'ready' && !announcementView.state.hasNext && announcementFilters.regionCode && (
                    <div className="housing-results__wider">
                      <Button size="sm" variant="secondary" onClick={() => applyAnnouncementFilters({ ...announcementFilters, regionCode: null })}>모든 지역 공고 보기</Button>
                    </div>
                  )}
                </div>
              </div>
            </div>
          </div>
        </HousingResultsPanel>
      </div>

      {mobile && !showListPage && !hasDetail && !integratedSearchActive && !streetView.active && regionControl('collapsed')}

      <main ref={mapWorkspaceRef} className="housing-map-workspace">
        {openedDetail ? <MobileInstallCard hidden={!mapOnlyVisible} /> : mobile && mapSeen && boundaryRegionCode === null && <RecruitingSummaryCard repository={repository}
          hidden={!mapOnlyVisible} onBrowse={() => { prepareListEntry('navigation'); selectResultTab('announcements') }} />}
        <div className="housing-map-filter" data-after-detail={(detailBesideList && !hasDetail) || undefined} hidden={streetView.active} inert={streetView.active}>
          <ComplexFilterToolbar
            filters={toolbarFilters}
            onApply={applyComplexFilters}
            regionRepository={regionRepository}
            resultCountLabel={complexFilterResultCountLabel}
          />
          {mapEmptiedByFilters && <EmptyMapNotice excludesUnknownAmounts={filtersByAmount(complexFilters)} onClearFilters={() => applyComplexFilters({})} />}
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
        {/* 요약 카드는 내용이 다 온 뒤 한 번에 올라온다. 오래 걸릴 때만 불러오는 중이라고 먼저 알린다. */}
        {showingComplexSummary && summary.status !== 'closed' && <HousingComplexSummarySheet
          complexId={summary.complexId}
          returnToMyPage={returnsToMyPage}
          recent={recentComplexes.find((recent) => recent.complexId === summary.complexId)}
          detail={summary.detail}
          status={summary.status}
          onExpand={expandComplexSummary}
          onClose={closeDetail}
          onRetry={() => { captureProductEvent('exploration_retry_clicked', { surface: 'detail' }); setDetailRetryRevision((current) => current + 1) }}
        />}
        <div className="housing-detail-stack" inert={behindMyPage} aria-hidden={behindMyPage || undefined}>
        {/* 닫을 때는 주소가 먼저 지워진다. 남은 자료로 상세를 한 번 더 그리면 닫는 화면 위로 번쩍 나타난다. */}
        {!showingComplexSummary && detailLocation.kind !== 'none' && complexDetailLayer}
        <AnnouncementDetailLayer
          position={announcementPosition}
          onLeave={setAnnouncementPosition}
          onComplexHover={setCardHighlightedComplexId}
          onDistrictChange={showAnnouncementComplexes}
          onBrowseMatched={browseMatchedAnnouncements}
          returnToMyPage={returnsToMyPage}
          mobile={mobile}
          state={detailView.announcementDetail}
          onClose={closeDetail}
          backTarget={shownBackTarget}
          onBack={returnToDetail}
          onOpenComplex={(id) => openComplexDetail(id, 'detail')}
          onRetry={() => { captureProductEvent('exploration_retry_clicked', { surface: 'detail' }); setDetailRetryRevision((current) => current + 1) }}
        />
        </div>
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
      <Icon name="left" />
    </button>
  )
}

function ComplexDetailLayer({ returnToMyPage, state, chosenTarget, onClose, onOpenAnnouncement, onRetry, backTarget, onBack, streetView, mobile, onBackToSummary }: {
  state: ComplexDetailState
  chosenTarget: AnnouncementReadingPosition | null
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
        <Icon name="left" size={24} />
      </button>
    : <DetailBackButton backTarget={backTarget} onBack={onBack} />
  return (
    <HousingDetailOverlay label="단지 상세" mobile={mobile} onClose={onClose} onPullDown={onBackToSummary}>
      {state.status === 'ready' && state.detail
        ? <HousingComplexDetailPanel
            returnToMyPage={returnToMyPage}
            key={state.detail.complexId}
            onShowMap={onBackToSummary}
            streetView={streetView}
            onEscape={streetView?.active ? () => streetView.close('USER_CLOSED', true, 'escape') : undefined}
            backButton={backButton}
            detail={toHousingComplexDetailData(state.detail)}
            chosenTarget={chosenTarget}
            onClose={onClose} onOpenAnnouncement={onOpenAnnouncement} />
        : <HousingDetailStatePanel returnToMyPage={returnToMyPage} kind="complex" id={state.complexId} backButton={backButton}
            status={state.status} errorMessage={state.errorMessage}
            onClose={onClose} onRetry={onRetry} />}
    </HousingDetailOverlay>
  )
}

function AnnouncementDetailLayer({ returnToMyPage, state, onClose, onOpenComplex, onRetry, backTarget, onBack, mobile, position, onLeave, onComplexHover, onDistrictChange, onBrowseMatched }: {
  onBrowseMatched: () => void
  onComplexHover: (complexId: string | null) => void
  onDistrictChange: (complexIds: readonly string[] | null) => void
  position: AnnouncementReadingPosition | null
  onLeave: (position: AnnouncementReadingPosition) => void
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
            initialPosition={position?.announcementId === state.detail.announcementId ? position : null}
            onLeave={onLeave}
            onComplexHover={onComplexHover}
            onDistrictChange={onDistrictChange}
            onBrowseMatched={onBrowseMatched}
            onClose={onClose} onOpenComplex={onOpenComplex} />
        : <HousingDetailStatePanel returnToMyPage={returnToMyPage} kind="announcement" id={state.announcementId} backButton={<DetailBackButton backTarget={backTarget} onBack={onBack} />}
            status={state.status} errorMessage={state.errorMessage} onClose={onClose} onRetry={onRetry} />}
    </HousingDetailOverlay>
  )
}

function AnnouncementResultContent({
  state,
  closed,
  grouping,
  calendar,
  calendarPosition,
  onCalendarMove,
  conditionResults,
  matchedIds,
  comparing,
  comparisonError,
  onComparisonRetry,
  selectedAnnouncementId,
  onSelect,
  onCardRef,
  onRetry,
  onClearFilters,
}: {
  state: AnnouncementResultsState
  /** 지역은 두고 고른 조건만 지운다. 고른 조건이 없으면 null */
  onClearFilters: (() => void) | null
  /** 접수마감 탭 */
  closed: boolean
  grouping: AnnouncementGrouping | null
  calendar: boolean
  calendarPosition: CalendarPosition | null
  onCalendarMove: (position: CalendarPosition) => void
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
      <div className="housing-results__state housing-results__state--waiting" role="status">
        <strong>공고 목록을 준비하고 있어요.</strong>
      </div>
    )
  }

  if (state.status === 'loading' && state.items.length === 0) {
    return (
      <div className="housing-results__state housing-results__state--waiting" role="status">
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
    if (onClearFilters) return (
      <div className="housing-results__state" role="status">
        <strong>조건에 맞는 {closed ? '마감 ' : ''}공고가 없어요.</strong>
        <span>고른 조건을 지우면 다른 공고를 볼 수 있어요.</span>
        <button type="button" onClick={onClearFilters}>조건 지우기</button>
      </div>
    )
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

  const renderItem = (announcement: AnnouncementListItem, events?: readonly AnnouncementCalendarEvent[]) => (
    <HousingAnnouncementCard
      announcement={toHousingAnnouncementCardData(announcement, events)}
      conditionLine={conditionLineOf(conditionResults?.get(announcement.announcementId))}
      selected={selectedAnnouncementId === announcement.announcementId}
      cardRef={(node) => onCardRef(announcement.announcementId, node)}
      onSelect={onSelect}
    />
  )

  return (
    <>
      {calendar ? <AnnouncementCalendarView items={items} position={calendarPosition} onMove={onCalendarMove} renderItem={renderItem} />
        : <AnnouncementDateGroupList items={items} grouping={grouping} renderItem={renderItem} />}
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
    <strong>불러온 공고 중에는 내 조건에 맞는 공고가 없어요</strong>
    <span>현재 불러온 목록에만 적용한 결과예요. 필터를 해제해 다른 공고도 확인해 주세요.</span>
  </div>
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
  onHover,
  onCardRef,
  regionName,
  announcements,
  widerRegion,
  filters,
  onClearFilters,
  notification,
}: {
  /** 단지가 없을 때 이 지역의 새 공고를 기다리는 버튼 */
  notification: ReactNode
  /** 지역은 두고 고른 조건만 지운다 */
  onClearFilters: () => void
  regionName: string
  /** 이 지역에서 모집 중인 공고. 공급정보를 아직 옮기지 못한 공고의 단지는 예전 금액을 보이고 있다. */
  announcements: readonly AnnouncementListItem[]
  /** 단지가 없을 때 대신 볼 더 넓은 지역 */
  widerRegion: { readonly name: string; readonly open: () => void } | null
  filters: ComplexSearchFilters
  state: ComplexResultsState
  selectedComplexId: string | null
  highlightedComplexIds: ReadonlySet<string>
  onSelect: (complexId: string) => void
  onHover?: (complexId: string | null) => void
  onCardRef: (complexId: string, node: HTMLElement | null) => void
}) {
  if (state.status === 'idle' || (state.status === 'loading' && state.items.length === 0)) {
    return (
      <div className="housing-results__state housing-results__state--waiting">
        <strong>단지를 불러오고 있어요.</strong>
        <span>검색한 지역의 단지를 확인하고 있어요.</span>
      </div>
    )
  }

  if (state.status === 'error' && state.items.length === 0) {
    return null
  }

  if (state.status === 'ready' && state.items.length === 0) {
    const filtered = searchFiltersSignature(filters) !== searchFiltersSignature({})
    return (
      <div className="housing-results__state">
        <strong>{regionName.split(' ').at(-1)}에는 {filtered ? '조건에 맞는' : '확인되는'} 단지가 없어요.</strong>
        <span>{widerRegion ? '지도에 보이는 단지는 옆 동네에 있어요.' : '다른 지역을 검색하거나 검색 조건을 바꿔 주세요.'}</span>
        {filtersByAmount(filters) && <span>금액을 모르는 단지는 뺐어요.</span>}
        {filtered && <button type="button" onClick={onClearFilters}>조건 지우기</button>}
        {notification}
        {widerRegion && <button type="button" onClick={widerRegion.open}>{widerRegion.name} 단지 보기</button>}
      </div>
    )
  }

  const note = filteredAmountNote(filters)
  return <>
    {note && <p className="housing-results__note">{note}</p>}
    {Boolean(filters.applicationStatuses?.length) && <p className="housing-results__note">새로 짓는 단지는 빠졌을 수 있어요. 공고도 함께 봐 주세요.</p>}
    {recruitmentSections(state.items).map(({ label, items }) => <Fragment key={label}>
      {!filters.applicationStatuses?.length && <p className="housing-results__group" data-flush>{label}</p>}
      <ul className="housing-results__list" aria-label={label}>
        {items.map((complex) => (
          <li key={complex.complexId}>
            <HousingComplexCard
              complex={toHousingComplexCardData(complex, undefined, regionName, hasPastAmounts(complex, announcements))}
              selected={selectedComplexId === complex.complexId}
              hovered={highlightedComplexIds.has(complex.complexId)}
              cardRef={(node) => onCardRef(complex.complexId, node)}
              onSelect={onSelect}
              onHover={onHover}
            />
          </li>
        ))}
      </ul>
    </Fragment>)}
  </>
}

function hasPastAmounts({ representativeAnnouncement }: ComplexListItem, announcements: readonly AnnouncementListItem[]) {
  return announcements.some(({ announcementId, supplyConfirmed }) => !supplyConfirmed && announcementId === representativeAnnouncement?.announcementId)
}

/** 지금 신청할 수 있는 집과 아닌 집을 나눈다. 모집하는 단지를 먼저 주는 서버 순서는 바꾸지 않는다. */
function recruitmentSections(items: readonly ComplexListItem[]) {
  const recruiting = items.filter(isRecruiting)
  return [
    { label: '모집 중인 단지', items: recruiting },
    { label: '지금은 모집하지 않는 단지', items: items.filter((item) => !isRecruiting(item)) },
  ].filter((section) => section.items.length > 0)
}

function isRecruiting({ representativeAnnouncement }: ComplexListItem) {
  return representativeAnnouncement?.applicationStatus === 'APPLYING' || representativeAnnouncement?.applicationStatus === 'BEFORE_APPLICATION'
}

/** 가격으로 좁힌 목록의 금액은 단지 상세의 가장 낮은 금액과 다를 수 있어, 무엇의 금액이고 무엇이 빠졌는지 알린다. */
function filteredAmountNote(filters: ComplexSearchFilters) {
  return filtersByAmount(filters) ? '고른 가격에 맞는 집의 금액이에요. 금액을 모르는 단지는 뺐어요.' : null
}

/** 지도에서 고른 조건은 공고 목록에 걸리지 않는다. 목록이 그대로인 까닭과 공고를 좁힐 방법을 알린다. */
function announcementScopeNote(map: ComplexSearchFilters, list: AnnouncementSearchFilters) {
  if (filtersByAmount(map) || map.minExclusiveArea != null || map.maxExclusiveArea != null) {
    return '지도에서 고른 가격과 면적은 단지에만 적용돼요. 공고는 열어서 금액을 확인해 주세요.'
  }
  const narrowed = (chosen: readonly string[] | undefined, applied: readonly string[] | undefined) =>
    Boolean(chosen?.length) && chosen!.some((value) => !applied?.includes(value))
  return narrowed(map.rentalTypes, list.rentalTypes) || narrowed(map.agencyCodes, list.agencyCodes)
    ? '지도 조건은 단지에만 적용돼요. 공고는 위 필터에서 골라 주세요.' : null
}

function filtersByAmount({ minDeposit, maxDeposit, minMonthlyRent, maxMonthlyRent }: ComplexSearchFilters) {
  return [minDeposit, maxDeposit, minMonthlyRent, maxMonthlyRent].some((value) => value != null)
}

function toNaverMapMarkers(
  complexes: readonly LocatedComplex[],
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
  const triggers = kind === 'mypage' ? [document.querySelector<HTMLElement>('.service-rail-account .service-login-link')]
    : kind === 'recent' ? [document.getElementById('recent-list-trigger')]
    : kind === 'announcements' ? [document.getElementById('announcement-list-trigger')]
    // 접힌 지역 표시가 있으면 그곳으로, 없으면 '지도' 메뉴로 돌아간다.
    : [document.getElementById('region-complex-list-trigger'), document.getElementById('complexes-list-trigger')]
  const target = triggers.find(isAvailableFocusTarget)
    ?? document.querySelector<HTMLInputElement>('.housing-search-overlay input[type="search"]')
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
