import { StrictMode, useState } from 'react'
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { MapMarkerPresentation } from '../mapMarkerPresentation.ts'
import type { RegionBoundary } from '../../housing/regionBoundary.ts'
import type { MarkerHoverAnalytics, MarkerHoverAttribution } from '../../analytics/markerHoverAnalytics'
import { WHEEL_ZOOM_RATE } from './mapWheelZoom.ts'
import NaverMap, {
  type NaverMapAggregateMarker,
  type NaverMapMarker,
} from './NaverMap.tsx'
import {
  loadNaverMapsSdk,
  NaverMapsSdkError,
  subscribeToNaverMapsAuthenticationFailure,
} from './loadNaverMapsSdk.ts'
import { markerWidth } from './complexMarkerButton.ts'
import { MARKER_HOVER_DELAY_MS } from './markerOverlays.ts'

vi.mock('./loadNaverMapsSdk.ts', async () => {
  const actual = await vi.importActual<
    typeof import('./loadNaverMapsSdk.ts')
  >('./loadNaverMapsSdk.ts')

  return {
    ...actual,
    loadNaverMapsSdk: vi.fn(),
    subscribeToNaverMapsAuthenticationFailure: vi.fn(),
  }
})

interface FakeSdk {
  setWheelZoomRate: ReturnType<typeof vi.fn>
  addListener: ReturnType<typeof vi.fn>
  autoResizeMap: ReturnType<typeof vi.fn>
  destroyMap: ReturnType<typeof vi.fn>
  emitDragStart: () => void
  emitIdle: () => void
  emitBackgroundClick: () => void
  emitInit: () => void
  mapboxOn: ReturnType<typeof vi.fn>
  mapboxOff: ReturnType<typeof vi.fn>
  fitBoundsMap: ReturnType<typeof vi.fn>
  fromCoordToOffset: ReturnType<typeof vi.fn>
  fromOffsetToCoord: ReturnType<typeof vi.fn>
  getBoundsMap: ReturnType<typeof vi.fn>
  getCenterMap: ReturnType<typeof vi.fn>
  getMaxZoomMap: ReturnType<typeof vi.fn>
  getMinZoomMap: ReturnType<typeof vi.fn>
  latLngConstructor: ReturnType<typeof vi.fn>
  mapConstructor: ReturnType<typeof vi.fn>
  markerConstructor: ReturnType<typeof vi.fn>
  markerInstances: Array<{
    setMap: ReturnType<typeof vi.fn>
    setPosition: ReturnType<typeof vi.fn>
    setZIndex: ReturnType<typeof vi.fn>
    setIcon: ReturnType<typeof vi.fn>
  }>
  markerSetMap: ReturnType<typeof vi.fn>
  markerSetZIndex: ReturnType<typeof vi.fn>
  maps: typeof naver.maps
  morphMap: ReturnType<typeof vi.fn>
  panToMap: ReturnType<typeof vi.fn>
  overlayConstructor: ReturnType<typeof vi.fn>
  overlayInstances: Array<{ setMap: ReturnType<typeof vi.fn> }>
  once: ReturnType<typeof vi.fn>
  removeListener: ReturnType<typeof vi.fn>
  setCurrentCenter: (latitude: number, longitude: number) => void
  setCurrentZoom: (zoom: number) => void
  setCenterMap: ReturnType<typeof vi.fn>
  setZoomMap: ReturnType<typeof vi.fn>
  stopMap: ReturnType<typeof vi.fn>
}

function createFakeSdk(): FakeSdk {
  let currentCenter = {
    latitude: 37.5666103,
    longitude: 126.9783882,
  }
  let currentZoom = 14
  const destroyMap = vi.fn()
  const setWheelZoomRate = vi.fn()
  const autoResizeMap = vi.fn()
  const panToMap = vi.fn((coordinate: unknown) => {
    currentCenter = coordinate as typeof currentCenter
  })
  const morphMap = vi.fn((coordinate: unknown, zoom: number) => {
    currentCenter = coordinate as typeof currentCenter
    currentZoom = zoom
  })
  const setCenterMap = vi.fn((coordinate: unknown) => {
    currentCenter = coordinate as typeof currentCenter
  })
  const setZoomMap = vi.fn((zoom: number) => {
    currentZoom = zoom
  })
  const fitBoundsMap = vi.fn()
  const getCenterMap = vi.fn(() => ({
    lat: () => currentCenter.latitude,
    lng: () => currentCenter.longitude,
  }))
  const getBoundsMap = vi.fn(() => ({
    getNE: () => ({ lat: () => 37.7, lng: () => 127.1 }),
    getSW: () => ({ lat: () => 37.5, lng: () => 126.8 }),
  }))
  const getMaxZoomMap = vi.fn(() => 21)
  const getMinZoomMap = vi.fn(() => 6)
  const markerSetMap = vi.fn()
  const markerSetZIndex = vi.fn()
  const markerInstances: FakeSdk['markerInstances'] = []
  const overlayInstances: FakeSdk['overlayInstances'] = []
  const overlayConstructor = vi.fn()
  class FakeOverlayView {
    map: naver.maps.Map | null = null
    constructor() { overlayConstructor(); overlayInstances.push(this) }
    onAdd() {}
    onRemove() {}
    draw() {}
    getMap() { return this.map }
    getPanes() { return { overlayLayer: document.body } }
    getProjection() { return mapInstance.getProjection() }
    setMap = vi.fn((map: naver.maps.Map | null) => {
      this.map = map
      if (map) { this.onAdd(); this.draw() } else this.onRemove()
    })
  }
  const stopMap = vi.fn()
  let dragStartListener: (() => void) | null = null
  let clickListener: (() => void) | null = null
  let idleListener: (() => void) | null = null
  let initListener: (() => void) | null = null
  const removeListener = vi.fn((listener: naver.maps.MapEventListener) => {
    const eventName = (listener as unknown as { eventName?: string }).eventName
    if (eventName === 'idle') {
      idleListener = null
    }
    if (eventName === 'dragstart') {
      dragStartListener = null
    }
    if (eventName === 'init') {
      initListener = null
    }
  })
  const addListener = vi.fn(
    (_map: naver.maps.Map, eventName: string, listener: () => void) => {
      if (eventName === 'idle') {
        idleListener = listener
      }
      if (eventName === 'dragstart') {
        dragStartListener = listener
      }
      if (eventName === 'click') {
        clickListener = listener
      }

      return { eventName } as unknown as naver.maps.MapEventListener
    },
  )
  const once = vi.fn(
    (_map: naver.maps.Map, eventName: string, listener: () => void) => {
      if (eventName === 'init') {
        initListener = listener
      }

      return { eventName } as unknown as naver.maps.MapEventListener
    },
  )
  const mapboxOn = vi.fn()
  const mapboxOff = vi.fn()
  let mapboxReady = false
  const mapbox = { on: mapboxOn, off: mapboxOff, getSource: () => undefined, scrollZoom: { setWheelZoomRate } }
  const mapInstance = {
    autoResize: autoResizeMap,
    getMapbox: () => (mapboxReady ? mapbox : null),
    destroy: destroyMap,
    fitBounds: fitBoundsMap,
    getBounds: getBoundsMap,
    getCenter: getCenterMap,
    getSize: () => ({ width: 1024, height: 768 }),
    getMaxZoom: getMaxZoomMap,
    getMinZoom: getMinZoomMap,
    getProjection: () => ({ factor: (zoom: number) => 2 ** zoom, fromCoordToOffset, fromOffsetToCoord }),
    getZoom: () => currentZoom,
    morph: morphMap,
    panTo: panToMap,
    setCenter: setCenterMap,
    setZoom: setZoomMap,
    stop: stopMap,
  }
  const mapConstructor = vi.fn(function FakeMapConstructor(
    _element: string | HTMLElement,
    _options?: naver.maps.MapOptions,
  ) {
    if (_options?.center) {
      currentCenter = _options.center as unknown as typeof currentCenter
    }
    if (typeof _options?.zoom === 'number') {
      currentZoom = _options.zoom
    }
    return mapInstance
  })
  const latLngConstructor = vi.fn(function FakeLatLngConstructor(
    latitude: number,
    longitude: number,
  ) {
    return { latitude, longitude }
  })
  const fromCoordToOffset = vi.fn((coordinate: unknown) => {
    const value = coordinate as { latitude?: number; longitude?: number; lat?: () => number; lng?: () => number }
    const latitude = value.latitude ?? value.lat!()
    const longitude = value.longitude ?? value.lng!()
    const scale = 50_000 * 2 ** (currentZoom - 14)
    return {
      x: (longitude - 127) * scale,
      y: (latitude - 37.5) * scale,
    }
  })
  const fromOffsetToCoord = vi.fn(({ x, y }: { x: number; y: number }) => {
    const scale = 50_000 * 2 ** (currentZoom - 14)
    return {
      lat: () => 37.5 + y / scale,
      lng: () => 127 + x / scale,
    }
  })
  const markerConstructor = vi.fn(function FakeMarkerConstructor(
    options?: naver.maps.MarkerOptions,
  ) {
    const icon = options?.icon
    const content = typeof icon === 'object' && icon !== null
      && 'content' in icon
      ? icon.content
      : null
    if (content instanceof HTMLElement) {
      document.body.append(content)
    }
    const instance = {
      setMap: vi.fn((map: naver.maps.Map | null) => {
        markerSetMap(map)
        if (map === null && content instanceof HTMLElement) {
          content.remove()
        }
      }),
      setPosition: vi.fn(),
      setZIndex: vi.fn((zIndex: number) => markerSetZIndex(zIndex)),
      setIcon: vi.fn(),
    }
    markerInstances.push(instance)
    return instance
  })
  const pointConstructor = vi.fn(function FakePointConstructor(
    x: number,
    y: number,
  ) {
    return { x, y }
  })
  const sizeConstructor = vi.fn(function FakeSizeConstructor(
    width: number,
    height: number,
  ) {
    return { height, width }
  })

  return {
    addListener,
    autoResizeMap,
    setWheelZoomRate,
    destroyMap,
    emitDragStart: () => dragStartListener?.(),
    emitIdle: () => idleListener?.(),
    emitBackgroundClick: () => clickListener?.(),
    mapboxOn,
    mapboxOff,
    emitInit: () => {
      mapboxReady = true
      const listener = initListener
      initListener = null
      listener?.()
    },
    fitBoundsMap,
    fromCoordToOffset,
    fromOffsetToCoord,
    getBoundsMap,
    getCenterMap,
    getMaxZoomMap,
    getMinZoomMap,
    latLngConstructor,
    mapConstructor,
    markerConstructor,
    markerInstances,
    markerSetMap,
    markerSetZIndex,
    morphMap,
    maps: {
      Event: {
        addListener,
        once,
        removeListener,
      },
      LatLng: latLngConstructor,
      Map: mapConstructor,
      Marker: markerConstructor,
      Point: pointConstructor,
      OverlayView: FakeOverlayView,
      Position: { BOTTOM_LEFT: 10, BOTTOM_RIGHT: 11, RIGHT_BOTTOM: 9 },
      Size: sizeConstructor,
    } as unknown as typeof naver.maps,
    panToMap,
    overlayConstructor,
    overlayInstances,
    once,
    removeListener,
    setCurrentCenter: (latitude, longitude) => {
      currentCenter = { latitude, longitude }
    },
    setCurrentZoom: (zoom) => {
      currentZoom = zoom
    },
    setCenterMap,
    setZoomMap,
    stopMap,
  }
}

function createDeferred<T>() {
  let resolvePromise: (value: T) => void = () => {
    throw new Error('Promise resolve 함수가 준비되지 않았습니다.')
  }

  const promise = new Promise<T>((resolve) => {
    resolvePromise = resolve
  })

  return { promise, resolve: resolvePromise }
}

function focusWithKeyboard(element: HTMLElement) {
  fireEvent.keyDown(document, { key: 'Tab' })
  act(() => element.focus())
}

async function hoverWithMouse(element: HTMLElement) {
  fireEvent.pointerEnter(element, { pointerType: 'mouse' })
  await act(() => new Promise(resolve => setTimeout(resolve, MARKER_HOVER_DELAY_MS)))
}

function createdMarkerButton(
  fakeSdk: FakeSdk,
  callIndex: number,
): HTMLButtonElement {
  const markerOptions = fakeSdk.markerConstructor.mock.calls[callIndex]?.[0]
  const content = markerOptions?.icon?.content
  const markerButton = content instanceof HTMLButtonElement
    ? content
    : content instanceof HTMLElement ? content.querySelector('button') : null
  if (!(markerButton instanceof HTMLButtonElement)) {
    throw new Error(`${callIndex + 1}번째 marker 버튼을 찾을 수 없습니다.`)
  }

  return markerButton
}

const loadNaverMapsSdkMock = vi.mocked(loadNaverMapsSdk)
const subscribeToAuthenticationFailureMock = vi.mocked(
  subscribeToNaverMapsAuthenticationFailure,
)
let authenticationFailureListener:
  | ((error: NaverMapsSdkError) => void)
  | null = null
const unsubscribeAuthenticationFailure = vi.fn()
const markerPresentation = {
  agencyLabel: 'LH',
  agencyName: '한국토지주택공사',
  deposit: { digits: '1', unit: '천', exactLabel: '10,000,000원' },
  monthlyRent: { digits: '23', unit: '만', exactLabel: '234,000원' },
  rentalTypeLabel: '국민',
  rentalTypeName: '국민임대',
} satisfies MapMarkerPresentation
const aggregateMarker = {
  expansionZoom: 11,
  groupKey: 'METROPOLITAN:41',
  groupLabel: '경기',
  latitude: 37.4138,
  longitude: 127.5183,
  nextStage: 3,
  uniqueComplexCount: 42,
} satisfies NaverMapAggregateMarker

// Hand-authored geometry: two islands, with one hole in the first island.
const regionBoundary = {
  regionCode: '11110',
  version: 'test-v1',
  polygons: [
    [
      [[126.8, 37.5], [127, 37.5], [127, 37.7], [126.8, 37.5]],
      [[126.9, 37.55], [126.92, 37.6], [126.94, 37.55], [126.9, 37.55]],
    ],
    [[[127.1, 37.6], [127.2, 37.6], [127.2, 37.7], [127.1, 37.6]]],
  ],
} satisfies RegionBoundary

const regionCameraTarget = {
  latitude: 37.6,
  longitude: 127,
  bounds: {
    southWestLat: 37.5,
    southWestLng: 126.8,
    northEastLat: 37.7,
    northEastLng: 127.2,
  },
  boundsPadding: { top: 60, right: 24, bottom: 32, left: 400 },
  zoom: 16,
}

beforeEach(() => {
  loadNaverMapsSdkMock.mockReset()
  subscribeToAuthenticationFailureMock.mockReset()
  unsubscribeAuthenticationFailure.mockReset()
  authenticationFailureListener = null
  subscribeToAuthenticationFailureMock.mockImplementation((listener) => {
    authenticationFailureListener = listener
    return unsubscribeAuthenticationFailure
  })
  vi.stubEnv('VITE_NAVER_MAPS_CLIENT_ID', 'sample-client-id')
})

afterEach(() => {
  vi.unstubAllEnvs()
  vi.unstubAllGlobals()
})

