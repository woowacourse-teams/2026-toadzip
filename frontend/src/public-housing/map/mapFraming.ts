import { isMobileViewport } from '../../design-system/useMobileViewport'
import { COMPLEX_MARKER_HEIGHT } from '../../maps/naver/complexMarkerButton'
import type { NaverMapCameraTarget } from '../../maps/naver/NaverMap.tsx'
import type { ViewportSnapshot } from '../../maps/viewportPolicy.ts'
import type { MapBounds } from '../../housing/publicHousing.ts'
import type { LocatedComplex } from '../announcements/recruitingComplexes.ts'

const PROVINCE_MAX_ZOOM = 11
const PROVINCE_MIN_ZOOM = 7
// 네이버 지도 GL의 배율 0에서 세계 전체가 차지하는 픽셀
const MAP_WORLD_SIZE = 512

export function boundsOf(complexes: readonly LocatedComplex[]) {
  if (complexes.length === 0) return null
  const latitudes = complexes.map(({ latitude }) => latitude)
  const longitudes = complexes.map(({ longitude }) => longitude)
  return {
    southWestLat: Math.min(...latitudes), southWestLng: Math.min(...longitudes),
    northEastLat: Math.max(...latitudes), northEastLng: Math.max(...longitudes),
  }
}

function mercatorY(latitude: number) {
  return Math.log(Math.tan(Math.PI / 4 + latitude * Math.PI / 360))
}

/** 이 범위 전체가 목록과 필터에 가리지 않은 지도 안에 들어오는 배율 */
export function zoomToFit(bounds: MapBounds, workspace: HTMLElement | null, padding: ReturnType<typeof boundaryScreenPadding>, maxZoom = PROVINCE_MAX_ZOOM) {
  const map = workspace?.querySelector('.map-surface')?.getBoundingClientRect()
  const width = (map?.width ?? 0) - padding.left - padding.right
  const height = (map?.height ?? 0) - padding.top - padding.bottom
  if (width <= 0 || height <= 0) return maxZoom
  const spanX = (bounds.northEastLng - bounds.southWestLng) / 360
  const spanY = (mercatorY(bounds.northEastLat) - mercatorY(bounds.southWestLat)) / (2 * Math.PI)
  const zoom = Math.log2(Math.min(width / spanX, height / spanY) / MAP_WORLD_SIZE)
  return Math.min(maxZoom, Math.max(PROVINCE_MIN_ZOOM, zoom))
}

