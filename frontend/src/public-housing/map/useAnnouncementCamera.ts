import { useCallback, useEffect, useRef, type RefObject } from 'react'
import { useNavigationType } from 'react-router'
import type { AnnouncementDetail } from '../../housing/publicHousing.ts'
import { findBoundsByRegionNames } from '../../housing/regionBoundaryCatalog.ts'
import type { NaverMapCameraTarget } from '../../maps/naver/NaverMap.tsx'
import type { ViewportSnapshot } from '../../maps/viewportPolicy.ts'
import { recruitingComplexes } from '../announcements/recruitingComplexes.ts'
import { boundaryScreenPadding, boundsOf, detailLayerSettled, isAtTarget, zoomToFit } from './mapFraming.ts'
import type { AppliedHousingMapResult } from './useHousingMapResults.ts'

/** 공고의 단지 한 곳을 보일 때, 주변 동네와 역이 함께 보이는 배율 */
const ANNOUNCEMENT_COMPLEX_ZOOM = 15

/**
 * PC에서 공고를 보는 동안 옆의 지도를 그 공고가 모집하는 단지로 옮기고, 닫으면 보던 자리로 되돌린다.
 * 모바일은 상세가 지도를 덮으므로 옮기지 않는다. 목록에서 연 단지도 `remember`로 자리를 맡기면 함께 되돌린다. 그 단지에서 지도를 더 둘러봤으면 보던 지도에 머문다.
 * 공고에서 단지로 건너갔다가 뒤로 오면, 건너가기 전에 보던 지도로 되돌린다.
 */