describe('NaverMap', () => {
  it('SDK와 지도 초기화를 기다린 뒤 최신 현재 위치를 비상호작용 마커로 표시한다', async () => {
    const fakeSdk = createFakeSdk()
    const sdk = createDeferred<typeof naver.maps>()
    loadNaverMapsSdkMock.mockReturnValue(sdk.promise)
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[]}
      currentLocation={{ latitude: 35.18, longitude: 129.07 }} />)

    rerender(<NaverMap representation="INDIVIDUAL" markers={[]}
      currentLocation={{ latitude: 35.19, longitude: 129.08 }} />)
    expect(fakeSdk.markerConstructor).not.toHaveBeenCalled()
    await act(async () => sdk.resolve(fakeSdk.maps))
    expect(fakeSdk.markerConstructor).not.toHaveBeenCalled()
    act(() => fakeSdk.emitInit())

    expect(fakeSdk.markerConstructor).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({
      clickable: false,
      position: { latitude: 35.19, longitude: 129.08 },
      icon: expect.objectContaining({ anchor: { x: 24, y: 24 }, size: { width: 48, height: 48 } }),
    }))
    const marker = fakeSdk.markerConstructor.mock.calls[0][0].icon.content as HTMLElement
    expect(marker).toHaveAttribute('aria-hidden', 'true')
    expect(marker.querySelector('button, a, [tabindex]')).toBeNull()
    expect(marker).not.toHaveAttribute('tabindex')
  })

  it('현재 위치 좌표만 갱신하고 지도 이동이나 동일 좌표 렌더링으로 마커를 다시 만들지 않는다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[]}
      currentLocation={{ latitude: 35.18, longitude: 129.07 }} />)
    await screen.findByRole('button', { name: '지도 확대' })
    act(() => fakeSdk.emitIdle())
    expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce()
    const marker = fakeSdk.markerInstances[0]

    rerender(<NaverMap representation="INDIVIDUAL" markers={[]}
      currentLocation={{ latitude: 35.19, longitude: 129.08 }} />)
    expect(marker.setPosition).toHaveBeenCalledExactlyOnceWith({ latitude: 35.19, longitude: 129.08 })

    rerender(<NaverMap representation="INDIVIDUAL" markers={[]}
      currentLocation={{ latitude: 35.19, longitude: 129.08 }}
      cameraTarget={{ latitude: 37.6, longitude: 127 }} />)
    act(() => { fakeSdk.setCurrentCenter(37.7, 127.1); fakeSdk.emitDragStart(); fakeSdk.emitIdle() })

    expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce()
    expect(marker.setPosition).toHaveBeenCalledOnce()
    expect(marker.setMap).not.toHaveBeenCalled()
  })

  it('현재 위치가 지워지면 마커를 제거하고 재표시한 마커도 unmount에서 정리한다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender, unmount } = render(<NaverMap representation="INDIVIDUAL" markers={[]}
      currentLocation={{ latitude: 35.18, longitude: 129.07 }} />)
    await screen.findByRole('button', { name: '지도 확대' })
    act(() => fakeSdk.emitInit())
    expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce()
    const first = fakeSdk.markerInstances[0]

    rerender(<NaverMap representation="INDIVIDUAL" markers={[]} currentLocation={null} />)
    expect(first.setMap).toHaveBeenCalledExactlyOnceWith(null)
    rerender(<NaverMap representation="INDIVIDUAL" markers={[]}
      currentLocation={{ latitude: 35.19, longitude: 129.08 }} />)
    expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(2)
    unmount()
    expect(first.setMap).toHaveBeenCalledOnce()
    expect(fakeSdk.markerInstances[1].setMap).toHaveBeenCalledExactlyOnceWith(null)
  })

  it.each([
    { latitude: Number.NaN, longitude: 127 },
    { latitude: Number.POSITIVE_INFINITY, longitude: 127 },
    { latitude: 91, longitude: 127 },
    { latitude: -91, longitude: 127 },
    { latitude: 37, longitude: 181 },
    { latitude: 37, longitude: -181 },
    { latitude: 37, longitude: Number.NaN },
  ])('잘못된 현재 위치 %j를 SDK에 전달하지 않고 이전 마커를 정리한다', async currentLocation => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[]} currentLocation={currentLocation} />)
    await screen.findByRole('button', { name: '지도 확대' })
    act(() => fakeSdk.emitInit())
    expect(fakeSdk.markerConstructor).not.toHaveBeenCalled()

    rerender(<NaverMap representation="INDIVIDUAL" markers={[]}
      currentLocation={{ latitude: 35.18, longitude: 129.07 }} />)
    expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce()
    rerender(<NaverMap representation="INDIVIDUAL" markers={[]} currentLocation={currentLocation} />)
    expect(fakeSdk.markerInstances[0].setMap).toHaveBeenCalledExactlyOnceWith(null)
    expect(fakeSdk.markerInstances[0].setPosition).not.toHaveBeenCalled()
  })

  it('인증 실패 뒤 현재 위치 마커를 제거하고 다시 만들지 않는다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[]}
      currentLocation={{ latitude: 35.18, longitude: 129.07 }} />)
    await screen.findByRole('button', { name: '지도 확대' })
    act(() => fakeSdk.emitInit())
    expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce()
    act(() => authenticationFailureListener?.(new NaverMapsSdkError('authentication', '인증 실패')))

    expect(fakeSdk.markerInstances[0].setMap).toHaveBeenCalledExactlyOnceWith(null)
    rerender(<NaverMap representation="INDIVIDUAL" markers={[]}
      currentLocation={{ latitude: 35.19, longitude: 129.08 }} />)
    expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce()
    expect(fakeSdk.markerInstances[0].setPosition).not.toHaveBeenCalled()
  })

  it('SDK 재시도 중 위치를 지우면 초기화되어도 현재 위치 마커를 만들지 않는다', async () => {
    const fakeSdk = createFakeSdk()
    const sdk = createDeferred<typeof naver.maps>()
    loadNaverMapsSdkMock
      .mockRejectedValueOnce(new NaverMapsSdkError('network', '연결 실패'))
      .mockReturnValueOnce(sdk.promise)
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[]}
      currentLocation={{ latitude: 35.18, longitude: 129.07 }} />)
    fireEvent.click(await screen.findByRole('button', { name: '다시 시도' }))
    rerender(<NaverMap representation="INDIVIDUAL" markers={[]} currentLocation={null} />)
    await act(async () => sdk.resolve(fakeSdk.maps))
    act(() => fakeSdk.emitInit())
    expect(fakeSdk.markerConstructor).not.toHaveBeenCalled()

    rerender(<NaverMap representation="INDIVIDUAL" markers={[]}
      currentLocation={{ latitude: 35.19, longitude: 129.08 }} />)
    expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce()
  })

  it('직접 조작을 알리고 프로그램 이동과 idle은 사용자 조작으로 알리지 않는다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const onUserInteraction = vi.fn()
    const { container, rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[]}
      onUserInteraction={onUserInteraction} />)
    await screen.findByRole('button', { name: '지도 확대' })
    const surface = container.querySelector('.map-surface')
    if (!surface) throw new Error('지도 영역 없음')
    fakeSdk.emitDragStart()
    fireEvent.wheel(surface)
    fireEvent.pointerDown(surface)
    fireEvent.keyDown(surface, { key: 'ArrowUp' })
    fireEvent.click(screen.getByRole('button', { name: '지도 확대' }))
    expect(onUserInteraction).toHaveBeenCalledTimes(5)
    onUserInteraction.mockClear()
    rerender(<NaverMap representation="INDIVIDUAL" markers={[]} onUserInteraction={onUserInteraction}
      cameraTarget={{ latitude: 35.18, longitude: 129.07, zoom: 14 }} />)
    act(() => fakeSdk.emitIdle())
    expect(onUserInteraction).not.toHaveBeenCalled()
  })

  it('지도 그림을 다 받기 전이라도 초기화되면 보이는 영역을 한 번 알린다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const onViewportChange = vi.fn()
    render(<NaverMap representation="INDIVIDUAL" markers={[]} onViewportChange={onViewportChange} />)
    await screen.findByRole('button', { name: '지도 확대' })
    expect(onViewportChange).not.toHaveBeenCalled()
    act(() => fakeSdk.emitInit())
    expect(onViewportChange).toHaveBeenCalledOnce()
    expect(onViewportChange).toHaveBeenCalledWith(expect.objectContaining({
      bounds: { southWestLat: 37.5, southWestLng: 126.8, northEastLat: 37.7, northEastLng: 127.1 },
    }))
  })

  it('지도 바탕을 누르면 가장 최근 처리로 알린다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const first = vi.fn()
    const latest = vi.fn()
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[]} onBackgroundSelect={first} />)
    await screen.findByRole('button', { name: '지도 확대' })
    rerender(<NaverMap representation="INDIVIDUAL" markers={[]} onBackgroundSelect={latest} />)
    fakeSdk.emitBackgroundClick()
    expect(first).not.toHaveBeenCalled()
    expect(latest).toHaveBeenCalledOnce()
  })

  it('Client ID가 없으면 SDK를 요청하지 않고 설정 안내를 표시한다', async () => {
    vi.stubEnv('VITE_NAVER_MAPS_CLIENT_ID', '   ')

    render(<NaverMap representation="INDIVIDUAL" markers={[]} />)

    expect(await screen.findByRole('alert')).toHaveTextContent(
      '지도 설정이 준비되지 않았어요.',
    )
    expect(loadNaverMapsSdkMock).not.toHaveBeenCalled()
    expect(
      screen.queryByRole('button', { name: '다시 시도' }),
    ).not.toBeInTheDocument()
  })

  it('SDK가 준비되는 동안 로딩 상태를 표시한다', () => {
    const deferred = createDeferred<typeof naver.maps>()
    loadNaverMapsSdkMock.mockReturnValue(deferred.promise)

    render(<NaverMap representation="INDIVIDUAL" markers={[]} />)

    expect(screen.getByRole('status')).toHaveTextContent(
      '지도를 불러오고 있어요.',
    )
    expect(
      screen.getByRole('region', { name: '공공임대주택 지도' }),
    ).toHaveAttribute('aria-busy', 'true')
  })

  it('지도 데이터 갱신 중에도 지도 영역을 busy로 표시한다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    render(<NaverMap representation="INDIVIDUAL" markers={[]} dataBusy />)

    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    expect(
      screen.getByRole('region', { name: '공공임대주택 지도' }),
    ).toHaveAttribute('aria-busy', 'true')
  })

  it('GL 지도 옵션으로 초기화하고 unmount에서 지도 인스턴스를 해제한다', async () => {
    const fakeSdk = createFakeSdk()
    const observe = vi.fn()
    const disconnect = vi.fn()
    let resizeCallback: ResizeObserverCallback = () => undefined

    class FakeResizeObserver {
      constructor(callback: ResizeObserverCallback) {
        resizeCallback = callback
      }

      observe = observe
      disconnect = disconnect
    }

    vi.stubGlobal('ResizeObserver', FakeResizeObserver)
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    const { unmount } = render(<NaverMap representation="INDIVIDUAL" markers={[]} />)

    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())

    expect(fakeSdk.latLngConstructor).toHaveBeenCalledWith(
      37.5666103,
      126.9783882,
    )
    // 마우스 휠 한 칸에 확대가 너무 적어 느리게 느껴지지 않도록, 내부 Mapbox가 생기는 init 뒤 휠 배율을 올린다.
    expect(fakeSdk.setWheelZoomRate).not.toHaveBeenCalled()
    act(() => fakeSdk.emitInit())
    expect(fakeSdk.setWheelZoomRate).toHaveBeenCalledExactlyOnceWith(WHEEL_ZOOM_RATE)
    expect(fakeSdk.mapConstructor.mock.calls[0]?.[1]).toEqual(
      expect.objectContaining({
        gl: true,
        keyboardShortcuts: true,
        logoControlOptions: {
          position: fakeSdk.maps.Position.BOTTOM_RIGHT,
        },
        mapDataControlOptions: {
          position: fakeSdk.maps.Position.BOTTOM_RIGHT,
        },
        scaleControlOptions: {
          position: fakeSdk.maps.Position.BOTTOM_RIGHT,
        },
        zoom: 14,
        zoomControl: false,
      }),
    )
    expect(screen.queryByRole('status')).not.toBeInTheDocument()
    expect(
      screen.getByRole('region', { name: '공공임대주택 지도' }),
    ).toHaveAttribute('aria-busy', 'false')
    expect(observe).toHaveBeenCalledOnce()

    resizeCallback([], {} as ResizeObserver)

    expect(fakeSdk.autoResizeMap).toHaveBeenCalledOnce()

    unmount()

    expect(disconnect).toHaveBeenCalledOnce()
    expect(fakeSdk.destroyMap).toHaveBeenCalledOnce()
  })

  it('확대·축소 버튼으로 배율 제한 안에서 한 단계씩 부드럽게 변경한다', async () => {
    const fakeSdk = createFakeSdk()
    vi.mocked(loadNaverMapsSdk).mockResolvedValue(fakeSdk.maps)
    const { container } = render(<NaverMap representation="INDIVIDUAL" markers={[]} />)

    const zoomInButton = await screen.findByRole('button', { name: '지도 확대' })
    const zoomOutButton = screen.getByRole('button', { name: '지도 축소' })
    const zoomControls = container.querySelector('[data-map-zoom-controls]')
    expect(zoomControls).not.toBeNull()
    expect(zoomControls).toContainElement(zoomInButton)
    expect(zoomControls).toContainElement(zoomOutButton)

    fireEvent.click(zoomInButton)
    expect(fakeSdk.setZoomMap).toHaveBeenLastCalledWith(15, true)
    fireEvent.click(zoomOutButton)
    expect(fakeSdk.setZoomMap).toHaveBeenLastCalledWith(14, true)
    fakeSdk.getMaxZoomMap.mockReturnValue(14)
    fireEvent.click(zoomInButton)
    expect(fakeSdk.setZoomMap).toHaveBeenLastCalledWith(14, true)
    fakeSdk.getMinZoomMap.mockReturnValue(14)
    fireEvent.click(zoomOutButton)
    expect(fakeSdk.setZoomMap).toHaveBeenLastCalledWith(14, true)
  })

  it('지도 init 뒤에만 배경 타일 재요청 감시를 켜고 unmount에서 끈다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { unmount } = render(<NaverMap representation="INDIVIDUAL" markers={[]} />)
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    expect(fakeSdk.mapboxOn).not.toHaveBeenCalled()

    act(() => fakeSdk.emitInit())
    expect(fakeSdk.mapboxOn).toHaveBeenCalledOnce()
    expect(fakeSdk.mapboxOn).toHaveBeenCalledWith('error', expect.any(Function))

    unmount()
    expect(fakeSdk.mapboxOff).toHaveBeenCalledWith('error', fakeSdk.mapboxOn.mock.calls[0]?.[1])
  })

  it('init 전에 unmount하면 초기화 리스너를 제거하고 bounds를 적용하지 않는다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { unmount } = render(
      <NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={1} cameraTarget={regionCameraTarget} />,
    )
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())

    unmount()

    expect(fakeSdk.removeListener).toHaveBeenCalledWith(
      expect.objectContaining({ eventName: 'init' }),
    )
    act(() => fakeSdk.emitInit())
    expect(fakeSdk.fitBoundsMap).not.toHaveBeenCalled()
  })

  it('초기 camera target으로 지도를 만들고 이후 달라진 값만 적용한다', async () => {
    const fakeSdk = createFakeSdk()
    const onViewportChange = vi.fn()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    const { rerender } = render(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraTarget={{ latitude: 37.51, longitude: 127.02, zoom: 15 }}
        onViewportChange={onViewportChange}
      />,
    )

    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    expect(fakeSdk.latLngConstructor).toHaveBeenCalledWith(37.51, 127.02)
    expect(fakeSdk.mapConstructor.mock.calls[0]?.[1]).toEqual(
      expect.objectContaining({ zoom: 15 }),
    )
    expect(fakeSdk.panToMap).not.toHaveBeenCalled()
    expect(fakeSdk.setZoomMap).not.toHaveBeenCalled()
    act(() => fakeSdk.emitIdle())
    expect(onViewportChange).toHaveBeenLastCalledWith(expect.objectContaining({
      center: { latitude: 37.51, longitude: 127.02 },
      zoom: 15,
    }))

    rerender(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraTarget={{ latitude: 37.51, longitude: 127.02, zoom: 15 }}
        onViewportChange={onViewportChange}
      />,
    )

    expect(fakeSdk.panToMap).not.toHaveBeenCalled()
    expect(fakeSdk.setZoomMap).not.toHaveBeenCalled()

    rerender(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraTarget={{ latitude: 37.52, longitude: 127.02, zoom: 15 }}
        onViewportChange={onViewportChange}
      />,
    )

    expect(fakeSdk.panToMap).toHaveBeenCalledOnce()
    expect(fakeSdk.setZoomMap).not.toHaveBeenCalled()

    rerender(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraTarget={{ latitude: 37.52, longitude: 127.02, zoom: 16 }}
        onViewportChange={onViewportChange}
      />,
    )

    expect(fakeSdk.panToMap).toHaveBeenCalledOnce()
    expect(fakeSdk.setZoomMap).toHaveBeenCalledOnce()
    expect(fakeSdk.setZoomMap).toHaveBeenLastCalledWith(16)
    expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce()
  })

  it('좌표와 확대 수준이 함께 바뀌면 한 번의 카메라 이동으로 적용한다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    const { rerender } = render(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraTarget={{ latitude: 37.51, longitude: 127.02, zoom: 14 }}
      />,
    )

    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())

    rerender(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraTarget={{ latitude: 35.18, longitude: 129.08, zoom: 16 }}
      />,
    )

    expect(fakeSdk.morphMap).toHaveBeenCalledOnce()
    expect(fakeSdk.panToMap).not.toHaveBeenCalled()
    expect(fakeSdk.setZoomMap).not.toHaveBeenCalled()
  })

  it('초기 지역 bounds와 패딩을 한 번 맞추고 지정된 중심·줌 이동을 추가하지 않는다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    render(<NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={1} cameraTarget={regionCameraTarget} />)

    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    expect(fakeSdk.fitBoundsMap).not.toHaveBeenCalled()
    expect(fakeSdk.once).toHaveBeenCalledWith(
      fakeSdk.mapConstructor.mock.results[0]?.value,
      'init',
      expect.any(Function),
    )

    act(() => fakeSdk.emitInit())

    expect(fakeSdk.fitBoundsMap).toHaveBeenCalledOnce()
    expect(fakeSdk.fitBoundsMap).toHaveBeenCalledWith([
      { latitude: 37.5, longitude: 126.8 },
      { latitude: 37.7, longitude: 127.2 },
    ], { top: 60, right: 24, bottom: 32, left: 400 })
    expect(fakeSdk.fitBoundsMap.mock.invocationCallOrder[0])
      .toBeGreaterThan(fakeSdk.mapConstructor.mock.invocationCallOrder[0])
    expect(fakeSdk.panToMap).not.toHaveBeenCalled()
    expect(fakeSdk.morphMap).not.toHaveBeenCalled()
    expect(fakeSdk.setZoomMap).not.toHaveBeenCalled()
  })

  it('지역 전체를 맞추면서 검색 최대 줌을 제한한다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    render(<NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={1}
      cameraTarget={{ ...regionCameraTarget, boundsMaxZoom: 12.2 }} />)
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    act(() => fakeSdk.emitInit())

    expect(fakeSdk.fitBoundsMap).toHaveBeenCalledWith([
      { latitude: 37.5, longitude: 126.8 },
      { latitude: 37.7, longitude: 127.2 },
    ], { top: 60, right: 24, bottom: 32, left: 400, maxZoom: 12.2 })
    expect(fakeSdk.setZoomMap).not.toHaveBeenCalled()
  })

  it('지역 bounds의 패딩을 생략하면 undefined 필드로 SDK 기본 여백을 덮어쓰지 않는다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    render(<NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={1}
      cameraTarget={{ ...regionCameraTarget, boundsPadding: undefined }} />)

    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    expect(fakeSdk.fitBoundsMap).not.toHaveBeenCalled()
    act(() => fakeSdk.emitInit())

    expect(fakeSdk.fitBoundsMap).toHaveBeenCalledOnce()
    expect(fakeSdk.fitBoundsMap).toHaveBeenCalledWith([
      { latitude: 37.5, longitude: 126.8 },
      { latitude: 37.7, longitude: 127.2 },
    ])
  })

  it('새 지역 요청은 bounds를 우선 적용하며 같은 요청 ID와 늦은 경계 응답은 재이동하지 않는다', async () => {
    const fakeSdk = createFakeSdk()
    const onViewportChange = vi.fn()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={1} onViewportChange={onViewportChange} />)
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    act(() => fakeSdk.emitInit())

    rerender(<NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={2} cameraTarget={regionCameraTarget} onViewportChange={onViewportChange} />)
    expect(fakeSdk.fitBoundsMap).toHaveBeenCalledOnce()

    act(() => {
      fakeSdk.setCurrentCenter(35, 129)
      fakeSdk.setCurrentZoom(9)
      fakeSdk.emitIdle()
    })
    rerender(<NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={2}
      cameraTarget={{ ...regionCameraTarget, boundsPadding: { top: 10, right: 10, bottom: 10, left: 10 } }}
      regionBoundary={regionBoundary} />)
    expect(fakeSdk.fitBoundsMap).toHaveBeenCalledOnce()
    expect(onViewportChange).toHaveBeenLastCalledWith(expect.objectContaining({
      center: { latitude: 35, longitude: 129 }, zoom: 9,
    }))
    expect(fakeSdk.panToMap).not.toHaveBeenCalled()
    expect(fakeSdk.morphMap).not.toHaveBeenCalled()
    expect(fakeSdk.setZoomMap).not.toHaveBeenCalled()

    rerender(<NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={3} cameraTarget={regionCameraTarget}
      regionBoundary={regionBoundary} />)
    expect(fakeSdk.fitBoundsMap).toHaveBeenCalledTimes(2)
  })

  it('요청 ID 없이 동일한 bounds 객체가 재생성되어도 다시 맞추지 않는다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[]} cameraTarget={regionCameraTarget} />)
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    act(() => fakeSdk.emitInit())
    expect(fakeSdk.fitBoundsMap).toHaveBeenCalledOnce()

    act(() => fakeSdk.emitIdle())
    rerender(<NaverMap representation="INDIVIDUAL" markers={[]} cameraTarget={{ ...regionCameraTarget,
      bounds: { ...regionCameraTarget.bounds }, boundsPadding: { ...regionCameraTarget.boundsPadding } }} />)

    expect(fakeSdk.fitBoundsMap).toHaveBeenCalledOnce()
  })

  it('init 전에 바뀐 마지막 bounds와 요청 ID만 초기 카메라에 적용한다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(
      <NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={1} cameraTarget={regionCameraTarget} />,
    )
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())

    const latestTarget = {
      ...regionCameraTarget,
      bounds: {
        southWestLat: 37.55,
        southWestLng: 126.9,
        northEastLat: 37.65,
        northEastLng: 127.1,
      },
      boundsPadding: { top: 80, right: 20, bottom: 30, left: 320 },
    }
    rerender(<NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={2} cameraTarget={latestTarget} />)

    expect(fakeSdk.fitBoundsMap).not.toHaveBeenCalled()
    act(() => fakeSdk.emitInit())

    expect(fakeSdk.fitBoundsMap).toHaveBeenCalledExactlyOnceWith([
      { latitude: 37.55, longitude: 126.9 },
      { latitude: 37.65, longitude: 127.1 },
    ], { top: 80, right: 20, bottom: 30, left: 320 })

    rerender(<NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={2} cameraTarget={regionCameraTarget} />)
    expect(fakeSdk.fitBoundsMap).toHaveBeenCalledOnce()
  })

  it('경계의 섬과 내부 구멍을 각각 보존하고 마커 아래에 클릭을 받지 않는 도형을 표시한다', async () => {
    const fakeSdk = createFakeSdk()
    const onMarkerSelect = vi.fn()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    render(<NaverMap representation="INDIVIDUAL" regionBoundary={regionBoundary} onMarkerSelect={onMarkerSelect}
      markers={[{ ...markerPresentation, id: '101', name: '경계 안 단지', latitude: 37.6, longitude: 127 }]} />)

    await waitFor(() => expect(fakeSdk.overlayConstructor).toHaveBeenCalledTimes(1))
    const path = document.querySelector('svg path[fill-rule="evenodd"]')
    expect(path?.getAttribute('d')?.match(/M/g)).toHaveLength(3)
    expect(path?.getAttribute('d')).not.toContain('NaN')
    expect(path?.getAttribute('fill-rule')).toBe('evenodd')
    expect(path?.getAttribute('fill')).toBe('#D34F3E')
    expect(path?.closest('svg')?.style.pointerEvents).toBe('none')
    fireEvent.click(createdMarkerButton(fakeSdk, 0))
    expect(onMarkerSelect).toHaveBeenCalledWith('101')
    expect(fakeSdk.fitBoundsMap).not.toHaveBeenCalled()
  })

  it('지도 이동과 marker 갱신에서는 경계를 유지하고 다른 지역·해제·unmount에서 모두 제거한다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender, unmount } = render(<NaverMap representation="INDIVIDUAL" markers={[]} regionBoundary={regionBoundary} />)
    await waitFor(() => expect(fakeSdk.overlayConstructor).toHaveBeenCalledTimes(1))

    act(() => fakeSdk.emitIdle())
    rerender(<NaverMap representation="INDIVIDUAL" regionBoundary={regionBoundary}
      markers={[{ ...markerPresentation, id: '101', name: '갱신 단지', latitude: 37.6, longitude: 127 }]} />)
    expect(fakeSdk.overlayConstructor).toHaveBeenCalledTimes(1)
    expect(fakeSdk.overlayInstances[0]?.setMap).toHaveBeenCalledTimes(1)

    rerender(<NaverMap representation="INDIVIDUAL" markers={[]} regionBoundary={{ ...regionBoundary, regionCode: '11140' }} />)
    expect(fakeSdk.overlayConstructor).toHaveBeenCalledTimes(2)
    expect(fakeSdk.overlayInstances[0]?.setMap).toHaveBeenLastCalledWith(null)

    rerender(<NaverMap representation="INDIVIDUAL" markers={[]} regionBoundary={null} />)
    expect(fakeSdk.overlayInstances[1]?.setMap).toHaveBeenCalledWith(null)

    rerender(<NaverMap representation="INDIVIDUAL" markers={[]} regionBoundary={regionBoundary} />)
    unmount()
    expect(fakeSdk.overlayInstances).toHaveLength(3)
    for (const polygon of fakeSdk.overlayInstances) {
      expect(polygon.setMap).toHaveBeenCalledTimes(2)
      expect(polygon.setMap).toHaveBeenLastCalledWith(null)
    }
  })

  it('지도 인증 실패 시 표시 중인 경계 도형을 모두 정리한다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { unmount } = render(<NaverMap representation="INDIVIDUAL" markers={[]} regionBoundary={regionBoundary} />)
    await waitFor(() => expect(fakeSdk.overlayConstructor).toHaveBeenCalledTimes(1))

    act(() => authenticationFailureListener?.(new NaverMapsSdkError('authentication', '인증 실패')))

    expect(await screen.findByRole('alert')).toHaveTextContent('지도 인증에 실패했어요.')
    for (const polygon of fakeSdk.overlayInstances) {
      expect(polygon.setMap).toHaveBeenCalledTimes(2)
      expect(polygon.setMap).toHaveBeenLastCalledWith(null)
      expect(polygon.setMap.mock.invocationCallOrder[1])
        .toBeLessThan(fakeSdk.destroyMap.mock.invocationCallOrder[0])
    }
    unmount()
    for (const polygon of fakeSdk.overlayInstances) {
      expect(polygon.setMap).toHaveBeenCalledTimes(2)
    }
  })

  it('idle로 반영한 현재 카메라는 다시 지도 이동 명령으로 적용하지 않는다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    function ReflectingCameraTargetMap() {
      const [cameraTarget, setCameraTarget] = useState<{
        latitude: number
        longitude: number
        zoom: number
      }>()

      return (
        <NaverMap representation="INDIVIDUAL" markers={[]}
          cameraTarget={cameraTarget}
          onViewportChange={(nextViewport) => {
            setCameraTarget({
              latitude: nextViewport.center.latitude,
              longitude: nextViewport.center.longitude,
              zoom: nextViewport.zoom,
            })
          }}
        />
      )
    }

    render(<ReflectingCameraTargetMap />)

    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())

    act(() => {
      fakeSdk.setCurrentCenter(37.61, 127.01)
      fakeSdk.setCurrentZoom(15)
      fakeSdk.emitIdle()
    })

    expect(fakeSdk.panToMap).not.toHaveBeenCalled()
    expect(fakeSdk.setZoomMap).not.toHaveBeenCalled()
  })

  it('같은 검색 결과를 다시 선택하면 동일한 위치로 카메라를 다시 이동한다', async () => {
    const fakeSdk = createFakeSdk()
    const onViewportChange = vi.fn()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const cameraTarget = { latitude: 37.51, longitude: 127.02, zoom: 16 }

    const { rerender } = render(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraRequestId={1}
        cameraTarget={cameraTarget}
        onViewportChange={onViewportChange}
      />,
    )
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())

    rerender(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraRequestId={2}
        cameraTarget={cameraTarget}
        onViewportChange={onViewportChange}
      />,
    )

    expect(fakeSdk.morphMap).toHaveBeenCalledOnce()
    expect(fakeSdk.morphMap).toHaveBeenCalledWith(
      expect.objectContaining({ latitude: 37.51, longitude: 127.02 }),
      16,
    )
    expect(onViewportChange).toHaveBeenCalledWith(expect.objectContaining({
      center: { latitude: 37.51, longitude: 127.02 },
      zoom: 16,
    }))
  })

  it('같은 요청 ID에서 target이 바뀌거나 사용자가 지도를 움직여도 카메라를 되돌리지 않는다', async () => {
    const fakeSdk = createFakeSdk()
    const onViewportChange = vi.fn()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraRequestId={1}
        cameraTarget={{ latitude: 37.51, longitude: 127.02, zoom: 14 }}
        onViewportChange={onViewportChange}
      />,
    )
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())

    act(() => {
      fakeSdk.setCurrentCenter(37.6, 127.1)
      fakeSdk.setCurrentZoom(15)
      fakeSdk.emitIdle()
    })
    rerender(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraRequestId={1}
        cameraTarget={{ latitude: 37.52, longitude: 127.03, screenOffset: { x: 200, y: -60 }, zoom: 14 }}
        onViewportChange={onViewportChange}
      />,
    )

    expect(fakeSdk.panToMap).not.toHaveBeenCalled()
    expect(fakeSdk.morphMap).not.toHaveBeenCalled()
    expect(fakeSdk.setZoomMap).not.toHaveBeenCalled()
    expect(onViewportChange).toHaveBeenLastCalledWith(expect.objectContaining({
      center: { latitude: 37.6, longitude: 127.1 }, zoom: 15,
    }))
  })

  it('줌 유지 이동은 화면 offset만큼 보정한 중심으로 한 번 이동한다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={1} />)
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    act(() => fakeSdk.emitInit())

    rerender(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraRequestId={2}
        cameraTarget={{ latitude: 37.51, longitude: 127.02, screenOffset: { x: 200, y: -60 } }}
      />,
    )

    expect(fakeSdk.panToMap).toHaveBeenCalledOnce()
    expect(fakeSdk.panToMap.mock.calls[0]?.[0]).toMatchObject({
      latitude: expect.closeTo(37.5112), longitude: expect.closeTo(127.016),
    })
    expect(fakeSdk.morphMap).not.toHaveBeenCalled()
    expect(fakeSdk.setZoomMap).not.toHaveBeenCalled()
  })

  it('줌 변경 이동은 도착 줌의 픽셀 크기로 offset을 보정해 한 번 이동한다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={1} />)
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    act(() => fakeSdk.emitInit())

    rerender(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraRequestId={2}
        cameraTarget={{ latitude: 37.51, longitude: 127.02, screenOffset: { x: 200, y: -60 }, zoom: 16 }}
      />,
    )

    expect(fakeSdk.morphMap).toHaveBeenCalledExactlyOnceWith({
      latitude: expect.closeTo(37.5103), longitude: expect.closeTo(127.019),
    }, 16)
    expect(fakeSdk.panToMap).not.toHaveBeenCalled()
    expect(fakeSdk.setZoomMap).not.toHaveBeenCalled()
  })

  it('첫 idle까지 초기 offset을 기다리고 같은 요청 재렌더링과 사용자 idle에서는 반복하지 않는다', async () => {
    const fakeSdk = createFakeSdk()
    const onViewportChange = vi.fn()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const cameraTarget = {
      latitude: 37.51, longitude: 127.02, screenOffset: { x: 200, y: -60 }, zoom: 14,
    }
    const { rerender } = render(
      <NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={1} cameraTarget={cameraTarget} onViewportChange={onViewportChange} />,
    )
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    expect(fakeSdk.fromCoordToOffset).not.toHaveBeenCalled()
    expect(fakeSdk.morphMap).not.toHaveBeenCalled()
    act(() => fakeSdk.emitIdle())
    expect(fakeSdk.morphMap).toHaveBeenCalledOnce()
    expect(fakeSdk.morphMap.mock.calls[0]?.[0]).toMatchObject({
      latitude: expect.closeTo(37.5112), longitude: expect.closeTo(127.016),
    })
    act(() => {
      fakeSdk.setCurrentCenter(37.6, 127.1)
      fakeSdk.emitIdle()
    })
    rerender(
      <NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={1} cameraTarget={{ ...cameraTarget }} onViewportChange={onViewportChange} />,
    )
    expect(fakeSdk.morphMap).toHaveBeenCalledOnce()

    rerender(
      <NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={2} cameraTarget={cameraTarget} onViewportChange={onViewportChange} />,
    )
    expect(fakeSdk.morphMap).toHaveBeenCalledTimes(2)
    act(() => fakeSdk.emitIdle())
    expect(onViewportChange).toHaveBeenLastCalledWith(expect.objectContaining({
      center: { latitude: expect.closeTo(37.5112), longitude: expect.closeTo(127.016) }, zoom: 14,
    }))
  })

  it.each(['drag', 'wheel', 'pointer', 'keyboard', 'zoom'])('초기화 대기 중 %s 조작은 보류한 위치 이동을 취소하고 새 요청은 적용한다', async input => {
    const fakeSdk = createFakeSdk()
    const onViewportChange = vi.fn()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const cameraTarget = {
      latitude: 37.51, longitude: 127.02, screenOffset: { x: 200, y: -60 }, zoom: 14,
    }
    const { container, rerender } = render(
      <NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={1} cameraTarget={cameraTarget} onViewportChange={onViewportChange} />,
    )
    await screen.findByRole('button', { name: '지도 확대' })
    const surface = container.querySelector('.map-surface')
    if (!surface) throw new Error('지도 영역 없음')
    act(() => {
      if (input === 'drag') fakeSdk.emitDragStart()
      if (input === 'wheel') fireEvent.wheel(surface)
      if (input === 'pointer') fireEvent.pointerDown(surface)
      if (input === 'keyboard') fireEvent.keyDown(surface, { key: 'ArrowUp' })
      if (input === 'zoom') fireEvent.click(screen.getByRole('button', { name: '지도 확대' }))
      fakeSdk.setCurrentCenter(37.6, 127.1)
      fakeSdk.emitIdle()
    })
    expect(fakeSdk.morphMap).not.toHaveBeenCalled()
    expect(fakeSdk.panToMap).not.toHaveBeenCalled()
    expect(onViewportChange).toHaveBeenLastCalledWith(expect.objectContaining({
      center: { latitude: 37.6, longitude: 127.1 },
    }))
    rerender(
      <NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={2} cameraTarget={cameraTarget} />,
    )
    expect(fakeSdk.morphMap).toHaveBeenCalledOnce()
  })

  it('이미 offset이 반영된 위치를 다시 요청하면 현재 viewport를 즉시 알린다', async () => {
    const fakeSdk = createFakeSdk()
    const onViewportChange = vi.fn()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const cameraTarget = {
      latitude: 37.51, longitude: 127.02, screenOffset: { x: 200, y: -60 }, zoom: 14,
    }
    const { rerender } = render(
      <NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={1} cameraTarget={cameraTarget} onViewportChange={onViewportChange} />,
    )
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    act(() => fakeSdk.emitInit())
    expect(fakeSdk.morphMap).toHaveBeenCalledOnce()

    rerender(
      <NaverMap representation="INDIVIDUAL" markers={[]} cameraRequestId={2} cameraTarget={cameraTarget} onViewportChange={onViewportChange} />,
    )

    expect(onViewportChange).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({
      center: { latitude: expect.closeTo(37.5112), longitude: expect.closeTo(127.016) }, zoom: 14,
    }))
  })

  it('URL 직렬화 정밀도 안의 camera 차이는 무시하고 더 큰 차이만 적용한다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    const { rerender } = render(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraTarget={{
          latitude: 37.510001,
          longitude: 127.020001,
          zoom: 15.001,
        }}
      />,
    )

    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    expect(fakeSdk.panToMap).not.toHaveBeenCalled()
    expect(fakeSdk.setZoomMap).not.toHaveBeenCalled()

    rerender(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraTarget={{
          latitude: 37.510004,
          longitude: 127.020004,
          zoom: 15.004,
        }}
      />,
    )

    expect(fakeSdk.panToMap).not.toHaveBeenCalled()
    expect(fakeSdk.setZoomMap).not.toHaveBeenCalled()

    rerender(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraTarget={{
          latitude: 37.51002,
          longitude: 127.020004,
          zoom: 15.004,
        }}
      />,
    )

    expect(fakeSdk.panToMap).toHaveBeenCalledOnce()
    expect(fakeSdk.setZoomMap).not.toHaveBeenCalled()

    rerender(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraTarget={{
          latitude: 37.51002,
          longitude: 127.02002,
          zoom: 15.004,
        }}
      />,
    )

    expect(fakeSdk.panToMap).toHaveBeenCalledTimes(2)
    expect(fakeSdk.setZoomMap).not.toHaveBeenCalled()

    rerender(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraTarget={{
          latitude: 37.51002,
          longitude: 127.02002,
          zoom: 15.02,
        }}
      />,
    )

    expect(fakeSdk.panToMap).toHaveBeenCalledTimes(2)
    expect(fakeSdk.setZoomMap).toHaveBeenCalledOnce()
  })

  it.each([
    { latitude: Number.NaN, longitude: 127, zoom: 15 },
    { latitude: 91, longitude: 127, zoom: 15 },
    { latitude: -91, longitude: 127, zoom: 15 },
    { latitude: 37, longitude: 181, zoom: 15 },
    { latitude: 37, longitude: -181, zoom: 15 },
    { latitude: 37, longitude: 127, zoom: Number.POSITIVE_INFINITY },
  ])('잘못된 camera target %j은 기본 위치로 시작하고 지도에 전달하지 않는다', async (cameraTarget) => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    render(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        cameraTarget={cameraTarget}
      />,
    )

    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    expect(fakeSdk.mapConstructor).toHaveBeenCalledWith(expect.anything(), expect.objectContaining({
      center: { latitude: 37.5666103, longitude: 126.9783882 }, zoom: 14,
    }))
    expect(fakeSdk.panToMap).not.toHaveBeenCalled()
    expect(fakeSdk.setZoomMap).not.toHaveBeenCalled()
    expect(fakeSdk.morphMap).not.toHaveBeenCalled()
  })

  it.each([
    { southWestLat: 37.7 },
    { northEastLat: 37.4 },
    { southWestLng: 127.2 },
    { northEastLng: 126.7 },
    { southWestLat: Number.NaN },
    { northEastLng: 181 },
  ])('뒤집히거나 잘못된 지역 경계 %j는 초기화 후에도 지도에 전달하지 않는다', async (invalidBounds) => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    render(<NaverMap representation="INDIVIDUAL" markers={[]}
      cameraRequestId={1}
      cameraTarget={{
        ...regionCameraTarget,
        bounds: { ...regionCameraTarget.bounds, ...invalidBounds },
      }} />)
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())

    act(() => fakeSdk.emitInit())

    expect(fakeSdk.fitBoundsMap).not.toHaveBeenCalled()
    expect(fakeSdk.panToMap).not.toHaveBeenCalled()
    expect(fakeSdk.morphMap).not.toHaveBeenCalled()
  })

  it.each<unknown>([
    null,
    { lat: 37.6, lng: () => 127 },
    { lat: () => '37.6', lng: () => 127 },
    { lat: () => 37.6, lng: () => '127' },
  ])('SDK가 좌표 계약을 어긴 중심 %j를 반환하면 viewport를 알리지 않는다', async (center) => {
    const fakeSdk = createFakeSdk()
    const onViewportChange = vi.fn()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    render(<NaverMap representation="INDIVIDUAL" markers={[]}
      onViewportChange={onViewportChange} />)
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    fakeSdk.getCenterMap.mockReturnValue(center)

    act(() => fakeSdk.emitIdle())

    expect(onViewportChange).not.toHaveBeenCalled()
  })

  it.each([
    ['center', Number.NaN, 127],
    ['center', 37.6, Number.POSITIVE_INFINITY],
    ['center', 91, 127],
    ['center', 37.6, -181],
    ['southWest', Number.NEGATIVE_INFINITY, 126.8],
    ['southWest', -91, 126.8],
    ['northEast', 37.7, Number.NaN],
    ['northEast', 37.7, 181],
  ] as const)('SDK %s의 잘못된 좌표 %s/%s는 viewport로 전달하지 않고 회복 후 다시 알린다', async (source, latitude, longitude) => {
    const fakeSdk = createFakeSdk()
    const onViewportChange = vi.fn()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    render(<NaverMap representation="INDIVIDUAL" markers={[]}
      onViewportChange={onViewportChange} />)
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    const invalidCoordinate = { lat: () => latitude, lng: () => longitude }
    if (source === 'center') {
      fakeSdk.getCenterMap.mockReturnValueOnce(invalidCoordinate)
    } else {
      fakeSdk.getBoundsMap.mockReturnValueOnce({
        getSW: () => source === 'southWest'
          ? invalidCoordinate : { lat: () => 37.5, lng: () => 126.8 },
        getNE: () => source === 'northEast'
          ? invalidCoordinate : { lat: () => 37.7, lng: () => 127.1 },
      })
    }

    act(() => fakeSdk.emitIdle())
    expect(onViewportChange).not.toHaveBeenCalled()

    act(() => fakeSdk.emitIdle())
    expect(onViewportChange).toHaveBeenCalledExactlyOnceWith({
      bounds: { southWestLat: 37.5, southWestLng: 126.8, northEastLat: 37.7, northEastLng: 127.1 },
      center: { latitude: 37.5666103, longitude: 126.9783882 },
      zoom: 14,
    })
  })

  it.each([Number.NaN, Number.POSITIVE_INFINITY])('SDK 확대 수준이 %s이면 viewport를 알리지 않는다', async (zoom) => {
    const fakeSdk = createFakeSdk()
    const onViewportChange = vi.fn()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    render(<NaverMap representation="INDIVIDUAL" markers={[]}
      onViewportChange={onViewportChange} />)
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    fakeSdk.setCurrentZoom(zoom)

    act(() => fakeSdk.emitIdle())

    expect(onViewportChange).not.toHaveBeenCalled()
  })

  it.each([
    { x: Number.NaN, y: 0 },
    { x: 0, y: Number.POSITIVE_INFINITY },
  ])('화면 offset %j가 유효하지 않으면 요청한 중심으로 이동한다', async (screenOffset) => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[]} />)
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())

    rerender(<NaverMap representation="INDIVIDUAL" markers={[]}
      cameraTarget={{ latitude: 37.6, longitude: 127, screenOffset }} />)

    expect(fakeSdk.panToMap).toHaveBeenCalledExactlyOnceWith({ latitude: 37.6, longitude: 127 })
    expect(fakeSdk.fromCoordToOffset).not.toHaveBeenCalled()
  })

  it('화면 offset 보정 결과가 잘못된 SDK 좌표이면 원래 요청한 중심으로 이동한다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[]} />)
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    act(() => fakeSdk.emitInit())
    fakeSdk.fromOffsetToCoord.mockReturnValue({ lat: () => 91, lng: () => 127 })

    rerender(<NaverMap representation="INDIVIDUAL" markers={[]}
      cameraTarget={{ latitude: 37.6, longitude: 127, screenOffset: { x: 200, y: 0 } }} />)

    expect(fakeSdk.panToMap).toHaveBeenCalledExactlyOnceWith({ latitude: 37.6, longitude: 127 })
  })

  it('camera 이동과 함께 marker와 idle callback 수명주기를 유지한다', async () => {
    const fakeSdk = createFakeSdk()
    const onMarkerSelect = vi.fn()
    const onViewportChange = vi.fn()
    const markers = [
      {
        ...markerPresentation,
        id: '101',
        latitude: 37.6,
        longitude: 127,
        name: '테스트 단지',
      },
    ] satisfies NaverMapMarker[]
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    const { rerender, unmount } = render(
      <NaverMap representation="INDIVIDUAL"
        markers={markers}
        onMarkerSelect={onMarkerSelect}
        onViewportChange={onViewportChange}
      />,
    )

    await waitFor(() =>
      expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce(),
    )
    expect(fakeSdk.addListener).toHaveBeenCalledWith(
      expect.anything(),
      'idle',
      expect.any(Function),
    )

    act(() => fakeSdk.emitIdle())

    expect(onViewportChange).toHaveBeenCalledWith({
      bounds: {
        southWestLat: 37.5,
        southWestLng: 126.8,
        northEastLat: 37.7,
        northEastLng: 127.1,
      },
      center: {
        latitude: 37.5666103,
        longitude: 126.9783882,
      },
      zoom: 14,
    })
    expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce()

    const markerButton = createdMarkerButton(fakeSdk, 0)
    expect(markerButton).toHaveAttribute('data-complex-id', '101')
    fireEvent.click(markerButton)

    expect(onMarkerSelect).toHaveBeenCalledWith('101')

    rerender(
      <NaverMap representation="INDIVIDUAL"
        cameraTarget={{ latitude: 37.61, longitude: 127.01 }}
        markers={markers}
        onMarkerSelect={onMarkerSelect}
        onViewportChange={onViewportChange}
      />,
    )

    expect(fakeSdk.panToMap).toHaveBeenCalledOnce()
    expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce()

    const mapSurface = document.querySelector('.map-surface')
    if (!(mapSurface instanceof HTMLElement)) {
      throw new Error('지도 surface를 찾을 수 없습니다.')
    }
    const removeWheelListener = vi.spyOn(mapSurface, 'removeEventListener')
    unmount()

    expect(fakeSdk.markerSetMap).toHaveBeenCalledOnce()
    expect(fakeSdk.markerSetMap).toHaveBeenCalledWith(null)
    expect(fakeSdk.removeListener).toHaveBeenCalledTimes(6)
    expect(fakeSdk.removeListener).toHaveBeenCalledWith(expect.objectContaining({ eventName: 'click' }))
    expect(fakeSdk.removeListener).toHaveBeenCalledWith(expect.objectContaining({ eventName: 'dragend' }))
    expect(fakeSdk.removeListener).toHaveBeenCalledWith(
      expect.objectContaining({ eventName: 'init' }),
    )
    expect(removeWheelListener).toHaveBeenCalledWith(
      'wheel',
      expect.any(Function),
    )
  })

  describe('겹치는 단지 묶음', () => {
    const complex = (id: string, changes: Partial<NaverMapMarker> = {}): NaverMapMarker =>
      ({ ...markerPresentation, id, name: `${id} 단지`, latitude: 37.6, longitude: 127, ...changes })
    /** 화면에 보이고 누를 수 있는 단지 상자의 접근성 이름 앞부분 */
    const boxes = () => [...document.querySelectorAll<HTMLButtonElement>('.housing-map-marker:not([inert])')]
      .map((button) => button.getAttribute('aria-label')!.split(',')[0])

    async function renderMarkers(markers: readonly NaverMapMarker[], props: { onMarkerSelect?: () => void, onMarkerHighlight?: (id: string | null) => void, visibleCenterOffset?: () => { x: number, y: number } } = {}) {
      const fakeSdk = createFakeSdk()
      loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
      const map = (next: readonly NaverMapMarker[]) => <NaverMap representation="INDIVIDUAL" markers={next} {...props} />
      const { rerender } = render(map(markers))
      await waitFor(() => expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(markers.length))
      fakeSdk.setZoomMap.mockClear()
      return { fakeSdk, update: (next: readonly NaverMapMarker[]) => rerender(map(next)) }
    }

    it('겹치는 단지를 한 상자로 묶고 숨은 단지는 초점과 접근성에서 뺀다', async () => {
      const { fakeSdk } = await renderMarkers([complex('a'), complex('b', { applicationStatus: 'APPLYING' }), complex('c', { longitude: 127.5 })])
      expect(boxes()).toEqual(['단지 2곳', 'c 단지'])
      const bundle = createdMarkerButton(fakeSdk, 1)
      expect(bundle).toHaveAccessibleName('단지 2곳, 접수중 1곳, 접수중 보증금 1천부터, 확대해서 보기')
      expect(bundle).not.toHaveAttribute('aria-pressed')
      expect(createdMarkerButton(fakeSdk, 0)).toHaveAttribute('inert')
    })

    it('고른 단지는 묶이지 않고, 고르거나 풀어도 다른 상자는 사라지지 않는다', async () => {
      const markers = (selectedId: string | null) => [
        complex('a', { selected: selectedId === 'a' }), complex('b', { selected: selectedId === 'b' }), complex('c', { selected: selectedId === 'c' }),
        complex('d', { longitude: 127.5 }),
      ]
      const { fakeSdk, update } = await renderMarkers(markers(null))
      expect(boxes()).toEqual(['단지 3곳', 'd 단지'])

      update(markers('b'))
      expect(boxes()).toEqual(['단지 2곳', 'b 단지', 'd 단지'])
      const selected = createdMarkerButton(fakeSdk, 1)
      expect(selected).toHaveAttribute('aria-pressed', 'true')
      const zIndex = (index: number) => fakeSdk.markerInstances[index].setZIndex.mock.lastCall?.[0] as number
      expect(zIndex(1)).toBeGreaterThan(Math.max(zIndex(0), zIndex(2), zIndex(3)))

      // 묶음 자리를 갖고 있던 단지를 골랐다 풀어도, 그동안 자리를 이어받은 상자가 그대로 남는다.
      update(markers('a'))
      expect(boxes()).toEqual(['a 단지', '단지 2곳', 'd 단지'])
      update(markers(null))
      expect(createdMarkerButton(fakeSdk, 1)).toHaveAccessibleName(/^단지 3곳,/)
      expect(createdMarkerButton(fakeSdk, 1)).not.toHaveAttribute('aria-pressed')
      expect(createdMarkerButton(fakeSdk, 0)).toHaveAttribute('inert')
      expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(4)
    })

    it('묶음을 누르면 단지를 열지 않고 묶음 가운데로 확대해 한 번에 갈라진다', async () => {
      const onMarkerSelect = vi.fn()
      const { fakeSdk } = await renderMarkers([complex('a'), complex('b', { longitude: 127.001 })], { onMarkerSelect })
      expect(boxes()).toEqual(['단지 2곳'])

      fireEvent.click(createdMarkerButton(fakeSdk, 0))
      expect(onMarkerSelect).not.toHaveBeenCalled()
      expect(fakeSdk.morphMap).toHaveBeenCalledOnce()
      const [center, zoom] = fakeSdk.morphMap.mock.calls[0] as [{ latitude: number, longitude: number }, number]
      expect(center.latitude).toBeCloseTo(37.6)
      expect(center.longitude).toBeCloseTo(127.0005)
      expect(zoom).toBeLessThan(17)
      act(() => fakeSdk.emitIdle())
      expect(boxes()).toEqual(['a 단지', 'b 단지'])

      fireEvent.click(createdMarkerButton(fakeSdk, 0))
      expect(onMarkerSelect).toHaveBeenCalledExactlyOnceWith('a')
      expect(fakeSdk.morphMap).toHaveBeenCalledOnce()
    })

    it('묶음을 누르면 목록이나 검색창에 가리지 않는 자리의 가운데로 옮긴다', async () => {
      const members = [complex('a'), complex('b', { longitude: 127.001 })]
      const plain = await renderMarkers(members)
      fireEvent.click(createdMarkerButton(plain.fakeSdk, 0))
      const middle = plain.fakeSdk.morphMap.mock.lastCall as [{ latitude: number, longitude: number }, number]
      cleanup()

      const { fakeSdk } = await renderMarkers(members, { visibleCenterOffset: () => ({ x: 200, y: 40 }) })
      fireEvent.click(createdMarkerButton(fakeSdk, 0))
      const [center, zoom] = fakeSdk.morphMap.mock.lastCall as [{ latitude: number, longitude: number }, number]
      expect(zoom).toBe(middle[1])
      // 왼쪽이 가려졌으니 지도 가운데를 왼쪽으로 옮겨야 묶음이 오른쪽에 온다.
      expect(center.longitude).toBeLessThan(middle[0].longitude)
      expect(center.latitude).not.toBe(middle[0].latitude)
    })

    it('주소가 같은 단지는 비켜 놓는 배율까지 확대해 모두 겹치지 않게 보이고, 하나를 골라도 자리가 그대로다', async () => {
      const markers = ['a', 'b', 'c'].map((id) => complex(id))
      const { fakeSdk, update } = await renderMarkers(markers)
      fireEvent.click(createdMarkerButton(fakeSdk, 0))
      expect(fakeSdk.morphMap.mock.lastCall?.[1]).toBe(17)
      act(() => fakeSdk.emitIdle())

      expect(boxes()).toEqual(['a 단지', 'b 단지', 'c 단지'])
      const places = () => [0, 1, 2].map((index) => createdMarkerButton(fakeSdk, index).style.translate)
      const heights = places().map((translate) => Number.parseFloat(translate.split(' ')[1] ?? '0')).sort((left, right) => left - right)
      expect(heights[1] - heights[0]).toBeGreaterThanOrEqual(55)
      expect(heights[2] - heights[1]).toBeGreaterThanOrEqual(55)
      const before = places()
      update(markers.map((marker) => ({ ...marker, selected: marker.id === 'b' })))
      expect(places()).toEqual(before)

      act(() => { fakeSdk.setCurrentZoom(14); fakeSdk.emitIdle() })
      expect(boxes()).toEqual(['단지 2곳', 'b 단지'])
      expect(places()).toEqual(['', '', ''])
    })

    it('움직임 줄이기 설정에서는 확대 과정을 보이지 않고 바로 옮긴다', async () => {
      vi.stubGlobal('matchMedia', vi.fn((query: string) => ({ matches: query.includes('reduced-motion'), addEventListener: vi.fn(), removeEventListener: vi.fn() })))
      const { fakeSdk } = await renderMarkers([complex('a'), complex('b')])
      fireEvent.click(createdMarkerButton(fakeSdk, 0))
      expect(fakeSdk.morphMap).not.toHaveBeenCalled()
      expect(fakeSdk.setCenterMap).toHaveBeenCalledExactlyOnceWith({ latitude: 37.6, longitude: 127 })
      expect(fakeSdk.setZoomMap).toHaveBeenCalledExactlyOnceWith(17)
    })

    it('묶음에 마우스를 올리면 단지 목록 카드를 열고, 목록에서 가리킨 단지는 자기 카드를 연다', async () => {
      const onMarkerHighlight = vi.fn()
      const markers = [complex('a'), complex('b')]
      const { fakeSdk, update } = await renderMarkers(markers, { onMarkerHighlight })
      const [bundle, hidden] = [0, 1].map((index) => createdMarkerButton(fakeSdk, index))
      const card = (button: HTMLElement) => button.querySelector('.housing-map-marker__card')!
      await hoverWithMouse(bundle)
      expect(bundle).toHaveClass('is-previewing')
      expect(card(bundle)).toHaveTextContent('국민 a 단지1천 /23만국민 b 단지1천 /23만')
      // 묶음은 단지 하나가 아니라서 목록에서 어느 줄도 강조하지 않는다.
      expect(onMarkerHighlight).not.toHaveBeenCalled()
      fireEvent.pointerLeave(bundle, { pointerType: 'mouse' })

      update(markers.map((marker) => ({ ...marker, highlighted: marker.id === 'b' })))
      expect(hidden).toHaveClass('is-highlighted')
      expect(card(hidden)).toHaveTextContent(/^b 단지LH · 국민임대/)
      expect(bundle).not.toHaveClass('is-highlighted')
      update(markers.map((marker) => ({ ...marker, highlighted: marker.id === 'a' })))
      expect(card(bundle)).toHaveTextContent(/^a 단지LH · 국민임대/)
    })

    it('카드를 펼친 채 축소해 묶이면 묶음 목록으로 바꾸고 목록 강조를 푼다', async () => {
      const onMarkerHighlight = vi.fn()
      const { fakeSdk } = await renderMarkers([complex('a'), complex('b', { longitude: 127.005 })], { onMarkerHighlight })
      expect(boxes()).toEqual(['a 단지', 'b 단지'])
      const [a, b] = [0, 1].map((index) => createdMarkerButton(fakeSdk, index))
      const zoomTo = (zoom: number) => act(() => { fakeSdk.setCurrentZoom(zoom); fakeSdk.emitIdle() })

      await hoverWithMouse(a)
      expect(onMarkerHighlight).toHaveBeenLastCalledWith('a')
      zoomTo(12)
      expect(boxes()).toEqual(['단지 2곳'])
      expect(a.querySelector('.housing-map-marker__card')).toHaveTextContent(/^단지 2곳/)
      expect(onMarkerHighlight).toHaveBeenLastCalledWith(null)
      fireEvent.pointerLeave(a, { pointerType: 'mouse' })

      zoomTo(14)
      await hoverWithMouse(b)
      expect(onMarkerHighlight).toHaveBeenLastCalledWith('b')
      zoomTo(12)
      expect(b).not.toHaveClass('is-previewing')
      expect(onMarkerHighlight).toHaveBeenLastCalledWith(null)
    })
  })

  it.each(['pointerUp', 'pointerCancel'] as const)('모바일에서 누르는 동안만 마커를 펼치고 %s 뒤에는 접는다', async release => {
    vi.stubGlobal('matchMedia', vi.fn(() => ({ matches: true, addEventListener: vi.fn(), removeEventListener: vi.fn() })))
    const fakeSdk = createFakeSdk()
    const onHighlight = vi.fn()
    const markers = ['a', 'b'].map(id => ({ ...markerPresentation, id,
      latitude: 37.6, longitude: id === 'a' ? 127 : 127.1, name: id }))
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    render(<NaverMap representation="INDIVIDUAL" markers={markers} onMarkerHighlight={onHighlight} />)
    await waitFor(() => expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(2))
    const a = createdMarkerButton(fakeSdk, 0)
    const b = createdMarkerButton(fakeSdk, 1)
    focusWithKeyboard(a)
    expect(a).toHaveClass('is-previewing')

    fireEvent.pointerEnter(b, { pointerType: 'touch' })
    fireEvent.pointerDown(b, { pointerType: 'touch' })
    expect(a).not.toHaveClass('is-previewing')
    expect(b).not.toHaveClass('is-previewing')
    await act(() => new Promise(resolve => setTimeout(resolve, MARKER_HOVER_DELAY_MS)))
    expect(b).toHaveClass('is-previewing')
    expect(onHighlight).toHaveBeenLastCalledWith('b')
    expect(fakeSdk.markerInstances[1].setZIndex).toHaveBeenLastCalledWith(4_000_000)

    // After lifting, the emulated mouse events and focus of a tap must not expand it again.
    fireEvent[release](b, { pointerType: 'touch' })
    fireEvent.mouseEnter(b)
    act(() => b.focus())
    await act(() => new Promise(resolve => setTimeout(resolve, MARKER_HOVER_DELAY_MS)))
    expect(b).not.toHaveClass('is-previewing')
    expect(onHighlight).toHaveBeenLastCalledWith(null)
    expect(fakeSdk.markerInstances[1].setZIndex).toHaveBeenLastCalledWith(1_000_001)
  })

  it('마커를 누른 채 다른 손가락을 대거나 지도를 끌면 펼친 카드를 접는다', async () => {
    vi.stubGlobal('matchMedia', vi.fn(() => ({ matches: true, addEventListener: vi.fn(), removeEventListener: vi.fn() })))
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    render(<NaverMap representation="INDIVIDUAL" markers={[{ ...markerPresentation, id: 'a', latitude: 37.6, longitude: 127, name: 'a' }]} />)
    await waitFor(() => expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce())
    const a = createdMarkerButton(fakeSdk, 0)

    fireEvent.pointerDown(a, { pointerType: 'touch', pointerId: 1, clientX: 100, clientY: 100 })
    fireEvent.pointerMove(a, { pointerType: 'touch', pointerId: 1, clientX: 102, clientY: 100 })
    await act(() => new Promise(resolve => setTimeout(resolve, MARKER_HOVER_DELAY_MS)))
    expect(a).toHaveClass('is-previewing')
    fireEvent.pointerDown(document.body, { pointerType: 'touch', pointerId: 2 })
    expect(a).not.toHaveClass('is-previewing')
    fireEvent.pointerUp(a, { pointerType: 'touch', pointerId: 1 })

    fireEvent.pointerDown(a, { pointerType: 'touch', pointerId: 3, clientX: 100, clientY: 100 })
    await act(() => new Promise(resolve => setTimeout(resolve, MARKER_HOVER_DELAY_MS)))
    expect(a).toHaveClass('is-previewing')
    fireEvent.pointerMove(a, { pointerType: 'touch', pointerId: 3, clientX: 120, clientY: 100 })
    expect(a).not.toHaveClass('is-previewing')
    fireEvent.pointerUp(a, { pointerType: 'touch', pointerId: 3 })

    // 바로 끌기 시작한 손가락에는 카드가 한 번도 비치지 않는다.
    fireEvent.pointerDown(a, { pointerType: 'touch', pointerId: 4, clientX: 100, clientY: 100 })
    fireEvent.pointerMove(a, { pointerType: 'touch', pointerId: 4, clientX: 120, clientY: 100 })
    await act(() => new Promise(resolve => setTimeout(resolve, MARKER_HOVER_DELAY_MS)))
    expect(a).not.toHaveClass('is-previewing')
  })

  it.each(['touch', 'pen'])('호버 수집이 연결되어도 모바일 %s 선택은 손을 떼면 접히고 호버 정보를 붙이지 않는다', async pointerType => {
    vi.stubGlobal('matchMedia', () => ({ matches: true, addEventListener: vi.fn(), removeEventListener: vi.fn() }))
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const hover: MarkerHoverAttribution = { complex_id: 'b', exploration_id: crypto.randomUUID(),
      hover_id: crypto.randomUUID(), measurement_version: 'marker_hover_v1' }
    const attribution = vi.fn(() => hover)
    const analytics: MarkerHoverAnalytics = { attribution, available: vi.fn(() => false),
      begin: vi.fn(() => null), end: vi.fn(), connect: () => () => {}, subscribe: () => () => {} }
    const onSelect = vi.fn()
    const onHighlight = vi.fn()
    const markers = ['a', 'b'].map(id => ({ ...markerPresentation, id,
      latitude: 37.6, longitude: id === 'a' ? 127 : 127.1, name: id }))
    render(<NaverMap representation="INDIVIDUAL" markers={markers} markerHoverAnalytics={analytics}
      onMarkerSelect={onSelect} onMarkerHighlight={onHighlight} />)
    await waitFor(() => expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(2))
    const a = createdMarkerButton(fakeSdk, 0)
    const b = createdMarkerButton(fakeSdk, 1)
    focusWithKeyboard(a)
    fireEvent.pointerDown(b, { pointerType })
    await act(() => new Promise(resolve => setTimeout(resolve, MARKER_HOVER_DELAY_MS)))
    expect(fakeSdk.markerInstances[0].setZIndex).toHaveBeenLastCalledWith(1_000_000)
    expect(fakeSdk.markerInstances[1].setZIndex).toHaveBeenLastCalledWith(4_000_000)
    fireEvent.pointerUp(b, { pointerType })
    const click = new MouseEvent('click', { bubbles: true, detail: 1 })
    Object.defineProperty(click, 'pointerType', { value: pointerType })
    fireEvent(b, click)
    expect(onSelect).toHaveBeenLastCalledWith('b')
    expect(attribution).not.toHaveBeenCalled()
    expect(b).not.toHaveClass('is-previewing')
    expect(onHighlight).toHaveBeenLastCalledWith(null)
  })

  it('개별 marker hover와 focus를 카드에 전달하고 강조만 바뀌면 DOM을 유지한다', async () => {
    const fakeSdk = createFakeSdk()
    const onMarkerHighlight = vi.fn()
    const nextMarkerHighlight = vi.fn()
    const marker = {
      ...markerPresentation,
      id: '101',
      latitude: 37.6,
      longitude: 127,
      name: '테스트 단지',
    } satisfies NaverMapMarker
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    const { rerender } = render(
      <NaverMap representation="INDIVIDUAL" markers={[marker]} onMarkerHighlight={onMarkerHighlight} />,
    )

    await waitFor(() =>
      expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce(),
    )
    const markerButton = createdMarkerButton(fakeSdk, 0)

    await hoverWithMouse(markerButton)
    focusWithKeyboard(markerButton)
    fireEvent.pointerLeave(markerButton, { pointerType: 'mouse' })

    expect(onMarkerHighlight).toHaveBeenLastCalledWith('101')

    rerender(
      <NaverMap representation="INDIVIDUAL"
        markers={[{ ...marker, highlighted: true }]}
        onMarkerHighlight={nextMarkerHighlight}
      />,
    )

    expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce()
    expect(markerButton).toHaveClass('is-highlighted')
    expect(fakeSdk.markerSetZIndex).toHaveBeenLastCalledWith(4_000_000)
    act(() => fakeSdk.emitIdle())
    expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce()
    expect(markerButton).toHaveFocus()

    markerButton.blur()

    expect(nextMarkerHighlight).toHaveBeenLastCalledWith(null)

    nextMarkerHighlight.mockClear()
    fireEvent.pointerEnter(markerButton, { pointerType: 'mouse' })
    rerender(
      <NaverMap representation="INDIVIDUAL"
        markers={[{ ...marker, latitude: 37.61 }]}
        onMarkerHighlight={nextMarkerHighlight}
      />,
    )

    expect(nextMarkerHighlight).toHaveBeenLastCalledWith(null)
    expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(2)
  })

  it.each(['individual', 'aggregate'] as const)(
    '%s marker의 Enter와 Space 입력 양쪽 단계를 지도에 전달하지 않고 기본 동작은 보존한다',
    async (kind) => {
      const fakeSdk = createFakeSdk()
      const markers = [{
        ...markerPresentation, id: '101', latitude: 37.6, longitude: 127, name: '키보드 단지',
      }]
      loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
      render(kind === 'aggregate'
        ? <NaverMap representation="AGGREGATE"
            aggregateMarkers={[aggregateMarker]} onAggregateMarkerSelect={vi.fn()} />
        : <NaverMap representation="INDIVIDUAL" markers={markers} />)
      await waitFor(() => expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce())
      const markerButton = createdMarkerButton(fakeSdk, 0)
      const mapKeyboard = vi.fn()
      document.body.addEventListener('keydown', mapKeyboard)
      document.body.addEventListener('keyup', mapKeyboard)
      try {
        for (const key of ['Enter', ' ']) {
          for (const type of ['keydown', 'keyup']) {
            const event = new KeyboardEvent(type, {
              key,
              bubbles: true,
              cancelable: true,
            })
            fireEvent(markerButton, event)
            expect(event.defaultPrevented).toBe(false)
          }
        }
        expect(mapKeyboard).not.toHaveBeenCalled()
      } finally {
        document.body.removeEventListener('keydown', mapKeyboard)
        document.body.removeEventListener('keyup', mapKeyboard)
      }
    },
  )

  it.each(['individual', 'aggregate'] as const)(
    '%s marker는 키보드와 포인터 클릭을 SDK 좌표 처리 전에 한 번만 선택한다',
    async (kind) => {
      const fakeSdk = createFakeSdk()
      const onMarkerSelect = vi.fn()
      const markers = [{
        ...markerPresentation, id: '101', latitude: 37.6, longitude: 127, name: '클릭 단지',
      }]
      loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
      render(kind === 'aggregate'
        ? <NaverMap representation="AGGREGATE"
            aggregateMarkers={[aggregateMarker]} onAggregateMarkerSelect={onMarkerSelect} />
        : <NaverMap representation="INDIVIDUAL" markers={markers} onMarkerSelect={onMarkerSelect} />)
      await waitFor(() => expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce())
      const markerButton = createdMarkerButton(fakeSdk, 0)
      const sdkPointerClick = vi.fn()
      markerButton.addEventListener('click', sdkPointerClick)
      markerButton.parentElement?.parentElement?.addEventListener('click', sdkPointerClick)

      for (const detail of [0, 1]) {
        onMarkerSelect.mockClear()
        fireEvent.click(markerButton, { detail })
        expect(onMarkerSelect).toHaveBeenCalledOnce()
        if (kind === 'individual') {
          expect(onMarkerSelect).toHaveBeenCalledWith('101')
        }
      }
      expect(sdkPointerClick).not.toHaveBeenCalled()
    },
  )

  it.each(['individual', 'aggregate'] as const)(
    '%s marker 위에서 시작한 지도 끌기는 손을 떼도 선택하지 않고, 제자리 누름은 선택한다',
    async (kind) => {
      const fakeSdk = createFakeSdk()
      const onMarkerSelect = vi.fn()
      loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
      render(kind === 'aggregate'
        ? <NaverMap representation="AGGREGATE"
            aggregateMarkers={[aggregateMarker]} onAggregateMarkerSelect={onMarkerSelect} />
        : <NaverMap representation="INDIVIDUAL" onMarkerSelect={onMarkerSelect}
            markers={[{ ...markerPresentation, id: '101', name: '끌기 단지', latitude: 37.6, longitude: 127 }]} />)
      await waitFor(() => expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce())
      const markerButton = createdMarkerButton(fakeSdk, 0)

      fireEvent.pointerDown(markerButton, { clientX: 100, clientY: 100 })
      fireEvent.click(markerButton, { detail: 1, clientX: 180, clientY: 140 })
      expect(onMarkerSelect).not.toHaveBeenCalled()

      fireEvent.pointerDown(markerButton, { clientX: 100, clientY: 100 })
      fireEvent.click(markerButton, { detail: 1, clientX: 102, clientY: 101 })
      expect(onMarkerSelect).toHaveBeenCalledOnce()

      // 끌기 뒤의 키보드 선택은 남은 누름 위치에 막히지 않는다.
      fireEvent.pointerDown(markerButton, { clientX: 100, clientY: 100 })
      fireEvent.click(markerButton, { detail: 1, clientX: 180, clientY: 140 })
      fireEvent.click(markerButton, { detail: 0 })
      expect(onMarkerSelect).toHaveBeenCalledTimes(2)
    },
  )

  it(
    '선택만 변경하면 마커와 포커스를 유지하고 필요한 표시만 갱신한다',
    async () => {
      const fakeSdk = createFakeSdk()
      const onMarkerSelect = vi.fn()
      const nextMarkerSelect = vi.fn()
      const markers = ['a', 'b', 'c'].map((id, index) => ({
        ...markerPresentation,
        id,
        latitude: 37.5,
        longitude: 127 + index * 0.01,
        name: `${id} 단지`,
        highlighted: id === 'b',
      }))
      loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
      function renderMap(selectedId: string | null, onSelect = onMarkerSelect) {
        const nextMarkers = markers.map((marker) => ({
          ...marker,
          selected: marker.id === selectedId,
        }))
        return <NaverMap
          representation="INDIVIDUAL"
          markers={nextMarkers}
          onMarkerSelect={onSelect}
        />
      }
      const { rerender, unmount } = render(renderMap(null))
      await waitFor(() => expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(3))
      const buttons = [0, 1, 2].map((index) => createdMarkerButton(fakeSdk, index))
      const [a, b, c] = buttons
      const [aOverlay, bOverlay, cOverlay] = fakeSdk.markerInstances
      buttons.forEach((button) => expect(button).toHaveAttribute('aria-pressed', 'false'))
      c.focus()
      const focus = vi.spyOn(HTMLButtonElement.prototype, 'focus')
      fakeSdk.markerInstances.forEach(({ setZIndex }) => setZIndex.mockClear())

      rerender(renderMap('a'))
      expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(3)
      expect(fakeSdk.markerSetMap).not.toHaveBeenCalled()
      expect(a).toHaveClass('is-selected')
      expect(a).toHaveAttribute('aria-pressed', 'true')
      expect(aOverlay.setZIndex).toHaveBeenLastCalledWith(3_000_000)
      expect(bOverlay.setZIndex).not.toHaveBeenCalled()
      expect(cOverlay.setZIndex).not.toHaveBeenCalled()

      rerender(renderMap('b', nextMarkerSelect))
      expect(a).not.toHaveClass('is-selected')
      expect(a).toHaveAttribute('aria-pressed', 'false')
      expect(aOverlay.setZIndex).toHaveBeenLastCalledWith(1_000_000)
      expect(b).toHaveClass('is-selected', 'is-highlighted')
      expect(b).toHaveAttribute('aria-pressed', 'true')
      expect(bOverlay.setZIndex).toHaveBeenLastCalledWith(3_000_001)
      fireEvent.click(b)
      expect(nextMarkerSelect).toHaveBeenCalledExactlyOnceWith('b')
      expect(onMarkerSelect).not.toHaveBeenCalled()

      rerender(renderMap(null))
      expect(b).not.toHaveClass('is-selected')
      expect(b).toHaveAttribute('aria-pressed', 'false')
      expect(b).toHaveClass('is-highlighted')
      expect(bOverlay.setZIndex).toHaveBeenLastCalledWith(2_000_001)
      const updateCount = fakeSdk.markerSetZIndex.mock.calls.length
      rerender(renderMap(null))
      act(() => fakeSdk.emitIdle())
      expect(fakeSdk.markerSetZIndex).toHaveBeenCalledTimes(updateCount)
      expect(cOverlay.setZIndex).not.toHaveBeenCalled()
      expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(3)
      expect(fakeSdk.markerSetMap).not.toHaveBeenCalled()
      buttons.forEach((button) => expect(button).toBeInTheDocument())
      expect(c).toHaveFocus()
      expect(focus).not.toHaveBeenCalled()
      focus.mockRestore()

      unmount()
      fakeSdk.markerInstances.forEach(({ setMap }) => {
        expect(setMap).toHaveBeenCalledExactlyOnceWith(null)
      })
    },
  )

  it.each(['individual', 'aggregate'] as const)(
    '%s marker 데이터 갱신으로 overlay를 교체해도 같은 마커에 키보드 포커스를 복원한다',
    async (kind) => {
      const fakeSdk = createFakeSdk()
      const onAggregateMarkerSelect = vi.fn()
      const individual = {
        ...markerPresentation, id: '101', latitude: 37.6, longitude: 127, name: '포커스 단지',
      }
      loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
      const renderMap = (updated: boolean) => kind === 'aggregate'
        ? <NaverMap representation="AGGREGATE"
            aggregateMarkers={[{ ...aggregateMarker, uniqueComplexCount: updated ? 17 : 42 }]}
            onAggregateMarkerSelect={onAggregateMarkerSelect} />
        : <NaverMap representation="INDIVIDUAL"
            markers={[{ ...individual, name: updated ? '갱신한 포커스 단지' : individual.name }]} />
      const { rerender } = render(renderMap(false))
      await waitFor(() => expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce())
      const previousButton = createdMarkerButton(fakeSdk, 0)
      previousButton.focus()

      rerender(renderMap(true))

      expect(previousButton).not.toBeInTheDocument()
      expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(2)
      await waitFor(() => expect(createdMarkerButton(fakeSdk, 1)).toHaveFocus())
    },
  )

  it('같은 단지의 공고 상태만 바뀌어도 마커 상태와 접근성 안내를 갱신한다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const renderMap = (applicationStatus: 'BEFORE_APPLICATION' | 'APPLYING' | null) => {
      const marker = {
        ...markerPresentation,
        id: 'status-marker',
        latitude: 37.5,
        longitude: 127,
        name: '상태 확인 단지',
        applicationStatus,
        selected: true,
      }
      return <NaverMap representation="INDIVIDUAL" markers={[marker]} />
    }
    const { rerender } = render(renderMap('BEFORE_APPLICATION'))
    const upcoming = await screen.findByRole('button', { name: /상태 확인 단지.*단지 상세 보기/ })
    expect(upcoming).toHaveAttribute('data-application-status', 'BEFORE_APPLICATION')
    expect(upcoming).toHaveAccessibleName(/공고중/)
    expect(upcoming).toHaveAttribute('aria-pressed', 'true')

    rerender(renderMap('APPLYING'))
    const applying = screen.getByRole('button', { name: /상태 확인 단지.*접수중/ })
    expect(applying).toHaveAttribute('data-application-status', 'APPLYING')
    expect(applying).toHaveClass('is-selected')

    rerender(renderMap(null))
    const neutral = screen.getByRole('button', { name: /상태 확인 단지.*단지 상세 보기/ })
    expect(neutral).not.toHaveAttribute('data-application-status')
    expect(neutral).not.toHaveAccessibleName(/공고중|접수중/)
    expect(neutral).toHaveAttribute('aria-pressed', 'true')
  })

  it('면적만 변경되어도 확장 정보를 갱신하고 hover와 focus 중에는 최상단을 유지한다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const marker = { ...markerPresentation, id: 'area', latitude: 37.5, longitude: 127,
      name: '면적 확인 단지', exclusiveAreaLabel: '36㎡' }
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[marker]} />)
    const button = await screen.findByRole('button', { name: /면적 확인 단지/ })
    expect(button).toHaveTextContent('전용 36㎡')
    await hoverWithMouse(button)
    expect(fakeSdk.markerSetZIndex).toHaveBeenLastCalledWith(4_000_000)
    focusWithKeyboard(button)
    fireEvent.pointerLeave(button, { pointerType: 'mouse' })
    expect(fakeSdk.markerSetZIndex).toHaveBeenLastCalledWith(4_000_000)
    button.blur()
    expect(fakeSdk.markerSetZIndex).toHaveBeenLastCalledWith(1_000_000)
    rerender(<NaverMap representation="INDIVIDUAL" markers={[{ ...marker, exclusiveAreaLabel: '36 ~ 44㎡' }]} />)
    expect(screen.getByRole('button', { name: /전용면적 36 ~ 44㎡/ })).toHaveTextContent('전용 36 ~ 44㎡')
  })

  it('선택 이후 idle과 동일 데이터에서는 마커를 유지하고 실제 데이터 변경은 반영한다', async () => {
    const fakeSdk = createFakeSdk()
    const marker = {
      ...markerPresentation,
      id: 'a',
      latitude: 37.5,
      longitude: 127,
      name: 'a 단지',
      selected: true,
    }
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(
      <NaverMap representation="INDIVIDUAL" markers={[marker]} />,
    )
    await waitFor(() => expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce())
    const firstButton = createdMarkerButton(fakeSdk, 0)
    expect(firstButton).toHaveClass('is-selected')
    expect(fakeSdk.markerInstances[0].setZIndex).toHaveBeenLastCalledWith(3_000_000)
    rerender(<NaverMap representation="INDIVIDUAL"
      markers={[{ ...marker, selected: false }]} />)
    rerender(<NaverMap representation="INDIVIDUAL"
      markers={[{ ...marker }]} />)
    act(() => fakeSdk.emitIdle())
    expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce()
    expect(fakeSdk.markerSetMap).not.toHaveBeenCalled()
    expect(firstButton).toHaveClass('is-selected')

    rerender(<NaverMap representation="INDIVIDUAL"
      markers={[{ ...marker, monthlyRent: {
        digits: '24', unit: '만', exactLabel: '240,000원',
      } }]} />)
    expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(2)
    expect(firstButton).not.toBeInTheDocument()
    expect(createdMarkerButton(fakeSdk, 1)).toHaveTextContent('/24만')
    expect(createdMarkerButton(fakeSdk, 1)).toHaveClass('is-selected')
    expect(fakeSdk.markerInstances[1].setZIndex).toHaveBeenLastCalledWith(3_000_000)
    rerender(<NaverMap representation="INDIVIDUAL" markers={[]} />)
    expect(fakeSdk.markerSetMap).toHaveBeenCalledTimes(2)
    expect(createdMarkerButton(fakeSdk, 1)).not.toBeInTheDocument()
  })

  it('처음 표시하는 마커는 SDK 위치 요소 안에서 시간차를 두고 등장하고 효과를 정리한다', async () => {
    const fakeSdk = createFakeSdk()
    const markers = Array.from({ length: 8 }, (_, index) => ({
      ...markerPresentation,
      id: String(index),
      latitude: 37.5,
      longitude: 127 + index * 0.01,
      name: `${index} 단지`,
    }))
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    render(<NaverMap representation="INDIVIDUAL" markers={markers} />)

    const buttons = await screen.findAllByRole('button', { name: /단지 상세 보기/ })
    const expectedDelays = ['0ms', '10ms', '20ms', '30ms', '40ms', '40ms', '40ms', '40ms']
    buttons.forEach((button, index) => {
      const motion = button.parentElement
      expect(motion).toHaveClass('housing-marker-enter')
      expect(motion?.parentElement).toHaveClass('housing-marker-content')
      expect(motion?.style.getPropertyValue('--marker-enter-delay')).toBe(expectedDelays[index])
    })
    const firstMotion = buttons[0].parentElement!
    fireEvent.animationEnd(firstMotion)
    expect(firstMotion).not.toHaveClass('housing-marker-enter')
    expect(firstMotion.style.getPropertyValue('--marker-enter-delay')).toBe('')
    const secondMotion = buttons[1].parentElement!
    fireEvent(secondMotion, new Event('animationcancel', { bubbles: true }))
    expect(secondMotion).not.toHaveClass('housing-marker-enter')
  })

  it('필터 변경처럼 등장 효과를 끄면 남는 마커는 그대로 두고 새 마커도 바로 바꾼다', async () => {
    const fakeSdk = createFakeSdk()
    const [a, b, c] = ['a', 'b', 'c'].map((id, index) => ({
      ...markerPresentation,
      id,
      latitude: 37.5,
      longitude: 127 + index * 0.01,
      name: `${id} 단지`,
    }))
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[a, b]} />)
    const aButton = await screen.findByRole('button', { name: /^a 단지,/ })

    rerender(<NaverMap representation="INDIVIDUAL" markers={[a, c]} animateMarkerEntry={false} />)

    expect(screen.getByRole('button', { name: /^a 단지,/ })).toBe(aButton)
    expect(screen.queryByRole('button', { name: /^b 단지,/ })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: /^c 단지,/ }).parentElement).not.toHaveClass('housing-marker-enter')
  })

  it('조회 결과 일부가 바뀌면 기존 마커와 포커스를 유지하고 새 마커만 등장한다', async () => {
    const fakeSdk = createFakeSdk()
    const onMarkerSelect = vi.fn()
    const nextMarkerSelect = vi.fn()
    const onMarkerHighlight = vi.fn()
    const [a, b, c] = ['a', 'b', 'c'].map((id, index) => ({
      ...markerPresentation,
      id,
      latitude: 37.5,
      longitude: 127 + index * 0.01,
      name: `${id} 단지`,
    }))
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender, unmount } = render(
      <NaverMap representation="INDIVIDUAL" markers={[a, b]}
        onMarkerSelect={onMarkerSelect} onMarkerHighlight={onMarkerHighlight} />,
    )
    const aButton = await screen.findByRole('button', { name: /^a 단지,/ })
    const bButton = screen.getByRole('button', { name: /^b 단지,/ })
    fireEvent.animationEnd(aButton.parentElement!)
    aButton.focus()
    const focus = vi.spyOn(HTMLButtonElement.prototype, 'focus')

    rerender(<NaverMap representation="INDIVIDUAL" markers={[a, c]}
      onMarkerSelect={nextMarkerSelect} onMarkerHighlight={onMarkerHighlight} />)

    expect(screen.getByRole('button', { name: /^a 단지,/ })).toBe(aButton)
    expect(aButton).toHaveFocus()
    expect(focus).not.toHaveBeenCalled()
    expect(onMarkerHighlight).toHaveBeenLastCalledWith('a')
    expect(aButton.parentElement).not.toHaveClass('housing-marker-enter')
    expect(bButton).not.toBeInTheDocument()
    fireEvent.click(bButton)
    expect(onMarkerSelect).not.toHaveBeenCalled()
    expect(nextMarkerSelect).not.toHaveBeenCalled()
    fireEvent.click(aButton)
    expect(nextMarkerSelect).toHaveBeenCalledExactlyOnceWith('a')
    const cButton = screen.getByRole('button', { name: /^c 단지,/ })
    expect(cButton.parentElement).toHaveClass('housing-marker-enter')
    expect(cButton.parentElement?.style.getPropertyValue('--marker-enter-delay')).toBe('0ms')

    rerender(<NaverMap representation="INDIVIDUAL" markers={[
      { ...a, selected: true, highlighted: true },
      { ...c, monthlyRent: { digits: '25', unit: '만', exactLabel: '250,000원' } },
    ]} onMarkerSelect={nextMarkerSelect} onMarkerHighlight={onMarkerHighlight} />)
    act(() => fakeSdk.emitIdle())
    expect(screen.getByRole('button', { name: /^a 단지,/ })).toBe(aButton)
    expect(aButton).toHaveClass('is-selected', 'is-highlighted')
    expect(aButton.parentElement).not.toHaveClass('housing-marker-enter')
    const updatedC = screen.getByRole('button', { name: /^c 단지,/ })
    expect(updatedC).toHaveTextContent('/25만')
    expect(updatedC.parentElement).not.toHaveClass('housing-marker-enter')
    focus.mockRestore()
    unmount()
    nextMarkerSelect.mockClear()
    fireEvent.click(aButton)
    fireEvent.click(updatedC)
    expect(nextMarkerSelect).not.toHaveBeenCalled()
  })

  it('모션 감소 설정에서는 새 마커도 등장 효과 없이 바로 표시한다', async () => {
    const fakeSdk = createFakeSdk()
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === '(prefers-reduced-motion: reduce)' }))
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    render(<NaverMap representation="INDIVIDUAL" markers={[{
      ...markerPresentation, id: 'a', latitude: 37.5, longitude: 127, name: 'a 단지',
    }]} />)
    const button = await screen.findByRole('button', { name: /^a 단지,/ })
    expect(button.parentElement).not.toHaveClass('housing-marker-enter')
    expect(button.parentElement?.style.getPropertyValue('--marker-enter-delay')).toBe('')
  })

  it('hover 중인 마커가 제거되면 유지된 키보드 포커스 마커의 강조를 복원한다', async () => {
    const fakeSdk = createFakeSdk()
    const markers = ['a', 'b'].map((id, index) => ({
      ...markerPresentation, id, latitude: 37.5, longitude: 127 + index * 0.01, name: `${id} 단지`,
    }))
    function HighlightedMap({ items }: { items: NaverMapMarker[] }) {
      const [highlightedId, setHighlightedId] = useState<string | null>(null)
      return <NaverMap representation="INDIVIDUAL"
        markers={items.map((marker) => ({ ...marker, highlighted: marker.id === highlightedId }))}
        onMarkerHighlight={setHighlightedId} />
    }
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(<HighlightedMap items={markers} />)
    const a = await screen.findByRole('button', { name: /^a 단지,/ })
    const b = screen.getByRole('button', { name: /^b 단지,/ })
    focusWithKeyboard(a)
    expect(a).toHaveClass('is-highlighted')
    await hoverWithMouse(b)
    expect(b).toHaveClass('is-highlighted')
    expect(a).not.toHaveClass('is-highlighted')
    rerender(<HighlightedMap items={[markers[0]]} />)
    expect(screen.getByRole('button', { name: /^a 단지,/ })).toBe(a)
    expect(a).toHaveFocus()
    expect(a).toHaveClass('is-highlighted')
    expect(b).not.toBeInTheDocument()
  })

  it('마우스로 상세를 닫아 포커스가 마커로 돌아오면 펼치지 않고 키보드로 돌아오면 펼친다', async () => {
    const fakeSdk = createFakeSdk()
    const onHighlight = vi.fn()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    render(<NaverMap representation="INDIVIDUAL" markers={[{
      ...markerPresentation, id: 'a', latitude: 37.5, longitude: 127, name: 'a 단지',
    }]} onMarkerHighlight={onHighlight} />)
    const marker = await screen.findByRole('button', { name: /^a 단지,/ })

    fireEvent.pointerDown(document.body, { pointerType: 'mouse' })
    act(() => marker.focus())
    expect(marker).not.toHaveClass('is-previewing')
    expect(onHighlight).not.toHaveBeenCalled()

    act(() => marker.blur())
    fireEvent.keyDown(document, { key: 'Escape' })
    act(() => marker.focus())
    expect(marker).toHaveClass('is-previewing')
    expect(onHighlight).toHaveBeenLastCalledWith('a')
  })

  it('마우스 호버는 잠시 머문 뒤에만 마커를 펼치고 지나가기만 하면 펼치지 않는다', async () => {
    const fakeSdk = createFakeSdk()
    const onHighlight = vi.fn()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    render(<NaverMap representation="INDIVIDUAL" markers={[{
      ...markerPresentation, id: 'a', latitude: 37.5, longitude: 127, name: 'a 단지',
    }]} onMarkerHighlight={onHighlight} />)
    const marker = await screen.findByRole('button', { name: /^a 단지,/ })

    fireEvent.pointerEnter(marker, { pointerType: 'mouse' })
    expect(marker).not.toHaveClass('is-previewing')
    fireEvent.pointerLeave(marker, { pointerType: 'mouse' })
    await act(() => new Promise(resolve => setTimeout(resolve, MARKER_HOVER_DELAY_MS)))
    expect(marker).not.toHaveClass('is-previewing')
    expect(onHighlight).not.toHaveBeenCalled()

    await hoverWithMouse(marker)
    expect(marker).toHaveClass('is-previewing')
    expect(onHighlight).toHaveBeenLastCalledWith('a')
    fireEvent.pointerLeave(marker, { pointerType: 'mouse' })
    expect(marker).not.toHaveClass('is-previewing')
    expect(onHighlight).toHaveBeenLastCalledWith(null)
  })

  it('같은 집계의 값은 재등장 없이 갱신하고 다른 마커를 유지하며 최신 확대 정보를 전달한다', async () => {
    const fakeSdk = createFakeSdk()
    const onSelect = vi.fn()
    const second = { ...aggregateMarker, groupKey: 'METROPOLITAN:11', groupLabel: '서울' }
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(<NaverMap representation="AGGREGATE"
      aggregateMarkers={[aggregateMarker, second]} onAggregateMarkerSelect={onSelect} />)
    const seoulButton = await screen.findByRole('button', { name: /^서울 42곳,/ })
    fireEvent.animationEnd(seoulButton.parentElement!)
    const updated = { ...aggregateMarker, uniqueComplexCount: 17, expansionZoom: 13, latitude: 37.6 }
    rerender(<NaverMap representation="AGGREGATE"
      aggregateMarkers={[updated, second]} onAggregateMarkerSelect={onSelect} />)
    expect(screen.getByRole('button', { name: /^서울 42곳,/ })).toBe(seoulButton)
    const updatedButton = screen.getByRole('button', { name: /^경기 17곳,/ })
    expect(updatedButton.parentElement).not.toHaveClass('housing-marker-enter')
    fireEvent.click(updatedButton)
    expect(onSelect).toHaveBeenCalledExactlyOnceWith(updated)

    rerender(<NaverMap representation="INDIVIDUAL" markers={[{
      ...markerPresentation, id: second.groupKey, latitude: 37.5, longitude: 127, name: '개별 단지',
    }]} />)
    expect(screen.getByRole('button', { name: /^개별 단지,/ }).parentElement)
      .toHaveClass('housing-marker-enter')
  })

  it('지역 상자는 붐벼도 일부만이 아니라 모두 함께 작은 상자로 바뀐다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const region = (groupLabel: string, longitude: number) => ({ ...aggregateMarker, groupKey: groupLabel, groupLabel, latitude: 37.5, longitude })
    const far = region('강동구', 129)
    const { rerender } = render(<NaverMap representation="AGGREGATE"
      aggregateMarkers={[region('마포구', 127), far]} onAggregateMarkerSelect={vi.fn()} />)
    const small = (name: RegExp) => screen.getByRole('button', { name }).classList.contains('is-collapsed')
    await screen.findByRole('button', { name: /^마포구/ })
    expect([small(/^마포구/), small(/^강동구/)]).toEqual([false, false])

    rerender(<NaverMap representation="AGGREGATE"
      aggregateMarkers={[region('마포구', 127), region('은평구', 127), far]} onAggregateMarkerSelect={vi.fn()} />)
    expect([small(/^마포구/), small(/^은평구/), small(/^강동구/)]).toEqual([true, true, true])
  })

  it('줌으로 일부 마커만 다시 만들어도 겹침 순서는 단지 수와 위치로 고정한다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const lastZIndex = (name: RegExp) => {
      const index = fakeSdk.markerInstances.findLastIndex((_, i) =>
        createdMarkerButton(fakeSdk, i).isConnected
        && name.test(createdMarkerButton(fakeSdk, i).textContent ?? ''))
      return fakeSdk.markerInstances[index].setZIndex.mock.lastCall?.[0] as number
    }
    const seoul = { ...aggregateMarker, groupKey: 'METROPOLITAN:11', groupLabel: '서울', uniqueComplexCount: 1014 }
    const gyeonggi = { ...aggregateMarker, uniqueComplexCount: 653 }
    const { rerender } = render(<NaverMap representation="AGGREGATE"
      aggregateMarkers={[gyeonggi, seoul]} onAggregateMarkerSelect={vi.fn()} />)
    await screen.findByRole('button', { name: /^서울 1014곳,/ })
    expect(lastZIndex(/서울/)).toBeGreaterThan(lastZIndex(/경기/))

    // 서울만 새로 만들어져 SDK에는 나중에 추가되고, 경기는 그대로 남는다.
    rerender(<NaverMap representation="AGGREGATE"
      aggregateMarkers={[gyeonggi, { ...seoul, latitude: 37.56 }]} onAggregateMarkerSelect={vi.fn()} />)
    expect(lastZIndex(/서울/)).toBeGreaterThan(lastZIndex(/경기/))
    // 경기만 새로 만들어져 나중에 추가되어도 서울 아래에 둔다.
    rerender(<NaverMap representation="AGGREGATE"
      aggregateMarkers={[{ ...gyeonggi, latitude: 37.4 }, { ...seoul, latitude: 37.56 }]} onAggregateMarkerSelect={vi.fn()} />)
    expect(lastZIndex(/서울/)).toBeGreaterThan(lastZIndex(/경기/))

    const north = { ...markerPresentation, id: 'n', latitude: 37.51, longitude: 127, name: '북쪽' }
    const south = { ...markerPresentation, id: 's', latitude: 37.5, longitude: 127, name: '남쪽' }
    rerender(<NaverMap representation="INDIVIDUAL" markers={[north, south]} />)
    await screen.findByRole('button', { name: /^북쪽,/ })
    expect(lastZIndex(/남쪽/)).toBeGreaterThan(lastZIndex(/북쪽/))
    rerender(<NaverMap representation="INDIVIDUAL" markers={[{ ...north, exclusiveAreaLabel: '44㎡' }, south]} />)
    expect(lastZIndex(/남쪽/)).toBeGreaterThan(lastZIndex(/북쪽/))
    // 선택한 마커는 순위와 상관없이 위에 둔다.
    rerender(<NaverMap representation="INDIVIDUAL" markers={[{ ...north, exclusiveAreaLabel: '44㎡', selected: true }, south]} />)
    expect(lastZIndex(/북쪽/)).toBeGreaterThan(lastZIndex(/남쪽/))
  })

  it('펼친 동안 순위가 바뀌면 접을 때 바뀐 순위 자리로 돌아간다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const north = { ...markerPresentation, id: 'n', latitude: 37.51, longitude: 127, name: '북쪽' }
    const middle = { ...markerPresentation, id: 'm', latitude: 37.505, longitude: 127, name: '가운데' }
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[middle]} />)
    const button = await screen.findByRole('button', { name: /^가운데,/ })
    await hoverWithMouse(button)
    const overlay = fakeSdk.markerInstances[0]
    expect(overlay.setZIndex).toHaveBeenLastCalledWith(4_000_000)

    // 펼친 동안 북쪽 마커가 들어와 가운데 마커의 순위가 0에서 1로 오른다.
    rerender(<NaverMap representation="INDIVIDUAL" markers={[north, middle]} />)
    expect(overlay.setZIndex).toHaveBeenLastCalledWith(4_000_000)
    fireEvent.pointerLeave(button, { pointerType: 'mouse' })
    expect(overlay.setZIndex).toHaveBeenLastCalledWith(1_000_001)
  })

  it('선택이나 줌만 바뀌면 등장 효과를 재생하지 않고 새 조회 마커에만 적용한다', async () => {
    const fakeSdk = createFakeSdk()
    const markers = ['a', 'b'].map((id, index) => ({
      ...markerPresentation, id, latitude: 37.5, longitude: 127 + index * 0.01, name: `${id} 단지`,
    }))
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={markers} />)
    const buttons = await screen.findAllByRole('button', { name: /단지 상세 보기/ })
    buttons.forEach((button) => {
      expect(button.parentElement).toHaveClass('housing-marker-enter')
      fireEvent.animationEnd(button.parentElement!)
    })
    rerender(<NaverMap representation="INDIVIDUAL"
      markers={markers.map((marker) => ({ ...marker, selected: marker.id === 'a' }))} />)
    rerender(<NaverMap representation="INDIVIDUAL" markers={markers} />)
    act(() => {
      fakeSdk.setCurrentZoom(15)
      fakeSdk.emitIdle()
    })
    buttons.forEach((button) => {
      expect(button).toBeInTheDocument()
      expect(button.parentElement).not.toHaveClass('housing-marker-enter')
    })
    expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(2)
    rerender(<NaverMap representation="INDIVIDUAL" markers={[...markers, {
      ...markerPresentation, id: 'c', latitude: 37.5, longitude: 127.1, name: 'c 단지',
    }]} />)
    expect(screen.getByRole('button', { name: /^c 단지,/ }).parentElement)
      .toHaveClass('housing-marker-enter')
    expect(screen.getByRole('button', { name: /^a 단지,/ }).parentElement)
      .not.toHaveClass('housing-marker-enter')
  })

  it('개별 marker에 짧은 기관·유형과 최소 보증금·월세를 표시하고 정확한 값으로 안내한다', async () => {
    const fakeSdk = createFakeSdk()
    const marker = {
      ...markerPresentation,
      highlighted: true,
      id: '101',
      latitude: 37.6,
      longitude: 127,
      name: '서울 공공임대 1단지',
      selected: true,
    } satisfies NaverMapMarker
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    render(<NaverMap representation="INDIVIDUAL" markers={[marker]} />)

    await waitFor(() =>
      expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce(),
    )
    const markerButton = createdMarkerButton(fakeSdk, 0)

    const box = markerButton.querySelector('.housing-map-marker__box')
    expect(box).toHaveTextContent(/^LH 국민1천 \/23만$/)
    expect(markerButton).toHaveAccessibleName(
      '서울 공공임대 1단지, 한국토지주택공사 · 국민임대, 전용면적 공고문 확인, 보증금 최소 10,000,000원, 월세 최소 234,000원, 단지 상세 보기',
    )
    expect(markerButton).not.toHaveAttribute('title')
    expect(markerButton).toHaveAttribute('aria-pressed', 'true')
    expect(markerButton).toHaveClass('is-highlighted', 'is-selected')
    await waitFor(() =>
      expect(fakeSdk.markerSetZIndex).toHaveBeenLastCalledWith(3_000_000),
    )
    const width = markerWidth([marker])
    expect(fakeSdk.markerConstructor.mock.calls[0]?.[0]).toMatchObject({
      icon: { anchor: { x: width / 2, y: 55 }, size: { width, height: 55 } },
    })
  })

  it('금액에 따라 폭이 바뀌어도 가운데 꼬리 끝의 anchor와 지도 좌표를 유지한다', async () => {
    const fakeSdk = createFakeSdk()
    const marker: NaverMapMarker = {
      ...markerPresentation,
      id: 'precise-money',
      latitude: 37.6,
      longitude: 127,
      name: '정밀 금액 단지',
      selected: true,
    }
    const renderMap = (next: NaverMapMarker) => <NaverMap representation="INDIVIDUAL" markers={[next]} />
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(renderMap(marker))
    await waitFor(() => expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce())
    const originalButton = createdMarkerButton(fakeSdk, 0)
    const originalWidth = Number.parseFloat(originalButton.style.getPropertyValue('--marker-width'))

    rerender(renderMap({
      ...marker,
      deposit: { digits: '90,071,992.5', unit: '억', exactLabel: '9,007,199,254,740,991원' },
    }))
    expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(2)
    const button = createdMarkerButton(fakeSdk, 1)
    const width = Number.parseFloat(button.style.getPropertyValue('--marker-width'))

    expect(originalButton).not.toBeInTheDocument()
    expect(button).toHaveTextContent('90,071,992.5억')
    expect(button).toHaveAccessibleName(expect.stringContaining('보증금 최소 9,007,199,254,740,991원'))
    expect(button).toHaveClass('is-selected')
    expect(width).toBeGreaterThan(originalWidth)
    expect(fakeSdk.markerConstructor.mock.calls[1]?.[0]).toMatchObject({
      icon: { anchor: { x: width / 2, y: 55 }, size: { width, height: 55 } },
      position: { latitude: marker.latitude, longitude: marker.longitude },
    })

    rerender(renderMap(marker))
    expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(3)
    const restoredButton = createdMarkerButton(fakeSdk, 2)
    expect(button).not.toBeInTheDocument()
    expect(restoredButton.style.getPropertyValue('--marker-width')).toBe(`${originalWidth}px`)
    expect(restoredButton).toHaveClass('is-selected')
    expect(fakeSdk.markerConstructor.mock.calls[2]?.[0]).toMatchObject({
      icon: { anchor: { x: originalWidth / 2, y: 55 }, size: { width: originalWidth, height: 55 } },
      position: { latitude: marker.latitude, longitude: marker.longitude },
    })
  })

  it('marker 표시 문구가 바뀌면 overlay를 새 정보로 교체한다', async () => {
    const fakeSdk = createFakeSdk()
    const marker = {
      ...markerPresentation,
      id: '101',
      latitude: 37.6,
      longitude: 127,
      name: '테스트 단지',
    } satisfies NaverMapMarker
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[marker]} />)

    await waitFor(() =>
      expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce(),
    )
    const previousButton = createdMarkerButton(fakeSdk, 0)

    rerender(
      <NaverMap representation="INDIVIDUAL"
        markers={[{
          ...marker,
          deposit: { digits: '1', unit: '억', exactLabel: '100,000,000원' },
          monthlyRent: { digits: '24', unit: '만', exactLabel: '240,000원' },
          rentalTypeLabel: '통합',
          rentalTypeName: '통합공공임대',
        }]}
      />,
    )

    await waitFor(() =>
      expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(2),
    )
    const nextButton = createdMarkerButton(fakeSdk, 1)
    expect(previousButton).not.toBeInTheDocument()
    expect(nextButton).toHaveTextContent('LH 통합')
    expect(nextButton).toHaveTextContent('1억 /')
    expect(nextButton).toHaveTextContent('/24만')
    expect(nextButton).toHaveAccessibleName(
      '테스트 단지, 한국토지주택공사 · 통합공공임대, 전용면적 공고문 확인, 보증금 최소 100,000,000원, 월세 최소 240,000원, 단지 상세 보기',
    )
  })

  it.each<{
    description: string
    change: Partial<MapMarkerPresentation>
    expected: string
  }>([
    { description: '기관 원문', change: { agencyName: '지역 주택 공사' }, expected: '지역 주택 공사' },
    { description: '임대유형 원문', change: { rentalTypeName: '국민임대주택' }, expected: '국민임대주택' },
    {
      description: '정확한 보증금',
      change: { deposit: { ...markerPresentation.deposit, exactLabel: '10,000,100원' } },
      expected: '보증금 최소 10,000,100원',
    },
    {
      description: '정확한 월세',
      change: { monthlyRent: { ...markerPresentation.monthlyRent, exactLabel: '234,100원' } },
      expected: '월세 최소 234,100원',
    },
  ])('보이는 축약값이 같아도 $description 변경을 접근성 이름에 반영한다', async ({ change, expected }) => {
    const fakeSdk = createFakeSdk()
    const marker = {
      ...markerPresentation,
      id: '101',
      latitude: 37.6,
      longitude: 127,
      name: '정확한 금액 단지',
    }
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(
      <NaverMap representation="INDIVIDUAL" markers={[marker]} />,
    )
    await waitFor(() => expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce())
    const previousButton = createdMarkerButton(fakeSdk, 0)

    rerender(<NaverMap representation="INDIVIDUAL"
      markers={[{ ...marker, ...change }]} />)

    expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(2)
    expect(previousButton).not.toBeInTheDocument()
    const nextButton = createdMarkerButton(fakeSdk, 1)
    expect(nextButton.querySelector('.housing-map-marker__box')!.textContent)
      .toBe(previousButton.querySelector('.housing-map-marker__box')!.textContent)
    expect(nextButton).toHaveAccessibleName(expect.stringContaining(expected))
    expect(nextButton).not.toHaveAttribute('title')
  })

  it.each<{
    description: string
    change: Partial<MapMarkerPresentation>
    expected: string
  }>([
    { description: '기관 축약값', change: { agencyLabel: 'SH' }, expected: 'SH 국민' },
    { description: '임대유형 축약값', change: { rentalTypeLabel: '행복' }, expected: 'LH 행복' },
    {
      description: '보증금 숫자',
      change: { deposit: { ...markerPresentation.deposit, digits: '2' } },
      expected: '2천 /',
    },
    {
      description: '보증금 단위',
      change: { deposit: { ...markerPresentation.deposit, unit: '억' } },
      expected: '1억 /',
    },
    {
      description: '월세 숫자',
      change: { monthlyRent: { ...markerPresentation.monthlyRent, digits: '25' } },
      expected: '/25만',
    },
    {
      description: '월세 단위',
      change: { monthlyRent: { ...markerPresentation.monthlyRent, unit: '천' } },
      expected: '/23천',
    },
  ])('$description 하나만 바뀌어도 표시를 갱신하고 선택·강조·포커스를 보존한다', async ({ change, expected }) => {
    const fakeSdk = createFakeSdk()
    const marker: NaverMapMarker = {
      ...markerPresentation, id: '101', latitude: 37.6, longitude: 127,
      name: '표시 갱신 단지', selected: true, highlighted: true,
    }
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[marker]} />)
    await waitFor(() => expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce())
    createdMarkerButton(fakeSdk, 0).focus()

    rerender(<NaverMap representation="INDIVIDUAL" markers={[{ ...marker, ...change }]} />)

    const updated = screen.getByRole('button', { name: /표시 갱신 단지/ })
    expect(updated).toHaveTextContent(expected)
    expect(updated).toHaveClass('is-selected', 'is-highlighted')
    expect(updated).toHaveAttribute('aria-pressed', 'true')
    await waitFor(() => expect(updated).toHaveFocus())
  })

  it.each(['individual', 'aggregate'] as const)(
    '%s 마커를 제거하면 이전 버튼의 선택과 강조 이벤트를 정리한다',
    async (kind) => {
      const fakeSdk = createFakeSdk()
      const onMarkerSelect = vi.fn()
      const onAggregateMarkerSelect = vi.fn()
      const onMarkerHighlight = vi.fn()
      const marker: NaverMapMarker = {
        ...markerPresentation, id: '101', latitude: 37.6, longitude: 127, name: '제거할 단지',
      }
      loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
      const renderMap = (showMarker: boolean) => kind === 'individual'
        ? <NaverMap representation="INDIVIDUAL" markers={showMarker ? [marker] : []}
            onMarkerSelect={onMarkerSelect} onMarkerHighlight={onMarkerHighlight} />
        : <NaverMap representation="AGGREGATE" aggregateMarkers={showMarker ? [aggregateMarker] : []}
            onAggregateMarkerSelect={onAggregateMarkerSelect} />
      const { rerender } = render(renderMap(true))
      await waitFor(() => expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce())
      const removedButton = createdMarkerButton(fakeSdk, 0)
      await hoverWithMouse(removedButton)

      rerender(renderMap(false))
      expect(removedButton).not.toBeInTheDocument()
      if (kind === 'individual') {
        expect(onMarkerHighlight).toHaveBeenLastCalledWith(null)
      }
      onMarkerHighlight.mockClear()
      fireEvent.click(removedButton)
      fireEvent.pointerEnter(removedButton, { pointerType: 'mouse' })
      fireEvent.focus(removedButton)

      expect(onMarkerSelect).not.toHaveBeenCalled()
      expect(onAggregateMarkerSelect).not.toHaveBeenCalled()
      expect(onMarkerHighlight).not.toHaveBeenCalled()
      expect(fakeSdk.markerInstances[0].setMap).toHaveBeenCalledExactlyOnceWith(null)
    },
  )

  it('금액을 모두 모르면 한 번만 알리고 하나만 모르면 하이픈으로 0원과 구분한다', async () => {
    const fakeSdk = createFakeSdk()
    const marker: NaverMapMarker = {
      ...markerPresentation,
      deposit: null,
      monthlyRent: null,
      id: '101',
      latitude: 37.6,
      longitude: 127,
      name: '금액 확인 단지',
    }
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[marker]} />)
    await waitFor(() => expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce())
    const missingButton = createdMarkerButton(fakeSdk, 0)
    expect(missingButton.querySelector('.housing-map-marker__price')).toHaveTextContent(/^금액 정보 없음$/)
    expect(missingButton).toHaveAccessibleName(
      '금액 확인 단지, 한국토지주택공사 · 국민임대, 전용면적 공고문 확인, 보증금 정보 없음, 월세 정보 없음, 단지 상세 보기',
    )

    rerender(<NaverMap representation="INDIVIDUAL" markers={[{
      ...marker,
      deposit: { digits: '0', unit: '원', exactLabel: '0원' },
    }]} />)

    const zeroButton = createdMarkerButton(fakeSdk, 1)
    expect(zeroButton.querySelector('.housing-map-marker__price')).toHaveTextContent(/^0원 \/-$/)
    expect(zeroButton).toHaveAccessibleName(
      '금액 확인 단지, 한국토지주택공사 · 국민임대, 전용면적 공고문 확인, 보증금 최소 0원, 월세 정보 없음, 단지 상세 보기',
    )
  })

  it('기관과 유형이 모두 누락된 마커는 안내를 한 번만 표시하고 항목 의미를 남긴다', async () => {
    const fakeSdk = createFakeSdk()
    const marker: NaverMapMarker = {
      ...markerPresentation,
      agencyLabel: '공고문 확인',
      agencyName: '공고문 확인',
      rentalTypeLabel: '공고문 확인',
      rentalTypeName: '공고문 확인',
      id: 'missing-metadata',
      latitude: 37.6,
      longitude: 127,
      name: '기관 확인 단지',
    }
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    const { rerender } = render(<NaverMap representation="INDIVIDUAL" markers={[marker]} />)
    await waitFor(() => expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce())
    const button = createdMarkerButton(fakeSdk, 0)

    expect(button.querySelector('.housing-map-marker__header')).toHaveTextContent(/^유형 확인 필요$/)
    expect(button).toHaveAccessibleName(expect.stringContaining('공급기관 및 임대유형 공고문 확인'))

    rerender(<NaverMap representation="INDIVIDUAL" markers={[{
      ...marker,
      agencyLabel: 'LH',
      agencyName: '한국토지주택공사',
    }]} />)
    expect(createdMarkerButton(fakeSdk, 1).querySelector('.housing-map-marker__header')).toHaveTextContent(/^LH$/)
  })

  it('서버 집계 marker를 화면에서 다시 묶지 않고 0곳도 각각 표시한다', async () => {
    const fakeSdk = createFakeSdk()
    const onAggregateMarkerSelect = vi.fn()
    const emptyMarker = {
      ...aggregateMarker,
      groupKey: 'METROPOLITAN:11',
      groupLabel: '서울',
      latitude: 37.5666,
      longitude: 126.9784,
      uniqueComplexCount: 0,
    } satisfies NaverMapAggregateMarker
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    render(
      <NaverMap
        aggregateMarkers={[aggregateMarker, emptyMarker]}
        onAggregateMarkerSelect={onAggregateMarkerSelect}
        representation="AGGREGATE"
      />,
    )

    await waitFor(() =>
      expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(2),
    )
    const buttons = [
      createdMarkerButton(fakeSdk, 0),
      createdMarkerButton(fakeSdk, 1),
    ]
    const seoulButton = buttons.find(
      (button) => button.dataset.groupKey === 'METROPOLITAN:11',
    )
    const gyeonggiButton = buttons.find(
      (button) => button.dataset.groupKey === 'METROPOLITAN:41',
    )
    if (!seoulButton || !gyeonggiButton) {
      throw new Error('서버 집계 marker 버튼을 찾을 수 없습니다.')
    }

    expect(seoulButton).toHaveTextContent(/^서울0$/)
    expect(seoulButton).toHaveAccessibleName(
      '서울 0곳, 다음 지역 단계로 확대해서 보기',
    )
    expect(seoulButton).toHaveAttribute('title', '서울 0곳')
    expect(seoulButton).toHaveAttribute(
      'data-aggregate-marker-id',
      'METROPOLITAN:11',
    )
    expect(seoulButton).toHaveAttribute('data-next-stage', '3')
    expect(seoulButton).toHaveAttribute('data-expansion-zoom', '11')
    expect(seoulButton).toHaveAttribute('data-unique-complex-count', '0')
    expect(gyeonggiButton).toHaveTextContent(/^경기42$/)
    expect(fakeSdk.fromCoordToOffset).not.toHaveBeenCalled()

    fireEvent.click(seoulButton)

    expect(onAggregateMarkerSelect).toHaveBeenCalledWith(emptyMarker)
    expect(fakeSdk.fitBoundsMap).not.toHaveBeenCalled()
  })

  it('서버 집계 전환 중 idle마다 다음 사용자 입력 취소를 다시 허용한다', async () => {
    const fakeSdk = createFakeSdk()
    const onTransitionInterrupt = vi.fn()
    const onViewportChange = vi.fn()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    render(
      <NaverMap
        aggregateMarkers={[aggregateMarker]}
        onAggregateMarkerSelect={vi.fn()}
        onTransitionInterrupt={onTransitionInterrupt}
        onViewportChange={onViewportChange}
        representation="AGGREGATE"
        transitioning
      />,
    )

    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    const mapSurface = document.querySelector('.map-surface')
    if (!(mapSurface instanceof HTMLElement)) {
      throw new Error('지도 surface를 찾을 수 없습니다.')
    }

    fireEvent.wheel(mapSurface)
    fireEvent.wheel(mapSurface)

    expect(fakeSdk.stopMap).toHaveBeenCalledOnce()
    expect(onTransitionInterrupt).toHaveBeenCalledOnce()
    expect(onTransitionInterrupt.mock.invocationCallOrder[0]).toBeLessThan(
      fakeSdk.stopMap.mock.invocationCallOrder[0] ?? 0,
    )

    act(() => fakeSdk.emitIdle())

    expect(onViewportChange).toHaveBeenCalledOnce()
    act(() => fakeSdk.emitDragStart())

    expect(fakeSdk.stopMap).toHaveBeenCalledTimes(2)
    expect(onTransitionInterrupt).toHaveBeenCalledTimes(2)
  })

  it('전환 중 stop이 동기 idle을 보내도 취소를 먼저 알린다', async () => {
    const fakeSdk = createFakeSdk()
    const onTransitionInterrupt = vi.fn()
    const onViewportChange = vi.fn()
    fakeSdk.stopMap.mockImplementation(() => fakeSdk.emitIdle())
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    render(
      <NaverMap
        aggregateMarkers={[aggregateMarker]}
        onAggregateMarkerSelect={vi.fn()}
        onTransitionInterrupt={onTransitionInterrupt}
        onViewportChange={onViewportChange}
        representation="AGGREGATE"
        transitioning
      />,
    )

    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    const mapSurface = document.querySelector('.map-surface')
    if (!(mapSurface instanceof HTMLElement)) {
      throw new Error('지도 surface를 찾을 수 없습니다.')
    }

    fireEvent.wheel(mapSurface)

    expect(onTransitionInterrupt).toHaveBeenCalledOnce()
    expect(onViewportChange).toHaveBeenCalledOnce()
    expect(onTransitionInterrupt.mock.invocationCallOrder[0]).toBeLessThan(
      onViewportChange.mock.invocationCallOrder[0] ?? 0,
    )
  })

  it('서버 집계 전환 중 dragstart만 취소하고 다음 전환에서 다시 알린다', async () => {
    const fakeSdk = createFakeSdk()
    const onTransitionInterrupt = vi.fn()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    const { rerender } = render(
      <NaverMap
        aggregateMarkers={[aggregateMarker]}
        onAggregateMarkerSelect={vi.fn()}
        onTransitionInterrupt={onTransitionInterrupt}
        representation="AGGREGATE"
      />,
    )

    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    act(() => fakeSdk.emitDragStart())

    expect(fakeSdk.stopMap).not.toHaveBeenCalled()
    expect(onTransitionInterrupt).not.toHaveBeenCalled()

    rerender(
      <NaverMap
        aggregateMarkers={[aggregateMarker]}
        onAggregateMarkerSelect={vi.fn()}
        onTransitionInterrupt={onTransitionInterrupt}
        representation="AGGREGATE"
        transitioning
      />,
    )
    act(() => fakeSdk.emitDragStart())
    act(() => fakeSdk.emitDragStart())

    expect(fakeSdk.stopMap).toHaveBeenCalledOnce()
    expect(onTransitionInterrupt).toHaveBeenCalledOnce()

    rerender(
      <NaverMap
        aggregateMarkers={[aggregateMarker]}
        onAggregateMarkerSelect={vi.fn()}
        onTransitionInterrupt={onTransitionInterrupt}
        representation="AGGREGATE"
      />,
    )
    rerender(
      <NaverMap
        aggregateMarkers={[aggregateMarker]}
        onAggregateMarkerSelect={vi.fn()}
        onTransitionInterrupt={onTransitionInterrupt}
        representation="AGGREGATE"
        transitioning
      />,
    )
    act(() => fakeSdk.emitDragStart())

    expect(fakeSdk.stopMap).toHaveBeenCalledTimes(2)
    expect(onTransitionInterrupt).toHaveBeenCalledTimes(2)
  })

  it('갱신 또는 전환 중인 서버 집계 marker는 선택할 수 없다', async () => {
    const fakeSdk = createFakeSdk()
    const onAggregateMarkerSelect = vi.fn()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    const { rerender } = render(
      <NaverMap
        aggregateMarkers={[aggregateMarker]}
        dataBusy
        onAggregateMarkerSelect={onAggregateMarkerSelect}
        representation="AGGREGATE"
      />,
    )

    await waitFor(() =>
      expect(fakeSdk.markerConstructor).toHaveBeenCalledOnce(),
    )
    const markerButton = createdMarkerButton(fakeSdk, 0)
    expect(markerButton).toBeDisabled()
    fireEvent.click(markerButton)
    expect(onAggregateMarkerSelect).not.toHaveBeenCalled()

    rerender(
      <NaverMap
        aggregateMarkers={[aggregateMarker]}
        onAggregateMarkerSelect={onAggregateMarkerSelect}
        representation="AGGREGATE"
        transitioning
      />,
    )
    expect(markerButton).toBeDisabled()
    fireEvent.click(markerButton)
    expect(onAggregateMarkerSelect).not.toHaveBeenCalled()

    rerender(
      <NaverMap
        aggregateMarkers={[aggregateMarker]}
        onAggregateMarkerSelect={onAggregateMarkerSelect}
        representation="AGGREGATE"
      />,
    )
    expect(markerButton).toBeEnabled()
    fireEvent.click(markerButton)
    expect(onAggregateMarkerSelect).toHaveBeenCalledWith(aggregateMarker)
  })

  it('서버 개별 marker는 같은 좌표라도 각각 하나의 overlay로 표시한다', async () => {
    const fakeSdk = createFakeSdk()
    const onMarkerSelect = vi.fn()
    const markers = [
      {
        ...markerPresentation,
        id: 'same-a',
        latitude: 37.5,
        longitude: 127,
        name: '같은 좌표 첫 단지',
        selected: true,
      },
      {
        ...markerPresentation,
        id: 'same-b',
        latitude: 37.5,
        longitude: 127,
        name: '같은 좌표 둘째 단지',
        highlighted: true,
      },
    ] satisfies NaverMapMarker[]
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    render(
      <NaverMap
        markers={markers}
        onMarkerSelect={onMarkerSelect}
        representation="INDIVIDUAL"
      />,
    )

    await waitFor(() =>
      expect(fakeSdk.markerConstructor).toHaveBeenCalledTimes(2),
    )
    const buttons = [
      createdMarkerButton(fakeSdk, 0),
      createdMarkerButton(fakeSdk, 1),
    ]

    expect(buttons.map((button) => button.dataset.complexId)).toEqual([
      'same-a',
      'same-b',
    ])
    expect(buttons.every((button) =>
      button.classList.contains('housing-map-marker'),
    )).toBe(true)
    expect(fakeSdk.fromCoordToOffset).not.toHaveBeenCalled()
    fireEvent.click(buttons[1])

    expect(onMarkerSelect).toHaveBeenCalledWith('same-b')
    expect(fakeSdk.fitBoundsMap).not.toHaveBeenCalled()
  })

  it('인증 실패에는 재시도 없이 설정 확인을 안내한다', async () => {
    loadNaverMapsSdkMock.mockRejectedValue(
      new NaverMapsSdkError(
        'authentication',
        'NAVER Maps SDK 인증에 실패했습니다.',
      ),
    )

    render(<NaverMap representation="INDIVIDUAL" markers={[]} />)

    expect(await screen.findByRole('alert')).toHaveTextContent(
      '지도 인증에 실패했어요.',
    )
    expect(
      screen.queryByRole('button', { name: '다시 시도' }),
    ).not.toBeInTheDocument()
  })

  it('지도 생성 뒤 인증이 실패하면 지도를 해제하고 오류를 표시한다', async () => {
    const fakeSdk = createFakeSdk()
    const onTransitionInterrupt = vi.fn()
    fakeSdk.destroyMap.mockImplementationOnce(() => {
      throw new Error('NAVER SDK가 이미 지도를 해제했습니다.')
    })
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    render(
      <NaverMap representation="INDIVIDUAL" markers={[]}
        onTransitionInterrupt={onTransitionInterrupt}
        onViewportChange={vi.fn()}
        transitioning
      />,
    )
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    const mapSurface = document.querySelector('.map-surface')
    if (!(mapSurface instanceof HTMLElement)) {
      throw new Error('지도 surface를 찾을 수 없습니다.')
    }
    const removeWheelListener = vi.spyOn(mapSurface, 'removeEventListener')

    act(() => {
      authenticationFailureListener?.(
        new NaverMapsSdkError(
          'authentication',
          'NAVER Maps SDK 인증에 실패했습니다.',
        ),
      )
    })

    expect(screen.getByRole('alert')).toHaveTextContent(
      '지도 인증에 실패했어요.',
    )
    expect(fakeSdk.destroyMap).toHaveBeenCalledOnce()
    expect(fakeSdk.removeListener).toHaveBeenCalledTimes(6)
    expect(fakeSdk.removeListener).toHaveBeenCalledWith(expect.objectContaining({ eventName: 'click' }))
    expect(fakeSdk.removeListener).toHaveBeenCalledWith(expect.objectContaining({ eventName: 'dragend' }))
    expect(fakeSdk.removeListener).toHaveBeenCalledWith(
      expect.objectContaining({ eventName: 'init' }),
    )
    expect(removeWheelListener).toHaveBeenCalledWith(
      'wheel',
      expect.any(Function),
    )
    fireEvent.wheel(mapSurface)
    expect(onTransitionInterrupt).not.toHaveBeenCalled()
  })

  it('네트워크 실패 후 다시 시도하면 지도를 표시한다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock
      .mockRejectedValueOnce(
        new NaverMapsSdkError(
          'network',
          'NAVER Maps SDK를 내려받지 못했습니다.',
        ),
      )
      .mockResolvedValueOnce(fakeSdk.maps)

    render(<NaverMap representation="INDIVIDUAL" markers={[]} />)

    const retryButton = await screen.findByRole('button', {
      name: '다시 시도',
    })
    fireEvent.click(retryButton)

    expect(screen.getByRole('status')).toHaveTextContent(
      '지도를 불러오고 있어요.',
    )
    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    expect(loadNaverMapsSdkMock).toHaveBeenCalledTimes(2)
  })

  it('지도 생성 실패 후 SDK를 재사용해 다시 초기화한다', async () => {
    const fakeSdk = createFakeSdk()
    fakeSdk.mapConstructor.mockImplementationOnce(() => {
      throw new Error('지도 생성 실패')
    })
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    render(<NaverMap representation="INDIVIDUAL" markers={[]} />)

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('지도를 표시하지 못했어요.')

    fireEvent.click(screen.getByRole('button', { name: '다시 시도' }))

    await waitFor(() =>
      expect(fakeSdk.mapConstructor).toHaveBeenCalledTimes(2),
    )
    expect(loadNaverMapsSdkMock).toHaveBeenCalledTimes(2)
  })

  it('반응형 관찰자 생성 실패 시 만들어진 지도를 즉시 해제한다', async () => {
    const fakeSdk = createFakeSdk()

    class FailingResizeObserver {
      constructor() {
        throw new Error('ResizeObserver 생성 실패')
      }
    }

    vi.stubGlobal('ResizeObserver', FailingResizeObserver)
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    render(<NaverMap representation="INDIVIDUAL" markers={[]} onViewportChange={vi.fn()} />)

    expect(await screen.findByRole('alert')).toHaveTextContent(
      '지도를 표시하지 못했어요.',
    )
    expect(fakeSdk.destroyMap).toHaveBeenCalledOnce()
    expect(fakeSdk.removeListener).toHaveBeenCalledTimes(6)
    expect(fakeSdk.removeListener).toHaveBeenCalledWith(expect.objectContaining({ eventName: 'click' }))
    expect(fakeSdk.removeListener).toHaveBeenCalledWith(expect.objectContaining({ eventName: 'dragend' }))
    expect(fakeSdk.removeListener).toHaveBeenCalledWith(
      expect.objectContaining({ eventName: 'init' }),
    )
  })

  it('준비되기 전에 unmount되면 늦은 응답으로 지도를 만들지 않는다', async () => {
    const fakeSdk = createFakeSdk()
    const deferred = createDeferred<typeof naver.maps>()
    loadNaverMapsSdkMock.mockReturnValue(deferred.promise)
    const { unmount } = render(<NaverMap representation="INDIVIDUAL" markers={[]} />)

    unmount()
    await act(async () => deferred.resolve(fakeSdk.maps))

    expect(fakeSdk.mapConstructor).not.toHaveBeenCalled()
  })

  it('마우스 클릭에만 현재 호버를 연결하고 선택 갱신 시 마커와 연결을 유지한다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)
    vi.stubGlobal('matchMedia', () => ({ matches: false, addEventListener: vi.fn() }))
    const hover: MarkerHoverAttribution = { complex_id: '101', exploration_id: crypto.randomUUID(),
      hover_id: crypto.randomUUID(), measurement_version: 'marker_hover_v1' }
    const attribution = vi.fn(() => hover)
    const analytics: MarkerHoverAnalytics = { attribution, available: vi.fn(() => false),
      begin: vi.fn(() => null), end: vi.fn(), connect: () => () => {}, subscribe: () => () => {} }
    const onSelect = vi.fn()
    const marker = { ...markerPresentation, id: '101', latitude: 37.5, longitude: 127, name: '호버 단지' }
    const view = render(<NaverMap representation="INDIVIDUAL" markers={[marker]} markerHoverAnalytics={analytics} onMarkerSelect={onSelect} />)
    const button = await screen.findByRole('button', { name: /^호버 단지,/ })
    fireEvent.click(button, { detail: 1 })
    expect(onSelect).toHaveBeenLastCalledWith('101', hover)
    view.rerender(<NaverMap representation="INDIVIDUAL" markers={[{ ...marker, selected: true }]}
      markerHoverAnalytics={analytics} onMarkerSelect={onSelect} />)
    expect(screen.getByRole('button', { name: /^호버 단지,/ })).toBe(button)
    expect(analytics.end).not.toHaveBeenCalled()
    fireEvent.click(button, { detail: 0 })
    expect(onSelect).toHaveBeenLastCalledWith('101')
  })

  it('StrictMode 재실행에서도 생성한 지도를 한 번 해제한다', async () => {
    const fakeSdk = createFakeSdk()
    loadNaverMapsSdkMock.mockResolvedValue(fakeSdk.maps)

    const { unmount } = render(
      <StrictMode>
        <NaverMap representation="INDIVIDUAL" markers={[]} />
      </StrictMode>,
    )

    await waitFor(() => expect(fakeSdk.mapConstructor).toHaveBeenCalledOnce())
    unmount()

    expect(fakeSdk.destroyMap).toHaveBeenCalledOnce()
  })
})