/** 검색창·필터·목록·상세가 가린 자리를 뺀 여백. 시·도 전체처럼 넓게 맞출 때 곧 닫힐 필터 창까지 피하면 지도가 너무 멀어지므로 뺄 수 있다. */
export function boundaryScreenPadding(workspace: HTMLElement | null, ignoreFilterPanel = false) {
  const padding = { top: 24, right: 24, bottom: 24, left: 24 }
  const map = workspace?.querySelector('.map-surface')?.getBoundingClientRect()
  if (!map || map.width <= 0 || map.height <= 0) {
    return padding
  }
  // Measure the anchored page shell, not the list's in-flight slide transform.
  const panels = workspace?.closest('.housing-explorer')?.querySelectorAll('.housing-browse-panel:has(.housing-results[aria-hidden="false"]), .housing-results[aria-hidden="false"]:not([data-page]), .housing-search-overlay, .housing-detail-layer:not([data-leaving]), .housing-map-filter [role="toolbar"]'
    + (ignoreFilterPanel ? '' : ', .housing-map-filter [data-topic]:not([data-leaving]), .housing-map-filter [role="dialog"]')) ?? []
  for (const panel of panels) {
    const style = window.getComputedStyle(panel)
    if (style.visibility === 'hidden' || style.display === 'none') {
      continue
    }
    const box = panel.getBoundingClientRect()
    // 시트는 아래에서 밀려 올라온다. 움직이는 중에도 다 올라온 자리로 잰다.
    const slide = panel.classList.contains('housing-results') ? Number.parseFloat(style.transform.split(',')[5] ?? '0') : 0
    const rect = new DOMRect(box.x, box.y - slide, box.width, box.height)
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
    if (panel.classList.contains('housing-results')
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

/** 우리가 옮겨 둔 자리에 지도가 그대로 있는지. 조금 밀린 것은 그대로로 본다. */
export function isAtTarget({ center, zoom }: ViewportSnapshot, target: NaverMapCameraTarget) {
  if (target.zoom !== undefined && Math.abs(zoom - target.zoom) > 0.05) return false
  const world = MAP_WORLD_SIZE * 2 ** zoom
  const x = (center.longitude - target.longitude) / 360 * world
  const y = (mercatorY(center.latitude) - mercatorY(target.latitude)) / (2 * Math.PI) * world
  const offset = target.screenOffset ?? { x: 0, y: 0 }
  return Math.abs(Math.hypot(x, y) - Math.hypot(offset.x, offset.y)) < 48
}

/** 검색창·목록·상세에 가리지 않는 지도의 가운데가 지도 가운데에서 떨어진 거리 */
export function visibleCenterOffset(workspace: HTMLElement | null) {
  const padding = boundaryScreenPadding(workspace, true)
  return { x: (padding.left - padding.right) / 2, y: (padding.top - padding.bottom) / 2 }
}

/** 목록이 열리며 상세 패널이 옆으로 밀리는 움직임이 끝날 때까지 기다린다. */
export async function detailLayerSettled(workspace: HTMLElement | null) {
  // 목록을 여는 상태가 화면에 반영되어야 움직임이 시작된다.
  await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)))
  const layer = workspace?.querySelector('.housing-detail-layer:not([data-leaving])')
  await Promise.allSettled(layer?.getAnimations?.().map((animation) => animation.finished) ?? [])
}

/** 고른 단지의 마커가 상세 패널에 조금이라도 가려졌는지 */
export function isMarkerCovered(workspace: HTMLElement | null, complexId: string) {
  const marker = workspace?.querySelector(`[data-map-complex-marker][data-complex-id="${CSS.escape(complexId)}"]`)?.getBoundingClientRect()
  const panel = workspace?.querySelector('.housing-detail-layer:not([data-leaving])')?.getBoundingClientRect()
  return Boolean(marker && panel && marker.left < panel.right && marker.right > panel.left)
}

export function detailScreenOffset(workspace: HTMLElement | null) {
  if (isMobileViewport()) {
    const map = workspace?.querySelector('.map-surface')?.getBoundingClientRect()
    const summary = workspace?.querySelector('[data-complex-summary]')?.getBoundingClientRect()
    if (!map || !summary || map.height <= 0 || summary.height <= 0) return undefined
    const controls = workspace?.closest('.housing-explorer')?.querySelectorAll('.housing-search-overlay, .housing-map-filter [role="toolbar"]') ?? []
    let top = map.top + 24
    for (const control of controls) top = Math.max(top, control.getBoundingClientRect().bottom + 16)
    // The SDK anchors the marker at its bottom; center the visible card, not its tip.
    const middle = (bottom: number) => (top + bottom + COMPLEX_MARKER_HEIGHT) / 2 - (map.top + map.height / 2)
    const above = Math.min(map.bottom - 24, summary.top - 16)
    if (above > top) return { x: 0, y: middle(above) }
    // 가로로 눕힌 휴대폰은 요약이 필터 줄까지 올라온다. 그 오른쪽에 남은 지도 가운데에 둔다.
    const left = summary.right + 16
    const right = map.right - 24
    return left < right ? { x: (left + right) / 2 - (map.left + map.width / 2), y: middle(map.bottom - 24) } : undefined
  }
  const map = workspace?.querySelector('.map-surface')?.getBoundingClientRect()
  const panel = workspace?.querySelector('.housing-detail-layer:not([data-leaving])')?.getBoundingClientRect()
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