export function useAnnouncementCamera({ initialAnnouncementId, openAnnouncementId, detailClosed, ready, listOpening, mobile, workspaceRef, viewportRef, settledCamera, mapResultRef, moveCamera, onRestore }: {
  /** 공고 주소로 바로 들어왔을 때 처음 옮겨 갈 공고 */
  readonly initialAnnouncementId: string | null
  /** 지금 주소가 가리키는 공고. 단지 상세를 보는 중이거나 닫혔으면 null */
  readonly openAnnouncementId: string | null
  readonly detailClosed: boolean
  /** 다 불러온 공고 자료. 아직 오지 않았으면 null */
  readonly ready: AnnouncementDetail | null
  /** 공고 주소로 바로 들어와 옆에 목록을 여는 중인지 */
  readonly listOpening: boolean
  readonly mobile: boolean
  readonly workspaceRef: RefObject<HTMLElement | null>
  readonly viewportRef: RefObject<ViewportSnapshot | null>
  /** 돌아올 자리로 맡길 지금 지도. 옮겨 가는 중이면 옮겨 갈 자리이고, 지도가 아직 뜨지 않았으면 null */
  readonly settledCamera: () => NaverMapCameraTarget | null
  /** 지금 지도에 그릴 지역·단지 자료 */
  readonly mapResultRef: RefObject<AppliedHousingMapResult | null>
  readonly moveCamera: (target: NaverMapCameraTarget) => void
  /** 보던 자리로 되돌리기 시작할 때, 그 자리에서 보이던 자료를 알린다. */
  readonly onRestore: (result: AppliedHousingMapResult | null) => void
}) {
  const navigationType = useNavigationType()
  const awaited = useRef(initialAnnouncementId)
  /** 공고나 단지를 보려고 지도를 옮기기 전의 자리와 그때 보이던 자료 */
  const before = useRef<{ readonly camera: NaverMapCameraTarget; readonly result: AppliedHousingMapResult | null } | null>(null)
  const openId = useRef(openAnnouncementId)
  openId.current = openAnnouncementId
  /** 단지로 건너가기 전에 공고마다 보던 자리 */
  const leftAt = useRef(new Map<string, NaverMapCameraTarget>())
  const lastOpenId = useRef(openAnnouncementId)

  /** 단지를 보이려고 옮겨 둔 자리. 공고를 보고 있으면 null */
  const complexAt = useRef<NaverMapCameraTarget | null>(null)
  const remember = useCallback((complexTarget: NaverMapCameraTarget | null) => {
    complexAt.current = complexTarget
    const camera = settledCamera()
    if (camera) before.current ??= { camera, result: mapResultRef.current }
  }, [settledCamera, mapResultRef])

  const frame = useCallback((detail: AnnouncementDetail, complexIds: readonly string[] | null) => {
    const complexes = recruitingComplexes(detail)
    const located = complexIds === null ? complexes : complexes.filter(({ complexId }) => complexIds.includes(complexId))
    const bounds = boundsOf(located) ?? (complexIds === null ? findBoundsByRegionNames(detail.regionNames) : null)
    if (!bounds) return
    void detailLayerSettled(workspaceRef.current).then(() => {
      if (openId.current !== detail.announcementId) return
      remember(null)
      const padding = boundaryScreenPadding(workspaceRef.current)
      // 가장자리 단지의 마커 상자까지 화면에 들어오게 여백을 더 둔다.
      const zoom = located.length > 0
        ? zoomToFit(bounds, workspaceRef.current, { top: padding.top + 72, right: padding.right + 56, bottom: padding.bottom + 16, left: padding.left + 56 }, ANNOUNCEMENT_COMPLEX_ZOOM)
        : zoomToFit(bounds, workspaceRef.current, padding)
      moveCamera({
        latitude: (bounds.southWestLat + bounds.northEastLat) / 2,
        longitude: (bounds.southWestLng + bounds.northEastLng) / 2,
        zoom,
        screenOffset: { x: (padding.left - padding.right) / 2, y: (padding.top - padding.bottom) / 2 },
      })
    })
  }, [moveCamera, remember, workspaceRef])

  // 모집하는 단지가 모두 보이게 옮기고, 위치를 모르면 모집하는 지역을 보여 준다.
  // 옆에 목록을 여는 중이면 다 열릴 때까지 기다린다.
  useEffect(() => {
    if (listOpening || !ready || awaited.current !== ready.announcementId) return
    awaited.current = null
    if (!mobile) frame(ready, null)
  }, [ready, listOpening, mobile, frame])

  const restore = useCallback(() => {
    const previous = before.current
    const wanderedOff = complexAt.current !== null && viewportRef.current !== null && !isAtTarget(viewportRef.current, complexAt.current)
    before.current = null
    complexAt.current = null
    awaited.current = null
    if (!previous || wanderedOff) return
    onRestore(previous.result)
    moveCamera(previous.camera)
  }, [moveCamera, onRestore, viewportRef])

  // 뒤로 가기로 닫아도 되돌린다. 지역을 고르거나 검색해서 닫힌 것이면 그 지역으로 가는 이동을 막지 않는다.
  useEffect(() => {
    if (!detailClosed) return
    if (navigationType === 'POP') restore()
    before.current = null
  }, [detailClosed, navigationType, restore])

  useEffect(() => {
    const previousId = lastOpenId.current
    lastOpenId.current = openAnnouncementId
    if (openAnnouncementId !== null) complexAt.current = null
    if (detailClosed) {
      leftAt.current.clear()
    } else if (previousId !== null && openAnnouncementId === null) {
      const camera = settledCamera()
      if (camera) leftAt.current.set(previousId, camera)
    } else if (previousId === null && openAnnouncementId !== null && navigationType === 'POP') {
      const left = leftAt.current.get(openAnnouncementId)
      if (left) moveCamera(left)
    }
  }, [openAnnouncementId, detailClosed, navigationType, settledCamera, moveCamera])

  return {
    /** 공고를 연다. 단지 상세에서 넘어온 공고는 null로 알려 보고 있던 단지 위치를 지킨다. */
    follow: useCallback((announcementId: string | null) => { awaited.current = announcementId }, []),
    /** 공고 안에서 고른 지역의 단지로 옮긴다. */
    showComplexes: useCallback((complexIds: readonly string[] | null) => { if (!mobile && ready) frame(ready, complexIds) }, [mobile, ready, frame]),
    /** 단지로 지도를 옮기기 직전에, 닫으면 돌아올 지금 자리와 옮겨 갈 자리를 맡긴다. */
    remember,
    /** 상세를 닫아도 지금 보는 지도에 머문다. */
    forget: useCallback(() => { before.current = null }, []),
    /** 공고나 단지를 열기 전에 보던 자리로 되돌린다. */
    restore,
  }
}
