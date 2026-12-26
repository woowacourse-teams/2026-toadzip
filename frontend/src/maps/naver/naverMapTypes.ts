import type { ViewportSnapshot } from '../viewportPolicy.ts'
import type { MapBounds } from '../../housing/publicHousing.ts'
import type { MapMarkerPresentation } from '../mapMarkerPresentation.ts'
import type { RegionBoundary } from '../../housing/regionBoundary.ts'
import type { MarkerHoverAnalytics, MarkerHoverAttribution } from '../../analytics/markerHoverAnalytics'

export interface NaverMapComplexMarker extends MapMarkerPresentation {
  id: string
  highlighted?: boolean
  latitude: number
  longitude: number
  name: string
  selected?: boolean
}

export type NaverMapMarker = NaverMapComplexMarker

export interface NaverMapAggregateMarker {
  readonly expansionZoom: number
  readonly groupKey: string
  readonly groupLabel: string
  readonly latitude: number
  readonly longitude: number
  readonly nextStage: number
  readonly uniqueComplexCount: number
}

export interface NaverMapCameraTarget {
  readonly latitude: number
  readonly longitude: number
  /** Fit the complete region instead of applying center, zoom, or screenOffset. */
  readonly boundsMaxZoom?: number
  readonly bounds?: MapBounds
  readonly boundsPadding?: {
    readonly top: number
    readonly right: number
    readonly bottom: number
    readonly left: number
  }
  /** Target position relative to the map center, in pixels at the destination zoom. */
  readonly screenOffset?: { readonly x: number; readonly y: number }
  readonly zoom?: number
}

interface NaverMapCommonProps {
  markerHoverAnalytics?: MarkerHoverAnalytics
  cameraRequestId?: number
  cameraTarget?: NaverMapCameraTarget
  currentLocation?: { readonly latitude: number; readonly longitude: number } | null
  dataBusy?: boolean
  /** false면 새로 나타나는 마커도 등장 효과 없이 바로 바꾼다(필터 변경처럼 같은 화면을 다시 거를 때). */
  animateMarkerEntry?: boolean
  onMarkerHighlight?: (complexId: string | null) => void
  onMarkerSelect?: (complexId: string, hover?: MarkerHoverAttribution) => void
  onTransitionInterrupt?: () => void
  onUserInteraction?: () => void
  /** 마커가 아닌 지도 바탕을 눌렀을 때 */
  onBackgroundSelect?: () => void
  onViewportChange?: (viewport: ViewportSnapshot) => void
  regionBoundary?: RegionBoundary | null
  transitioning?: boolean
}

interface NaverMapAggregateProps extends NaverMapCommonProps {
  aggregateMarkers: readonly NaverMapAggregateMarker[]
  markers?: never
  onAggregateMarkerSelect: (marker: NaverMapAggregateMarker) => void
  representation: 'AGGREGATE'
  visibleCenterOffset?: never
}

interface NaverMapIndividualProps extends NaverMapCommonProps {
  aggregateMarkers?: never
  markers: readonly NaverMapMarker[]
  onAggregateMarkerSelect?: never
  representation: 'INDIVIDUAL'
  /** 패널에 가리지 않는 자리의 가운데가 지도 가운데에서 떨어진 거리(px). 묶음을 펼칠 때 쓴다. */
  visibleCenterOffset?: () => { readonly x: number; readonly y: number }
}

export type NaverMapProps =
  | NaverMapAggregateProps
  | NaverMapIndividualProps
