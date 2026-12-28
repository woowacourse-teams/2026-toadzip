import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react'
import { useRef, useState } from 'react'
import { Link, MemoryRouter, Route, Routes, useLocation, useNavigate, Outlet } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as streetViewApi from '../street-view/api'
import { STREET_VIEW_CHANNEL, STREET_VIEW_VERSION } from '../street-view/protocol'
import type { EnabledStreetViewConfiguration, StreetViewEvent } from '../street-view/types'
import type { RegionBoundary } from '../housing/regionBoundary.ts'
import type { RegionBoundaryRepository } from '../housing/regionBoundaryRepository.ts'
import type { NaverMapProps } from '../maps/naver/NaverMap.tsx'
import type { HousingMapRepository } from '../housing/housingMapRepository.ts'
import {
  PublicHousingHttpError,
  type PublicHousingRepository,
} from '../housing/publicHousingRepository.ts'
import type { PublicHousingRegionRepository } from '../housing/publicHousingRegionRepository.ts'
import type {
  AnnouncementDetail,
  AnnouncementListItem,
  AnnouncementPage,
  ComplexDetail,
  ComplexListItem,
  ComplexPage,
  MapBounds,
  MapComplex,
  RawAnnouncementListItem,
  RawAnnouncementDetail,
  RawAnnouncementPage,
  RawComplexDetail,
  RawComplexListItem,
  RawComplexPage,
  RawMapComplex,
} from '../housing/publicHousing.ts'
import type {
  HousingMapAggregateResult,
  HousingMapIndividualResult,
} from '../housing/housingMap.ts'
import { LARGEST_PAGE_SIZE } from './announcements/findEveryAnnouncement'
import { PublicHousingExplorer } from './PublicHousingExplorer.tsx'
import { BookmarkProvider } from '../user/bookmarks/BookmarkProvider'
import { ConditionsContext, type ConditionsContextValue } from '../user/conditions/ConditionsContext'
import type { BookmarkRepository } from '../user/bookmarks/bookmarkRepository'
import type {
  IntegratedSearchRepository,
  IntegratedSearchResponse,
  SearchResultItem,
} from './search/integratedSearchRepository.ts'

vi.mock('../maps/naver/NaverMap.tsx', () => ({
  default: FakeNaverMap,
}))

const { boundaryMetadata, boundsByRegionNames, defaultBoundaryRepository } = vi.hoisted(() => ({
  boundsByRegionNames: vi.fn((): { southWestLat: number, southWestLng: number, northEastLat: number, northEastLng: number } | null => null),
  boundaryMetadata: [
    { regionCode: '26', name: '부산광역시', bounds: { southWestLat: 35, southWestLng: 128.8, northEastLat: 35.4, northEastLng: 129.3 }, path: '/test/26.geojson' },
    { regionCode: '41110', name: '경기도 수원시', bounds: { southWestLat: 37.2, southWestLng: 126.9, northEastLat: 37.4, northEastLng: 127.1 }, path: '/test/41110.geojson' },
    { regionCode: '41111', name: '경기도 수원시 장안구', bounds: { southWestLat: 37.3, southWestLng: 126.95, northEastLat: 37.4, northEastLng: 127.05 }, path: '/test/41111.geojson' },
    { regionCode: '47940', name: '경상북도 울릉군', bounds: { southWestLat: 37.2, southWestLng: 130.7, northEastLat: 37.6, northEastLng: 132 }, representativePoint: { latitude: 37.50275955, longitude: 130.86686789 }, path: '/test/47940.geojson' },
  ],
  defaultBoundaryRepository: { find: async (regionCode: string) => ({ regionCode, version: 'test', polygons: [] }) },
}))
vi.mock('../housing/regionBoundaryCatalog.ts', () => ({
  findRegionBoundaryMetadata: (code: string) => boundaryMetadata.find((entry) => entry.regionCode === code) ?? null,
  findRegionBoundaryName: (code: string) => boundaryMetadata.find((entry) => entry.regionCode === code)?.name ?? null,
  findRegionBounds: (code: string) => boundaryMetadata.find((entry) => entry.regionCode === code)?.bounds ?? null,
  findBoundsByRegionNames: boundsByRegionNames,
  parentRegionCode: (code: string) => code.length === 10 ? code.slice(0, 5) : null,
  regionBoundaryRepository: defaultBoundaryRepository,
}))

const INITIAL_BOUNDS: MapBounds = {
  southWestLat: 37.5,
  southWestLng: 126.9,
  northEastLat: 37.62,
  northEastLng: 127.1,
}

const NEXT_BOUNDS: MapBounds = {
  southWestLat: 37.4,
  southWestLng: 126.8,
  northEastLat: 37.55,
  northEastLng: 127,
}

const JITTERED_INITIAL_BOUNDS: MapBounds = {
  southWestLat: 37.500001,
  southWestLng: 126.900001,
  northEastLat: 37.620001,
  northEastLng: 127.100001,
}

const KOREA_TEST_BOUNDS: MapBounds = {
  southWestLat: 33,
  southWestLng: 124,
  northEastLat: 39,
  northEastLng: 132,
}

const INITIAL_CENTER = {
  latitude: 37.56,
  longitude: 127,
}

const NEXT_CENTER = {
  latitude: 37.475,
  longitude: 126.9,
}

const PRECISION_CENTER = {
  latitude: 37.5666103,
  longitude: 126.9783882,
}

const SEOUL_CITY_HALL_CENTER = {
  latitude: 37.5666103,
  longitude: 126.9783882,
}

const TEST_REGIONS = [
  {
    regionCode: '11',
    provinceName: '서울특별시',
    districtName: null,
    displayName: '서울특별시 전체',
  },
  {
    regionCode: '11140',
    provinceName: '서울특별시',
    districtName: '중구',
    displayName: '서울특별시 중구',
  },
  {
    regionCode: '41',
    provinceName: '경기도',
    districtName: null,
    displayName: '경기도 전체',
  },
  {
    regionCode: '41130',
    provinceName: '경기도',
    districtName: '성남시',
    displayName: '경기도 성남시',
  },
  {
    regionCode: '41135',
    provinceName: '경기도',
    districtName: '성남시 분당구',
    displayName: '경기도 성남시 분당구',
  },
] as const

beforeEach(() => {
  localStorage.clear()
  localStorage.setItem('toadzip:welcome-completed', JSON.stringify({ expiresAt: Date.now() + 7 * 24 * 60 * 60 * 1000 }))
})

it('검색에서 지역으로 갔다가 뒤로 오면 보던 검색 결과와 지도로 돌아온다', async () => {
  renderExplorer(createRepository(), '/', searchRepository([], [searchItem('REGION', '48330', '경남 양산시', 35.33, 129.03)]))
  fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
  const input = screen.getByRole('searchbox')
  fireEvent.change(input, { target: { value: '양산' } })
  fireEvent.click(await screen.findByRole('button', { name: /경남 양산시/ }))
  await waitFor(() => expect(input).toHaveValue(''))
  fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))
  expect(screen.queryByText('카메라 37.56,127')).not.toBeInTheDocument()

  fireEvent.click(screen.getByRole('button', { name: '브라우저 뒤로' }))
  await waitFor(() => expect(input).toHaveValue('양산'))
  expect(screen.getByRole('button', { name: /경남 양산시/ })).toBeVisible()
  expect(screen.getByText('카메라 37.56,127')).toBeVisible()
})

it.each(['SUBWAY_STATION', 'REGION'] as const)('외부 %s 위치 선택은 경계를 해제하고 지도만 이동한다', async (type) => {
  const repository = createRepository()
  const selected = { ...searchItem(type, 'local-1', '서울 강남구 역삼동', 37.5, 127.03), regionCode: null }
  renderExplorer(repository, '/?boundaryRegionCode=41110', searchRepository(
    type === 'SUBWAY_STATION' ? [selected] : [], type === 'REGION' ? [selected] : [],
  ))
  await waitFor(() => expect(screen.getByTestId('map-boundary')).toHaveTextContent('41110'))
  fireEvent.change(screen.getByRole('searchbox'), { target: { value: '역삼동' } })
  fireEvent.click(await screen.findByRole('button', { name: /^서울 강남구 역삼동/ }))

  await waitFor(() => expect(screen.getByTestId('map-boundary')).toHaveTextContent('none'))
  expect(screen.getByText('카메라 37.5,127.03')).toBeVisible()
  expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('14')
  expect(new URLSearchParams(screen.getByTestId('location-search').textContent ?? '').has('boundaryRegionCode')).toBe(false)
  expect(repository.findComplexDetail).not.toHaveBeenCalled()
  expect(repository.findAnnouncementDetail).not.toHaveBeenCalled()
})

it.each((['SUBWAY_STATION', 'REGION'] as const).flatMap((type) =>
  ['complexId=17', 'announcementId=201'].map((detailQuery) => ({ type, detailQuery })),
))('외부 $type 선택은 $detailQuery 상세와 탐색 기록을 정리하고 다른 상태를 보존한다', async ({ type, detailQuery }) => {
  const repository = createRepository()
  const selected = { ...searchItem(type, 'local-1', '서울 강남구 역삼동', 37.5, 127.03), regionCode: null }
  render(
    <MemoryRouter initialEntries={[{
      pathname: '/',
      search: `?${detailQuery}&boundaryRegionCode=41110&rentalTypes=HAPPY_HOUSING`,
      hash: '#map',
      state: {
        source: 'shared-state',
        toadzipDetailEntry: true,
        toadzipDetailReturnFocusStack: [{ kind: 'complex', id: '18', actionKey: 'complex:18' }],
      },
    }]}>
      <PublicHousingExplorer repository={repository} mapRepository={repository}
        regionRepository={createRegionRepository()} searchRepository={searchRepository(
          type === 'SUBWAY_STATION' ? [selected] : [], type === 'REGION' ? [selected] : [],
        )} />
      <LocationSearch />
    </MemoryRouter>,
  )
  await screen.findByRole('button', { name: /상세 닫기/ })
  fireEvent.change(screen.getByRole('searchbox'), { target: { value: '역삼동' } })
  fireEvent.click(await screen.findByRole('button', { name: /^서울 강남구 역삼동/ }))

  expect(screen.queryByRole('button', { name: /상세 닫기/ })).not.toBeInTheDocument()
  expectCurrentSearch({ rentalTypes: 'HAPPY_HOUSING' })
  expect(screen.getByTestId('location-state')).toHaveTextContent('{"source":"shared-state"}')
  expect(screen.getByTestId('location-hash')).toHaveTextContent('#map')
  expect(screen.getByTestId('map-boundary')).toHaveTextContent('none')
  expect(screen.getByText('카메라 37.5,127.03')).toBeVisible()
  expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('14')
  expect(screen.getByRole('searchbox')).toHaveValue('')
})

it.each(['SUBWAY_STATION', 'REGION'] as const)('외부 %s 선택 후 늦게 끝난 단지 상세는 지도 위치를 되돌리지 않는다', async (type) => {
  const repository = createRepository()
  const pending = createDeferred<ComplexDetail>()
  repository.findComplexDetail.mockReturnValueOnce(pending.promise)
  const selected = { ...searchItem(type, 'local-1', '서울 강남구 역삼동', 37.5, 127.03), regionCode: null }
  renderSearchedExplorer(repository, '/', searchRepository(
    type === 'SUBWAY_STATION' ? [selected] : [], type === 'REGION' ? [selected] : [],
  ))
  fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
  fireEvent.click(await screen.findByRole('button', { name: '서울가람 행복주택 단지 상세 보기' }))
  await waitFor(() => expect(repository.findComplexDetail).toHaveBeenCalledOnce())

  fireEvent.change(screen.getByRole('searchbox'), { target: { value: '역삼동' } })
  fireEvent.click(await screen.findByRole('button', { name: /^서울 강남구 역삼동/ }))
  expect(screen.getByText('카메라 37.5,127.03')).toBeVisible()
  const cameraRequest = screen.getByTestId('map-camera-request').textContent

  await act(async () => pending.resolve(complexDetail()))

  expect(screen.getByText('카메라 37.5,127.03')).toBeVisible()
  expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('14')
  expect(screen.getByTestId('map-camera-request').textContent).toBe(cameraRequest)
  expect(screen.queryByRole('button', { name: /상세 닫기/ })).not.toBeInTheDocument()
  expectCurrentSearch({})
})

afterEach(() => {
  vi.restoreAllMocks()
  vi.useRealTimers()
  localStorage.clear()
})

/** 공고 201의 유형은 나이가 맞지 않고, 목록에서는 found에 따라 맞는 공고인 회원 */
const mismatchedMember = (found: boolean) => ({
  mode: 'member', hasProfile: true, memberDraft: null, revision: 1, lastSave: null, stored: null,
  repository: {
    loadListResults: async () => new Map([['201', { announcementId: '201', availability: 'AVAILABLE', freshness: 'CURRENT', missingInputs: [], eligibleInRegion: found, best: null }]]),
    loadComparison: async () => ({ announcementId: '201', availability: 'AVAILABLE', referenceDate: '2026-08-01', freshness: 'CURRENT', status: 'INELIGIBLE', profileVersion: 1, evaluatedProfileVersion: 1, eligibleOptionIdsInRegion: [], scopeNote: null,
      types: [{ key: 'senior', label: '고령자', status: 'INELIGIBLE', units: '', guidances: [], checks: [{ id: 'age', label: '나이', status: 'NOT_SATISFIED', mine: '만 30세', criterion: '만 65세 이상', basis: null, evidence: null, fields: ['BIRTH_DATE'], missingReason: null }] }] }),
  },
  openInput: vi.fn(), restartInput: vi.fn(), openNudge: vi.fn(), clearProfile: vi.fn(), notify: vi.fn(),
} as unknown as ConditionsContextValue)

describe('PublicHousingExplorer', () => {
  describe('현재 위치 지도', () => {
    const originalGeolocation = Object.getOwnPropertyDescriptor(navigator, 'geolocation')
    const originalPermissions = Object.getOwnPropertyDescriptor(navigator, 'permissions')
    const queryPermission = vi.fn<() => Promise<{ state: PermissionState }>>()
    let success: PositionCallback
    let failure: PositionErrorCallback | null
    const getCurrentPosition = vi.fn<Geolocation['getCurrentPosition']>()
    const position: GeolocationPosition = {
      coords: { latitude: 35.18, longitude: 129.07, accuracy: 100,
        altitude: null, altitudeAccuracy: null, heading: null, speed: null, toJSON: () => ({}) },
      timestamp: 0, toJSON: () => ({}),
    }

    beforeEach(() => {
      queryPermission.mockReset().mockResolvedValue({ state: 'granted' })
      Object.defineProperty(navigator, 'permissions', {
        configurable: true, value: { query: queryPermission },
      })
      getCurrentPosition.mockReset().mockImplementation((onSuccess, onFailure) => {
        success = onSuccess
        failure = onFailure ?? null
      })
      Object.defineProperty(navigator, 'geolocation', {
        configurable: true, value: { getCurrentPosition },
      })
    })
    afterEach(() => {
      if (originalPermissions) Object.defineProperty(navigator, 'permissions', originalPermissions)
      else Reflect.deleteProperty(navigator, 'permissions')
      if (originalGeolocation) Object.defineProperty(navigator, 'geolocation', originalGeolocation)
      else Reflect.deleteProperty(navigator, 'geolocation')
    })

    it.each(['prompt', 'denied'] as const)('권한이 %s이면 서울시청을 표시하고 버튼을 누를 때만 위치를 요청한다', async state => {
      queryPermission.mockResolvedValue({ state })
      renderExplorer(createRepository(), '/explore')
      await act(async () => {})
      expect(getCurrentPosition).not.toHaveBeenCalled()
      expect(screen.getByText('카메라 37.5666103,126.9783882')).toBeVisible()
      expect(screen.queryByText(/위치 사용이 차단/)).not.toBeInTheDocument()
      expect(screen.getByRole('searchbox')).toBeEnabled()

      fireEvent.click(screen.getByRole('button', { name: '현재 위치로 이동' }))
      expect(getCurrentPosition).toHaveBeenCalledOnce()
      if (state === 'prompt') {
        act(() => success(position))
        expect(screen.getByText('카메라 35.18,129.07')).toBeVisible()
      } else {
        act(() => failure?.({ code: 1, message: 'denied', PERMISSION_DENIED: 1,
          POSITION_UNAVAILABLE: 2, TIMEOUT: 3 }))
        expect(screen.getByText('카메라 37.5666103,126.9783882')).toBeVisible()
        expect(screen.getByRole('button', { name: '설정 방법' })).toBeVisible()
        expect(screen.getByRole('searchbox')).toBeEnabled()
      }
    })

    it('권한을 확인하는 동안 지도를 움직이면 뒤늦게 허용 상태를 받아도 위치를 조회하지 않는다', async () => {
      const permission = createDeferred<{ state: PermissionState }>()
      queryPermission.mockReturnValue(permission.promise)
      renderExplorer(createRepository(), '/explore')
      await waitFor(() => expect(queryPermission).toHaveBeenCalledWith({ name: 'geolocation' }))
      fireEvent.click(screen.getByRole('button', { name: '지도 직접 조작' }))
      await act(async () => permission.resolve({ state: 'granted' }))
      expect(getCurrentPosition).not.toHaveBeenCalled()
    })

    it('권한 확인 중 버튼으로 이동을 마치면 뒤늦은 허용 응답으로 다시 조회하지 않는다', async () => {
      const permission = createDeferred<{ state: PermissionState }>()
      queryPermission.mockReturnValue(permission.promise)
      renderExplorer(createRepository(), '/explore')
      await waitFor(() => expect(queryPermission).toHaveBeenCalledOnce())
      fireEvent.click(screen.getByRole('button', { name: '현재 위치로 이동' }))
      act(() => success(position))
      await act(async () => permission.resolve({ state: 'granted' }))
      expect(getCurrentPosition).toHaveBeenCalledOnce()
      expect(screen.getByText('카메라 35.18,129.07')).toBeVisible()
    })

    it('위치 권한이 허용된 일반 접속에서 현재 위치로 이동하고 이동한 지도 범위의 주택을 조회한다', async () => {
      const repository = createRepository()
      renderExplorer(repository, '/?source=shared#map')
      await waitFor(() => expect(getCurrentPosition).toHaveBeenCalledOnce())
      expect(screen.getByRole('button', { name: '현재 위치로 이동' })).toHaveAttribute('aria-disabled', 'true')
      expect(screen.getByTestId('map-current-location')).toHaveTextContent('none')
      expect(screen.queryByText('내 주변 주택을 보여드리기 위해 현재 위치를 확인합니다.')).not.toBeInTheDocument()
      act(() => success(position))
      expect(screen.getByText('카메라 35.18,129.07')).toBeVisible()
      expect(screen.getByTestId('map-current-location')).toHaveTextContent('35.18,129.07')
      expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('14')
      fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))
      await waitFor(() => expect(repository.findMap).toHaveBeenCalledWith(
        expect.objectContaining({ bounds: boundsAt(35.18, 129.07), zoom: 14 }), expect.any(AbortSignal),
      ))
      expectCurrentSearch({ source: 'shared' })
      expect(screen.getByTestId('location-hash')).toHaveTextContent('#map')
      expect(localStorage.length).toBe(1)
    })

    it('지도와 검색 위치를 바꿔도 마지막 실제 현재 위치를 보존하고 권한 거부 시 지운다', async () => {
      const subway = { ...searchItem('SUBWAY_STATION', 'station-1', '강남역', 37.5, 127.03), regionCode: null }
      renderExplorer(createRepository(), '/', searchRepository([subway], []))
      await waitFor(() => expect(getCurrentPosition).toHaveBeenCalledOnce())
      act(() => success(position))
      expect(screen.getByTestId('map-current-location')).toHaveTextContent('35.18,129.07')

      fireEvent.click(screen.getByRole('button', { name: '지도 직접 조작' }))
      fireEvent.click(screen.getByRole('button', { name: '다음 영역 알림' }))
      expect(screen.getByText('카메라 37.475,126.9')).toBeVisible()
      expect(screen.getByTestId('map-current-location')).toHaveTextContent('35.18,129.07')
      vi.useFakeTimers()
      fireEvent.change(screen.getByRole('searchbox'), { target: { value: '강남역' } })
      await act(async () => { await vi.advanceTimersByTimeAsync(200) })
      fireEvent.click(screen.getByRole('button', { name: /^강남역/ }))
      expect(screen.getByText('카메라 37.5,127.03')).toBeVisible()
      expect(screen.getByTestId('map-current-location')).toHaveTextContent('35.18,129.07')

      fireEvent.click(screen.getByRole('button', { name: '현재 위치로 이동' }))
      act(() => failure?.({ code: 1, message: 'denied', PERMISSION_DENIED: 1,
        POSITION_UNAVAILABLE: 2, TIMEOUT: 3 }))
      expect(screen.getByTestId('map-current-location')).toHaveTextContent('none')
    })

    it('첫 방문 안내를 닫은 뒤 위치 확인을 시작한다', async () => {
      localStorage.clear()
      renderExplorer(createRepository())
      expect(screen.getByRole('dialog', { name: /살고 싶은 동네/ })).toBeVisible()
      await act(async () => {})
      expect(getCurrentPosition).not.toHaveBeenCalled()
      fireEvent.click(screen.getByRole('button', { name: '바로 지도 둘러보기' }))
      await waitFor(() => expect(getCurrentPosition).toHaveBeenCalledOnce())
      expect(screen.queryByRole('dialog', { name: /살고 싶은 동네/ })).not.toBeInTheDocument()
      act(() => success(position))
      expect(screen.getByText('카메라 35.18,129.07')).toBeVisible()
    })

    it.each(['/explore', '/explore?complexId=17'])('안내를 생략한 탐색 경로 %s에서도 위치 링크 우선순위를 유지한다', async entry => {
      localStorage.clear()
      const repository = createRepository()
      render(
        <MemoryRouter initialEntries={[entry]}>
          <PublicHousingExplorer showWelcome={false} repository={repository} mapRepository={repository} />
        </MemoryRouter>,
      )
      expect(screen.queryByRole('dialog', { name: /살고 싶은 동네/ })).not.toBeInTheDocument()
      if (entry.includes('complexId')) {
        await act(async () => {})
        expect(getCurrentPosition).not.toHaveBeenCalled()
      } else {
        await waitFor(() => expect(getCurrentPosition).toHaveBeenCalledOnce())
        act(() => success(position))
        expect(screen.getByText('카메라 35.18,129.07')).toBeVisible()
      }
    })

    it('첫 방문 안내에서 선택한 지역을 현재 위치로 덮어쓰지 않는다', async () => {
      localStorage.clear()
      renderExplorer(createRepository())
      fireEvent.click(screen.getByRole('button', { name: '살고 싶은 지역 검색하기' }))
      fireEvent.click(screen.getByRole('button', { name: /서울 잠실/ }))
      await act(async () => {})
      expect(getCurrentPosition).not.toHaveBeenCalled()
      expect(screen.getByText('카메라 37.51322,127.10014')).toBeVisible()
    })

    it.each([
      '/?mapLat=37.58&mapLng=126.99&mapZoom=15',
      '/?complexId=17', '/?announcementId=201', '/?boundaryRegionCode=41110',
      '/?complexRegionCode=11', '/?announcementRegionCode=11',
    ])('지정된 위치 링크 %s에서는 자동 요청을 생략하지만 수동 이동은 가능하다', async entry => {
      renderExplorer(createRepository(), entry)
      await act(async () => {})
      expect(getCurrentPosition).not.toHaveBeenCalled()
      fireEvent.click(screen.getByRole('button', { name: '현재 위치로 이동' }))
      expect(getCurrentPosition).toHaveBeenCalledOnce()
    })

    it.each([1, 2, 3])('위치 오류 %i가 나도 기본 지도와 검색을 유지하고 버튼으로 재시도한다', async code => {
      renderExplorer(createRepository())
      await waitFor(() => expect(getCurrentPosition).toHaveBeenCalledOnce())
      act(() => failure?.({ code, message: 'browser error', PERMISSION_DENIED: 1,
        POSITION_UNAVAILABLE: 2, TIMEOUT: 3 }))
      const message = code === 1
        ? '위치 사용이 차단되어 있어요. 브라우저 설정에서 허용하거나 지역을 검색해 주세요.'
        : '현재 위치를 확인하지 못했어요. 다시 시도하거나 지역을 검색해 주세요.'
      expect(screen.queryByText(message)).not.toBeInTheDocument()
      expect(screen.getByText('카메라 37.5666103,126.9783882')).toBeVisible()
      expect(screen.getByRole('searchbox')).toBeEnabled()
      fireEvent.click(screen.getByRole('button', { name: '현재 위치로 이동' }))
      expect(getCurrentPosition).toHaveBeenCalledTimes(2)
      act(() => failure?.({ code, message: 'browser error', PERMISSION_DENIED: 1,
        POSITION_UNAVAILABLE: 2, TIMEOUT: 3 }))
      expect(screen.getByText(message)).toBeVisible()
      fireEvent.click(screen.getByRole('button', { name: '현재 위치로 이동' }))
      act(() => success(position))
      expect(screen.getByText('카메라 35.18,129.07')).toBeVisible()
    })

    it.each(['지도 직접 조작', '검색'])('%s를 시작하면 늦은 위치 응답을 무시한다', async action => {
      renderExplorer(createRepository(), '/', searchRepository([], []))
      await waitFor(() => expect(getCurrentPosition).toHaveBeenCalledOnce())
      if (action === '검색') fireEvent.change(screen.getByRole('searchbox'), { target: { value: '잠실' } })
      else fireEvent.click(screen.getByRole('button', { name: action }))
      act(() => success(position))
      expect(screen.queryByText('카메라 35.18,129.07')).not.toBeInTheDocument()
      expect(screen.getByRole('button', { name: '현재 위치로 이동' })).toBeEnabled()
    })

    it('지정 지역과 임대 필터를 수동 위치 이동 뒤에도 보존한다', async () => {
      renderExplorer(createRepository(), '/?boundaryRegionCode=41110&complexRentalTypes=NATIONAL_RENTAL')
      await act(async () => {})
      fireEvent.click(screen.getByRole('button', { name: '현재 위치로 이동' }))
      act(() => success(position))
      expect(screen.getByText('카메라 35.18,129.07')).toBeVisible()
      expectCurrentSearch({ boundaryRegionCode: '41110', complexRentalTypes: 'NATIONAL_RENTAL' })
    })

    it('수동 위치 이동 후 늦게 복원된 읍면동 대표좌표가 지도를 되돌리지 않는다', async () => {
      const deferred = createDeferred<IntegratedSearchResponse>()
      const search = vi.fn().mockReturnValue(deferred.promise)
      renderExplorer(createRepository(), '/?boundaryRegionCode=1156011700', { search })
      await waitFor(() => expect(search).toHaveBeenCalled())
      fireEvent.click(screen.getByRole('button', { name: '현재 위치로 이동' }))
      act(() => success(position))
      await act(async () => deferred.resolve({
        announcements: [], complexes: [], failures: [], hasNext: false,
        page: 0, query: '당산동', size: 5, totalCount: 1,
        regions: [{ ...searchItem('REGION', '1156011700', '서울특별시 영등포구 당산동', 37.53, 126.9),
          regionCode: '1156011700' }],
      }))
      expect(screen.getByText('카메라 35.18,129.07')).toBeVisible()
      expectCurrentSearch({ boundaryRegionCode: '1156011700' })
    })

    it.each([false, true])('패널에 가려지지 않는 지도 중앙으로 이동한다 (모바일 %s)', async mobile => {
      const original = HTMLElement.prototype.getBoundingClientRect
      vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (this: HTMLElement) {
        if (this.classList.contains('map-surface')) return new DOMRect(0, 0, mobile ? 390 : 1200, mobile ? 780 : 800)
        if (this.classList.contains('housing-browse-panel')) return new DOMRect(0, 0, mobile ? 390 : 400, mobile ? 780 : 800)
        if (this.classList.contains('housing-results')) return mobile
          ? new DOMRect(0, 358, 390, 422) : new DOMRect(0, 100, 400, 700)
        return original.call(this)
      })
      renderExplorer(createRepository())
      openAnnouncements()
      await waitFor(() => expect(getCurrentPosition).toHaveBeenCalledOnce())
      act(() => success(position))
      expect(JSON.parse(screen.getByTestId('map-camera-offset').textContent ?? '{}')).toEqual(
        mobile ? { x: 0, y: -207 } : { x: 196, y: 0 },
      )
    })
  })

  it('지역 검색 없이 최근 본 메뉴를 열어 빈 기록을 안내하고 다시 누르면 접는다', () => {
    const repository = createRepository()
    renderExplorer(repository)
    const navigation = within(screen.getByRole('navigation', { name: '주요 메뉴' }))
    const toggle = navigation.getByRole('button', { name: '최근 본 단지' })
    fireEvent.click(toggle)
    expect(screen.getByRole('region', { name: '최근 본 단지' })).toHaveTextContent('최근 본 단지가 없어요.')
    expect(toggle).toHaveAttribute('aria-expanded', 'true')
    expect(repository.findComplexPage).not.toHaveBeenCalled()
    fireEvent.click(toggle)
    expect(screen.queryByRole('region', { name: '최근 본 단지' })).not.toBeInTheDocument()
    expect(toggle).toHaveAttribute('aria-expanded', 'false')
  })

  it('최근 본 목록은 지역에 제한되지 않고 최대 20개를 표시하며 메뉴 전환 뒤에도 스크롤을 유지한다', async () => {
    localStorage.setItem('toadzip.recent-complexes.v1', JSON.stringify(Array.from({ length: 21 }, (_, index) => ({
      complexId: String(index + 1), name: `최근 단지 ${index + 1}`, address: '부산광역시',
    }))))
    const repository = createRepository()
    renderSearchedExplorer(repository)
    const toggle = screen.getByRole('button', { name: '최근 본 단지' })
    fireEvent.click(toggle)
    const recent = screen.getByRole('region', { name: '최근 본 단지' })
    expect(within(recent).getAllByRole('listitem')).toHaveLength(20)
    expect(within(recent).queryByText('최근 본 기록')).not.toBeInTheDocument()
    expect(within(recent).queryByLabelText('최근 본 단지 20곳')).not.toBeInTheDocument()
    expect(within(recent).getByRole('button', { name: /^최근 단지 20/ })).toBeVisible()
    expect(within(recent).queryByRole('button', { name: /^최근 단지 21/ })).not.toBeInTheDocument()
    const scroll = recent.querySelector('.housing-results__scroll') as HTMLElement
    scroll.scrollTop = 800
    openAnnouncements()
    expect(toggle).toHaveAttribute('aria-expanded', 'false')
    fireEvent.click(toggle)
    expect(scroll.scrollTop).toBe(800)
    expect(screen.getByRole('region', { name: '최근 본 단지' })).toBe(recent)
    await waitFor(() => expect(repository.findComplexPage).toHaveBeenCalledOnce())
  })

  it('공고 메뉴를 다시 누르면 상세를 유지하며 목록을 접고 다시 열 때 재조회하지 않는다', async () => {
    const repository = createRepository()
    renderExplorer(repository, '/?complexId=17')
    const detail = await screen.findByRole('region', { name: '서울가람 행복주택 단지 상세 내용' })
    const toggle = screen.getByRole('button', { name: '공고 목록' })
    fireEvent.click(toggle)
    const list = screen.getByRole('region', { name: '공고 목록' })
    const card = await within(list).findByRole('article')
    const scroll = card.closest('.housing-results__scroll') as HTMLElement
    scroll.scrollTop = 160
    expect(toggle).toHaveAttribute('aria-expanded', 'true')
    fireEvent.click(toggle)
    expect(toggle).toHaveAttribute('aria-expanded', 'false')
    expect(screen.queryByRole('region', { name: '공고 목록' })).not.toBeInTheDocument()
    expect(screen.getByRole('region', { name: '서울가람 행복주택 단지 상세 내용' })).toBe(detail)
    expect(screen.getByTestId('location-search')).toHaveTextContent('complexId=17')
    fireEvent.click(toggle)
    expect(screen.getByRole('region', { name: '공고 목록' })).toBe(list)
    expect(scroll.scrollTop).toBe(160)
    expect(repository.findAnnouncementPage).toHaveBeenCalledOnce()
    expect(repository.findComplexDetail).toHaveBeenCalledOnce()
  })

  it('PC에서 처음 열면 공고 목록부터 보이고 단지 목록은 조회하지 않는다', async () => {
    const repository = createRepository()
    renderExplorer(repository)
    const list = within(screen.getByRole('region', { name: '공고 목록' }))
    expect(await list.findByRole('article', { name: '성남 청년 행복주택 입주자 모집 공고' })).toBeVisible()
    expect(repository.findAnnouncementPage).toHaveBeenCalledExactlyOnceWith(
      null, LARGEST_PAGE_SIZE, expect.any(AbortSignal), { applicationStatuses: ['BEFORE_APPLICATION', 'APPLYING'] },
    )
    expect(screen.queryByRole('region', { name: '단지 목록' })).not.toBeInTheDocument()
    expect(repository.findComplexPage).not.toHaveBeenCalled()
    expect(screen.getByRole('searchbox')).toBeVisible()
  })

  it('목록을 접고 다시 열면 검색 지역과 페이지·스크롤을 유지하고 지도 이동은 목록을 다시 조회하지 않는다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository, '/?boundaryRegionCode=41111&complexRentalTypes=HAPPY_HOUSING')
    const card = await screen.findByRole('article', { name: '서울가람 행복주택' })
    const scroll = card.closest('.housing-results__scroll') as HTMLElement
    scroll.scrollTop = 160
    const query = screen.getByTestId('location-search').textContent
    fireEvent.click(screen.getByRole('button', { name: '목록 접기' }))
    expect(screen.queryByRole('region', { name: '단지 목록' })).not.toBeInTheDocument()
    expect(screen.getByTestId('location-search')).toHaveTextContent(query!)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    fireEvent.click(screen.getByRole('button', { name: /단지 목록 보기$/ }))
    expect(screen.getByRole('article', { name: '서울가람 행복주택' })).toBe(card)
    expect(scroll.scrollTop).toBe(160)
    expect(repository.findComplexPage).toHaveBeenCalledOnce()
    expect(screen.getByRole('button', { name: '목록 접기' })).toHaveAttribute('aria-expanded', 'true')
  })

  it('아직 단지와 이어지지 않은 모집 공고가 고른 지역에 있으면 단지 목록에서 알리고 그 지역의 공고 목록을 연다', async () => {
    const repository = createRepository()
    const item = announcementListItem()
    render(<MemoryRouter initialEntries={['/?boundaryRegionCode=41&complexRentalTypes=HAPPY_HOUSING']}>
      <PublicHousingExplorer mapRepository={repository} regionRepository={createRegionRepository()}
        repository={separateUnplacedLookup(repository, [{ ...item, supplyComplexCount: 0 }, { ...item, announcementId: '202', supplyComplexCount: 3 }])} />
      <LocationSearch />
    </MemoryRouter>)
    fireEvent.click(await screen.findByRole('button', { name: /지도에 아직 없는 공고 1건/ }))
    expect(await screen.findByRole('region', { name: '공고 목록' })).toBeVisible()
    expect(screen.getByTestId('location-search')).toHaveTextContent('announcementRegionCode=41')
    expect(screen.getByTestId('location-search')).toHaveTextContent('announcementRentalTypes=HAPPY_HOUSING')
  })

  it.each(['응답', '실패'])('단지 목록이 먼저 와도 모집 공고 %s까지 기다렸다가 함께 그린다', async (outcome) => {
    const recruiting = createDeferred<AnnouncementPage>()
    const repository = createRepository()
    render(<MemoryRouter initialEntries={['/?boundaryRegionCode=41']}>
      <PublicHousingExplorer mapRepository={repository} regionRepository={createRegionRepository()} repository={{ ...repository,
        findAnnouncementPage: (...args: Parameters<PublicHousingRepository['findAnnouncementPage']>) => isRecruitingLookup(args) ? recruiting.promise : repository.findAnnouncementPage(...args) }} />
    </MemoryRouter>)
    await waitFor(() => expect(repository.findComplexPage).toHaveBeenCalled())
    await act(async () => {})
    expect(screen.queryByRole('article', { name: '서울가람 행복주택' })).not.toBeInTheDocument()
    await act(async () => {
      if (outcome === '응답') recruiting.resolve({ ...announcementPage(), items: [{ ...announcementListItem(), supplyComplexCount: 0 }] })
      else recruiting.reject(new Error('모집 공고 조회 실패'))
    })
    expect(screen.getByRole('article', { name: '서울가람 행복주택' })).toBeVisible()
    expect(screen.queryByRole('button', { name: /지도에 아직 없는 공고 1건/ }) !== null).toBe(outcome === '응답')
  })

  it('모집 공고가 늦으면 단지 목록을 오래 붙잡지 않고 먼저 보인다', async () => {
    const repository = createRepository()
    render(<MemoryRouter initialEntries={['/?boundaryRegionCode=41']}>
      <PublicHousingExplorer mapRepository={repository} regionRepository={createRegionRepository()} repository={{ ...repository,
        findAnnouncementPage: (...args: Parameters<PublicHousingRepository['findAnnouncementPage']>) => isRecruitingLookup(args) ? new Promise(() => {}) : repository.findAnnouncementPage(...args) }} />
    </MemoryRouter>)
    expect(await screen.findByRole('article', { name: '서울가람 행복주택' }, { timeout: 2_500 })).toBeVisible()
  })

  it.each([[false, '지난 보증금'], [true, '보증금']])('공급정보 확인이 %s인 공고의 단지는 목록에서 금액을 "%s"으로 적는다', async (supplyConfirmed, label) => {
    const repository = createRepository()
    const { representativeAnnouncement } = complexPageFor(17, '서울가람 행복주택').items[0]
    render(<MemoryRouter initialEntries={['/?boundaryRegionCode=41']}>
      <PublicHousingExplorer mapRepository={repository} regionRepository={createRegionRepository()}
        repository={separateUnplacedLookup(repository, [{ ...announcementListItem(), announcementId: representativeAnnouncement!.announcementId, supplyConfirmed }])} />
    </MemoryRouter>)
    const card = await screen.findByRole('article', { name: '서울가람 행복주택' })
    expect(await within(card).findByText(label)).toBeVisible()
  })

  it('조건에 맞는 단지가 지도에 없으면 까닭을 알리고, 조건을 지우면 안내도 사라진다', async () => {
    const repository = createRepository()
    repository.findMap.mockResolvedValue({ ...individualMapResult(), nodes: [] })
    renderExplorer(repository, '/?complexMaxDeposit=50000000')
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    expect(await screen.findByText('이 지도에는 조건에 맞는 단지가 없어요')).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '조건 지우기' }))
    expect(screen.queryByText('이 지도에는 조건에 맞는 단지가 없어요')).not.toBeInTheDocument()
    expect(screen.getByTestId('location-search')).not.toHaveTextContent('complexMaxDeposit')
  })

  it.each([
    ['complexMaxDeposit=50000000', '지도에서 고른 가격과 면적은 단지에만 적용돼요. 공고는 열어서 금액을 확인해 주세요.'],
    ['complexRentalTypes=HAPPY_HOUSING', '지도 조건은 단지에만 적용돼요. 공고는 위 필터에서 골라 주세요.'],
    ['complexRentalTypes=HAPPY_HOUSING&announcementRentalTypes=HAPPY_HOUSING', null],
    ['complexApplicationStatuses=APPLYING', null],
  ])('지도에서 고른 조건(%s)이 공고 목록에 걸리지 않으면 목록에서 밝힌다', async (query, note) => {
    renderExplorer(createRepository(), `/?${query}`)
    const list = await screen.findByRole('region', { name: '공고 목록' })
    if (note) expect(within(list).getByText(note)).toBeVisible()
    else expect(within(list).queryByText(/단지에만 적용돼요/)).not.toBeInTheDocument()
  })

  it.each([['&complexApplicationStatuses=APPLYING', true], ['', false]])('모집중만 고른 단지 목록(%s)은 새로 짓는 단지가 빠질 수 있음을 알린다', async (query, shown) => {
    renderExplorer(createRepository(), `/?boundaryRegionCode=41${query}`)
    const list = await screen.findByRole('region', { name: '단지 목록' })
    await within(list).findAllByRole('article')
    expect(within(list).queryByText(/새로 짓는 단지는 빠졌을 수 있어요/) !== null).toBe(shown)
  })

  it('첫 방문 예시 판교는 기존 지역 경계를 해제하고 판교역 주변으로 이동한다', () => {
    localStorage.clear()
    renderExplorer(createRepository(), '/?boundaryRegionCode=41111')
    fireEvent.click(screen.getByRole('button', { name: '살고 싶은 지역 검색하기' }))
    fireEvent.click(screen.getByRole('button', { name: /성남 판교/ }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(screen.getByTestId('location-search')).not.toHaveTextContent('boundaryRegionCode')
    expect(screen.getByText('카메라 37.39473,127.11119')).toBeVisible()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('14')
  })

  it.each([
    ['complexId=17', '공고 목록', '서울가람 행복주택 단지 상세 내용'],
    ['announcementId=201', '공고 목록', '성남 청년 행복주택 입주자 모집 공고 상세 내용'],
    ['complexId=17', '최근 본 단지', '서울가람 행복주택 단지 상세 내용'],
    ['announcementId=201', '최근 본 단지', '성남 청년 행복주택 입주자 모집 공고 상세 내용'],
  ])('열린 상세(%s)를 유지한 채 %s을 열고 접는다', async (detailQuery, tab, detailName) => {
    const repository = createRepository()
    renderSearchedExplorer(repository, `/?${detailQuery}`, searchRepository([], []))
    const detail = await screen.findByRole('region', { name: detailName })
    // 상세 마운트의 초기 스크롤 effect를 완료한 뒤 사용자 스크롤을 설정한다.
    await act(async () => {})
    detail.scrollTop = 160
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledOnce())
    // 공고를 열면 모집하는 단지로 지도가 한 번 옮겨 간다. 그 뒤로는 움직이지 않아야 한다.
    if (detailQuery.startsWith('announcementId')) await waitFor(() => expect(screen.getByTestId('map-camera-request')).toHaveTextContent('1'))
    const cameraRequest = screen.getByTestId('map-camera-request').textContent
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })
    const trigger = screen.getByRole('button', { name: tab })
    trigger.focus()
    await act(async () => { fireEvent.click(trigger) })
    expect(trigger).toHaveFocus()
    expect(screen.getByRole('region', { name: detailName })).toBe(detail)
    expect(detail.scrollTop).toBe(160)
    expect(screen.getByRole('region', { name: tab })).toBeVisible()
    expect(screen.getByRole('searchbox')).toHaveValue('')
    expect(screen.getByTestId('location-search')).toHaveTextContent(detailQuery)

    fireEvent.click(screen.getByRole('button', { name: '목록 접기' }))
    expect(screen.queryByRole('region', { name: tab })).not.toBeInTheDocument()
    expect(screen.getByRole('region', { name: detailName })).toBe(detail)
    expect(detail.scrollTop).toBe(160)
    expect(screen.getByTestId('map-camera-request')).toHaveTextContent(cameraRequest!)
    expect(repository.findMap).toHaveBeenCalledOnce()
    expect(detailQuery.startsWith('complexId') ? repository.findComplexDetail : repository.findAnnouncementDetail)
      .toHaveBeenCalledOnce()
  })

  it('지역 목록에서 단지를 선택해도 목록을 유지하고 상세를 함께 표시한다', async () => {
    renderSearchedExplorer(createRepository())
    const card = await screen.findByRole('article', { name: '서울가람 행복주택' })
    fireEvent.click(within(card).getByRole('button', { name: '서울가람 행복주택 단지 상세 보기' }))
    expect(await screen.findByRole('region', { name: '서울가람 행복주택 단지 상세 내용' })).toBeVisible()
    expect(screen.getByRole('region', { name: '단지 목록' })).toBeVisible()
    expect(screen.getByRole('article', { name: '서울가람 행복주택' })).toBe(card)
  })

  it.each([[0, true], [3, false]])('모바일 필터에서 고른 지역의 단지가 %s곳이면 목록을 바로 여는지는 %s이다', async (totalCount, opened) => {
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === '(max-width: 767px)' || query === '(max-width: 1023px)' }))
    try {
      const repository = createRepository()
      repository.findComplexPage.mockResolvedValue({ ...complexBatch(1, totalCount, null, totalCount) })
      renderExplorer(repository, '/?source=shared')
      fireEvent.click(screen.getByRole('button', { name: '모바일 지역 필터 열기' }))
      fireEvent.click(await screen.findByRole('radio', { name: '부산' }))
      if (opened) expect(await screen.findByRole('region', { name: '단지 목록' })).toBeVisible()
      else {
        expect(await screen.findByRole('button', { name: /단지 목록 보기$/ })).toHaveTextContent(/^부산3곳/)
        expect(screen.queryByRole('region', { name: '단지 목록' })).not.toBeInTheDocument()
      }
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it('모바일 공고와 최근 본 단지는 뒤로 가면 고른 지역을 그대로 둔 채 지도로 돌아간다', async () => {
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === '(max-width: 767px)' || query === '(max-width: 1023px)' }))
    try {
      renderExplorer(createRepository(), '/?boundaryRegionCode=41')
      for (const name of ['공고 목록', '최근 본 단지']) {
        const menu = screen.getByRole('button', { name })
        fireEvent.click(menu)
        await act(async () => {})
        expect(menu).toHaveAttribute('aria-expanded', 'true')
        // 공고 목록에는 지도에서 고른 지역으로 좁히는 줄이 함께 보인다.
        if (name === '공고 목록') expect(screen.getByRole('group', { name: '공고 지역' })).toBeVisible()
        // 보고 있는 메뉴를 다시 눌러도 화면을 잃지 않는다.
        fireEvent.click(menu)
        expect(menu).toHaveAttribute('aria-expanded', 'true')
        window.history.back()
        await waitFor(() => expect(menu).toHaveAttribute('aria-expanded', 'false'))
        expectCurrentSearch({ boundaryRegionCode: '41' })
      }
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it('모바일 목록 높이를 조절하고 닫으면 손잡이까지 숨기며 지역 버튼으로 다시 연다', async () => {
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === '(max-width: 767px)' || query === '(max-width: 1023px)' }))
    try {
      renderSearchedExplorer(createRepository())
      await screen.findByRole('article', { name: '서울가람 행복주택' })
      const handle = screen.getByRole('slider', { name: '목록 높이' })
      expect(handle).toHaveAttribute('aria-valuenow', '38')
      fireEvent.keyDown(handle, { key: 'End' })
      expect(handle).toHaveAttribute('aria-valuetext', '크게 펼침')
      fireEvent.keyDown(handle, { key: 'Home' })
      expect(screen.queryByRole('slider', { name: '목록 높이' })).not.toBeInTheDocument()
      expect(screen.queryByRole('region', { name: '단지 목록' })).not.toBeInTheDocument()
      expect(screen.getByRole('button', { name: /단지 목록 보기$/ })).toHaveFocus()
      fireEvent.click(screen.getByRole('button', { name: /단지 목록 보기$/ }))
      expect(screen.getByRole('region', { name: '단지 목록' })).toBeVisible()
      expect(handle).toHaveAttribute('aria-valuenow', '38')

      // 끌어내려 접은 목록은 접힌 막대를 밀어 올려도 펴진다.
      fireEvent.keyDown(handle, { key: 'Home' })
      const folded = screen.getByRole('button', { name: /단지 목록 보기$/ })
      const point = (type: string, clientY: number) => fireEvent(folded, Object.assign(new MouseEvent(type, { bubbles: true, clientY }), { isPrimary: true }))
      point('pointerdown', 700)
      point('pointermove', 690)
      expect(screen.queryByRole('region', { name: '단지 목록' })).not.toBeInTheDocument()
      point('pointermove', 660)
      expect(screen.getByRole('region', { name: '단지 목록' })).toBeVisible()
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it('모바일에서 펴 둔 지역 목록은 공고를 보고 와도 편 높이 그대로이고, 접어 둔 목록은 접힌 채다', async () => {
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === '(max-width: 767px)' || query === '(max-width: 1023px)' }))
    try {
      renderSearchedExplorer(createRepository())
      await screen.findByRole('article', { name: '서울가람 행복주택' })
      const visitAnnouncements = async () => {
        fireEvent.click(screen.getByRole('button', { name: '공고 목록' }))
        await screen.findByRole('region', { name: '공고 목록' })
        fireEvent.click(screen.getByRole('button', { name: '지도' }))
        await waitFor(() => expect(screen.queryByRole('region', { name: '공고 목록' })).not.toBeInTheDocument())
      }
      fireEvent.keyDown(screen.getByRole('slider', { name: '목록 높이' }), { key: 'End' })
      await visitAnnouncements()
      expect(screen.getByRole('region', { name: '단지 목록' })).toBeVisible()
      expect(screen.getByRole('slider', { name: '목록 높이' })).toHaveAttribute('aria-valuetext', '크게 펼침')

      fireEvent.keyDown(screen.getByRole('slider', { name: '목록 높이' }), { key: 'Home' })
      await visitAnnouncements()
      expect(screen.queryByRole('region', { name: '단지 목록' })).not.toBeInTheDocument()
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it('모바일 상세는 페이지이고 닫으면 이전 하단 목록 높이와 스크롤을 복원한다', async () => {
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === '(max-width: 767px)' || query === '(max-width: 1023px)' }))
    try {
      renderSearchedExplorer(createRepository())
      const opener = await screen.findByRole('button', { name: '서울가람 행복주택 단지 상세 보기' })
      const handle = screen.getByRole('slider', { name: '목록 높이' })
      fireEvent.keyDown(handle, { key: 'End' })
      const scroll = opener.closest('.housing-results__scroll') as HTMLElement
      scroll.scrollTop = 230
      opener.focus()
      fireEvent.click(opener)
      await screen.findByRole('region', { name: '서울가람 행복주택 단지 상세 내용' })
      expect(screen.getByRole('region', { name: '단지 상세 페이지' })).toBeVisible()
      expect(screen.queryByRole('dialog', { name: '단지 상세' })).not.toBeInTheDocument()
      expect(screen.queryByRole('navigation', { name: '주요 메뉴' })).not.toBeInTheDocument()
      fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))
      expect(screen.getByRole('slider', { name: '목록 높이' })).toHaveAttribute('aria-valuetext', '크게 펼침')
      expect(scroll.scrollTop).toBe(230)
      await waitFor(() => expect(opener).toHaveFocus())
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it.each(['목록 선택', '상세 직접 접근'])('모바일 %s에서는 목록을 접어 상세를 먼저 보여준다', async (entry) => {
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === '(max-width: 767px)' || query === '(max-width: 1023px)' }))
    try {
      renderSearchedExplorer(createRepository(), entry === '상세 직접 접근' ? '/?complexId=17' : '/')
      if (entry === '목록 선택') {
        const card = await screen.findByRole('article', { name: '서울가람 행복주택' })
        fireEvent.click(within(card).getByRole('button', { name: '서울가람 행복주택 단지 상세 보기' }))
      }
      const detail = await screen.findByRole('region', { name: '서울가람 행복주택 단지 상세 내용' })
      expect(screen.queryByRole('region', { name: '단지 목록' })).not.toBeInTheDocument()
      expect(screen.getByRole('region', { name: '단지 상세 페이지' })).toContainElement(detail)
      expect(screen.queryByRole('button', { name: /단지 목록 보기$/ })).not.toBeInTheDocument()
      fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))
      expect(screen.getByRole('region', { name: '단지 목록' })).toBeVisible()
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it.each([
    ['단지 목록', '서울가람 행복주택 단지 상세 보기', '단지 상세 닫기', '닫기'],
    ['공고 목록', '성남 청년 행복주택 입주자 모집 공고 상세 보기', '공고 상세 닫기', 'Escape'],
  ])('모바일 %s에서 연 상세를 닫으면 목록과 카드 포커스를 복원한다', async (tab, action, close, method) => {
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === '(max-width: 767px)' || query === '(max-width: 1023px)' }))
    try {
      renderSearchedExplorer(createRepository())
      if (tab === '공고 목록') openAnnouncements()
      const opener = await within(screen.getByRole('region', { name: tab })).findByRole('button', { name: action })
      opener.focus()
      fireEvent.click(opener)
      await screen.findByRole('region', { name: /상세 내용$/ })
      const closeButton = screen.getByRole('button', { name: close })
      if (method === 'Escape') fireEvent.keyDown(closeButton, { key: 'Escape' })
      else fireEvent.click(closeButton)
      expect(screen.getByRole('region', { name: tab })).toBeVisible()
      await waitFor(() => expect(opener).toHaveFocus())
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it('목록을 접은 상태에서 상세를 닫으면 숨긴 카드 대신 검색 지역명으로 포커스를 돌린다', async () => {
    renderSearchedExplorer(createRepository())
    const opener = await screen.findByRole('button', { name: '서울가람 행복주택 단지 상세 보기' })
    opener.focus()
    fireEvent.click(opener)
    await screen.findByRole('region', { name: /상세 내용$/ })
    const close = screen.getByRole('button', { name: '단지 상세 닫기' })
    fireEvent.click(screen.getByRole('button', { name: '목록 접기' }))
    close.focus()
    fireEvent.click(close)
    expect(screen.queryByRole('button', { name: '단지 상세 닫기' })).not.toBeInTheDocument()
    await waitFor(() => expect(screen.getByRole('button', { name: /단지 목록 보기$/ })).toHaveFocus())
  })

  it('PC 왼쪽 메뉴에는 공고와 최근 본 단지만 두고 공고를 펼친 채 시작한다', () => {
    renderExplorer(createRepository())
    const navigation = within(screen.getByRole('navigation', { name: '주요 메뉴' }))
    expect(navigation.queryByRole('link', { name: '홈' })).not.toBeInTheDocument()
    expect(navigation.queryByRole('tablist')).not.toBeInTheDocument()
    expect(navigation.getAllByRole('button')).toHaveLength(2)
    expect(navigation.getByRole('button', { name: '최근 본 단지' })).toHaveAttribute('aria-expanded', 'false')
    expect(navigation.getByRole('button', { name: '공고 목록' })).toHaveAttribute('aria-expanded', 'true')
  })

  it.each(['complexId=17', 'announcementId=201', 'complexId=17&boundaryRegionCode=41110'])(
    '상세에서 지역을 선택하면 상세를 닫고 지역 목록을 연다: %s', async (detailQuery) => {
      const region = searchItem('REGION', '41110', '경기도 수원시', 37.3, 127)
      renderExplorer(createRepository(), `/?${detailQuery}`, searchRepository([], [region]))
      await screen.findByRole('button', { name: /상세 닫기/ })
      fireEvent.change(screen.getByRole('searchbox'), { target: { value: '수원' } })
      fireEvent.click(await within(await screen.findByRole('region', { name: '지역' })).findByRole('button', { name: /^경기 수원시/ }))
      expectCurrentSearch({ boundaryRegionCode: '41110' })
      expect(screen.queryByRole('button', { name: /상세 닫기/ })).not.toBeInTheDocument()
      expect(await screen.findByRole('article', { name: '서울가람 행복주택' })).toBeVisible()
      expect(screen.getByTestId('location-state')).not.toHaveTextContent('toadzipDetail')
    },
  )

  it('지역을 고르기 전에는 지도만 조회하고 단지 목록은 조회하지 않는다', async () => {
    const repository = createRepository()
    renderExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledOnce())
    expect(repository.findComplexPage).not.toHaveBeenCalled()
  })

  it('검색 지역 목록은 지도 이동과 별도로 조회하고 예전 주소에 남은 다른 지역으로 지도를 비우지 않는다', async () => {
    const repository = createRepository()
    renderExplorer(repository, '/?boundaryRegionCode=41110&complexRegionCode=11')
    await waitFor(() => expect(repository.findComplexPage).toHaveBeenCalledWith(
      null, null, 20, expect.any(AbortSignal), { regionCode: '41110' },
    ))
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledOnce())
    expect(repository.findMap.mock.calls[0]?.[0]).not.toHaveProperty('filters')
    expect(repository.findComplexPage).toHaveBeenCalledOnce()
    expect(await screen.findByRole('heading', { name: /경기 수원시 단지 1곳/ })).toBeVisible()
  })

  it('첫 방문 안내의 지역 선택이 기존 경계 이동과 URL에 연결된다', async () => {
    localStorage.clear()
    const region = searchItem('REGION', '41111', '경기도 수원시 장안구', null, null)
    renderExplorer(createRepository(), '/?complexRegionCode=11', searchRepository([], [region]))
    fireEvent.click(screen.getByRole('button', { name: '살고 싶은 지역 검색하기' }))
    fireEvent.change(screen.getByRole('searchbox', { name: '살고 싶은 지역' }), { target: { value: '장안' } })
    fireEvent.click(await screen.findByRole('button', { name: /^경기 수원시 장안구/ }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expectCurrentSearch({ boundaryRegionCode: '41111' })
    expect(screen.getByText(`카메라 ${(37.3 + 37.4) / 2},127`)).toBeVisible()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('12.6')
  })

  it('저배율 영역을 v2로 조회하고 단지가 있는 지역 마커만 표시한다', async () => {
    const repository = createRepository()
    const result = aggregateMapResult()
    const [seoul] = result.nodes
    const mapRepository = createMapRepository({
      ...result,
      nodes: [seoul, { ...seoul, groupKey: 'METROPOLITAN:EMPTY', groupLabel: '빈 지역', uniqueComplexCount: 0 }],
    })
    renderExplorer(repository, '/', undefined, undefined, mapRepository)

    fireEvent.click(screen.getByRole('button', { name: '전국 영역 알림' }))

    await waitFor(() => expect(mapRepository.findMap).toHaveBeenCalledWith({
      bounds: KOREA_TEST_BOUNDS,
      zoom: 7,
    }, expect.any(AbortSignal)))
    expect(screen.getByRole('button', {
      name: '서울 3곳 지역 마커 선택',
    })).toBeVisible()
    expect(screen.queryByRole('button', { name: /빈 지역/ })).not.toBeInTheDocument()
    expect(repository.findComplexPage).not.toHaveBeenCalled()
  })

  it('집계 단계의 빈 응답은 선택할 지역 마커가 없다고 구분해 표시한다', async () => {
    const repository = createRepository()
    const mapRepository = createMapRepository({
      ...aggregateMapResult(),
      nodes: [],
    })
    renderExplorer(repository, '/', undefined, undefined, mapRepository)

    fireEvent.click(screen.getByRole('button', { name: '전국 영역 알림' }))

    await waitFor(() => expect(mapRepository.findMap).toHaveBeenCalledOnce())
    expect(screen.queryByRole('button', { name: /지역 마커 선택/ })).not.toBeInTheDocument()
    expect(screen.queryByText(
      '지역 마커를 선택해 지도를 확대해 주세요.',
    )).not.toBeInTheDocument()
    expect(repository.findComplexPage).not.toHaveBeenCalled()
  })

  it('지역 마커를 선택하면 대표 좌표와 다음 확대 수준으로 이동한 뒤 조회한다', async () => {
    const repository = createRepository()
    const mapRepository = createMapRepository(aggregateMapResult())
    renderExplorer(repository, '/', undefined, undefined, mapRepository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    const marker = await screen.findByRole('button', {
      name: '서울 3곳 지역 마커 선택',
    })

    fireEvent.click(marker)

    expect(screen.getByText('카메라 37.5665,126.978')).toBeVisible()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('7')
    expect(mapRepository.findMap).toHaveBeenCalledOnce()
    fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))
    await waitFor(() => expect(mapRepository.findMap).toHaveBeenCalledTimes(2))
    expect(mapRepository.findMap).toHaveBeenLastCalledWith(
      expect.objectContaining({ zoom: 7 }),
      expect.any(AbortSignal),
    )
  })

  it('다른 영역을 본 뒤 돌아오면 저장된 마커를 재조회와 등장 효과 없이 복원한다', async () => {
    const first = aggregateMapResult()
    const second = { ...first, nodes: first.nodes.map((node) => ({ ...node, uniqueComplexCount: 7 })) }
    const mapRepository = createMapRepository(first)
    mapRepository.findMap.mockResolvedValueOnce(first).mockResolvedValueOnce(second)
    renderExplorer(createRepository(), '/', undefined, undefined, mapRepository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await screen.findByRole('button', { name: '서울 3곳 지역 마커 선택' })
    fireEvent.click(screen.getByRole('button', { name: '다음 영역 알림' }))
    await screen.findByRole('button', { name: '서울 7곳 지역 마커 선택' })

    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))

    await screen.findByRole('button', { name: '서울 3곳 지역 마커 선택' })
    expect(mapRepository.findMap).toHaveBeenCalledTimes(2)
    const map = screen.getByRole('region', { name: '공공임대주택 지도' })
    expect(map).toHaveAttribute('aria-busy', 'false')
    expect(map).toHaveAttribute('data-animate-marker-entry', 'false')
    fireEvent.click(screen.getByRole('button', { name: '다음 영역 알림' }))
    await screen.findByRole('button', { name: '서울 7곳 지역 마커 선택' })
    expect(mapRepository.findMap).toHaveBeenCalledTimes(2)
  })

  it('지역 마커 이동 중 바꾼 필터는 최종 idle 영역에만 요청한다', async () => {
    const repository = createRepository()
    const mapRepository = createMapRepository(aggregateMapResult())
    renderExplorer(repository, '/', undefined, undefined, mapRepository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    const marker = await screen.findByRole('button', {
      name: '서울 3곳 지역 마커 선택',
    })

    fireEvent.click(marker)
    applyProvinceFilter('41')

    expect(mapRepository.findMap).toHaveBeenCalledOnce()
    fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))
    await waitFor(() => expect(mapRepository.findMap).toHaveBeenCalledTimes(2))
    expect(mapRepository.findMap).toHaveBeenLastCalledWith(
      expect.objectContaining({
        filters: { regionCode: '41' },
        zoom: 7,
      }),
      expect.any(AbortSignal),
    )
  })

  it.each(['/', '/?boundaryRegionCode=41111', '/?boundaryRegionCode=41110'])('집계 표식은 %s에서 선택한 지역 경계와 개별 단지 확대 수준으로 한 번 이동한다', async (entry) => {
    const result: HousingMapAggregateResult = {
      ...aggregateMapResult(),
      resolvedStage: 3,
      nodes: [{ ...aggregateMapResult().nodes[0]!, groupKey: 'BASIC_REGION:41110',
        groupLabel: '수원시', latitude: 37.28, longitude: 127.01, nextStage: 4, expansionZoom: 12.6 }],
    }
    renderExplorer(createRepository(), entry, undefined, undefined,
      createMapRepository(result))
    fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))
    const request = Number(screen.getByTestId('map-camera-request').textContent)
    fireEvent.click(await screen.findByRole('button', { name: '수원시 3곳 지역 마커 선택' }))

    await waitFor(() => expect(screen.getByTestId('map-boundary')).toHaveTextContent('41110'))
    expectCurrentSearch({ boundaryRegionCode: '41110' })
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('12.6')
    expect(screen.getByText('카메라 37.28,127.01')).toBeVisible()
    expect(Number(screen.getByTestId('map-camera-request').textContent)).toBe(request + 1)
  })

  it('지역 검색은 지역 면적과 관계없이 대표좌표에서 개별 마커가 보이는 배율로 이동한다', async () => {
    const region = searchItem('REGION', '41110', '경기도 수원시', 37.275, 127.016)
    renderExplorer(createRepository(), '/', searchRepository([], [region]))
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '수원' } })
    fireEvent.click(await within(await screen.findByRole('region', { name: '지역' })).findByRole('button', { name: /^경기 수원시/ }))
    expect(await screen.findByText('카메라 37.275,127.016')).toBeVisible()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('12.6')
    await waitFor(() => expect(screen.getByTestId('map-boundary')).toHaveTextContent('41110'))
  })

  it('도서 지역 직접 진입은 바다의 경계 중심 대신 저장된 대표좌표로 이동한다', async () => {
    renderExplorer(createRepository(), '/?boundaryRegionCode=47940')
    await waitFor(() => expect(screen.getByTestId('map-boundary')).toHaveTextContent('47940'))
    expect(screen.getByText('카메라 37.50275955,130.86686789')).toBeVisible()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('12.6')
  })

  it.each(['41110', '41111'])('면적이 다른 지역 %s도 개별 단지 전환 직후 배율을 유지한다', async (regionCode) => {
    renderExplorer(createRepository(), `/?boundaryRegionCode=${regionCode}`)
    await waitFor(() => expect(screen.getByTestId('map-boundary')).toHaveTextContent(regionCode))
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('12.6')
  })

  it('지역 클러스터가 보이는 목록에서 단지를 선택하면 개별 마커가 보일 만큼 확대한다', async () => {
    const mapRepository = createMapRepository(aggregateMapResult())
    mapRepository.findMap.mockResolvedValueOnce(aggregateMapResult()).mockResolvedValue(individualMapResult())
    renderExplorer(createRepository(), '/?boundaryRegionCode=41110', undefined, undefined, mapRepository)
    fireEvent.click(screen.getByRole('button', { name: '전국 영역 알림' }))
    await screen.findByRole('button', { name: '서울 3곳 지역 마커 선택' })
    fireEvent.click(await screen.findByRole('button', { name: '서울가람 행복주택 단지 상세 보기' }))
    await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('12.7')
    fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))
    expect(await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' })).toHaveAttribute('data-selected', 'true')
  })

  it('검색 지역 밖의 집계 표식은 해당 지역의 대표 좌표로 이동한다', async () => {
    renderExplorer(createRepository(), '/?boundaryRegionCode=41110', undefined, undefined,
      createMapRepository(aggregateMapResult()))
    fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))
    fireEvent.click(await screen.findByRole('button', { name: '서울 3곳 지역 마커 선택' }))

    expect(screen.getByText('카메라 37.5665,126.978')).toBeVisible()
    expect(screen.getByTestId('map-camera-max-zoom')).toBeEmptyDOMElement()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('7')
  })

  it('지역 이동 중에는 기존 마커를 유지하고 다음 응답을 받은 뒤 교체한다', async () => {
    const repository = createRepository()
    const nextMap = createDeferred<HousingMapIndividualResult>()
    const mapRepository = createMapRepository(aggregateMapResult())
    mapRepository.findMap
      .mockResolvedValueOnce(aggregateMapResult())
      .mockReturnValueOnce(nextMap.promise)
    renderExplorer(repository, '/', undefined, undefined, mapRepository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    const aggregateMarker = await screen.findByRole('button', {
      name: '서울 3곳 지역 마커 선택',
    })

    fireEvent.click(aggregateMarker)
    fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))

    expect(screen.getByRole('region', { name: '공공임대주택 지도' }))
      .toHaveAttribute('data-transitioning', 'true')
    expect(aggregateMarker).toBeVisible()
    await act(async () => nextMap.resolve(individualMapResult()))
    expect(await screen.findByRole('button', {
      name: '서울가람 행복주택 지도 마커 선택',
    })).toBeVisible()
    expect(screen.queryByRole('button', {
      name: '서울 3곳 지역 마커 선택',
    })).not.toBeInTheDocument()
    await waitFor(() => expect(screen.getByRole('region', {
      name: '공공임대주택 지도',
    })).toHaveAttribute('data-transitioning', 'false'))
  })

  it('지역 이동 중 다시 조작하면 진행 중 조회를 취소하고 다음 idle만 반영한다', async () => {
    const repository = createRepository()
    const interruptedMap = createDeferred<HousingMapIndividualResult>()
    const finalMap = createDeferred<HousingMapIndividualResult>()
    const mapRepository = createMapRepository(aggregateMapResult())
    mapRepository.findMap
      .mockResolvedValueOnce(aggregateMapResult())
      .mockReturnValueOnce(interruptedMap.promise)
      .mockReturnValueOnce(finalMap.promise)
    renderExplorer(repository, '/', undefined, undefined, mapRepository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    const aggregateMarker = await screen.findByRole('button', {
      name: '서울 3곳 지역 마커 선택',
    })

    fireEvent.click(aggregateMarker)
    fireEvent.click(screen.getByRole('button', { name: '지도 전환 중단' }))
    fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))
    await waitFor(() => expect(mapRepository.findMap).toHaveBeenCalledTimes(2))
    const interruptedSignal = mapRepository.findMap.mock.calls[1]?.[1]
    fireEvent.click(screen.getByRole('button', { name: '지도 전환 중단' }))

    expect(interruptedSignal?.aborted).toBe(true)
    await act(async () => interruptedMap.resolve(individualMapResult()))
    expect(screen.getByRole('button', {
      name: '서울 3곳 지역 마커 선택',
    })).toBeVisible()

    fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))
    await waitFor(() => expect(mapRepository.findMap).toHaveBeenCalledTimes(3))
    await act(async () => finalMap.resolve(individualMapResult()))

    expect(await screen.findByRole('button', {
      name: '서울가람 행복주택 지도 마커 선택',
    })).toBeVisible()
  })

  it('지도 밖 검색 지역의 목록도 조회하고 지도에는 현재 영역 단지를 표시한다', async () => {
    const repository = createRepository()
    repository.findComplexPage.mockResolvedValue(complexPageFor(18, '검색 지역 단지'))
    renderExplorer(repository, '/?boundaryRegionCode=41110&complexRentalTypes=NATIONAL_RENTAL')
    expect(await screen.findByRole('article', { name: '검색 지역 단지' })).toBeVisible()
    expect(repository.findComplexPage).toHaveBeenCalledExactlyOnceWith(
      null, null, 20, expect.any(AbortSignal), { regionCode: '41110', rentalTypes: ['NATIONAL_RENTAL'] },
    )
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' })
    expect(repository.findMap).toHaveBeenLastCalledWith(
      { bounds: INITIAL_BOUNDS, zoom: 14, filters: { rentalTypes: ['NATIONAL_RENTAL'] } }, expect.any(AbortSignal),
    )
    expect(screen.queryByRole('article', { name: '서울가람 행복주택' })).not.toBeInTheDocument()
  })

  it("도구모음의 '지역'에서 고르면 지도를 옮기고 그 지역의 단지 목록을 연다", async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository, '/?complexRentalTypes=NATIONAL_RENTAL')
    await screen.findByRole('article', { name: '서울가람 행복주택' })
    const request = screen.getByTestId('map-camera-request').textContent
    applyProvinceFilter('26')
    expectCurrentSearch({ boundaryRegionCode: '26', complexRentalTypes: 'NATIONAL_RENTAL' })
    await waitFor(() => expect(repository.findComplexPage).toHaveBeenLastCalledWith(
      null, null, 20, expect.any(AbortSignal), { regionCode: '26', rentalTypes: ['NATIONAL_RENTAL'] },
    ))
    expect(screen.getByRole('heading', { name: /^부산 단지 1곳/ })).toBeVisible()
    expect(screen.getByTestId('map-camera-request').textContent).not.toBe(request)
    expect(screen.getByText(/^카메라 35\./)).toBeVisible()
  })

  it('예전 주소의 지역 필터만 있어도 그 지역으로 지도와 목록을 연다', async () => {
    const repository = createRepository()
    renderExplorer(repository, '/?complexRegionCode=26')
    await waitFor(() => expect(repository.findComplexPage).toHaveBeenCalledWith(
      null, null, 20, expect.any(AbortSignal), { regionCode: '26' },
    ))
    expect(screen.getByRole('heading', { name: /^부산 단지 1곳/ })).toBeVisible()
  })

  it('가격 조건 변경은 지도 응답을 기다리지 않고 검색 지역 목록을 갱신한다', async () => {
    const repository = createRepository()
    const pendingMap = createDeferred<HousingMapIndividualResult>()
    repository.findMap.mockResolvedValueOnce(individualMapResult()).mockReturnValueOnce(pendingMap.promise)
    renderSearchedExplorer(repository)
    await screen.findByRole('article', { name: '서울가람 행복주택' })
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledOnce())
    fireEvent.click(screen.getByRole('button', { name: '가격 필터 열기' }))
    fireEvent.change(screen.getByRole('slider', { name: '보증금 최솟값' }), { target: { value: '100000000' } })
    await waitFor(() => expect(repository.findComplexPage).toHaveBeenCalledTimes(2))
    expect(repository.findComplexPage).toHaveBeenLastCalledWith(
      null, null, 20, expect.any(AbortSignal), { regionCode: '11', minDeposit: 100000000 },
    )
    expect(screen.getByRole('article', { name: '서울가람 행복주택' })).toBeVisible()
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledTimes(2))
    await act(async () => pendingMap.reject(new Error('지도 조회 실패')))
    expect(await screen.findByText('잠시 후 다시 시도해 주세요.')).toBeVisible()
    expect(screen.getByRole('article', { name: '서울가람 행복주택' })).toBeVisible()
  })

  it('지도 이동과 실패는 진행 중인 지역 목록 더보기와 스크롤을 유지한다', async () => {
    const repository = createRepository()
    const more = createDeferred<ComplexPage>()
    repository.findComplexPage.mockResolvedValueOnce(complexPageWithNext()).mockReturnValueOnce(more.promise)
    repository.findMap.mockResolvedValueOnce(individualMapResult()).mockRejectedValueOnce(new Error('이동 지도 실패'))
    renderSearchedExplorer(repository)
    const card = await screen.findByRole('article', { name: '서울가람 행복주택' })
    const scroll = card.closest('.housing-results__scroll')!
    scroll.scrollTop = 140
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledOnce())
    fireEvent.click(screen.getByRole('button', { name: /^단지 더 보기/ }))
    const signal = repository.findComplexPage.mock.calls[1][3]
    fireEvent.click(screen.getByRole('button', { name: '다음 영역 알림' }))
    await screen.findByText('잠시 후 다시 시도해 주세요.')
    expect(signal.aborted).toBe(false)
    expect(scroll.scrollTop).toBe(140)
    await act(async () => more.resolve(complexPageFor(18, '다음 페이지 단지')))
    expect(await screen.findByRole('article', { name: '다음 페이지 단지' })).toBeVisible()
    expect(card).toBeVisible()
    expect(scroll.scrollTop).toBe(140)
    expect(repository.findComplexPage).toHaveBeenCalledTimes(2)
  })

  it('검색 지역을 해제하면 공고 목록으로 돌아가고 지도는 유지한다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    await screen.findByRole('article', { name: '서울가람 행복주택' })
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    const marker = await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' })
    fireEvent.click(screen.getByRole('button', { name: '지역 해제' }))
    expect(screen.queryByRole('article', { name: '서울가람 행복주택' })).not.toBeInTheDocument()
    expect(screen.getByRole('region', { name: '공고 목록' })).toBeVisible()
    expect(marker).toBeVisible()
    expect(repository.findComplexPage).toHaveBeenCalledOnce()
    expect(repository.findMap).toHaveBeenCalledOnce()
  })

  it('지역 단계에서 필터를 되돌려도 단지 목록을 요청하지 않는다', async () => {
    const repository = createRepository()
    const filteredMap = createDeferred<HousingMapAggregateResult>()
    const mapRepository = createMapRepository(aggregateMapResult())
    mapRepository.findMap
      .mockResolvedValueOnce(aggregateMapResult())
      .mockReturnValueOnce(filteredMap.promise)
    renderExplorer(repository, '/', undefined, undefined, mapRepository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await screen.findByRole('button', { name: '서울 3곳 지역 마커 선택' })

    const recruiting = within(screen.getByRole('toolbar', { name: '단지 검색 필터' })).getByRole('switch', { name: '모집중' })
    fireEvent.click(recruiting)
    await waitFor(() => expect(mapRepository.findMap).toHaveBeenCalledTimes(2))
    const filteredSignal = mapRepository.findMap.mock.calls[1]?.[1]
    fireEvent.click(recruiting)

    expect(filteredSignal?.aborted).toBe(true)
    expect(mapRepository.findMap).toHaveBeenCalledTimes(2)
    expect(repository.findComplexPage).not.toHaveBeenCalled()
  })

  it('통합 검색 지역은 단지 확대 수준으로 이동하고 최종 지도 영역만 조회한다', async () => {
    const repository = createRepository()
    const mapRepository = createMapRepository(individualMapResult())
    const region = searchItem('REGION', '41110', '경기도 수원시', 37.27532584, 127.01641895)
    renderExplorer(repository, '/',
      searchRepository([], [region]), undefined, mapRepository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(mapRepository.findMap).toHaveBeenCalledOnce())
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '수원' } })
    fireEvent.click(await within(await screen.findByRole('region', { name: '지역' })).findByRole('button', { name: /^경기 수원시/ }))

    expect(await screen.findByText('카메라 37.27532584,127.01641895')).toBeVisible()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('12.6')
    expect(mapRepository.findMap).toHaveBeenCalledOnce()
    expectCurrentSearch({ boundaryRegionCode: '41110' })
    fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))

    await waitFor(() => expect(mapRepository.findMap).toHaveBeenCalledTimes(2))
    expect(mapRepository.findMap).toHaveBeenLastCalledWith(expect.objectContaining({
      bounds: boundsAt(37.27532584, 127.01641895), zoom: 12.6,
    }), expect.any(AbortSignal))
    expect(screen.queryByRole('heading', { name: '검색 결과' })).not.toBeInTheDocument()
  })

  it('PC에서 지역을 고른 채 공고 목록을 열면 전국과 그 지역 가운데 골라 보고 단지 목록으로 이어 간다', async () => {
    renderExplorer(createRepository(), '/?boundaryRegionCode=41')
    openAnnouncements()
    const scope = within(await screen.findByRole('group', { name: '공고 지역' }))
    const region = () => new URLSearchParams(screen.getByTestId('location-search').textContent!).get('announcementRegionCode')
    const [all, chosen] = scope.getAllByRole('button')
    expect(all).toHaveAccessibleName('전국')
    expect(all).toHaveAttribute('aria-pressed', 'true')
    fireEvent.click(chosen)
    expect(region()).toBe('41')
    expect(chosen).toHaveAttribute('aria-pressed', 'true')
    fireEvent.click(all)
    expect(region()).toBeNull()

    fireEvent.click(screen.getByRole('button', { name: /단지 목록 보기$/ }))
    expect(await screen.findByRole('article', { name: '서울가람 행복주택' })).toBeVisible()
    expect(screen.queryByRole('group', { name: '공고 지역' })).not.toBeInTheDocument()
  })

  it('이미 고른 지역을 다시 골라도 중복 조회하거나 지도를 옮기지 않는다', async () => {
    const repository = createRepository()
    renderExplorer(repository, '/?boundaryRegionCode=41')
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledOnce())
    await screen.findByRole('article', { name: '서울가람 행복주택' })
    const request = screen.getByTestId('map-camera-request').textContent

    applyProvinceFilter('41')
    await act(async () => new Promise((resolve) => window.setTimeout(resolve, 350)))

    expect(repository.findMap).toHaveBeenCalledOnce()
    expect(repository.findComplexPage).toHaveBeenCalledOnce()
    expect(screen.getByTestId('map-camera-request').textContent).toBe(request)
  })

  it('지역 결과를 선택하면 검색을 닫고 목록을 열며 다음 지도 이동에도 유지한다', async () => {
    const repository = createRepository()
    const region = searchItem('REGION', '41110', '경기도 수원시', 37.27532584, 127.01641895)
    renderExplorer(repository, '/', searchRepository([], [region]))
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledOnce())
    expect(repository.findComplexPage).not.toHaveBeenCalled()
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '수원' } })
    fireEvent.click(await within(await screen.findByRole('region', { name: '지역' })).findByRole('button', { name: /^경기 수원시/ }))
    expect(await screen.findByRole('article', { name: '서울가람 행복주택' })).toBeVisible()
    expect(screen.getByRole('searchbox')).toHaveValue('')
    expect(screen.queryByRole('heading', { name: '검색 결과' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledTimes(2))
    fireEvent.click(screen.getByRole('button', { name: '다음 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledTimes(3))
    expect(repository.findComplexPage).toHaveBeenCalledExactlyOnceWith(null, null, 20, expect.any(AbortSignal), { regionCode: '41110' })
  })

  it('서버 지도 실패는 목록과 분리해 안내하고 같은 요청을 다시 시도한다', async () => {
    const repository = createRepository()
    const mapRepository = createMapRepository(aggregateMapResult())
    mapRepository.findMap
      .mockRejectedValueOnce(new Error('지도 집계 실패'))
      .mockResolvedValueOnce(aggregateMapResult())
    renderExplorer(repository, '/', undefined, undefined, mapRepository)

    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    const retry = await screen.findByRole('button', { name: '다시 시도' })

    expect(screen.getByRole('alert')).toHaveTextContent('잠시 후 다시 시도해 주세요.')
    expect(screen.queryByText('지도 집계 실패')).not.toBeInTheDocument()
    expect(repository.findComplexPage).not.toHaveBeenCalled()
    fireEvent.click(retry)
    await waitFor(() => expect(mapRepository.findMap).toHaveBeenCalledTimes(2))
    expect(await screen.findByRole('button', {
      name: '서울 3곳 지역 마커 선택',
    })).toBeVisible()
  })

  it('지도 이동이 끝나면 최신 영역을 자동 조회한다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)

    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    await screen.findByRole('heading', { name: '서울가람 행복주택' })
    fireEvent.click(screen.getByRole('button', { name: '다음 영역 알림' }))

    expect(repository.findMap).toHaveBeenCalledOnce()
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledTimes(2))
    expect(repository.findMap).toHaveBeenLastCalledWith(
      expect.objectContaining({ bounds: NEXT_BOUNDS, zoom: 14 }),
      expect.any(AbortSignal),
    )
  })

  it('검색 목록은 지역으로 조회하고 지도에는 처음 유효 영역을 적용한다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)

    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())

    await waitFor(() => {
      expect(repository.findMap).toHaveBeenCalledOnce()
      expect(repository.findComplexPage).toHaveBeenCalledOnce()
    })
    expect(repository.findMap).toHaveBeenCalledWith(
      expect.objectContaining({ bounds: INITIAL_BOUNDS, zoom: 14 }),
      expect.any(AbortSignal),
    )
    expect(repository.findComplexPage).toHaveBeenCalledWith(
      null,
      null,
      20,
      expect.any(AbortSignal),
      { regionCode: '11' },
    )
    expect(
      await screen.findByRole('heading', { name: '서울가람 행복주택' }),
    ).toBeVisible()
    expect(screen.getByRole('heading', { name: /단지 1곳$/ })).toBeVisible()
  })

  it('단지 필터는 지도 우상단의 토픽별 도구모음으로 공고 탭에서도 유지한다', () => {
    const repository = createRepository()
    renderExplorer(repository)

    const complexFilter = screen.getByRole('toolbar', {
      name: '단지 검색 필터',
    })
    expect(complexFilter.closest('main')).toHaveClass(
      'housing-map-workspace',
    )
    expect(within(complexFilter).getAllByRole('button').map(
      (button) => button.getAttribute('aria-label'),
    )).toEqual([
      '지역 필터 열기',
      '임대유형 필터 열기',
      '가격 필터 열기',
      '전용면적 필터 열기',
      '전체 필터 열기',
    ])
    expect(within(complexFilter).getByRole('switch', { name: '모집중', checked: false })).toBeVisible()

    openAnnouncements()

    expect(complexFilter).toBeVisible()
    expect(within(screen.getByRole('region', {
      name: '공고 목록',
    })).getByRole('region', {
      name: '공고 검색 필터',
    })).toBeVisible()
  })

  it('공고 필터를 펼쳤다 접으면 단추로 초점이 돌아온다', async () => {
    renderExplorer(createRepository())
    openAnnouncements()

    const panel = screen.getByRole('region', { name: '공고 목록' })
    const toolbar = within(panel).getByRole('group', { name: '공고 목록 도구' })
    fireEvent.click(within(toolbar).getByRole('button', { name: '공고 필터 열기' }))

    const collapse = within(toolbar).getByRole('button', { name: '공고 필터 접기' })
    expect(collapse).toHaveAttribute('aria-expanded', 'true')
    fireEvent.click(collapse)
    expect(within(toolbar).getByRole('button', { name: '공고 필터 열기' })).toHaveFocus()
    expect(within(panel).queryByRole('checkbox', { name: '행복주택' })).not.toBeInTheDocument()
  })

  it('모집중 스위치를 URL과 지도·단지 목록에 적용하고 뒤로·앞으로 복원한다', async () => {
    const repository = createRepository()
    repository.findMap.mockResolvedValueOnce(individualMapResult())
      .mockResolvedValue(individualMapResult([mapComplexFor(18, '모집중 단지')]))
    renderSearchedExplorer(repository, '/?complexAgencyCodes=LH&announcementApplicationStatuses=APPLYING')
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' })
    const toggle = within(screen.getByRole('toolbar', { name: '단지 검색 필터' })).getByRole('switch', { name: '모집중', checked: false })
    fireEvent.click(toggle)
    const filters = { agencyCodes: ['LH'], applicationStatuses: ['BEFORE_APPLICATION', 'APPLYING'] }
    await waitFor(() => expect(repository.findMap).toHaveBeenLastCalledWith(expect.objectContaining({ filters }), expect.any(AbortSignal)))
    await screen.findByRole('button', { name: '모집중 단지 지도 마커 선택' })
    expect(repository.findComplexPage).toHaveBeenLastCalledWith(null, null, 20, expect.any(AbortSignal), { ...filters, regionCode: '11' })
    expect(new URLSearchParams(screen.getByTestId('location-search').textContent ?? '').getAll('complexApplicationStatuses')).toEqual(['BEFORE_APPLICATION', 'APPLYING'])
    expect(currentSearch().announcementApplicationStatuses).toBe('APPLYING')
    fireEvent.click(toggle)
    await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' })
    expect(repository.findMap).toHaveBeenCalledTimes(2)
    expect(repository.findComplexPage).toHaveBeenLastCalledWith(null, null, 20, expect.any(AbortSignal), { agencyCodes: ['LH'], regionCode: '11' })
    expect(currentSearch().complexApplicationStatuses).toBeUndefined()
    fireEvent.click(screen.getByRole('button', { name: '브라우저 뒤로' }))
    await waitFor(() => expect(toggle).toHaveAttribute('aria-checked', 'true'))
    await screen.findByRole('button', { name: '모집중 단지 지도 마커 선택' })
    fireEvent.click(screen.getByRole('button', { name: '브라우저 앞으로' }))
    await waitFor(() => expect(toggle).toHaveAttribute('aria-checked', 'false'))
    await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' })
    expect(repository.findMap).toHaveBeenCalledTimes(2)
    expect(currentSearch().announcementApplicationStatuses).toBe('APPLYING')
  })

  it('단지를 불러오는 안내가 보이는 동안 다른 지역을 골라도 그 지역의 단지를 보인다', async () => {
    const repository = createRepository()
    repository.findComplexPage.mockReturnValueOnce(createDeferred<ComplexPage>().promise)
      .mockResolvedValueOnce(complexPageFor(18, '부산 단지'))
    renderSearchedExplorer(repository, '/?boundaryRegionCode=41&tab=complexes')
    const panel = await screen.findByRole('region', { name: '단지 목록' })
    expect(await within(panel).findByText('단지를 불러오고 있어요.')).toBeVisible()
    // 0.3초가 지나야 안내가 켜진 것으로 친다.
    await act(() => new Promise((resolve) => setTimeout(resolve, 350)))
    applyProvinceFilter('26')
    expect(await screen.findByRole('button', { name: '부산 단지 단지 상세 보기' })).toBeVisible()
  })

  it('조건이나 지역을 바꾸면 새 단지 목록이 올 때까지 앞 목록을 지역 이름과 함께 두었다가 한 번에 바꾼다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository, '/?tab=complexes')
    const panel = await screen.findByRole('region', { name: '단지 목록' })
    const first = await within(panel).findByRole('button', { name: '서울가람 행복주택 단지 상세 보기' })
    const filtered = createDeferred<ComplexPage>()
    repository.findComplexPage.mockReturnValueOnce(filtered.promise)
    fireEvent.click(within(screen.getByRole('toolbar', { name: '단지 검색 필터' })).getByRole('switch', { name: '모집중' }))
    await waitFor(() => expect(repository.findComplexPage).toHaveBeenCalledTimes(2))
    expect(first).toBeVisible()
    expect(within(panel).queryByText('단지를 불러오고 있어요.')).not.toBeInTheDocument()
    await act(() => filtered.resolve(complexPageFor(18, '모집중 단지')))
    expect(within(panel).getByRole('button', { name: '모집중 단지 단지 상세 보기' })).toBeVisible()

    const region = createDeferred<ComplexPage>()
    repository.findComplexPage.mockReturnValueOnce(region.promise)
    const previousTitle = screen.getByRole('heading', { name: / 단지 1곳$/ }).textContent
    applyProvinceFilter('26')
    await waitFor(() => expect(repository.findComplexPage).toHaveBeenCalledTimes(3))
    expect(within(panel).getByRole('button', { name: '모집중 단지 단지 상세 보기' })).toBeVisible()
    expect(screen.getByRole('heading', { name: / 단지 1곳$/ })).toHaveTextContent(previousTitle!)
    await act(() => region.resolve(complexPageFor(19, '부산 단지')))
    expect(within(panel).queryByRole('button', { name: '모집중 단지 단지 상세 보기' })).not.toBeInTheDocument()
    expect(within(panel).getByRole('button', { name: '부산 단지 단지 상세 보기' })).toBeVisible()
    expect(screen.getByRole('heading', { name: '부산 단지 1곳' })).toBeVisible()
  })

  it('지역을 바꾼 뒤 응답이 늦으면 앞 지역의 단지를 치우고 불러오는 중이라고 알린다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository, '/?tab=complexes')
    const panel = await screen.findByRole('region', { name: '단지 목록' })
    await within(panel).findByRole('button', { name: '서울가람 행복주택 단지 상세 보기' })
    repository.findComplexPage.mockReturnValueOnce(createDeferred<ComplexPage>().promise)
    applyProvinceFilter('26')
    expect(await within(panel).findByText('단지를 불러오고 있어요.')).toBeVisible()
    expect(within(panel).queryByRole('button', { name: '서울가람 행복주택 단지 상세 보기' })).not.toBeInTheDocument()
    expect(screen.getByRole('heading', { name: '부산 단지' })).toBeVisible()
  })

  it('전체 필터의 즉시 선택과 초기화를 URL 및 지도 조회에 반영한다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository, '/?complexRentalTypes=NATIONAL_RENTAL&complexAgencyCodes=LH&announcementRentalTypes=HAPPY_HOUSING')
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    fireEvent.click(screen.getByRole('button', { name: '전체 필터 열기' }))
    fireEvent.click(screen.getByRole('checkbox', { name: '행복주택' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenLastCalledWith(
      expect.objectContaining({ filters: { rentalTypes: ['HAPPY_HOUSING', 'NATIONAL_RENTAL'], agencyCodes: ['LH'] } }), expect.any(AbortSignal),
    ))
    fireEvent.click(screen.getByRole('button', { name: '전체 필터 초기화' }))
    await waitFor(() => expect(repository.findMap.mock.lastCall?.[0]).not.toHaveProperty('filters'))
    expect(currentSearch().complexRentalTypes).toBeUndefined()
    expect(currentSearch().complexAgencyCodes).toBeUndefined()
    expect(currentSearch().announcementRentalTypes).toBe('HAPPY_HOUSING')
  })

  it('가격 토픽만 적용해도 기존 지역·임대유형 조건을 보존한다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(
      repository,
      '/?boundaryRegionCode=11&complexRentalTypes=NATIONAL_RENTAL',
    )
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    await screen.findByRole('heading', { name: '서울가람 행복주택' })
    vi.useFakeTimers()

    fireEvent.click(screen.getByRole('button', { name: '가격 필터 열기' }))
    fireEvent.change(screen.getByRole('slider', {
      name: '보증금 최솟값',
    }), { target: { value: '100000000' } })
    fireEvent.change(screen.getByRole('slider', {
      name: '보증금 최댓값',
    }), { target: { value: '200000000' } })

    await act(async () => vi.advanceTimersByTimeAsync(99))
    expect(repository.findMap).toHaveBeenCalledOnce()
    expect(repository.findComplexPage).toHaveBeenCalledTimes(3)
    await act(async () => vi.advanceTimersByTimeAsync(1))
    expect(repository.findMap).toHaveBeenCalledTimes(2)
    expect(repository.findMap).toHaveBeenLastCalledWith(
      expect.objectContaining({
        bounds: INITIAL_BOUNDS,
        zoom: 14,
        filters: {
          maxDeposit: 200_000_000,
          minDeposit: 100_000_000,
          rentalTypes: ['NATIONAL_RENTAL'],
        },
      }),
      expect.any(AbortSignal),
    )
    const search = new URLSearchParams(
      screen.getByTestId('location-search').textContent ?? '',
    )
    expect(search.get('boundaryRegionCode')).toBe('11')
    expect(search.getAll('complexRentalTypes')).toEqual(['NATIONAL_RENTAL'])
    expect(search.get('complexMinDeposit')).toBe('100000000')
    expect(search.get('complexMaxDeposit')).toBe('200000000')
  })

  it('개별 필터 적용값을 URL과 지도·지역 목록·다음 페이지에 전달한다', async () => {
    const repository = createRepository()
    repository.findComplexPage.mockResolvedValue(complexPageWithNext())
    renderSearchedExplorer(repository, '/?complexRentalTypes=NATIONAL_RENTAL&complexApplicationStatuses=APPLYING&complexMinDeposit=100000000&complexMaxDeposit=300000000&complexMinMonthlyRent=100000&complexMaxMonthlyRent=500000&complexMinExclusiveArea=33&complexMaxExclusiveArea=66&complexBuiltYearFrom=2015&complexBuiltYearTo=2026&complexRecruitmentTypes=NEW')
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledOnce())
    expect(within(screen.getByRole('toolbar', { name: '단지 검색 필터' })).getByRole('switch', { name: '모집중', checked: true })).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '전체 필터 열기' }))
    expect(screen.queryByRole('group', { name: '모집유형' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('checkbox', { name: 'LH' }))
    fireEvent.click(screen.getByRole('button', { name: '전체 필터 닫기' }))
    const filters = {
      rentalTypes: ['NATIONAL_RENTAL'], applicationStatuses: ['BEFORE_APPLICATION', 'APPLYING'],
      agencyCodes: ['LH'], recruitmentTypes: ['NEW'], builtYearFrom: 2015, builtYearTo: 2026,
      minDeposit: 100000000, maxDeposit: 300000000, minMonthlyRent: 100000, maxMonthlyRent: 500000,
      minExclusiveArea: 33, maxExclusiveArea: 66,
    }
    await waitFor(() => expect(repository.findMap).toHaveBeenLastCalledWith(
      expect.objectContaining({ bounds: INITIAL_BOUNDS, filters }), expect.any(AbortSignal),
    ))
    expect(repository.findComplexPage).toHaveBeenLastCalledWith(null, null, 20, expect.any(AbortSignal), { ...filters, regionCode: '11' })
    const query = currentSearch()
    expect(query).toMatchObject({ boundaryRegionCode: '11', complexAgencyCodes: 'LH', complexRecruitmentTypes: 'NEW' })
    repository.findComplexPage.mockResolvedValueOnce(complexPageFor(18, '다음 페이지 단지'))
    fireEvent.click(await screen.findByRole('button', { name: /^단지 더 보기/ }))
    expect(await screen.findByRole('article', { name: '다음 페이지 단지' })).toBeVisible()
    expect(repository.findComplexPage).toHaveBeenLastCalledWith(null, 'cursor-2', 20, expect.any(AbortSignal), { ...filters, regionCode: '11' })
    fireEvent.click(screen.getByRole('button', { name: '임대유형 필터 열기' }))
    fireEvent.click(screen.getByRole('checkbox', { name: '국민임대' }))
    expect(currentSearch().complexRentalTypes).toBeUndefined()
    expect(currentSearch().complexAgencyCodes).toBe('LH')
  })

  it('공유 URL의 시군구와 복수 조건을 개별 필터에서 열어도 보존한다', async () => {
    const repository = createRepository()
    renderExplorer(
      repository,
      '/?complexRegionCode=41135'
        + '&complexRentalTypes=NATIONAL_RENTAL'
        + '&complexRentalTypes=HAPPY_HOUSING'
        + '&complexAgencyCodes=LH'
        + '&complexAgencyCodes=GH',
    )
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    await screen.findByRole('heading', { name: '서울가람 행복주택' })

    fireEvent.click(screen.getByRole('button', { name: '지역 필터 열기' }))
    const detailFilter = screen.getByRole('region', {
      name: '지역',
    })
    expect(within(detailFilter).getByRole('radio', { name: '경기' })).toBeChecked()
    fireEvent.click(within(detailFilter).getByRole('button', { name: '시·군·구 선택' }))
    await waitFor(() => {
      expect(within(detailFilter).getByRole('radio', { name: '성남시 분당구' }))
        .toBeChecked()
    })
    fireEvent.click(screen.getByRole('button', { name: '전체 필터 열기' }))
    expect(screen.getByRole('checkbox', { name: 'LH' })).toBeChecked()
    expect(screen.getByRole('checkbox', { name: 'GH' })).toBeChecked()

    fireEvent.click(screen.getByRole('button', { name: '임대유형 필터 열기' }))
    const rentalFilter = screen.getByRole('region', {
      name: '임대유형',
    })
    expect(within(rentalFilter).getByRole('checkbox', {
      name: '국민임대',
    })).toBeChecked()
    expect(within(rentalFilter).getByRole('checkbox', {
      name: '행복주택',
    })).toBeChecked()

    const search = new URLSearchParams(
      screen.getByTestId('location-search').textContent ?? '',
    )
    expect(search.get('complexRegionCode')).toBe('41135')
    expect(new Set(search.getAll('complexRentalTypes'))).toEqual(new Set([
      'NATIONAL_RENTAL',
      'HAPPY_HOUSING',
    ]))
    expect(search.getAll('complexAgencyCodes')).toEqual(['LH', 'GH'])
  })

  it('지도 이동은 idle마다 기다리지 않고 바로 조회한다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await screen.findByRole('heading', { name: '서울가람 행복주택' })
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledOnce())
    vi.useFakeTimers()

    fireEvent.click(screen.getByRole('button', { name: '다음 영역 알림' }))
    await act(async () => vi.advanceTimersByTimeAsync(0))
    expect(repository.findMap).toHaveBeenCalledTimes(2)
    expect(repository.findMap).toHaveBeenLastCalledWith(expect.objectContaining({ bounds: NEXT_BOUNDS }), expect.any(AbortSignal))

    fireEvent.click(screen.getByRole('button', { name: '정밀 영역 알림' }))
    await act(async () => vi.advanceTimersByTimeAsync(0))
    expect(repository.findMap).toHaveBeenCalledTimes(3)
    expect(repository.findMap).toHaveBeenLastCalledWith(expect.objectContaining({ zoom: 14.256 }), expect.any(AbortSignal))
    expect(repository.findComplexPage).toHaveBeenCalledOnce()
  })

  it('이어진 idle은 앞 지도 요청을 취소하고 마지막 영역만 반영한다', async () => {
    vi.useFakeTimers()
    const repository = createRepository()
    const mapRepository = createMapRepository(individualMapResult())
    const first = createDeferred<HousingMapIndividualResult>()
    mapRepository.findMap.mockReturnValueOnce(first.promise)
    renderSearchedExplorer(repository, '/', undefined, undefined, mapRepository)

    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await act(async () => vi.advanceTimersByTimeAsync(0))
    expect(mapRepository.findMap).toHaveBeenCalledOnce()
    const firstSignal = mapRepository.findMap.mock.calls[0][1] as AbortSignal

    fireEvent.click(screen.getByRole('button', { name: '다음 영역 알림' }))
    expect(firstSignal.aborted).toBe(true)
    await act(async () => vi.advanceTimersByTimeAsync(0))
    expect(mapRepository.findMap).toHaveBeenLastCalledWith(expect.objectContaining({ bounds: NEXT_BOUNDS }), expect.any(AbortSignal))
  })

  it('서버 지도는 idle 직후 조회하고 느린 목록을 기다리지 않고 마커를 표시한다', async () => {
    vi.useFakeTimers()
    const repository = createRepository()
    const pendingList = createDeferred<ComplexPage>()
    repository.findComplexPage.mockReturnValue(pendingList.promise)
    const pendingMap = createDeferred<HousingMapIndividualResult>()
    const mapRepository = createMapRepository(individualMapResult())
    mapRepository.findMap.mockReturnValue(pendingMap.promise)
    renderSearchedExplorer(repository, '/', undefined, undefined, mapRepository)

    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    fireEvent.click(screen.getByRole('button', { name: '다음 영역 알림' }))
    expect(mapRepository.findMap).not.toHaveBeenCalled()
    await act(async () => vi.advanceTimersByTimeAsync(0))

    expect(mapRepository.findMap).toHaveBeenCalledExactlyOnceWith({
      bounds: NEXT_BOUNDS,
      zoom: 14,
    }, expect.any(AbortSignal))
    expect(repository.findComplexPage).toHaveBeenCalledOnce()
    await act(async () => pendingMap.resolve(individualMapResult()))

    expect(screen.getByRole('button', {
      name: '서울가람 행복주택 지도 마커 선택',
    })).toBeVisible()
    expect(repository.findComplexPage).toHaveBeenCalledOnce()
    expect(screen.queryByRole('article', { name: '서울가람 행복주택' }))
      .not.toBeInTheDocument()
  })

  it('지도 idle 대기 중 단지 필터를 바꿔도 이전 조건 요청이 덮어쓰지 않는다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    await screen.findByRole('heading', { name: '서울가람 행복주택' })

    fireEvent.click(screen.getByRole('button', { name: '다음 영역 알림' }))
    fireEvent.click(screen.getByRole('button', { name: '임대유형 필터 열기' }))
    fireEvent.click(screen.getByRole('checkbox', { name: '국민임대' }))

    await waitFor(() => {
      expect(repository.findMap).toHaveBeenCalledTimes(2)
      expect(repository.findComplexPage).toHaveBeenCalledTimes(2)
    })
    await act(async () => new Promise((resolve) => {
      window.setTimeout(resolve, 350)
    }))

    const filters = { rentalTypes: ['NATIONAL_RENTAL'] }
    expect(repository.findMap).toHaveBeenCalledTimes(2)
    expect(repository.findMap).toHaveBeenLastCalledWith(
      expect.objectContaining({ bounds: NEXT_BOUNDS, zoom: 14, filters }),
      expect.any(AbortSignal),
    )
    expect(repository.findComplexPage).toHaveBeenCalledTimes(2)
    expect(repository.findComplexPage).toHaveBeenLastCalledWith(
      null,
      null,
      20,
      expect.any(AbortSignal),
      { ...filters, regionCode: '11' },
    )
  })

  it('빠른 필터 변경은 마지막 변경 100ms 뒤 지도에 한 번만 조회한다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledOnce())
    await screen.findByRole('heading', { name: '서울가람 행복주택' })
    vi.useFakeTimers()
    fireEvent.click(screen.getByRole('button', { name: '가격 필터 열기' }))
    const slider = screen.getByRole('slider', { name: '보증금 최솟값' })
    fireEvent.change(slider, { target: { value: '10000000' } })
    await act(async () => vi.advanceTimersByTimeAsync(50))
    fireEvent.change(slider, { target: { value: '20000000' } })
    await act(async () => vi.advanceTimersByTimeAsync(99))
    expect(repository.findMap).toHaveBeenCalledOnce()
    expect(slider).toHaveValue('20000000')
    await act(async () => vi.advanceTimersByTimeAsync(1))
    expect(repository.findMap).toHaveBeenCalledTimes(2)
    expect(repository.findMap).toHaveBeenLastCalledWith(
      expect.objectContaining({ filters: { minDeposit: 20000000 } }), expect.any(AbortSignal),
    )
  })

  it('단지 범위 손잡이는 서로 교차하지 않도록 상대 값에 맞춘다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    await screen.findByRole('heading', { name: '서울가람 행복주택' })
    vi.useFakeTimers()
    fireEvent.click(screen.getByRole('button', { name: '가격 필터 열기' }))
    const minimum = screen.getByRole('slider', {
      name: '보증금 최솟값',
    })
    const maximum = screen.getByRole('slider', {
      name: '보증금 최댓값',
    })
    fireEvent.change(maximum, { target: { value: '100000000' } })
    fireEvent.change(minimum, { target: { value: '300000000' } })

    expect(minimum).toHaveValue('100000000')
    expect(screen.getByRole('status', {
      name: '보증금 선택 범위',
    })).toHaveTextContent('1억~1억')

    await act(async () => vi.advanceTimersByTimeAsync(99))
    expect(repository.findMap).toHaveBeenCalledOnce()
    expect(repository.findComplexPage).toHaveBeenCalledTimes(3)
    await act(async () => vi.advanceTimersByTimeAsync(1))
    expect(repository.findMap).toHaveBeenCalledTimes(2)
    expect(repository.findMap).toHaveBeenLastCalledWith(
      expect.objectContaining({
        bounds: INITIAL_BOUNDS,
        zoom: 14,
        filters: { maxDeposit: 100_000_000, minDeposit: 100_000_000 },
      }),
      expect.any(AbortSignal),
    )
    const search = new URLSearchParams(
      screen.getByTestId('location-search').textContent ?? '',
    )
    expect(search.get('complexMinDeposit')).toBe('100000000')
    expect(search.get('complexMaxDeposit')).toBe('100000000')
  })

  it('공고 필터는 단지 필터와 독립적으로 공고 목록에만 적용한다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    await screen.findByRole('heading', { name: '서울가람 행복주택' })
    openAnnouncements()
    await screen.findByRole('heading', {
      name: '성남 청년 행복주택 입주자 모집 공고',
    })
    const complexRequestCount = repository.findComplexPage.mock.calls.length
    const mapRequestCount = repository.findMap.mock.calls.length
    const scroll = screen.getByRole('region', { name: '공고 목록' })
      .querySelector<HTMLElement>('.housing-results__scroll')
    if (!scroll) throw new Error('공고 목록 스크롤 영역 없음')
    scroll.scrollTop = 120

    fireEvent.click(screen.getByRole('button', { name: '공고 필터 열기' }))
    const announcementFilter = screen.getByRole('region', {
      name: '공고 검색 필터',
    })
    fireEvent.change(within(announcementFilter).getByLabelText('시·도'), {
      target: { value: '41' },
    })
    fireEvent.click(screen.getByRole('checkbox', { name: '행복주택' }))
    fireEvent.click(screen.getByRole('checkbox', { name: '공고중' }))
    fireEvent.click(screen.getByRole('checkbox', { name: 'GH' }))
    fireEvent.click(screen.getByRole('checkbox', {
      name: '예비입주자 모집',
    }))
    fireEvent.click(screen.getByRole('button', { name: '공고 보기' }))

    await waitFor(() => {
      expect(repository.findAnnouncementPage).toHaveBeenCalledTimes(2)
    })
    expect(repository.findAnnouncementPage).toHaveBeenLastCalledWith(
      null,
      LARGEST_PAGE_SIZE,
      expect.any(AbortSignal),
      {
        agencyCodes: ['GH'],
        applicationStatuses: ['BEFORE_APPLICATION'],
        recruitmentTypes: ['WAITLIST'],
        regionCode: '41',
        rentalTypes: ['HAPPY_HOUSING'],
      },
    )
    expect(repository.findComplexPage).toHaveBeenCalledTimes(complexRequestCount)
    expect(repository.findMap).toHaveBeenCalledTimes(mapRequestCount)
    const search = new URLSearchParams(
      screen.getByTestId('location-search').textContent ?? '',
    )
    expect(search.get('announcementRegionCode')).toBe('41')
    expect(search.get('boundaryRegionCode')).toBe('11')
    expect(scroll.scrollTop).toBe(0)

    // 적용하면 필터가 닫혀 목록이 보인다.
    expect(screen.queryByRole('button', { name: '공고 보기' })).not.toBeInTheDocument()
    scroll.scrollTop = 80
    fireEvent.click(screen.getByRole('button', { name: '공고 필터 열기' }))
    fireEvent.click(screen.getByRole('button', { name: '공고 보기' }))
    expect(scroll.scrollTop).toBe(80)
    expect(repository.findAnnouncementPage).toHaveBeenCalledTimes(2)

    fireEvent.click(screen.getByRole('button', { name: /단지 목록 보기$/ }))
    fireEvent.click(screen.getByRole('button', { name: '지역 필터 열기' }))
    expect(within(screen.getByRole('region', {
      name: '지역',
    })).getByRole('radio', { name: '서울' })).toBeChecked()
    fireEvent.keyDown(document, { key: 'Escape' })
    openAnnouncements()
    fireEvent.click(screen.getByRole('button', { name: '공고 필터 열기' }))
    expect(within(announcementFilter).getByLabelText('시·도'))
      .toHaveValue('41')
  })

  it('지도 응답의 임대 조건을 정보형 마커 표시값으로 변환한다', async () => {
    const repository = createRepository()
    renderExplorer(repository)

    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))

    const marker = await screen.findByRole('button', {
      name: '서울가람 행복주택 지도 마커 선택',
    })
    expect(marker).toHaveAttribute('data-agency-label', 'LH')
    expect(marker).toHaveAttribute('data-rental-type-label', '행복')
    expect(marker).toHaveAttribute('data-deposit-label', '5천~')
    expect(marker).toHaveAttribute('data-monthly-rent-label', '20만~')
  })

  it('같은 지도 영역의 반복 idle은 지도와 지역 목록을 다시 조회하지 않는다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledOnce())
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    expect(repository.findMap).toHaveBeenCalledOnce()
    expect(repository.findComplexPage).toHaveBeenCalledOnce()
  })

  it('통합 검색을 시작하고 종료해도 두 목록의 컨테이너와 읽던 위치를 유지한다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository, '/', searchRepository([], []))
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    await screen.findByRole('article', { name: '서울가람 행복주택' })
    const complexScroll = screen.getByRole('region', { name: '단지 목록' })
      .querySelector<HTMLElement>('.housing-results__scroll')
    if (!complexScroll) throw new Error('단지 목록 스크롤 영역 없음')
    complexScroll.scrollTop = 240
    openAnnouncements()
    await screen.findByRole('heading', { name: '성남 청년 행복주택 입주자 모집 공고' })
    const announcementScroll = screen.getByRole('region', { name: '공고 목록' })
      .querySelector<HTMLElement>('.housing-results__scroll')
    if (!announcementScroll) throw new Error('공고 목록 스크롤 영역 없음')
    announcementScroll.scrollTop = 360

    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })
    expect(complexScroll.isConnected).toBe(true)
    expect(announcementScroll.isConnected).toBe(true)
    expect(screen.getByRole('button', { name: '공고 목록' })).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '검색 결과 닫기' }))

    expect(announcementScroll.scrollTop).toBe(360)
    fireEvent.click(screen.getByRole('button', { name: /단지 목록 보기$/ }))
    expect(complexScroll.scrollTop).toBe(240)
    expect(repository.findComplexPage).toHaveBeenCalledOnce()
    expect(repository.findAnnouncementPage).toHaveBeenCalledOnce()
  })

  it('공고의 최초 로딩과 빈 결과 사이에도 같은 본문 스크롤 영역을 유지한다', async () => {
    const pending = createDeferred<AnnouncementPage>()
    const repository = createRepository()
    repository.findAnnouncementPage.mockReturnValue(pending.promise)
    renderExplorer(repository)
    openAnnouncements()
    const panel = screen.getByRole('region', { name: '공고 목록' })
    const scroll = panel.querySelector('.housing-results__scroll')
    expect(scroll).not.toBeNull()
    await act(() => pending.resolve({
      ...announcementPage(),
      items: [],
      hasNext: false,
      nextCursor: null,
    }))
    expect(await screen.findByText('현재 확인되는 공고가 없어요.')).toBeVisible()
    expect(panel.querySelector('.housing-results__scroll')).toBe(scroll)
  })

  it('고른 조건 때문에 공고가 없으면 조건 탓이라고 알리고, 지역은 두고 조건만 지운다', async () => {
    const repository = createRepository()
    const empty = { ...announcementPage(), items: [], hasNext: false, nextCursor: null }
    repository.findAnnouncementPage.mockResolvedValue(empty)
    renderSearchedExplorer(repository, '/?announcementRentalTypes=HAPPY_HOUSING&announcementRegionCode=41')
    openAnnouncements()
    expect(await screen.findByText('조건에 맞는 공고가 없어요.')).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '조건 지우기' }))
    expect(await screen.findByText('현재 확인되는 공고가 없어요.')).toBeVisible()
    expect(screen.getByTestId('location-search')).toHaveTextContent('announcementRegionCode=41')
    expect(screen.getByTestId('location-search')).not.toHaveTextContent('announcementRentalTypes')
  })

  it('탭을 바꾸면 새 목록이 올 때까지 앞 목록을 날짜 제목까지 그대로 두었다가 한 번에 바꾼다', async () => {
    const closed = createDeferred<AnnouncementPage>()
    const repository = createRepository()
    repository.findAnnouncementPage.mockResolvedValueOnce(announcementBatch(1, 2, null, 2)).mockReturnValue(closed.promise)
    renderExplorer(repository)
    openAnnouncements()
    const list = screen.getByRole('tabpanel')
    await within(list).findByText('자동 조회 공고 1')
    const before = list.textContent
    const scroll = list.closest<HTMLElement>('.housing-results__scroll') ?? list.querySelector<HTMLElement>('.housing-results__scroll')!
    scroll.scrollTop = 700
    fireEvent.click(screen.getByRole('tab', { name: '접수 마감' }))
    expect(repository.findAnnouncementPage).toHaveBeenCalledTimes(2)
    expect(list.textContent).toBe(before)
    // 앞 목록이 맨 위로 튀지 않게, 새 목록이 보일 때 함께 올린다.
    expect(scroll.scrollTop).toBe(700)
    await act(() => closed.resolve(announcementBatch(11, 1, null, 1)))
    expect(scroll.scrollTop).toBe(0)
    expect(within(list).getByText('자동 조회 공고 11')).toBeVisible()
    expect(within(list).queryByText('자동 조회 공고 1')).not.toBeInTheDocument()
    // 떠난 탭으로 돌아오면 보던 자리에서 이어 본다.
    repository.findAnnouncementPage.mockResolvedValue(announcementBatch(1, 2, null, 2))
    scroll.scrollTop = 30
    fireEvent.click(screen.getByRole('tab', { name: '모집중' }))
    await within(list).findByText('자동 조회 공고 1')
    expect(scroll.scrollTop).toBe(700)
  })

  it('검색 중에는 왼쪽 패널 전체에 통합 검색 결과만 표시한다', async () => {
    const repository = createRepository()
    const complex = searchItem('COMPLEX', '17', '서울가람 행복주택', 37.5, 126.9)
    renderSearchedExplorer(repository, '/', searchRepository([complex], []))
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    await screen.findByRole('heading', { name: '서울가람 행복주택' })

    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })

    expect(await screen.findByRole('heading', { name: '단지' })).toBeVisible()
    expect(screen.queryByRole('region', { name: '단지 목록' })).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: '검색 결과 닫기' }))

    expect(screen.getByRole('region', { name: '단지 목록' })).toBeVisible()
  })

  it('검색한 단지를 선택하면 해당 좌표로 이동하고 중앙 마커를 선택 강조한다', async () => {
    const repository = createRepository()
    const complex = searchItem('COMPLEX', '99', '검색된 행복주택', 37.5, 126.9)
    const detail = createDeferred<ComplexDetail>()
    repository.findComplexDetail.mockReturnValue(detail.promise)
    renderExplorer(repository, '/', searchRepository([complex], []))

    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울가람' } })
    fireEvent.click(await screen.findByRole('button', { name: /검색된 행복주택/ }))
    // 상세 패널이 나오기 전에 옮기면 마커가 패널 뒤로 숨는다.
    expect(screen.queryByText('카메라 37.5,126.9')).not.toBeInTheDocument()
    await act(async () => detail.resolve({ ...complexDetail(), complexId: '99', name: '검색된 행복주택' }))

    expect(await screen.findByText('카메라 37.5,126.9')).toBeVisible()
    expect(await screen.findByRole('button', {
      name: '검색된 행복주택 지도 마커 선택',
    })).toHaveAttribute('data-selected', 'true')
    expect(await screen.findByRole('complementary', { name: '검색된 행복주택 단지 상세 정보' })).toBeVisible()
    expect(screen.getByRole('searchbox')).toHaveValue('서울가람')
    expect(screen.getByRole('button', { name: /^검색된 행복주택서울/ })).toHaveAttribute('aria-current', 'true')
  })

  it('검색한 공고를 선택하면 상세가 나온 뒤 모집 단지로 한 번만 이동한다', async () => {
    const repository = createRepository()
    const announcement = searchItem('ANNOUNCEMENT', '201', '서울 행복주택 공고', 37.5, 126.9)
    const located = locatedAnnouncementRepository()
    const detail = createDeferred<AnnouncementDetail>()
    const resolved = await located.findAnnouncementDetail('201', new AbortController().signal)
    repository.findAnnouncementDetail.mockReturnValue(detail.promise)
    renderExplorer(repository, '/', searchRepository([announcement], []))

    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울 행복' } })
    fireEvent.click(await screen.findByRole('button', { name: /서울 행복주택 공고/ }))
    // 고른 순간 옮기고 상세가 뜬 뒤 또 옮기면 지도가 두 번 날아간다.
    const requests = screen.getByTestId('map-camera-request').textContent
    await act(async () => {})
    expect(screen.queryByText('카메라 37.5,126.9')).not.toBeInTheDocument()
    expect(screen.getByTestId('map-camera-request')).toHaveTextContent(requests!)
    await act(async () => detail.resolve(resolved))

    expect(await screen.findByText('카메라 36,128')).toBeVisible()
    expect(screen.getByTestId('map-camera-request')).toHaveTextContent(String(Number(requests) + 1))
  })

  it('모바일은 검색에서 공고를 열어도 뒤 지도를 옮기지 않는다', async () => {
    vi.stubGlobal('matchMedia', () => ({ matches: true, addEventListener() {}, removeEventListener() {} }))
    try {
      renderExplorer(locatedAnnouncementRepository(), '/', searchRepository([searchItem('ANNOUNCEMENT', '201', '서울 행복주택 공고', 37.5, 126.9)], []))
      const requests = screen.getByTestId('map-camera-request').textContent
      fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울 행복' } })
      fireEvent.click(await screen.findByRole('button', { name: /서울 행복주택 공고/ }))
      expect(await screen.findByRole('button', { name: '공고 상세 닫기' })).toBeVisible()
      expect(screen.getByTestId('map-camera-request')).toHaveTextContent(requests!)
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it('검색에서 고른 공고를 닫으면 검색 결과로 돌아온다', async () => {
    const announcement = searchItem('ANNOUNCEMENT', '201', '서울 행복주택 공고', 37.5, 126.9)
    const search = searchRepository([announcement], [])
    renderExplorer(createRepository(), '/', search)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울 행복' } })
    fireEvent.click(await screen.findByRole('button', { name: /서울 행복주택 공고/ }))
    const requested = vi.mocked(search.search).mock.calls.length
    fireEvent.click(await screen.findByRole('button', { name: /상세 닫기/ }))

    expect(screen.getByRole('searchbox')).toHaveValue('서울 행복')
    expect(screen.getByRole('button', { name: /서울 행복주택 공고/ })).toBeVisible()
    expect(search.search).toHaveBeenCalledTimes(requested)
  })

  it('검색에서 처음 지역을 고르면 단지 목록이 준비될 때까지 검색 결과를 두었다가 한 번에 바꾼다', async () => {
    const page = createDeferred<ComplexPage>()
    const repository = createRepository()
    vi.mocked(repository.findComplexPage).mockReturnValue(page.promise)
    const region = searchItem('REGION', '41110', '경기도 수원시', 37.3, 127)
    renderExplorer(repository, '/', searchRepository([], [region]))
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '수원' } })
    fireEvent.click(await screen.findByRole('button', { name: /^경기 수원시/ }))
    expectCurrentSearch({ boundaryRegionCode: '41110' })
    expect(screen.getByRole('button', { name: /^경기 수원시/ })).toBeVisible()
    expect(screen.queryByRole('region', { name: '단지 목록' })).not.toBeInTheDocument()

    await act(async () => page.resolve(complexPage()))
    expect(screen.getByRole('region', { name: '단지 목록' })).toHaveTextContent('서울가람 행복주택')
    expect(screen.getByRole('searchbox')).toHaveValue('')
    expect(screen.queryByRole('button', { name: '검색 결과 닫기' })).not.toBeInTheDocument()
  })

  it('경계가 있는 좌표 없는 지역은 전체 경계로 이동하고 지역을 해제하면 지역 조건이 남지 않는다', async () => {
    const pending = createDeferred<RegionBoundary>()
    const boundaryRepository = { find: vi.fn().mockReturnValue(pending.promise) }
    const region = searchItem('REGION', '41111', '경기도 수원시 장안구', null, null)
    const repository = createRepository()
    renderExplorer(repository, '/?complexRegionCode=11', searchRepository([], [region]), undefined, undefined, boundaryRepository)
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '장안' } })
    fireEvent.click(await screen.findByRole('button', { name: /^경기 수원시 장안구/ }))
    expectCurrentSearch({ boundaryRegionCode: '41111' })
    expect(await screen.findByText(`카메라 ${(37.3 + 37.4) / 2},127`)).toBeVisible()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('12.6')
    expect(await screen.findByRole('heading', { name: /^경기 수원시 장안구 단지/ })).toBeVisible()
    expect(screen.queryByRole('link', { name: '저작권' })).not.toBeInTheDocument()
    const request = screen.getByTestId('map-camera-request').textContent
    fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    fireEvent.click(screen.getByRole('button', { name: '다음 영역 알림' }))
    await act(async () => pending.resolve({ regionCode: '41111', version: 'test', polygons: [] }))
    expect(screen.getByTestId('map-boundary')).toHaveTextContent('41111')
    expect(screen.getByRole('link', { name: '저작권' })).toHaveAttribute('href', '/map-data-credits.html')
    expect(screen.getByTestId('map-camera-request').textContent).toBe(request)
    expect(screen.getByText('카메라 37.475,126.9')).toBeVisible()
    expect(screen.queryByRole('button', { name: '검색 결과 닫기' })).not.toBeInTheDocument()
    expect(screen.getByRole('heading', { name: /^경기 수원시 장안구 단지/ })).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '지역 해제' }))
    expectCurrentSearch({})
    expect(screen.getByTestId('map-boundary')).toHaveTextContent('none')
    expect(screen.queryByRole('link', { name: '저작권' })).not.toBeInTheDocument()
    expect(screen.getByTestId('map-camera-request').textContent).toBe(request)
    expect(screen.getByText('카메라 37.475,126.9')).toBeVisible()
  })

  it('URL에서 경계를 복원하고 같은 지역 재선택, 다시 보기와 뒤로 앞으로마다 한 번만 이동한다', async () => {
    const region = searchItem('REGION', '41110', '경기도 수원시', null, null)
    renderExplorer(createRepository(), '/?boundaryRegionCode=41111', searchRepository([], [region]))
    await waitFor(() => expect(screen.getByTestId('map-boundary')).toHaveTextContent('41111'))
    expect(screen.getByTestId('map-camera-request')).toHaveTextContent('1')
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '수원' } })
    fireEvent.click(await within(await screen.findByRole('region', { name: '지역' })).findByRole('button', { name: /^경기 수원시/ }))
    expectCurrentSearch({ boundaryRegionCode: '41110' })
    await waitFor(() => expect(screen.getByTestId('map-camera-request')).toHaveTextContent('2'))
    await waitFor(() => expect(screen.getByRole('searchbox')).toHaveValue(''))
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '수원' } })
    fireEvent.click(await within(await screen.findByRole('region', { name: '지역' })).findByRole('button', { name: /^경기 수원시/ }))
    await waitFor(() => expect(screen.getByTestId('map-camera-request')).toHaveTextContent('3'))
    fireEvent.click(screen.getByRole('button', { name: '지도 맞추기' }))
    expect(screen.getByTestId('map-camera-request')).toHaveTextContent('4')
    fireEvent.click(screen.getByRole('button', { name: '브라우저 뒤로' }))
    await waitFor(() => expect(screen.getByTestId('map-boundary')).toHaveTextContent('41111'))
    expect(screen.getByTestId('map-camera-request')).toHaveTextContent('5')
    fireEvent.click(screen.getByRole('button', { name: '브라우저 앞으로' }))
    await waitFor(() => expect(screen.getByTestId('map-boundary')).toHaveTextContent('41110'))
    expect(screen.getByTestId('map-camera-request')).toHaveTextContent('6')
  })

  it('경계 실패는 명시적으로 알리고 재시도해도 카메라를 다시 이동하지 않는다', async () => {
    const boundaryRepository = { find: vi.fn().mockRejectedValueOnce(new Error('offline')).mockResolvedValueOnce({ regionCode: '41110', version: 'test', polygons: [] }) }
    renderExplorer(createRepository(), '/?boundaryRegionCode=41110', undefined, undefined, undefined, boundaryRepository)
    expect(await screen.findByText('지역 경계를 불러오지 못했어요.')).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '다음 영역 알림' }))
    const request = screen.getByTestId('map-camera-request').textContent
    fireEvent.click(within(screen.getByRole('alert')).getByRole('button', { name: '다시 시도' }))
    await waitFor(() => expect(screen.getByTestId('map-boundary')).toHaveTextContent('41110'))
    expect(screen.getByTestId('map-camera-request').textContent).toBe(request)
    expect(screen.getByText('카메라 37.475,126.9')).toBeVisible()
  })

  it('지역 경계는 가격과 임대유형 변경, 마커 상세 선택 이후에도 유지된다', async () => {
    renderExplorer(createRepository(), '/?boundaryRegionCode=41110')
    await waitFor(() => expect(screen.getByTestId('map-boundary')).toHaveTextContent('41110'))
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await screen.findByRole('heading', { name: '서울가람 행복주택' })
    const request = screen.getByTestId('map-camera-request').textContent
    fireEvent.click(screen.getByRole('button', { name: '가격 필터 열기' }))
    fireEvent.change(screen.getByRole('slider', { name: '보증금 최댓값' }), { target: { value: '200000000' } })
    expectCurrentSearch({ boundaryRegionCode: '41110', complexMaxDeposit: '200000000' })
    fireEvent.click(screen.getByRole('button', { name: '임대유형 필터 열기' }))
    fireEvent.click(screen.getByRole('checkbox', { name: '행복주택' }))
    expectCurrentSearch({
      boundaryRegionCode: '41110', complexMaxDeposit: '200000000', complexRentalTypes: 'HAPPY_HOUSING',
    })
    expect(screen.getByTestId('map-boundary')).toHaveTextContent('41110')
    expect(screen.getByTestId('map-camera-request').textContent).toBe(request)
    fireEvent.click(await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' }))
    await screen.findByRole('button', { name: '단지 상세 닫기' })
    expect(screen.getByTestId('map-boundary')).toHaveTextContent('41110')
    const query = new URLSearchParams(screen.getByTestId('location-search').textContent ?? '')
    expect(query.get('boundaryRegionCode')).toBe('41110')
    expect(query.get('complexMaxDeposit')).toBe('200000000')
    expect(query.get('complexRentalTypes')).toBe('HAPPY_HOUSING')
  })

  it('지도에 실제로 겹친 도구막대 크기를 중심 위치에 반영한다', async () => {
    const original = HTMLElement.prototype.getBoundingClientRect
    vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (this: HTMLElement) {
      if (this.classList.contains('map-surface')) {
        return { x: 400, y: 64, top: 64, left: 400, right: 1200, bottom: 664, width: 800, height: 600, toJSON() {} }
      }
      if (this.getAttribute('aria-label') === '단지 검색 필터') {
        return { x: 420, y: 80, top: 80, left: 420, right: 1180, bottom: 126, width: 760, height: 46, toJSON() {} }
      }
      return original.call(this)
    })
    renderExplorer(createRepository(), '/?boundaryRegionCode=41110')
    await waitFor(() => expect(screen.getByTestId('map-boundary')).toHaveTextContent('41110'))
    expect(JSON.parse(screen.getByTestId('map-camera-offset').textContent ?? '{}')).toEqual({ x: 0, y: 27 })
  })

  it('지역 이동은 펼쳐지는 목록의 최종 폭을 피해 중심을 맞춘다', async () => {
    const original = HTMLElement.prototype.getBoundingClientRect
    vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (this: HTMLElement) {
      if (this.classList.contains('map-surface')) return new DOMRect(60, 0, 1220, 720)
      if (this.classList.contains('housing-browse-panel')) return new DOMRect(60, 0, 460, 720)
      // At the start of the slide the list itself is still outside the map.
      if (this.classList.contains('housing-results')) return new DOMRect(-400, 130, 460, 590)
      return original.call(this)
    })
    renderExplorer(createRepository(), '/?boundaryRegionCode=41110')
    await waitFor(() => expect(screen.getByTestId('map-boundary')).toHaveTextContent('41110'))
    expect(JSON.parse(screen.getByTestId('map-camera-offset').textContent ?? '{}').x).toBe(226)

    fireEvent.click(screen.getByRole('button', { name: '목록 접기' }))
    fireEvent.click(screen.getByRole('button', { name: '지도 맞추기' }))
    expect(JSON.parse(screen.getByTestId('map-camera-offset').textContent ?? '{}').x).toBe(0)
  })

  it('모바일은 올라오는 중인 단지 목록 시트에도 가리지 않는 자리에 고른 지역을 맞춘다', async () => {
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === '(max-width: 767px)' || query === '(max-width: 1023px)' }))
    const original = HTMLElement.prototype.getBoundingClientRect
    vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (this: HTMLElement) {
      if (this.classList.contains('map-surface')) return new DOMRect(0, 0, 390, 780)
      if (this.classList.contains('housing-results')) {
        // 다 올라오면 358px부터 덮는 시트가 아직 300px 아래에 있다.
        this.style.transform = 'matrix(1, 0, 0, 1, 0, 300)'
        return new DOMRect(0, 658, 390, 422)
      }
      return original.call(this)
    })
    try {
      renderExplorer(createRepository(), '/?boundaryRegionCode=41110')
      await waitFor(() => expect(screen.getByTestId('map-boundary')).toHaveTextContent('41110'))
      expect(JSON.parse(screen.getByTestId('map-camera-offset').textContent ?? '{}')).toEqual({ x: 0, y: -207 })
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it('읍면동 URL을 복원하면 해당 동의 단지 목록과 지도 위치를 복원한다', async () => {
    const region = searchItem('REGION', '1111010100', '서울특별시 종로구 청운동', 37.586, 126.97)
    const repository = createRepository()
    renderExplorer(repository, '/?boundaryRegionCode=1111010100', searchRepository([], [region]))
    await waitFor(() => expect(repository.findComplexPage).toHaveBeenCalledWith(
      null, null, 20, expect.any(AbortSignal), { regionCode: '1111010100' },
    ))
    await waitFor(() => expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('14'))
    expect(await screen.findByRole('heading', { name: /^서울 종로구 청운동 단지/ })).toBeVisible()
    expect(Number(screen.getByTestId('map-camera-request').textContent)).toBeGreaterThan(0)
  })

  it('읍면동 URL 복원은 첫 검색 페이지 밖의 정확한 동까지 찾는다', async () => {
    const region = searchItem('REGION', '1156011700', '서울특별시 영등포구 당산동', 37.53, 126.9)
    const search = vi.fn().mockImplementation(async (_query, _preview, page) => ({
      announcements: [], complexes: [], failures: [], hasNext: page === 0,
      page, query: '서울특별시 영등포구 당산동', size: 5, totalCount: 7,
      regions: page === 0
        ? [searchItem('REGION', '1156011100', '서울특별시 영등포구 당산동1가', 37.52, 126.91)]
        : [region],
    }))
    renderExplorer(createRepository(), '/?boundaryRegionCode=1156011700', { search })
    expect(await screen.findByRole('heading', { name: /^서울 영등포구 당산동 단지/ })).toBeVisible()
    await waitFor(() => expect(search).toHaveBeenCalledWith(
      '서울특별시 영등포구 당산동', false, 1, expect.any(AbortSignal), 'REGION',
    ))
    expect(Number(screen.getByTestId('map-camera-request').textContent)).toBeGreaterThan(0)
  })

  it('모바일 전체 화면 목록은 지도 중심을 옆으로 밀지 않고 검색창 여백만 반영한다', async () => {
    const original = HTMLElement.prototype.getBoundingClientRect
    vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (this: HTMLElement) {
      if (this.classList.contains('map-surface') || this.classList.contains('housing-browse-panel')) {
        return new DOMRect(52, 0, 338, 844)
      }
      if (this.classList.contains('housing-search-overlay')) {
        return new DOMRect(62, 12, 318, this.closest('.is-searching') ? 832 : 48)
      }
      return original.call(this)
    })
    const region = searchItem('REGION', '41110', '경기도 수원시', 37.3, 127)
    renderExplorer(createRepository(), '/?boundaryRegionCode=41110', searchRepository([], [region]))
    await waitFor(() => expect(screen.getByTestId('map-boundary')).toHaveTextContent('41110'))
    expect(JSON.parse(screen.getByTestId('map-camera-offset').textContent ?? '{}'))
      .toEqual({ x: 0, y: 26 })
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '수원' } })
    fireEvent.click(await within(await screen.findByRole('region', { name: '지역' })).findByRole('button', { name: /^경기 수원시/ }))
    expect(JSON.parse(screen.getByTestId('map-camera-offset').textContent ?? '{}'))
      .toEqual({ x: 0, y: 26 })
  })

  it('미지원 시도 선택은 이전 경계를 지우고 실제 대표 좌표로 이동한다', async () => {
    const region = searchItem('REGION', '41', '경기도 전체', 37.2, 127.1)
    renderExplorer(createRepository(), '/?boundaryRegionCode=41110', searchRepository([], [region]))
    await waitFor(() => expect(screen.getByTestId('map-boundary')).toHaveTextContent('41110'))
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '경기' } })
    fireEvent.click(await screen.findByRole('button', { name: /^경기 전체/ }))
    expect(screen.getByTestId('map-boundary')).toHaveTextContent('none')
    expect(await screen.findByText('카메라 37.2,127.1')).toBeVisible()
  })

  it('지역 검색은 단지 확대 수준으로 이동하고 필터를 추가하지 않으며 지도 idle 뒤 조회한다', async () => {
    const repository = createRepository()
    const region = searchItem('REGION', '41110', '경기도 수원시', 37.27532584, 127.01641895)
    renderExplorer(repository, '/', searchRepository([], [region]))
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' })
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '수원' } })
    fireEvent.click(await within(await screen.findByRole('region', { name: '지역' })).findByRole('button', { name: /^경기 수원시/ }))

    expect(repository.findMap).toHaveBeenCalledOnce()
    expect(await screen.findByText('카메라 37.27532584,127.01641895')).toBeVisible()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('12.6')
    expectCurrentSearch({ boundaryRegionCode: '41110' })
    fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledTimes(2))
    expect(repository.findMap).toHaveBeenLastCalledWith(
      expect.objectContaining({ bounds: boundsAt(37.27532584, 127.01641895), zoom: 12.6 }),
      expect.any(AbortSignal),
    )
  })

  it('경계와 좌표가 없는 지역도 목록을 조회하고 카메라는 유지한다', async () => {
    const repository = createRepository()
    const region = searchItem('REGION', '99999', '미지원 지역', null, null)
    renderExplorer(repository, '/', searchRepository([], [region]))
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' })
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '장안' } })
    const unavailable = await screen.findByRole('button', { name: /미지원 지역/ })

    expect(unavailable).toBeEnabled()
    fireEvent.click(unavailable)
    expectCurrentSearch({ boundaryRegionCode: '99999' })
    expect(await screen.findByRole('article', { name: '서울가람 행복주택' })).toBeVisible()
    expect(repository.findComplexPage).toHaveBeenCalledWith(null, null, 20, expect.any(AbortSignal), { regionCode: '99999' })
    expect(screen.getByText('카메라 37.56,127')).toBeVisible()
    expect(repository.findMap).toHaveBeenCalledOnce()
  })

  it('검색 결과를 닫아도 열린 상세와 현재 지도 위치 및 기존 목록 탭을 유지한다', async () => {
    const repository = createRepository()
    renderExplorer(repository, '/', searchRepository([], []))
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    const marker = await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' })
    openAnnouncements()
    fireEvent.click(marker)
    const detail = await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })
    fireEvent.click(screen.getByRole('button', { name: '정밀 영역 알림' }))
    const cameraRequest = screen.getByTestId('map-camera-request').textContent
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '서울' } })
    fireEvent.click(screen.getByRole('button', { name: '검색 결과 닫기' }))

    expect(detail).toBeVisible()
    expectCurrentSearch({ complexId: '17' })
    expect(screen.getByRole('button', { name: '공고 목록' })).toHaveAttribute('aria-expanded', 'true')
    expect(screen.getByText('카메라 37.5666103,126.9783882')).toBeVisible()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('14.256')
    expect(screen.getByTestId('map-camera-request')).toHaveTextContent(cameraRequest ?? '')
  })

  it('지도 이동은 검색 목록의 내용, 조회 횟수, 스크롤을 바꾸지 않는다', async () => {
    const repository = createRepository()
    repository.findMap.mockResolvedValueOnce(individualMapResult()).mockResolvedValueOnce(individualMapResult([mapComplexFor(18, '지도 밖 단지')]))
    renderSearchedExplorer(repository)
    const card = await screen.findByRole('article', { name: '서울가람 행복주택' })
    const scroll = card.closest('.housing-results__scroll')!
    scroll.scrollTop = 95
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledOnce())
    fireEvent.click(screen.getByRole('button', { name: '다음 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledTimes(2))
    expect(repository.findMap).toHaveBeenLastCalledWith(expect.objectContaining({ bounds: NEXT_BOUNDS }), expect.any(AbortSignal))
    expect(repository.findComplexPage).toHaveBeenCalledOnce()
    expect(card).toBeVisible()
    expect(scroll.scrollTop).toBe(95)
  })

  it('저배율 집계 지도에서도 검색한 지역 목록을 표시한다', async () => {
    const repository = createRepository()
    repository.findMap.mockResolvedValue(aggregateMapResult())
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '전국 영역 알림' }))
    expect(await screen.findByRole('button', { name: '서울 3곳 지역 마커 선택' })).toBeVisible()
    expect(await screen.findByRole('article', { name: '서울가람 행복주택' })).toBeVisible()
    expect(repository.findComplexPage).toHaveBeenCalledExactlyOnceWith(null, null, 20, expect.any(AbortSignal), { regionCode: '11' })
  })

  it('더 보기 실패는 첫 페이지 대신 실패한 cursor를 다시 요청한다', async () => {
    const repository = createRepository()
    repository.findComplexPage
      .mockResolvedValueOnce(complexPageWithNext())
      .mockRejectedValueOnce(new Error('다음 페이지 실패'))
      .mockResolvedValueOnce(complexPageFor(18, '서울마루 국민임대'))
    renderSearchedExplorer(repository)

    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    await screen.findByRole('heading', { name: '서울가람 행복주택' })
    fireEvent.click(screen.getByRole('button', { name: /^단지 더 보기/ }))
    await screen.findByText('잠시 후 다시 시도해 주세요.')
    fireEvent.click(screen.getByRole('button', { name: '다시 시도' }))

    expect(await screen.findByRole('heading', {
      name: '서울마루 국민임대',
    })).toBeVisible()
    expect(repository.findComplexPage).toHaveBeenNthCalledWith(
      2,
      null,
      'cursor-2',
      20,
      expect.any(AbortSignal),
      { regionCode: '11' },
    )
    expect(repository.findComplexPage).toHaveBeenNthCalledWith(
      3,
      null,
      'cursor-2',
      20,
      expect.any(AbortSignal),
      { regionCode: '11' },
    )
  })

  it.each([
    ['바로 선택할 때', false],
    ['카드의 상세 응답을 기다리다 선택할 때', true],
  ])('지도 마커를 %s 상세만 열고 카메라와 지도 및 목록 조회를 유지한다', async (_label, pendingCardSelection) => {
    const repository = createRepository()
    const detailResponse = createDeferred<ComplexDetail>()
    repository.findComplexDetail.mockReturnValue(detailResponse.promise)
    const mapRepository = createMapRepository(individualMapResult())
    renderSearchedExplorer(repository, '/', undefined, undefined, mapRepository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(mapRepository.findMap).toHaveBeenCalled())
    const card = await screen.findByRole('article', { name: '서울가람 행복주택' })
    const cameraRequest = screen.getByTestId('map-camera-request').textContent
    if (pendingCardSelection) {
      fireEvent.click(within(card).getByRole('button', { name: '서울가람 행복주택 단지 상세 보기' }))
      await screen.findByText('단지 상세를 불러오고 있어요.')
    }

    fireEvent.click(screen.getByRole('button', { name: '서울가람 행복주택 지도 마커 선택' }))
    await act(async () => detailResponse.resolve(complexDetail()))

    // 로딩 문구가 보였다면 최소 표시 시간을 채운 뒤 상세로 바뀐다.
    expect(await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })).toBeVisible()
    expect(screen.getByText('카메라 37.56,127')).toBeVisible()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('14')
    expect(screen.getByTestId('map-camera-request')).toHaveTextContent(cameraRequest ?? '')
    expect(card).toHaveAttribute('aria-current', 'true')
    expect(mapRepository.findMap).toHaveBeenCalledOnce()
    expect(repository.findComplexPage).toHaveBeenCalledOnce()
  })

  it('지도 마커 선택과 목록 카드 선택 상태를 같은 ID로 동기화한다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())

    await screen.findByRole('heading', { name: '서울가람 행복주택' })
    const card = screen.getByRole('article', { name: '서울가람 행복주택' })
    fireEvent.click(
      screen.getByRole('button', { name: '서울가람 행복주택 지도 마커 선택' }),
    )

    expect(
      card,
    ).toHaveAttribute('aria-current', 'true')
    expect(repository.findComplexDetail).toHaveBeenCalledWith(
      '17',
      expect.any(AbortSignal),
    )
  })

  it('목록의 기관과 임대유형을 상세 요청 없이 카드에 표시한다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())

    const card = await screen.findByRole('article', { name: '서울가람 행복주택' })
    expect(within(card).getByRole('img', { name: 'LH' })).toBeVisible()
    expect(card).toHaveTextContent('행복주택')
    expect(repository.findComplexDetail).not.toHaveBeenCalled()
  })

  it('검색 지역 페이지를 더 읽는 동안 지금까지 불러온 단지 수를 보인다', async () => {
    const repository = createRepository()
    const items = Array.from({ length: 45 }, (_, index) => complexPageFor(index + 1, `단지 ${index + 1}`).items[0])
    repository.findMap.mockResolvedValue(individualMapResult(items.map((item) => ({ ...mapComplex(), complexId: item.complexId }))))
    repository.findComplexPage
      .mockResolvedValueOnce({ ...complexPageWithNext(), items: items.slice(0, 20) })
      .mockResolvedValueOnce({ ...complexPageWithNext(), items: items.slice(20, 40), nextCursor: 'cursor-3' })
      .mockResolvedValueOnce({ ...complexPage(), items: items.slice(40) })
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())

    const more = await screen.findByRole('button', { name: /^단지 더 보기/ })
    expect(more).toHaveTextContent('20곳')
    fireEvent.click(more)
    await waitFor(() => {
      expect(more).toBeVisible()
      expect(more).toHaveTextContent('40곳')
    })
    fireEvent.click(more)
    await screen.findByRole('article', { name: '단지 45' })
    expect(screen.queryByRole('button', { name: /^단지 더 보기/ })).not.toBeInTheDocument()
  })

  it('지도 마커 수와 관계없이 검색 지역 목록 건수를 표시한다', async () => {
    const repository = createRepository()
    repository.findMap.mockResolvedValue(individualMapResult(Array.from({ length: 25 }, (_, index) => mapComplexFor(index + 1, `지도 단지 ${index + 1}`))))
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    expect(await screen.findByRole('heading', { name: /단지 1곳$/ })).toBeVisible()
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledOnce())
    expect(screen.getByRole('heading', { name: /단지 1곳$/ })).toBeVisible()
  })

  it('단지 초기 조회와 전체 결과 수를 count와 지도 busy에 반영한다', async () => {
    const repository = createRepository()
    const mapDeferred = createDeferred<HousingMapIndividualResult>()
    const pageDeferred = createDeferred<ComplexPage>()
    repository.findMap.mockReturnValueOnce(mapDeferred.promise)
    repository.findComplexPage.mockReturnValueOnce(pageDeferred.promise)
    renderSearchedExplorer(repository)

    // 아직 모르는 수를 0곳으로 알리지 않는다.
    expect(screen.getByRole('heading', { name: /단지$/ })).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())

    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    expect(
      screen.getByRole('region', { name: '공공임대주택 지도' }),
    ).toHaveAttribute('aria-busy', 'true')

    await act(async () => {
      mapDeferred.resolve(individualMapResult())
      pageDeferred.resolve(complexPageWithNext())
    })

    expect(await screen.findByRole('article', { name: '서울가람 행복주택' })).toBeVisible()
    expect(
      screen.getByRole('region', { name: '공공임대주택 지도' }),
    ).toHaveAttribute('aria-busy', 'false')
    expect(within(screen.getByRole('complementary', {
      name: '공공임대주택 검색 결과',
    })).getAllByRole('status')).toHaveLength(1)
  })

  it.each([
    ['complexMaxExclusiveArea=60', null],
    ['complexMaxDeposit=50000000', '고른 가격에 맞는 집의 금액이에요. 금액을 모르는 단지는 뺐어요.'],
    ['complexMinDeposit=30000000', '고른 가격에 맞는 집의 금액이에요. 금액을 모르는 단지는 뺐어요.'],
    ['complexRentalTypes=HAPPY_HOUSING', null],
  ])('%s로 좁힌 단지 목록에는 금액을 읽는 법을 알린다', async (query, note) => {
    renderSearchedExplorer(createRepository(), `/?${query}`)
    await screen.findByRole('article', { name: '서울가람 행복주택' })
    const list = screen.getByRole('region', { name: '단지 목록' })
    if (note) expect(within(list).getByText(note)).toBeVisible()
    else expect(within(list).queryByText(/금액이에요|금액을/)).not.toBeInTheDocument()
  })

  it('가격으로 좁혀 0곳이면 금액을 몰라 빠진 단지가 있을 수 있다고 알린다', async () => {
    const repository = createRepository()
    repository.findComplexPage.mockResolvedValue(complexBatch(1, 0, null, 0))
    renderSearchedExplorer(repository, '/?complexMaxDeposit=50000000')
    expect(await screen.findByText('금액을 모르는 단지는 뺐어요.')).toBeVisible()
  })

  it('카드와 marker hover 및 focus를 연결하되 marker 선택은 목록을 스크롤하지 않는다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())

    const card = await screen.findByRole('article', {
      name: '서울가람 행복주택',
    })
    const marker = screen.getByRole('button', {
      name: '서울가람 행복주택 지도 마커 선택',
    })
    const cardAction = within(card).getByRole('button', {
      name: '서울가람 행복주택 단지 상세 보기',
    })
    const scroll = card.closest<HTMLElement>('.housing-results__scroll')
    if (!scroll) throw new Error('단지 목록 스크롤 영역 없음')
    const pageScrollTop = document.documentElement.scrollTop
    Object.defineProperty(scroll, 'clientHeight', { configurable: true, value: 300 })
    vi.spyOn(scroll, 'getBoundingClientRect').mockReturnValue(new DOMRect(0, 200, 440, 300))
    vi.spyOn(card, 'getBoundingClientRect').mockReturnValue(new DOMRect(0, 600, 400, 180))
    let listScrollTop = 0
    const updateScroll = vi.fn((value: number) => {
      listScrollTop = value
    })
    Object.defineProperty(scroll, 'scrollTop', {
      configurable: true,
      get: () => listScrollTop,
      set: updateScroll,
    })
    const scrollIntoView = vi.fn()
    card.scrollIntoView = scrollIntoView

    fireEvent.mouseEnter(marker)
    expect(card).toHaveAttribute('data-hovered', 'true')
    expect(marker).toHaveAttribute('data-highlighted', 'true')
    fireEvent.mouseLeave(marker)
    expect(card).not.toHaveAttribute('data-hovered')
    expect(marker).not.toHaveAttribute('data-highlighted')

    fireEvent.mouseEnter(card)
    expect(marker).toHaveAttribute('data-highlighted', 'true')
    fireEvent.focus(cardAction)
    fireEvent.mouseLeave(card)
    expect(marker).toHaveAttribute('data-highlighted', 'true')

    fireEvent.mouseEnter(marker)
    expect(card).toHaveAttribute('data-hovered', 'true')
    expect(updateScroll).not.toHaveBeenCalled()
    fireEvent.mouseLeave(marker)
    expect(card).toHaveAttribute('data-hovered', 'true')
    expect(marker).toHaveAttribute('data-highlighted', 'true')
    fireEvent.blur(cardAction)
    expect(card).not.toHaveAttribute('data-hovered')
    expect(marker).not.toHaveAttribute('data-highlighted')
    fireEvent.focus(marker)
    expect(card).toHaveAttribute('data-hovered', 'true')
    fireEvent.blur(marker)
    expect(card).not.toHaveAttribute('data-hovered')

    openAnnouncements()
    expect(screen.getByRole('button', { name: '공고 목록' }))
      .toHaveAttribute('aria-expanded', 'true')
    fireEvent.click(marker)

    expect(scroll.scrollTop).toBe(0)
    expect(updateScroll).not.toHaveBeenCalled()
    expect(screen.getByRole('button', { name: '공고 목록' })).toHaveAttribute('aria-expanded', 'true')
    expect(card).toHaveAttribute('aria-current', 'true')
    expect(scrollIntoView).not.toHaveBeenCalled()
    expect(document.documentElement.scrollTop).toBe(pageScrollTop)
    expect(await screen.findByRole('complementary', {
      name: '서울가람 행복주택 단지 상세 정보',
    })).toBeVisible()
  })

  it.each([
    ['이미 보이는 카드', 250, 180],
    ['위쪽에 가려진 카드', 150, 180],
    ['목록보다 큰 카드', 600, 400],
  ])('marker 선택 시 %s도 기존 목록 스크롤을 유지한다', async (
    _label, top, height,
  ) => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    const card = await screen.findByRole('article', { name: '서울가람 행복주택' })
    const scroll = card.closest<HTMLElement>('.housing-results__scroll')
    if (!scroll) throw new Error('단지 목록 스크롤 영역 없음')
    scroll.scrollTop = 300
    Object.defineProperty(scroll, 'clientHeight', { configurable: true, value: 300 })
    vi.spyOn(scroll, 'getBoundingClientRect').mockReturnValue(new DOMRect(0, 200, 440, 300))
    vi.spyOn(card, 'getBoundingClientRect').mockReturnValue(new DOMRect(0, top, 400, height))
    const scrollIntoView = vi.fn()
    card.scrollIntoView = scrollIntoView

    fireEvent.click(screen.getByRole('button', { name: '서울가람 행복주택 지도 마커 선택' }))
    await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })

    expect(scroll.scrollTop).toBe(300)
    expect(card).toHaveAttribute('aria-current', 'true')
    expect(scrollIntoView).not.toHaveBeenCalled()
  })

  it('상세가 열린 선택 단지는 영역 밖에 유지하고 닫힌 뒤 새 결과에서 정리한다', async () => {
    const repository = createRepository()
    repository.findMap
      .mockResolvedValueOnce(individualMapResult())
      .mockResolvedValueOnce(individualMapResult([mapComplexFor(18, '서울마루 국민임대')]))
      .mockResolvedValueOnce(individualMapResult())
    repository.findComplexPage
      .mockResolvedValueOnce(complexPage())
      .mockResolvedValueOnce(complexPageFor(18, '서울마루 국민임대'))
      .mockResolvedValueOnce(complexPage())
    renderExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))

    const initialMarker = await screen.findByRole('button', {
      name: '서울가람 행복주택 지도 마커 선택',
    })
    fireEvent.click(initialMarker)
    const openedDetail = await screen.findByRole('complementary', {
      name: '서울가람 행복주택 단지 상세 정보',
    })

    fireEvent.click(screen.getByRole('button', { name: '다음 영역 알림' }))

    await screen.findByRole('button', { name: '서울마루 국민임대 지도 마커 선택' })
    expect(screen.getByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })).toBe(openedDetail)
    expect(openedDetail).toBeVisible()
    expect(repository.findComplexDetail).toHaveBeenCalledOnce()
    expect(repository.findComplexPage).not.toHaveBeenCalled()
    expect(screen.getByRole('button', {
      name: '서울가람 행복주택 지도 마커 선택',
    })).toHaveAttribute('data-selected', 'true')

    fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))
    await waitFor(() => expect(screen.queryByRole('complementary', {
      name: '서울가람 행복주택 단지 상세 정보',
    })).not.toBeInTheDocument())
    expect(screen.queryByRole('button', { name: '서울가람 행복주택 지도 마커 선택' }))
      .not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '서울마루 국민임대 지도 마커 선택' })).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))

    const returnedMarker = await screen.findByRole('button', {
      name: '서울가람 행복주택 지도 마커 선택',
    })
    expect(returnedMarker).not.toHaveAttribute('data-selected')
  })

  it('상세 닫기는 일반 마커를 유지하되 선택과 임시 마커를 즉시 해제한다', async () => {
    const repository = createRepository()
    repository.findComplexDetail.mockResolvedValue({ ...complexDetail(), complexId: '18', name: '다른 단지' })
    renderExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    const normalMarker = await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' })
    fireEvent.click(screen.getByRole('button', { name: '단지 18 직접 열기' }))
    const temporaryMarker = await screen.findByRole('button', { name: '다른 단지 지도 마커 선택' })
    expect(temporaryMarker).toHaveAttribute('data-selected', 'true')

    fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))

    await waitFor(() => expect(temporaryMarker).not.toBeInTheDocument())
    expect(normalMarker).toBeVisible()
    expect(normalMarker).not.toHaveAttribute('data-selected')
  })

  it('최근 본 단지는 지도 결과와 별도로 남고 접기와 재방문 및 상세 재조회를 지원한다', async () => {
    const repository = createRepository()
    const view = renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    fireEvent.click(await screen.findByRole('button', { name: '서울가람 행복주택 단지 상세 보기' }))
    await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })
    fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))
    const toggle = screen.getByRole('button', { name: '최근 본 단지' })
    expect(screen.getByRole('navigation', { name: '주요 메뉴' })).toContainElement(toggle)
    expect(toggle).toHaveAttribute('aria-expanded', 'false')
    const resultsScroll = document.querySelector('.housing-results__scroll')
    if (!resultsScroll) throw new Error('단지 목록 스크롤 영역 없음')
    resultsScroll.scrollTop = 300
    fireEvent.click(toggle)
    expect(resultsScroll.scrollTop).toBe(300)
    const recent = screen.getByRole('region', { name: '최근 본 단지' })
    expect(within(recent).getByText(/행복주택$/, { selector: 'p, span' })).toBeVisible()
    expect(toggle).toHaveAttribute('aria-expanded', 'true')
    expect(within(recent).getAllByRole('listitem')).toHaveLength(1)
    fireEvent.click(toggle)
    expect(toggle).toHaveAttribute('aria-expanded', 'false')
    expect(within(recent).queryByRole('button', { name: /서울가람 행복주택/ })).not.toBeInTheDocument()
    view.unmount()

    renderSearchedExplorer(repository)
    const restoredToggle = screen.getByRole('button', { name: '최근 본 단지' })
    expect(restoredToggle).toHaveAttribute('aria-expanded', 'false')
    fireEvent.click(restoredToggle)
    const restoredRecent = screen.getByRole('region', { name: '최근 본 단지' })
    expect(within(restoredRecent).getByText(/행복주택$/, { selector: 'p, span' })).toBeVisible()
    fireEvent.click(within(restoredRecent).getByRole('button', { name: /서울가람 행복주택/ }))
    await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })
    expect(repository.findComplexDetail).toHaveBeenCalledTimes(2)
  })

  it.each([767, 1023])('%spx 이하 화면에서 최근 본 단지의 상세를 열고 닫으면 목록과 포커스를 복원한다', async (breakpoint) => {
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === `(max-width: ${breakpoint}px)` || query === '(max-width: 1023px)' }))
    try {
      renderExplorer(createRepository(), breakpoint === 767 ? '/?complexId=17&boundaryRegionCode=11' : '/?complexId=17')
      await screen.findByRole('region', { name: /상세 내용$/ })
      fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))
      const toggle = screen.getByRole('button', { name: '최근 본 단지' })
      if (toggle.getAttribute('aria-expanded') !== 'true') fireEvent.click(toggle)
      const listName = '최근 본 단지'
      const recent = screen.getByRole('region', { name: listName })
      const opener = await within(recent).findByRole('button', { name: /서울가람 행복주택/ })
      opener.focus()
      fireEvent.click(opener)
      if (breakpoint === 767) fireEvent.click(await screen.findByRole('button', { name: '단지 자세히 보기' }))
      await screen.findByRole('region', { name: /상세 내용$/ })
      expect(toggle).toHaveAttribute('aria-expanded', 'false')
      fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))
      expect(screen.getByRole('region', { name: listName })).toBe(recent)
      expect(toggle).toHaveAttribute('aria-expanded', 'true')
      await waitFor(() => expect(opener).toHaveFocus())
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it('모바일 최근 본 단지는 지도와 요약을 먼저 보여주고 상세 뒤로가기로 같은 선택을 유지한다', async () => {
    vi.stubGlobal('matchMedia', () => ({ matches: true }))
    vi.stubGlobal('innerWidth', 390)
    const original = HTMLElement.prototype.getBoundingClientRect
    let mapHeight = 780
    let summaryTop = 500
    let landscape = false
    vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (this: HTMLElement) {
      if (landscape) {
        if (this.classList.contains('map-surface')) return new DOMRect(0, 0, 667, 318)
        if (this.hasAttribute('data-complex-summary')) return new DOMRect(12, 81, 480, 226)
        if (this.getAttribute('role') === 'toolbar') return new DOMRect(10, 60, 647, 47)
      }
      if (this.classList.contains('map-surface')) return new DOMRect(0, 0, 390, mapHeight)
      if (this.hasAttribute('data-complex-summary')) return new DOMRect(0, summaryTop, 390, 280)
      if (this.classList.contains('housing-search-overlay')) return new DOMRect(10, 12, 370, 58)
      if (this.getAttribute('role') === 'toolbar') return new DOMRect(10, 80, 370, 40)
      return original.call(this)
    })
    localStorage.setItem('toadzip.recent-complexes.v1', JSON.stringify([
      { complexId: '17', name: '서울가람 행복주택', address: '서울특별시 중구 세종대로 110', agencyCode: 'LH', rentalType: 'HAPPY_HOUSING' },
    ]))
    try {
      const repository = createRepository()
      renderExplorer(repository)
      fireEvent.click(screen.getByRole('button', { name: '최근 본 단지' }))
      const opener = within(screen.getByRole('region', { name: '최근 본 단지' })).getByRole('button', { name: /서울가람 행복주택/ })
      opener.focus()
      fireEvent.click(opener)
      const summary = await screen.findByRole('region', { name: '단지 요약' })
      expect(summary).toHaveTextContent('서울가람 행복주택')
      expect(within(summary).getByRole('img', { name: 'LH' })).toBeVisible()
      const marker = await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' })
      expect(marker).toHaveAttribute('data-selected', 'true')
      expect(screen.getByText('카메라 37.5,126.9')).toBeVisible()
      expect(JSON.parse(screen.getByTestId('map-camera-offset').textContent ?? '{}')).toEqual({ x: 0, y: -52.5 })
      expect(screen.queryByRole('region', { name: '단지 상세 페이지' })).not.toBeInTheDocument()
      fireEvent.click(await within(summary).findByRole('button', { name: '단지 자세히 보기' }))
      expect(await screen.findByRole('region', { name: '단지 상세 페이지' })).toBeVisible()
      expect(screen.queryByRole('region', { name: '공공임대주택 지도' })).not.toBeInTheDocument()
      fireEvent.click(screen.getByRole('button', { name: '단지 요약으로 돌아가기' }))
      expect(screen.getByRole('region', { name: '단지 요약' })).toBeVisible()
      expect(marker).toHaveAttribute('data-selected', 'true')
      expect(repository.findComplexDetail).toHaveBeenCalledTimes(1)
      mapHeight = 500
      summaryTop = 300
      fireEvent(window, new Event('resize'))
      await waitFor(() => expect(JSON.parse(screen.getByTestId('map-camera-offset').textContent ?? '{}')).toEqual({ x: 0, y: -12.5 }))
      // 가로로 눕혀 요약 위에 자리가 없으면 요약(오른쪽 끝 492) 옆에 남은 지도 가운데로 옮긴다.
      landscape = true
      fireEvent(window, new Event('resize'))
      await waitFor(() => expect(JSON.parse(screen.getByTestId('map-camera-offset').textContent ?? '{}')).toEqual({ x: 242, y: 77 }))
      fireEvent.click(screen.getByRole('button', { name: '단지 요약 닫기' }))
      expect(screen.getByRole('region', { name: '최근 본 단지' })).toBeVisible()
      await waitFor(() => expect(opener).toHaveFocus())
    } finally { vi.unstubAllGlobals() }
  })

  it('포인터로 상세를 닫아도 복귀 포커스를 유지하며 키보드를 쓰면 포커스 표시를 복원한다', async () => {
    renderExplorer(createRepository())
    openAnnouncements()
    const opener = await screen.findByRole('button', { name: '성남 청년 행복주택 입주자 모집 공고 상세 보기' })
    const explorer = opener.closest('.housing-explorer')!
    fireEvent.keyDown(opener, { key: 'Enter' })
    opener.focus()
    fireEvent.click(opener)
    await screen.findByRole('region', { name: '성남 청년 행복주택 입주자 모집 공고 상세 내용' })
    const close = screen.getByRole('button', { name: '공고 상세 닫기' })
    fireEvent.pointerDown(close)
    fireEvent.click(close)
    await waitFor(() => expect(opener).toHaveFocus())
    expect(explorer).toHaveAttribute('data-focus-input', 'pointer')
    fireEvent.keyDown(opener, { key: 'Tab' })
    expect(explorer).toHaveAttribute('data-focus-input', 'keyboard')
  })

  it('모바일 요약을 펼친 후 브라우저 뒤로·앞으로가 요약과 상세를 복원한다', async () => {
    vi.stubGlobal('matchMedia', () => ({ matches: true }))
    localStorage.setItem('toadzip.recent-complexes.v1', JSON.stringify([{ complexId: '17', name: '서울가람 행복주택', address: null }]))
    try {
      const repository = createRepository()
      renderExplorer(repository)
      fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
      await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
      fireEvent.click(screen.getByRole('button', { name: '최근 본 단지' }))
      fireEvent.click(within(screen.getByRole('region', { name: '최근 본 단지' })).getByRole('button', { name: /서울가람/ }))
      fireEvent.click(await screen.findByRole('button', { name: '단지 자세히 보기' }))
      await screen.findByRole('region', { name: /상세 내용$/ })
      fireEvent.click(screen.getByRole('button', { name: '브라우저 뒤로' }))
      expect(screen.getByRole('region', { name: '단지 요약' })).toBeVisible()
      expect(currentSearch()).toMatchObject({ complexId: '17' })
      fireEvent.click(screen.getByRole('button', { name: '브라우저 앞으로' }))
      expect(screen.getByRole('region', { name: '단지 상세 페이지' })).toBeVisible()
      fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))
      expect(screen.getByRole('region', { name: '최근 본 단지' })).toBeVisible()
      fireEvent.click(screen.getByRole('button', { name: '브라우저 뒤로' }))
      expect(await screen.findByRole('region', { name: '단지 요약' })).toBeVisible()
      expect(screen.queryByRole('region', { name: '최근 본 단지' })).not.toBeInTheDocument()
      fireEvent.click(await screen.findByRole('button', { name: '단지 자세히 보기' }))
      await screen.findByRole('region', { name: '단지 상세 페이지' })
      act(() => {
        fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))
        fireEvent.click(screen.getByRole('button', { name: '브라우저 뒤로' }))
      })
      expect(await screen.findByRole('region', { name: '단지 요약' })).toBeVisible()
      expect(screen.getByRole('button', { name: '서울가람 행복주택 지도 마커 선택' })).toHaveAttribute('data-selected', 'true')
    } finally { vi.unstubAllGlobals() }
  })

  it('모바일 요약 카드를 닫을 때 연 적 없는 상세가 잠깐이라도 나타나지 않는다', async () => {
    vi.stubGlobal('matchMedia', () => ({ matches: true }))
    localStorage.setItem('toadzip.recent-complexes.v1', JSON.stringify([{ complexId: '17', name: '서울가람 행복주택', address: null }]))
    const appeared: string[] = []
    const observer = new MutationObserver((records) => {
      for (const node of records.flatMap(({ addedNodes }) => [...addedNodes])) {
        if (node instanceof Element && (node.matches('.housing-detail-layer') || node.querySelector('.housing-detail-layer'))) appeared.push(node.className)
      }
    })
    try {
      renderExplorer(createRepository())
      fireEvent.click(screen.getByRole('button', { name: '최근 본 단지' }))
      fireEvent.click(within(screen.getByRole('region', { name: '최근 본 단지' })).getByRole('button', { name: /서울가람/ }))
      const summary = await screen.findByRole('region', { name: '단지 요약' })
      observer.observe(document.body, { childList: true, subtree: true })
      fireEvent.click(within(summary).getByRole('button', { name: '단지 요약 닫기' }))
      await waitFor(() => expect(screen.queryByRole('region', { name: '단지 요약' })).not.toBeInTheDocument())
      await act(async () => { await Promise.resolve() })
      expect(appeared).toEqual([])
    } finally { observer.disconnect(); vi.unstubAllGlobals() }
  })

  it('모바일에서 지역 목록의 단지를 열면 목록을 그대로 두고 상세가 그 위로 올라온다', async () => {
    vi.stubGlobal('matchMedia', () => ({ matches: true }))
    try {
      renderSearchedExplorer(createRepository(), '/?boundaryRegionCode=11140')
      const list = document.querySelector<HTMLElement>('#housing-list-page')!
      expect(list).toHaveAttribute('aria-hidden', 'false')
      fireEvent.click(await within(list).findByRole('button', { name: /단지 상세 보기$/ }))
      await screen.findByRole('region', { name: '단지 상세 페이지' })
      expect(document.querySelector('.housing-explorer')).toHaveClass('has-results-page')
      fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))
      expect(list).toHaveAttribute('aria-hidden', 'false')
    } finally { vi.unstubAllGlobals() }
  })

  it('모바일 지역 목록에서 단지를 거쳐 공고를 보는 동안에도 목록을 그대로 둔다', async () => {
    vi.stubGlobal('matchMedia', () => ({ matches: true }))
    try {
      renderSearchedExplorer(createRepository(), '/?boundaryRegionCode=11140')
      const list = document.querySelector<HTMLElement>('#housing-list-page')!
      fireEvent.click(await within(list).findByRole('button', { name: /단지 상세 보기$/ }))
      fireEvent.click(await screen.findByRole('button', { name: /, 성남 청년 행복주택 입주자 모집 공고 공고 보기$/ }))
      await screen.findByRole('region', { name: /공고 상세 내용$/ })
      expect(document.querySelector('.housing-explorer')).toHaveClass('has-results-page')
      fireEvent.click(screen.getByRole('button', { name: '← 단지로 돌아가기' }))
      await screen.findByRole('region', { name: '서울가람 행복주택 단지 상세 내용' })
      expect(document.querySelector('.housing-explorer')).toHaveClass('has-results-page')
      fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))
      expect(list).toHaveAttribute('aria-hidden', 'false')
    } finally { vi.unstubAllGlobals() }
  })

  it('단지에서 넘어온 공고를 닫을 때 돌아가기 버튼이 상세보다 먼저 사라지지 않는다', async () => {
    renderSearchedExplorer(createRepository(), '/?boundaryRegionCode=11140')
    fireEvent.click(await screen.findByRole('button', { name: /단지 상세 보기$/ }))
    fireEvent.click(await screen.findByRole('button', { name: /, 성남 청년 행복주택 입주자 모집 공고 공고 보기$/ }))
    await screen.findByRole('button', { name: '← 단지로 돌아가기' })
    let detailWithoutBack = 0
    const observer = new MutationObserver(() => {
      if (document.querySelector('.housing-detail-layer') && !document.querySelector('[aria-label="← 단지로 돌아가기"]')) detailWithoutBack += 1
    })
    observer.observe(document.body, { childList: true, subtree: true })
    // act로 감싸면 화면이 한꺼번에 바뀌어 중간 모습이 드러나지 않는다.
    vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', false)
    try {
      screen.getByRole('button', { name: '공고 상세 닫기' }).click()
      await waitFor(() => expect(document.querySelector('.housing-detail-layer')).toBeNull())
      expect(detailWithoutBack).toBe(0)
    } finally { observer.disconnect(); vi.unstubAllGlobals() }
  })

  it('목록을 접어 둔 채 지역을 고르면 앞 목록을 거치지 않고 그 지역의 이름으로 펴진다', async () => {
    renderExplorer(createRepository(), '/')
    fireEvent.click(screen.getByRole('button', { name: '목록 접기' }))
    const list = document.querySelector<HTMLElement>('#housing-list-page')!
    await waitFor(() => expect(list).toHaveAttribute('aria-hidden', 'true'))
    const titles: (string | null | undefined)[] = []
    const observer = new MutationObserver(() => { if (list.getAttribute('aria-hidden') === 'false') titles.push(list.querySelector('h2')?.textContent) })
    fireEvent.click(screen.getByRole('button', { name: '지역 필터 열기' }))
    const seoul = within(screen.getByRole('region', { name: '지역' })).getByRole('radio', { name: '서울' })
    observer.observe(document.body, { childList: true, subtree: true, attributes: true, characterData: true })
    // act로 감싸면 화면이 한꺼번에 바뀌어 중간 모습이 드러나지 않는다.
    vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', false)
    try {
      seoul.click()
      await waitFor(() => expect(list).toHaveAttribute('aria-hidden', 'false'))
      expect(titles[0]).toContain('지역 단지')
    } finally { observer.disconnect(); vi.unstubAllGlobals() }
  })

  it('PC에서 지역을 처음 고르면 그 지역의 단지가 올 때까지 공고 목록을 두었다가 한 번에 바꾼다', async () => {
    const repository = createRepository()
    const complexes = createDeferred<ComplexPage>()
    repository.findComplexPage.mockReturnValue(complexes.promise)
    renderExplorer(repository, '/')
    const announcements = await screen.findByRole('region', { name: '공고 목록' })
    await within(announcements).findByRole('button', { name: /공고 상세 보기$/ })
    applyProvinceFilter('11')
    await waitFor(() => expectCurrentSearch({ boundaryRegionCode: '11' }))
    expect(screen.getByRole('region', { name: '공고 목록' })).toBeVisible()
    expect(screen.queryByRole('region', { name: '단지 목록' })).not.toBeInTheDocument()
    // 곧 바뀔 목록 위에 지역 줄이 끼면 공고가 한 번 밀렸다가 바뀐다.
    expect(screen.queryByRole('button', { name: '전국' })).not.toBeInTheDocument()
    await act(async () => complexes.resolve(complexPage()))
    expect(within(await screen.findByRole('region', { name: '단지 목록' })).getByRole('button', { name: /단지 상세 보기$/ })).toBeVisible()
    expect(screen.queryByRole('region', { name: '공고 목록' })).not.toBeInTheDocument()
  })

  it('필터 줄은 목록 옆에 열린 상세를 닫을 때만 새로 나타나고, 접은 목록에서 닫으면 그대로 있다', async () => {
    renderExplorer(createRepository(), '/')
    const filter = document.querySelector('.housing-map-filter')
    const openAndClose = async (fold: boolean) => {
      fireEvent.click(await screen.findByRole('button', { name: /공고 상세 보기$/ }))
      await screen.findByRole('region', { name: /공고 상세 내용$/ })
      if (fold) fireEvent.click(screen.getByRole('button', { name: '목록 접기' }))
      fireEvent.click(screen.getByRole('button', { name: '공고 상세 닫기' }))
      await waitFor(() => expect(document.querySelector('.housing-detail-layer')).toBeNull())
    }
    await openAndClose(false)
    expect(filter).toHaveAttribute('data-after-detail')
    await openAndClose(true)
    expect(filter).not.toHaveAttribute('data-after-detail')
  })

  it.each([false, true])('회원에게 공고가 오기 전에 맞는 공고가 없다고 말하지 않는다 (모바일 %s)', async (mobile) => {
    if (mobile) vi.stubGlobal('matchMedia', () => ({ matches: true }))
    const repository = createRepository()
    const announcements = createDeferred<AnnouncementPage>()
    repository.findAnnouncementPage.mockReturnValue(announcements.promise)
    const conditions = {
      mode: 'member', hasProfile: true, memberDraft: null, revision: 1, lastSave: null, stored: null,
      repository: { loadListResults: async () => new Map([['201', { announcementId: '201', availability: 'AVAILABLE', freshness: 'CURRENT', missingInputs: [], eligibleInRegion: false, best: null }]]) },
      openInput: vi.fn(), restartInput: vi.fn(), openNudge: vi.fn(), clearProfile: vi.fn(), notify: vi.fn(),
    } as unknown as ConditionsContextValue
    const said: string[] = []
    const observer = new MutationObserver(() => { if (document.body.textContent?.includes('맞는 공고가 없어요')) said.push('없어요') })
    try {
      render(<ConditionsContext value={conditions}><MemoryRouter initialEntries={['/']}>
        <PublicHousingExplorer mapRepository={repository} regionRepository={createRegionRepository()} repository={separateUnplacedLookup(repository)} />
      </MemoryRouter></ConditionsContext>)
      observer.observe(document.body, { childList: true, subtree: true })
      vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', false)
      if (mobile) screen.getByRole('button', { name: '공고 목록' }).click()
      expect(await screen.findByText('내 조건과 비교하고 있어요')).toBeVisible()
      expect(said).toEqual([])
      announcements.resolve(announcementPage())
      expect(await screen.findByText('내 조건에 맞는 공고가 없어요')).toBeVisible()
    } finally { observer.disconnect(); vi.unstubAllGlobals() }
  })

  it.each([[true, false], [true, true], [false, true]])('맞는 유형이 없는 공고에서 다른 공고를 찾으면 맞는 공고만 보이고, 없으면 모두 보인다 (맞는 공고 %s, 모바일 %s)', async (found, mobile) => {
    if (mobile) vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === '(max-width: 767px)' || query === '(max-width: 1023px)' }))
    const conditions = mismatchedMember(found)
    const repository = createRepository()
    try {
      render(<ConditionsContext value={conditions}><MemoryRouter initialEntries={['/?announcementId=201']}>
        <PublicHousingExplorer mapRepository={repository} regionRepository={createRegionRepository()} repository={separateUnplacedLookup(repository)} />
      </MemoryRouter></ConditionsContext>)
      fireEvent.click(await screen.findByRole('button', { name: '나에게 맞는 다른 공고 찾기' }))
      const list = await screen.findByRole('region', { name: '공고 목록' })
      expect(await within(list).findByText(found ? '모두 내 조건에 맞는 공고예요' : '내 조건에 맞는 공고가 없어요')).toBeVisible()
      expect(await within(list).findByRole('button', { name: /공고 상세 보기$/ })).toBeVisible()
      await waitFor(() => expect(screen.queryByRole('region', { name: /공고 상세 내용$/ })).not.toBeInTheDocument())
      if (!mobile) return
      // 지도에 멈추지 않고 보던 공고로 한 번에 돌아간다.
      window.history.back()
      expect(await screen.findByRole('region', { name: /공고 상세 내용$/ })).toBeVisible()
    } finally { vi.unstubAllGlobals() }
  })

  it('모바일 최근 본 요약은 조회 오류에도 닫기와 재시도를 제공한다', async () => {
    vi.stubGlobal('matchMedia', () => ({ matches: true }))
    localStorage.setItem('toadzip.recent-complexes.v1', JSON.stringify([{ complexId: '17', name: '서울가람 행복주택', address: null }]))
    try {
      const repository = createRepository()
      repository.findComplexDetail.mockRejectedValueOnce(new Error('network unavailable'))
      renderExplorer(repository)
      fireEvent.click(screen.getByRole('button', { name: '최근 본 단지' }))
      fireEvent.click(within(screen.getByRole('region', { name: '최근 본 단지' })).getByRole('button', { name: /서울가람/ }))
      const summary = await screen.findByRole('region', { name: '단지 요약' })
      expect(await within(summary).findByRole('alert')).toBeVisible()
      expect(within(summary).getByRole('button', { name: '단지 요약 닫기' })).toBeEnabled()
      fireEvent.click(within(summary).getByRole('button', { name: '다시 시도' }))
      await waitFor(() => expect(within(summary).queryByRole('alert')).not.toBeInTheDocument())
      expect(await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' })).toHaveAttribute('data-selected', 'true')
    } finally { vi.unstubAllGlobals() }
  })

  it('최근 본 요약은 다른 단지 상세를 거쳐 화면 크기가 바뀌어도 원래 단지와 지도 위치로 돌아간다', async () => {
    let mobile = true
    const listeners = new Set<() => void>()
    vi.stubGlobal('matchMedia', () => ({ get matches() { return mobile },
      addEventListener: (_: string, listener: () => void) => listeners.add(listener),
      removeEventListener: (_: string, listener: () => void) => listeners.delete(listener),
    }))
    localStorage.setItem('toadzip.recent-complexes.v1', JSON.stringify([{ complexId: '17', name: '서울가람 행복주택', address: null }]))
    try {
      const repository = createRepository()
      repository.findComplexDetail.mockImplementation(async (id: string) => id === '18' ? {
        ...complexDetail(), complexId: '18', name: '다른 단지',
        address: { ...complexDetail().address, latitude: 35.2, longitude: 129.1 },
      } : complexDetail())
      const announcement = announcementDetail()
      repository.findAnnouncementDetail.mockResolvedValue({ ...announcement,
        supplyRows: announcement.supplyRows.map((row) => ({ ...row, complex: { ...row.complex, complexId: '18', name: '다른 단지' } })),
      })
      renderExplorer(repository)
      await act(async () => { fireEvent.click(screen.getByRole('button', { name: '최근 본 단지' })) })
      await act(async () => { fireEvent.click(within(screen.getByRole('region', { name: '최근 본 단지' })).getByRole('button', { name: /서울가람/ })) })
      await act(async () => { fireEvent.click(await screen.findByRole('button', { name: '단지 자세히 보기' })) })
      const openAnnouncement = await screen.findByRole('button', { name: /, 성남 청년 행복주택 입주자 모집 공고 공고 보기$/ })
      openAnnouncement.focus()
      await act(async () => { fireEvent.click(openAnnouncement) })
      const openOther = await screen.findByRole('button', { name: '다른 단지 단지 상세 보기' })
      openOther.focus()
      await act(async () => { fireEvent.click(openOther) })
      await screen.findByRole('region', { name: '다른 단지 단지 상세 내용' })
      expect(screen.getByText('카메라 35.2,129.1')).toBeInTheDocument()
      act(() => { mobile = false; listeners.forEach((listener) => listener()) })
      await act(async () => { fireEvent.click(screen.getByRole('button', { name: '← 공고로 돌아가기' })) })
      await screen.findByRole('region', { name: /공고 상세 내용$/ })
      act(() => { mobile = true; listeners.forEach((listener) => listener()) })
      await act(async () => { fireEvent.click(screen.getByRole('button', { name: '← 단지로 돌아가기' })) })
      await screen.findByRole('region', { name: '서울가람 행복주택 단지 상세 내용' })
      await act(async () => { fireEvent.click(screen.getByRole('button', { name: '단지 요약으로 돌아가기' })) })
      expect(screen.getByRole('region', { name: '단지 요약' })).toHaveTextContent('서울가람 행복주택')
      expect(screen.getByText('카메라 37.5,126.9')).toBeVisible()
    } finally { vi.unstubAllGlobals() }
  })

  it('단지 상세 응답 대기 중 사용자가 이동한 지도는 응답 도착 후에도 유지한다', async () => {
    const repository = createRepository()
    const pending = createDeferred<ComplexDetail>()
    repository.findComplexDetail.mockReturnValue(pending.promise)
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    fireEvent.click(await screen.findByRole('button', { name: '서울가람 행복주택 단지 상세 보기' }))
    fireEvent.click(screen.getByRole('button', { name: '정밀 영역 알림' }))
    const cameraRequest = screen.getByTestId('map-camera-request').textContent
    await act(async () => pending.resolve(complexDetail()))

    expect(screen.getByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })).toBeVisible()
    expect(screen.getByText('카메라 37.5666103,126.9783882')).toBeVisible()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('14.256')
    expect(screen.getByTestId('map-camera-request')).toHaveTextContent(cameraRequest ?? '')
  })

  it('상단 소개와 로컬 배지 없이도 상세 진입과 지도 마커 경로를 유지한다', async () => {
    const repository = createRepository()
    renderExplorer(repository, '/?complexId=17')

    const detailHeading = await screen.findByRole('heading', {
      name: '서울가람 행복주택',
      level: 2,
    })
    await waitFor(() => expect(detailHeading).toHaveFocus())
    expect(screen.getByRole('button', {
      name: '서울가람 행복주택 지도 마커 선택',
    })).toBeVisible()
    expect(screen.queryByText('로컬 mock')).not.toBeInTheDocument()
  })

  it.each(['ready', 'pending'])('리뷰 회귀: %s 상태에서 프로필이 바뀌면 현재 영역을 새 정책으로 다시 조회한다', async phase => {
    let mobile = false
    const listeners = new Set<() => void>()
    vi.stubGlobal('matchMedia', () => ({ get matches() { return mobile },
      addEventListener: (_: string, listener: () => void) => listeners.add(listener),
      removeEventListener: (_: string, listener: () => void) => listeners.delete(listener),
    }))
    try {
      const repository = createRepository()
      renderExplorer(repository)
      fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
      if (phase === 'ready') await waitFor(() => expect(repository.findMap).toHaveBeenCalledOnce())
      repository.findMap.mockClear()
      act(() => { mobile = true; listeners.forEach(listener => listener()) })
      await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
      expect(repository.findMap.mock.calls.every(([query]) => query.clusteringProfile === 'MOBILE')).toBe(true)
      expect(repository.findMap.mock.calls[0][0].previousResolvedStage).toBeUndefined()
    } finally { vi.unstubAllGlobals() }
  })

  it('기존 지도 query는 최초 카메라에 한 번 반영하고 URL에서 제거한다', async () => {
    const repository = createRepository()
    renderExplorer(
      repository,
      '/?source=shared&mapLat=37.58123&mapLng=126.99123&mapZoom=15.75',
    )

    await waitFor(() => {
      expect(screen.getByText('카메라 37.58123,126.99123')).toBeVisible()
      expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('15.75')
      expectCurrentSearch({ source: 'shared' })
    })
  })

  it.each([
    '?source=shared&mapLat=37.5#map',
    '?source=shared&mapLat=37.5&mapLat=37.6&mapLng=127&mapZoom=14#map',
    '?source=shared&mapLat=91&mapLng=127&mapZoom=14#map',
  ])(
    '부분, 중복 또는 범위 밖 지도 query %s는 모두 제거하고 기본 카메라로 복구한다',
    async (initialEntry) => {
      const repository = createRepository()
      renderExplorer(repository, initialEntry)

      await waitFor(() => {
        expectCurrentSearch({ source: 'shared' })
      })
      expect(screen.getByTestId('location-hash')).toHaveTextContent('#map')
      expect(screen.getByText(
        `카메라 ${SEOUL_CITY_HALL_CENTER.latitude},${SEOUL_CITY_HALL_CENTER.longitude}`,
      )).toBeVisible()
      expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('11')
    },
  )

  it('지도 idle은 URL을 바꾸지 않고 무관 query, hash, state를 보존한다', async () => {
    const repository = createRepository()
    renderExplorer(repository, '/?source=shared#results')
    fireEvent.click(screen.getByRole('button', { name: '공유 상태 설정' }))
    await waitFor(() => {
      expect(screen.getByTestId('location-state')).toHaveTextContent(
        'shared-state',
      )
    })

    fireEvent.click(screen.getByRole('button', { name: '정밀 영역 알림' }))

    await waitFor(() => {
      expectCurrentSearch({ source: 'shared' })
    })
    expect(screen.getByTestId('location-hash')).toHaveTextContent('#results')
    expect(screen.getByTestId('location-state')).toHaveTextContent(
      'shared-state',
    )

    fireEvent.click(screen.getByRole('button', { name: '브라우저 뒤로' }))
    await act(async () => Promise.resolve())
    expectCurrentSearch({ source: 'shared' })
  })

  it('동일한 camera idle은 URL과 history, 조회 세대를 반복하지 않는다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(
      repository,
      '/?mapLat=37.56661&mapLng=126.97839&mapZoom=14.26',
    )
    const locationKey = screen.getByTestId('location-key').textContent

    fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))
    await waitFor(() => {
      expect(repository.findMap).toHaveBeenCalledOnce()
      expect(repository.findComplexPage).toHaveBeenCalledOnce()
    })
    expect(screen.getByTestId('location-key').textContent).toBe(locationKey)

    fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))
    await act(async () => new Promise((resolve) => {
      window.setTimeout(resolve, 350)
    }))
    expect(repository.findMap).toHaveBeenCalledOnce()
    expect(repository.findComplexPage).toHaveBeenCalledOnce()
    expectCurrentSearch({ boundaryRegionCode: '11',})
  })

  it.each([
    ['complexId=17', '단지 상세 닫기', 'click'],
    ['announcementId=101', '공고 상세 닫기', 'click'],
    ['complexId=17', '단지 상세 닫기', 'Escape'],
    ['announcementId=101', '공고 상세 닫기', 'Escape'],
  ])('마이페이지에서 연 %s 상세은 기존 %s의 %s 동작으로 출발 탭에 복귀한다', async (query, label, action) => {
    const repository = createRepository()
    render(<MemoryRouter initialEntries={[{ pathname: '/explore', search: `?${query}`, state: { mypageReturn: '/mypage/bookmarks?type=ANNOUNCEMENT' } }]}><Routes>
      <Route path="/explore" element={<PublicHousingExplorer repository={repository} mapRepository={repository} regionRepository={createRegionRepository()} />} />
      <Route path="/mypage/bookmarks" element={<><h1>돌아온 북마크</h1><LocationSearch /></>} />
    </Routes></MemoryRouter>)
    const close = await screen.findByRole('button', { name: '마이페이지로 돌아가기' })
    expect(close).toHaveTextContent('마이페이지')
    expect(screen.queryByRole('button', { name: label })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: '마이페이지로 돌아가기' })).not.toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: '마이페이지 복귀' })).not.toBeInTheDocument()
    await act(async () => {
      if (action === 'Escape') fireEvent.keyDown(close, { key: 'Escape' })
      else fireEvent.click(close)
    })
    expect(await screen.findByRole('heading', { name: '돌아온 북마크' })).toBeVisible()
    expect(screen.getByTestId('location-search')).toHaveTextContent('?type=ANNOUNCEMENT')
  })

  it.each([
    ['complexId=17', '단지 상세 닫기', '/mypage/notifications'],
    ['announcementId=201', '공고 상세 닫기', '/mypage/notifications?type=ANNOUNCEMENT'],
  ])('알림 관리에서 연 %s 상세를 닫으면 원래 분류로 복귀한다', async (query, closeLabel, origin) => {
    const repository = createRepository()
    render(<MemoryRouter initialEntries={[{ pathname: '/explore', search: `?${query}`, state: { mypageReturn: origin } }]}><Routes>
      <Route path="/explore" element={<PublicHousingExplorer repository={repository} mapRepository={repository} regionRepository={createRegionRepository()} />} />
      <Route path="/mypage/notifications" element={<><h1>돌아온 알림 관리</h1><LocationSearch /></>} />
    </Routes></MemoryRouter>)
    const close = await screen.findByRole('button', { name: '마이페이지로 돌아가기' })
    expect(screen.queryByRole('button', { name: closeLabel })).not.toBeInTheDocument()
    await act(async () => { fireEvent.click(close) })
    expect(await screen.findByRole('heading', { name: '돌아온 알림 관리' })).toBeVisible()
    expect(screen.getByTestId('location-search').textContent).toBe(origin.includes('?') ? '?type=ANNOUNCEMENT' : '')
  })

  it('모바일에서 북마크한 공고를 열면 마이페이지를 둔 채 그 위에 열고, 닫으면 누른 줄로 돌아온다', async () => {
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === '(max-width: 767px)' || query === '(max-width: 1023px)' }))
    const repository = createRepository()
    const bookmarks: BookmarkRepository = { list: vi.fn().mockResolvedValue([{ type: 'ANNOUNCEMENT', targetId: '201', name: '성남 청년 행복주택', createdAt: '2026-10-26T09:00:00', available: true, address: null, status: 'OPEN', applicationStartDate: null, applicationEndDate: null }]), save: vi.fn(), remove: vi.fn() }
    const explorer = <PublicHousingExplorer repository={repository} mapRepository={repository} regionRepository={createRegionRepository()} />
    render(<MemoryRouter initialEntries={['/mypage/bookmarks?type=ANNOUNCEMENT']}><BookmarkProvider repository={bookmarks} loadUser={async () => ({ id: 7, email: null })}><Routes>
      <Route path="/explore" element={explorer} />
      <Route path="/announcements/:announcementId" element={explorer} />
      <Route path="/mypage/:section" element={explorer} />
    </Routes><LocationPath /></BookmarkProvider></MemoryRouter>)
    try {
      const row = (await screen.findByText('성남 청년 행복주택')).closest('button')!
      row.focus()
      fireEvent.click(row)
      const back = await screen.findByRole('button', { name: '마이페이지로 돌아가기' })
      expect(row).toBeInTheDocument()
      fireEvent.click(back)
      await waitFor(() => expect(document.querySelector('.housing-detail-layer')).toBeNull())
      expect(screen.getByTestId('location-path')).toHaveTextContent('/mypage/bookmarks')
      await waitFor(() => expect(row).toHaveFocus())
    } finally { vi.unstubAllGlobals() }
  })

  it('알림 보관함에서 연 공고를 닫으면 보관함이 열린 자리로 돌아간다', async () => {
    const repository = createRepository()
    render(<MemoryRouter initialEntries={[{ pathname: '/explore', search: '?announcementId=201', state: { inboxReturn: { to: '/explore?boundaryRegionCode=11&inbox=open', index: null } } }]}>
      <PublicHousingExplorer repository={repository} mapRepository={repository} regionRepository={createRegionRepository()} /><LocationSearch />
    </MemoryRouter>)
    fireEvent.click(await screen.findByRole('button', { name: '공고 상세 닫기' }))
    await waitFor(() => expect(screen.getByTestId('location-search')).toHaveTextContent('?boundaryRegionCode=11&inbox=open'))
  })

  it('마이페이지 주소는 지도 위 페이지로 열고, 고른 단지를 지도에서 연 뒤 마이페이지 버튼으로 복귀한다', async () => {
    const repository = createRepository()
    const bookmarks: BookmarkRepository = { list: vi.fn().mockResolvedValue([{ type: 'COMPLEX', targetId: '17', name: '서울가람 행복주택', createdAt: '2026-10-26T09:00:00', available: true, address: '서울특별시 중구 세종대로 110', status: null, applicationStartDate: null, applicationEndDate: null }]), save: vi.fn(), remove: vi.fn() }
    const explorer = <PublicHousingExplorer repository={repository} mapRepository={repository} regionRepository={createRegionRepository()} />
    render(<MemoryRouter initialEntries={['/mypage/bookmarks']}><BookmarkProvider repository={bookmarks} loadUser={async () => ({ id: 7, email: null })}><Routes>
      <Route path="/explore" element={explorer} />
      <Route path="/complexes/:complexId" element={explorer} />
      <Route path="/mypage/:section" element={explorer} />
    </Routes><LocationPath /></BookmarkProvider></MemoryRouter>)
    fireEvent.click((await screen.findByText('서울가람 행복주택')).closest('button')!)
    expect(screen.getByTestId('location-path')).toHaveTextContent('/complexes/17')
    // 상세가 준비되기 전에 걷으면 빈 지도가 잠깐 드러난다.
    expect(screen.getByRole('heading', { name: '마이페이지' })).toBeVisible()
    const back = await screen.findByRole('button', { name: '마이페이지로 돌아가기' })
    expect(screen.queryByRole('heading', { name: '마이페이지' })).not.toBeInTheDocument()
    fireEvent.click(back)
    expect(screen.getByTestId('location-path')).toHaveTextContent('/mypage/bookmarks')
    expect(await screen.findByRole('heading', { name: '마이페이지' })).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '지도로 돌아가기' }))
    expect(screen.getByTestId('location-path')).toHaveTextContent(/^\/explore/)
    expect(screen.queryByRole('heading', { name: '마이페이지' })).not.toBeInTheDocument()
  })

  it('마이페이지 밖의 링크로 지도 주소에 가면 마이페이지 화면을 닫는다', async () => {
    const repository = createRepository()
    const explorer = <PublicHousingExplorer repository={repository} mapRepository={repository} regionRepository={createRegionRepository()} />
    render(<MemoryRouter initialEntries={['/mypage']}><BookmarkProvider repository={{ list: vi.fn().mockResolvedValue([]), save: vi.fn(), remove: vi.fn() }} loadUser={async () => ({ id: 7, email: null })}>
      <Link to="/explore">로고</Link>
      <Routes><Route path="/explore" element={explorer} /><Route path="/mypage" element={explorer} /></Routes>
    </BookmarkProvider></MemoryRouter>)
    await screen.findByRole('button', { name: '로그아웃' })
    expect(screen.getByRole('heading', { name: '마이페이지' })).toBeVisible()
    fireEvent.click(screen.getByRole('link', { name: '로고' }))
    await waitFor(() => expect(screen.queryByRole('heading', { name: '마이페이지' })).not.toBeInTheDocument())
  })

  it.each([
    ['닫기 버튼', () => screen.getByRole('button', { name: '지도로 돌아가기' })],
    ['뒤로 가기', () => screen.getByRole('button', { name: '브라우저 뒤로' })],
  ])('보던 공고 목록에서 마이페이지에 다녀오면 %s 뒤에 그 목록을 다시 보인다', async (_name, leave) => {
    const repository = createRepository()
    const bookmarks: BookmarkRepository = { list: vi.fn().mockResolvedValue([{ type: 'COMPLEX', targetId: '17', name: '서울가람 행복주택', createdAt: '2026-10-26T09:00:00', available: true, address: '서울특별시 중구 세종대로 110', status: null, applicationStartDate: null, applicationEndDate: null }]), save: vi.fn(), remove: vi.fn() }
    const explorer = <PublicHousingExplorer repository={repository} mapRepository={repository} regionRepository={createRegionRepository()} />
    render(<MemoryRouter initialEntries={['/explore']}><BookmarkProvider repository={bookmarks} loadUser={async () => ({ id: 7, email: null })}>
      <Link to="/mypage/bookmarks">내 메뉴</Link>
      <Routes><Route element={<><Outlet /><LocationSearch /></>}>
        <Route path="/explore" element={explorer} /><Route path="/complexes/:complexId" element={explorer} /><Route path="/mypage/:section" element={explorer} />
      </Route></Routes>
    </BookmarkProvider></MemoryRouter>)
    expect(await screen.findByRole('region', { name: '공고 목록' })).toBeVisible()
    fireEvent.click(screen.getByRole('link', { name: '내 메뉴' }))
    expect(await screen.findByRole('heading', { name: '마이페이지' })).toBeVisible()
    if (_name === '닫기 버튼') {
      // 마이페이지에서 단지를 열어 보고 돌아와도 처음 보던 목록을 기억한다.
      fireEvent.click((await screen.findByText('서울가람 행복주택')).closest('button')!)
      fireEvent.click(await screen.findByRole('button', { name: '마이페이지로 돌아가기' }))
      expect(await screen.findByRole('heading', { name: '마이페이지' })).toBeVisible()
    }
    await act(async () => { fireEvent.click(leave()) })
    expect(screen.queryByRole('heading', { name: '마이페이지' })).not.toBeInTheDocument()
    expect(screen.getByRole('region', { name: '공고 목록' })).toBeVisible()
    expect(screen.getByRole('button', { name: '공고 목록' })).toHaveAttribute('aria-expanded', 'true')
  })

  it.each([
    ['닫기 버튼', () => screen.getByRole('button', { name: '지도로 돌아가기' })],
    ['뒤로 가기', () => screen.getByRole('button', { name: '브라우저 뒤로' })],
  ])('상세를 보다가 마이페이지에 다녀오면 %s 뒤에 읽던 상세가 그대로 있다', async (_name, leave) => {
    const repository = createRepository()
    const explorer = <PublicHousingExplorer repository={repository} mapRepository={repository} regionRepository={createRegionRepository()} />
    render(<MemoryRouter initialEntries={['/announcements/201']}><BookmarkProvider repository={{ list: vi.fn().mockResolvedValue([]), save: vi.fn(), remove: vi.fn() }} loadUser={async () => ({ id: 7, email: null })}>
      <Link to="/mypage/bookmarks">내 메뉴</Link>
      <Routes><Route element={<><Outlet /><LocationSearch /><LocationPath /></>}>
        <Route path="/explore" element={explorer} /><Route path="/announcements/:announcementId" element={explorer} /><Route path="/mypage/:section" element={explorer} />
      </Route></Routes>
    </BookmarkProvider></MemoryRouter>)
    const detail = await screen.findByRole('complementary', { name: '성남 청년 행복주택 입주자 모집 공고 상세 정보' })
    fireEvent.click(screen.getByRole('link', { name: '내 메뉴' }))
    expect(await screen.findByRole('heading', { name: '마이페이지' })).toBeVisible()
    // 덮여 있는 상세는 눌리지도 읽히지도 않는다.
    expect(detail).toBeInTheDocument()
    expect(screen.queryByRole('complementary', { name: '성남 청년 행복주택 입주자 모집 공고 상세 정보' })).not.toBeInTheDocument()
    await act(async () => { fireEvent.click(leave()) })
    expect(screen.queryByRole('heading', { name: '마이페이지' })).not.toBeInTheDocument()
    expect(screen.getByTestId('location-path')).toHaveTextContent('/announcements/201')
    expect(screen.getByRole('complementary', { name: '성남 청년 행복주택 입주자 모집 공고 상세 정보' })).toBe(detail)
    expect(repository.findAnnouncementDetail).toHaveBeenCalledOnce()
  })

  it('마이페이지를 연 채 지도 필터를 바꾸면 마이페이지는 그대로 있고, 닫으면 그 조건으로 이어 본다', async () => {
    const repository = createRepository()
    const explorer = <PublicHousingExplorer repository={repository} mapRepository={repository} regionRepository={createRegionRepository()} />
    render(<MemoryRouter initialEntries={['/explore']}><BookmarkProvider repository={{ list: vi.fn().mockResolvedValue([]), save: vi.fn(), remove: vi.fn() }} loadUser={async () => ({ id: 7, email: null })}>
      <Link to="/mypage">내 메뉴</Link>
      <Routes><Route element={<><Outlet /><LocationSearch /><LocationPath /></>}><Route path="/explore" element={explorer} /><Route path="/mypage" element={explorer} /></Route></Routes>
    </BookmarkProvider></MemoryRouter>)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledOnce())
    fireEvent.click(screen.getByRole('link', { name: '내 메뉴' }))
    expect(await screen.findByRole('heading', { name: '마이페이지' })).toBeVisible()
    fireEvent.click(within(screen.getByRole('toolbar', { name: '단지 검색 필터' })).getByRole('switch', { name: '모집중' }))
    await waitFor(() => expect(repository.findMap.mock.lastCall![0]).toHaveProperty('filters.applicationStatuses'))
    expect(screen.getByRole('heading', { name: '마이페이지' })).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '지도로 돌아가기' }))
    expect(screen.getByTestId('location-path')).toHaveTextContent('/explore')
    expect(within(screen.getByRole('toolbar', { name: '단지 검색 필터' })).getByRole('switch', { name: '모집중', checked: true })).toBeVisible()
  })

  it('다른 상세가 올 때까지 앞 상세의 머리에 돌아가기 버튼을 먼저 붙이지 않는다', async () => {
    const repository = createRepository()
    const pending = createDeferred<ComplexDetail>()
    repository.findComplexDetail.mockReturnValueOnce(pending.promise)
    const explorer = <PublicHousingExplorer repository={repository} mapRepository={repository} regionRepository={createRegionRepository()} />
    render(<MemoryRouter initialEntries={['/announcements/201']}><Routes>
      <Route path="/announcements/:announcementId" element={explorer} />
      <Route path="/complexes/:complexId" element={explorer} />
    </Routes></MemoryRouter>)
    await screen.findByRole('complementary', { name: '성남 청년 행복주택 입주자 모집 공고 상세 정보' })
    fireEvent.click(screen.getByRole('button', { name: '서울가람 행복주택 단지 상세 보기' }))
    await waitFor(() => expect(repository.findComplexDetail).toHaveBeenCalledOnce())
    expect(screen.getByRole('complementary', { name: '성남 청년 행복주택 입주자 모집 공고 상세 정보' })).toBeVisible()
    expect(screen.queryByRole('button', { name: '← 공고로 돌아가기' })).not.toBeInTheDocument()
    await act(async () => pending.resolve(complexDetail()))
    await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })
    expect(screen.getByRole('button', { name: '← 공고로 돌아가기' })).toBeVisible()
  })

  it('마이페이지에서 연 상세끼리 이동하면 이전 상세와 마이페이지 복귀를 함께 제공한다', async () => {
    const repository = createRepository()
    const explorer = <PublicHousingExplorer repository={repository} mapRepository={repository} regionRepository={createRegionRepository()} />
    render(<MemoryRouter initialEntries={[{ pathname: '/announcements/201', state: { mypageReturn: '/mypage/notifications?type=ANNOUNCEMENT' } }]}><Routes>
      <Route path="/announcements/:announcementId" element={explorer} />
      <Route path="/complexes/:complexId" element={explorer} />
      <Route path="/mypage/notifications" element={<><h1>돌아온 알림 관리</h1><LocationSearch /></>} />
    </Routes></MemoryRouter>)
    await screen.findByRole('complementary', { name: '성남 청년 행복주택 입주자 모집 공고 상세 정보' })
    const openComplex = screen.getByRole('button', { name: '서울가람 행복주택 단지 상세 보기' })
    openComplex.focus()
    fireEvent.click(openComplex)
    await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })
    expect(screen.getByRole('button', { name: '마이페이지로 돌아가기' })).toHaveTextContent('마이페이지')
    fireEvent.click(screen.getByRole('button', { name: '← 공고로 돌아가기' }))
    await screen.findByRole('complementary', { name: '성남 청년 행복주택 입주자 모집 공고 상세 정보' })
    fireEvent.click(screen.getByRole('button', { name: '마이페이지로 돌아가기' }))
    expect(await screen.findByRole('heading', { name: '돌아온 알림 관리' })).toBeVisible()
    expect(screen.getByTestId('location-search')).toHaveTextContent('?type=ANNOUNCEMENT')
  })

  it('공고에서 본 단지를 닫고 돌아오면 공고 자료가 다시 오기 전에도 그 공고의 단지만 지도에 남는다', async () => {
    const repository = locatedAnnouncementRepository()
    renderExplorer(repository, '/explore?announcementId=201')
    await screen.findByRole('complementary', { name: '성남 청년 행복주택 입주자 모집 공고 상세 정보' })
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    const shown = () => [...document.querySelectorAll<HTMLElement>('[data-map-complex-marker]')].map((marker) => marker.dataset.complexId)
    await waitFor(() => expect(shown()).toHaveLength(1))
    const recruiting = shown()
    fireEvent.click(document.querySelector('[data-map-complex-marker]')!)
    await screen.findByRole('button', { name: '← 공고로 돌아가기' })
    await waitFor(() => expect(shown()).toContain('17'))
    expect(recruiting).not.toContain('17')

    repository.findAnnouncementDetail.mockReturnValue(createDeferred<AnnouncementDetail>().promise)
    fireEvent.click(screen.getByRole('button', { name: '← 공고로 돌아가기' }))
    await waitFor(() => expect(screen.queryByRole('button', { name: '← 공고로 돌아가기' })).not.toBeInTheDocument())
    expect(shown()).toEqual(recruiting)
  })

  it('공고 상세를 보다가 지도 마커로 단지를 열어도 공고로 돌아갈 수 있다', async () => {
    renderExplorer(createRepository(), '/explore?announcementId=201')
    await screen.findByRole('complementary', { name: '성남 청년 행복주택 입주자 모집 공고 상세 정보' })
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    fireEvent.click(await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' }))
    await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })
    fireEvent.click(screen.getByRole('button', { name: '← 공고로 돌아가기' }))
    expect(await screen.findByRole('complementary', { name: '성남 청년 행복주택 입주자 모집 공고 상세 정보' })).toBeVisible()
  })

  it.each(['지도 마커', '검색 목록'])('마이페이지 상세를 보다가 %s에서 단지를 고르면 지도 탐색으로 전환한다', async (entry) => {
    const repository = createRepository()
    render(<MemoryRouter initialEntries={[{ pathname: '/explore', search: '?announcementId=201&boundaryRegionCode=11', state: { mypageReturn: '/mypage/bookmarks' } }]}>
      <PublicHousingExplorer repository={repository} mapRepository={repository} regionRepository={createRegionRepository()} /><LocationSearch />
    </MemoryRouter>)
    await screen.findByRole('complementary', { name: '성남 청년 행복주택 입주자 모집 공고 상세 정보' })
    expect(screen.getByRole('button', { name: '마이페이지로 돌아가기' })).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    const trigger = entry === '지도 마커'
      ? await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' })
      : within(await screen.findByRole('region', { name: '단지 목록' })).getByRole('button', { name: '서울가람 행복주택 단지 상세 보기' })
    fireEvent.click(trigger)
    await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })
    expect(screen.queryByRole('button', { name: '마이페이지로 돌아가기' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '← 공고로 돌아가기' })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))
    expect(screen.getByTestId('location-search')).toHaveTextContent('boundaryRegionCode=11')
    expect(screen.getByTestId('location-search')).not.toHaveTextContent('complexId')
  })

  it('상세 닫기는 현재 URL만 정리하고 지도 위치와 줌 및 무관 상태를 유지한다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository, '/?source=shared&mapLat=37.58123&mapLng=126.99123&mapZoom=15.50#results')
    fireEvent.click(screen.getByRole('button', { name: '공유 상태 설정' }))
    fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))
    const openButton = await screen.findByRole('button', { name: '서울가람 행복주택 단지 상세 보기' })
    const listLocationKey = screen.getByTestId('location-key').textContent
    fireEvent.click(openButton)
    await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })
    expectCurrentSearch({ boundaryRegionCode: '11', complexId: '17', source: 'shared' })
    expect(screen.getByTestId('location-key').textContent).not.toBe(listLocationKey)

    fireEvent.click(screen.getByRole('button', { name: '정밀 영역 알림' }))
    const cameraRequest = screen.getByTestId('map-camera-request').textContent
    fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))

    await waitFor(() => expectCurrentSearch({ boundaryRegionCode: '11', source: 'shared' }))
    expect(screen.getByTestId('location-key').textContent).not.toBe(listLocationKey)
    expect(screen.getByText('카메라 37.5666103,126.9783882')).toBeVisible()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('14.256')
    expect(screen.getByTestId('map-camera-request')).toHaveTextContent(cameraRequest ?? '')
    expect(screen.getByTestId('location-hash')).toHaveTextContent('#results')
    expect(screen.getByTestId('location-state')).toHaveTextContent('shared-state')
    expect(screen.getByTestId('location-state')).not.toHaveTextContent('toadzipDetail')
    fireEvent.click(screen.getByRole('button', { name: '브라우저 앞으로' }))
    expectCurrentSearch({ boundaryRegionCode: '11', source: 'shared' })
    expect(screen.queryByRole('complementary', { name: /단지 상세 정보/ })).not.toBeInTheDocument()
  })

  it.each(['단지 상세 닫기', '브라우저 뒤로'])('%s 후 선택을 해제하고 URL과 focus를 복원한다', async (closeAction) => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())

    expect(screen.getByText('카메라 37.56,127')).toBeVisible()
    expectCurrentSearch({ boundaryRegionCode: '11',})

    const openButton = await screen.findByRole('button', {
      name: '서울가람 행복주택 단지 상세 보기',
    })
    const focus = vi.spyOn(openButton, 'focus')
    openButton.focus()
    fireEvent.click(openButton)

    const detailHeading = await screen.findByRole('heading', {
      name: '서울가람 행복주택',
      level: 2,
    })
    await waitFor(() => expect(detailHeading).toHaveFocus())
    expectCurrentSearch({ boundaryRegionCode: '11', complexId: '17' })
    expect(screen.getByText('카메라 37.5,126.9')).toBeVisible()
    const marker = screen.getByRole('button', {
      name: '서울가람 행복주택 지도 마커 선택',
    })
    expect(marker).toHaveAttribute('data-selected', 'true')

    fireEvent.click(screen.getByRole('button', { name: closeAction }))

    await waitFor(() => expect(openButton).toHaveFocus())
    expect(focus).toHaveBeenLastCalledWith({ preventScroll: true })
    expect(screen.queryByRole('complementary', {
      name: '서울가람 행복주택 단지 상세 정보',
    })).not.toBeInTheDocument()
    expectCurrentSearch({ boundaryRegionCode: '11',})
    expect(screen.getByText('카메라 37.5,126.9')).toBeVisible()
    expect(marker).not.toHaveAttribute('data-selected')
    expect(screen.getByRole('article', { name: '서울가람 행복주택' }))
      .not.toHaveAttribute('aria-current', 'true')
  })

  it.each([[false, '카메라 37.56,127'], [true, '카메라 37.5666103,126.9783882']])('목록에서 연 단지를 닫으면 열기 전 지도로 돌아가고, 지도를 직접 옮겼으면(%s) 그대로 둔다', async (moved, camera) => {
    renderSearchedExplorer(createRepository())
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    fireEvent.click(await screen.findByRole('button', { name: '서울가람 행복주택 단지 상세 보기' }))
    await waitFor(() => expect(screen.getByText('카메라 37.5,126.9')).toBeVisible())
    fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))
    if (moved) fireEvent.click(screen.getByRole('button', { name: '정밀 영역 알림' }))
    fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))
    await waitFor(() => expect(document.querySelector('.housing-detail-layer')).toBeNull())
    expect(screen.getByText(camera)).toBeVisible()
  })

  it('지도가 다 옮겨 가기 전에 연 단지를 닫으면 옮겨 가던 자리로 간다', async () => {
    renderSearchedExplorer(createRepository(), '/', searchRepository([], [searchItem('REGION', '48330', '경남 양산시', 35.33, 129.03)]))
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '양산' } })
    fireEvent.click(await screen.findByRole('button', { name: /경남 양산시/ }))
    const region = await screen.findByText(/^카메라 35/)
    const heading = region.textContent!
    fireEvent.click(await screen.findByRole('button', { name: '서울가람 행복주택 단지 상세 보기' }))
    await waitFor(() => expect(screen.getByText('카메라 37.5,126.9')).toBeVisible())
    fireEvent.click(screen.getByRole('button', { name: '현재 카메라 idle' }))
    fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))
    await waitFor(() => expect(document.querySelector('.housing-detail-layer')).toBeNull())
    expect(screen.getByText(heading)).toBeVisible()
  })

  it('다른 목록을 연 뒤 상세 닫기를 누르면 선택한 결과 탭으로 focus가 돌아간다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())

    const openButton = await screen.findByRole('button', {
      name: '서울가람 행복주택 단지 상세 보기',
    })
    openButton.focus()
    fireEvent.click(openButton)
    await screen.findByRole('complementary', {
      name: '서울가람 행복주택 단지 상세 정보',
    })

    const announcementTab = screen.getByRole('button', { name: '공고 목록' })
    fireEvent.click(announcementTab)
    fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))
    expect(screen.queryByRole('button', { name: '단지 상세 닫기' })).not.toBeInTheDocument()

    await waitFor(() => expect(announcementTab).toHaveFocus())
    expect(announcementTab).toHaveAttribute('aria-expanded', 'true')
    expect(screen.queryByRole('complementary', {
      name: '서울가람 행복주택 단지 상세 정보',
    })).not.toBeInTheDocument()
  })

  it('내부에서 연 상세은 뒤로 갔다가 앞으로 온 뒤에도 닫기로 원래 목록에 복귀한다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    const openComplex = await screen.findByRole('button', {
      name: '서울가람 행복주택 단지 상세 보기',
    })
    openComplex.focus()
    fireEvent.click(openComplex)
    await screen.findByRole('complementary', {
      name: '서울가람 행복주택 단지 상세 정보',
    })

    fireEvent.click(screen.getByRole('button', { name: '브라우저 뒤로' }))
    await waitFor(() => {
      expectCurrentSearch({ boundaryRegionCode: '11',})
    })
    fireEvent.click(screen.getByRole('button', { name: '브라우저 앞으로' }))
    await waitFor(() => {
      expectCurrentSearch({ boundaryRegionCode: '11', complexId: '17' })
    })

    fireEvent.click(await screen.findByRole('button', {
      name: '단지 상세 닫기',
    }))
    await waitFor(() => {
      expectCurrentSearch({ boundaryRegionCode: '11',})
    })
  })

  it('직접 URL 상세는 목록 요청 전에도 조회하고 임시 마커를 추가한다', async () => {
    const repository = createRepository()
    renderExplorer(repository, '/?source=shared&complexId=17')

    expect(await screen.findByRole('complementary', {
      name: '서울가람 행복주택 단지 상세 정보',
    })).toBeVisible()
    const marker = screen.getByRole('button', {
      name: '서울가람 행복주택 지도 마커 선택',
    })
    expect(marker).toBeVisible()
    expect(marker).toHaveAttribute('data-deposit-label', '5천~')
    expect(marker).toHaveAttribute('data-monthly-rent-label', '20만~')
    expect(repository.findComplexPage).not.toHaveBeenCalled()

    fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))

    await waitFor(() => {
      expect(screen.getByTestId('location-search')).toHaveTextContent(
        '?source=shared',
      )
    })
  })

  it('없는 단지와 일시 오류를 구분하고 일시 오류만 다시 시도한다', async () => {
    const repository = createRepository()
    repository.findComplexDetail.mockRejectedValueOnce(
      new PublicHousingHttpError(404, {
        code: 'COMPLEX_NOT_FOUND',
        message: '단지를 찾을 수 없어요.',
        traceId: 'trace-test',
      }),
    )
    renderExplorer(repository, '/?complexId=999')

    expect(await screen.findByText('단지를 찾을 수 없어요.')).toBeVisible()
    const detailState = screen.getByRole('complementary', {
      name: '단지 상세 정보',
    })
    await waitFor(() => expect(detailState).toHaveFocus())
    expect(screen.queryByRole('button', { name: '다시 시도' }))
      .not.toBeInTheDocument()
    expect(screen.getByRole('region', { name: '공공임대주택 지도' })).toBeVisible()

    fireEvent.keyDown(detailState, { key: 'Escape' })
    await waitFor(() => {
      expect(screen.getByTestId('location-search')).toBeEmptyDOMElement()
    })
  })

  it('일시 오류는 현재 URL의 같은 단지 상세를 다시 요청한다', async () => {
    const repository = createRepository()
    repository.findComplexDetail
      .mockRejectedValueOnce(new Error('연결이 잠시 끊겼습니다.'))
      .mockResolvedValueOnce(complexDetail())
    renderExplorer(repository, '/?complexId=17')

    expect(await screen.findByText('단지 상세를 불러오지 못했어요.'))
      .toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '다시 시도' }))

    expect(await screen.findByRole('complementary', {
      name: '서울가람 행복주택 단지 상세 정보',
    })).toBeVisible()
    expect(repository.findComplexDetail).toHaveBeenCalledTimes(2)
  })

  it('닫힌 뒤 늦게 끝난 상세 응답은 화면을 다시 열지 않는다', async () => {
    let resolveDetail: (detail: ComplexDetail) => void = () => undefined
    const repository = createRepository()
    repository.findComplexDetail.mockReturnValueOnce(
      new Promise<ComplexDetail>((resolve) => {
        resolveDetail = resolve
      }),
    )
    renderExplorer(repository, '/?complexId=17')

    expect(await screen.findByText('단지 상세를 불러오고 있어요.'))
      .toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))
    await act(async () => resolveDetail(complexDetail()))

    expect(screen.queryByRole('complementary', {
      name: '서울가람 행복주택 단지 상세 정보',
    })).not.toBeInTheDocument()
    expect(screen.getByTestId('location-search')).toBeEmptyDOMElement()
  })

  it('잘못된 complexId는 API로 보내지 않고 unrelated query만 남겨 정규화한다', async () => {
    const repository = createRepository()
    renderExplorer(repository, '/?source=shared&complexId=017&complexId=18')

    await waitFor(() => {
      expect(screen.getByTestId('location-search')).toHaveTextContent(
        '?source=shared',
      )
    })
    expect(repository.findComplexDetail).not.toHaveBeenCalled()
    expect(screen.queryByLabelText('단지 상세 정보')).not.toBeInTheDocument()
  })

  describe('모바일 단지 목록 자동 추가 조회', () => {
    afterEach(() => vi.unstubAllGlobals())

    it('총 개수를 표시하고 목록 끝에서 20개씩 요청하며 접히거나 실패하면 자동 요청을 멈춘다', async () => {
      vi.stubGlobal('matchMedia', () => ({ matches: true }))
      const observers = installAnnouncementIntersectionObserver()
      const repository = createRepository()
      const next = createDeferred<ComplexPage>()
      repository.findComplexPage
        .mockResolvedValueOnce(complexBatch(1, 20, 'next-20', 41))
        .mockReturnValueOnce(next.promise)
        .mockRejectedValueOnce(new Error('연결 실패'))
        .mockResolvedValueOnce(complexBatch(41, 1, null, 41))
      renderSearchedExplorer(repository)
      const panel = await screen.findByRole('region', { name: '단지 목록' })
      await within(panel).findByRole('article', { name: '자동 조회 단지 20' })
      expect(screen.getByRole('heading', { name: /단지 41곳/ })).toBeVisible()
      expect(within(panel).queryByRole('button', { name: /단지 더 보기/ })).not.toBeInTheDocument()
      const observer = observers.findLast(entry => panel.contains(entry.root))!
      expect(observer).toBeDefined()
      // 끝 표시가 보이기 전, 아래쪽 여유 안에 들어오면 미리 요청한다.
      expect(observer.rootMargin).toBe('0px 0px 600px 0px')
      const scroll = observer.root as HTMLElement
      scroll.scrollTop = 1200
      act(() => { observer.notify(true); observer.notify(true) })
      expect(repository.findComplexPage).toHaveBeenCalledTimes(2)
      expect(repository.findComplexPage).toHaveBeenLastCalledWith(null, 'next-20', 20, expect.any(AbortSignal), { regionCode: '11' })
      expect(within(panel).getByText('다음 단지를 불러오고 있어요.')).toBeVisible()
      await act(async () => next.resolve(complexBatch(21, 20, 'next-40', 41)))
      expect(within(panel).getAllByRole('article')).toHaveLength(40)
      expect(scroll.scrollTop).toBe(1200)
      const beforeCollapse = observers.findLast(entry => panel.contains(entry.root))!
      fireEvent.keyDown(screen.getByRole('slider', { name: '목록 높이' }), { key: 'Home' })
      act(() => beforeCollapse.notify(true))
      expect(repository.findComplexPage).toHaveBeenCalledTimes(2)
      fireEvent.click(screen.getByRole('button', { name: /단지 목록 보기$/ }))
      const current = observers.findLast(entry => panel.contains(entry.root))!
      await act(async () => current.notify(true))
      const retry = within(panel).getByRole('button', { name: '다시 시도' })
      expect(within(panel).getByRole('article', { name: '자동 조회 단지 40' }).compareDocumentPosition(retry) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
      act(() => current.notify(true))
      expect(repository.findComplexPage).toHaveBeenCalledTimes(3)
      await act(async () => { fireEvent.click(retry) })
      expect(within(panel).getByRole('article', { name: '자동 조회 단지 41' })).toBeVisible()
      expect(within(panel).getByText('모든 단지를 확인했어요.')).toBeVisible()
      expect(repository.findComplexPage).toHaveBeenLastCalledWith(null, 'next-40', 20, expect.any(AbortSignal), { regionCode: '11' })
    })
  })

  describe('공고 목록 자동 추가 조회', () => {
    afterEach(() => vi.unstubAllGlobals())

    it('목록 끝에서 20개씩 한 번만 요청하고 기존 목록과 스크롤을 유지한다', async () => {
      const observers = installAnnouncementIntersectionObserver()
      let resolveNext!: (page: AnnouncementPage) => void
      const next = new Promise<AnnouncementPage>((resolve) => { resolveNext = resolve })
      const repository = createRepository()
      repository.findAnnouncementPage
        .mockResolvedValueOnce(announcementBatch(1, 20, 'next-20', 60))
        .mockReturnValueOnce(next)
        .mockResolvedValueOnce(announcementBatch(41, 20, null, 60))
      renderSearchedExplorer(repository, '/?announcementSort=LATEST')
      await act(async () => { openAnnouncements() })
      const panel = screen.getByRole('region', { name: '공고 목록' })
      await within(panel).findByRole('heading', { name: '자동 조회 공고 20' })
      expect(within(panel).queryByRole('button', { name: '공고 더 보기' })).not.toBeInTheDocument()
      const observer = observers.find((entry) => panel.contains(entry.root))
      expect(observer).toBeDefined()
      expect(observer!.rootMargin).toBe('0px 0px 600px 0px')
      const scroll = observer!.root as HTMLElement
      scroll.scrollTop = 1200
      act(() => observer!.notify(false))
      expect(repository.findAnnouncementPage).toHaveBeenCalledTimes(1)
      act(() => { observer!.notify(true); observer!.notify(true) })
      expect(repository.findAnnouncementPage).toHaveBeenCalledTimes(2)
      expect(repository.findAnnouncementPage).toHaveBeenLastCalledWith(
        'next-20', 20, expect.any(AbortSignal),
        { applicationStatuses: ['BEFORE_APPLICATION', 'APPLYING'], sort: 'LATEST' },
      )
      expect(within(panel).getByText('다음 공고를 불러오고 있어요.')).toBeVisible()
      await act(async () => resolveNext(announcementBatch(21, 20, 'next-40', 60)))
      expect(within(panel).getAllByRole('article')).toHaveLength(40)
      expect(scroll.scrollTop).toBe(1200)
      const nextObserver = observers.findLast((entry) => panel.contains(entry.root))!
      await act(async () => nextObserver.notify(true))
      expect(within(panel).getAllByRole('article')).toHaveLength(60)
      expect(repository.findAnnouncementPage).toHaveBeenLastCalledWith(
        'next-40', 20, expect.any(AbortSignal),
        { applicationStatuses: ['BEFORE_APPLICATION', 'APPLYING'], sort: 'LATEST' },
      )
      expect(within(panel).getByText('모든 공고를 확인했어요.')).toBeVisible()
      act(() => nextObserver.notify(true))
      expect(repository.findAnnouncementPage).toHaveBeenCalledTimes(3)
    })

    it('지역으로 거른 목록 끝에서만 지역이 없는 공고가 빠졌다고 알린다', async () => {
      installAnnouncementIntersectionObserver()
      const repository = createRepository()
      repository.findAnnouncementPage.mockResolvedValue(announcementBatch(1, 3, null, 3))
      const notice = '지역이 아직 적히지 않은 공고는 여기에 나오지 않아요.'
      const { unmount } = renderSearchedExplorer(repository)
      await act(async () => { openAnnouncements() })
      expect(await screen.findByText('모든 공고를 확인했어요.')).toBeVisible()
      expect(screen.queryByText(notice)).not.toBeInTheDocument()
      unmount()
      renderSearchedExplorer(repository, '/?announcementRegionCode=11')
      await act(async () => { openAnnouncements() })
      expect(await screen.findByText(notice)).toBeVisible()
      await act(async () => { fireEvent.click(screen.getByRole('button', { name: '모든 지역 공고 보기' })) })
      expect(repository.findAnnouncementPage.mock.lastCall?.[3]?.regionCode).toBeFalsy()
      expect(screen.queryByText(notice)).not.toBeInTheDocument()
    })

    it('정렬은 목록 위에서 바로 고르고, 접수 마감 탭과 빈 목록에는 두지 않는다', async () => {
      const repository = createRepository()
      renderSearchedExplorer(repository, '/?announcementRegionCode=11')
      await act(async () => { openAnnouncements() })
      const panel = screen.getByRole('region', { name: '공고 목록' })
      const sorting = () => within(panel).queryByRole('group', { name: '공고 정렬' })
      await within(panel).findAllByRole('article')
      expect(within(sorting()!).getByRole('button', { name: '마감 임박순' })).toHaveAttribute('aria-pressed', 'true')
      const searchOf = () => new URLSearchParams(screen.getByTestId('location-search').textContent ?? '')
      await act(async () => { fireEvent.click(within(sorting()!).getByRole('button', { name: '최근 올라온 순' })) })
      expect(searchOf().get('announcementSort')).toBe('LATEST')
      expect(searchOf().get('announcementRegionCode')).toBe('11')
      await act(async () => { fireEvent.click(within(sorting()!).getByRole('button', { name: '마감 임박순' })) })
      expect(searchOf().has('announcementSort')).toBe(false)
      repository.findAnnouncementPage.mockResolvedValue({ ...announcementPage(), items: [] })
      await act(async () => { fireEvent.click(within(sorting()!).getByRole('button', { name: '최근 올라온 순' })) })
      await within(panel).findByText('현재 확인되는 공고가 없어요.')
      expect(sorting()).toBeNull()
      await act(async () => { fireEvent.click(within(panel).getByRole('tab', { name: '접수 마감' })) })
      await waitFor(() => expect(sorting()).toBeNull())
    })

    it('달력은 최신순을 풀고 공고를 끝까지 받아 보이고, 접수 마감 탭에서는 목록으로 보인다', async () => {
      const repository = createRepository()
      const dated = (start: number, nextCursor: string | null) => {
        const page = announcementBatch(start, 2, nextCursor, 4)
        const deadline = { kind: 'APPLICATION', name: '접수', startAt: '2020-01-01T00:00:00', endAt: '2099-12-30T00:00:00' }
        return { ...page, items: page.items.map((entry) => ({ ...entry, calendarEvents: [deadline] })) }
      }
      repository.findAnnouncementPage
        .mockResolvedValueOnce(dated(1, 'next'))
        .mockResolvedValueOnce(dated(1, 'next')).mockResolvedValueOnce(dated(3, null))
      renderSearchedExplorer(repository, '/?announcementSort=LATEST')
      await act(async () => { openAnnouncements() })
      const panel = screen.getByRole('region', { name: '공고 목록' })
      await act(async () => { fireEvent.click(await within(panel).findByRole('button', { name: '달력' })) })
      expect(await within(panel).findByRole('button', { name: /^2099년 12월 30일 .*마감 4건/ })).toBeVisible()
      expect(within(panel).getAllByRole('article')).toHaveLength(4)
      expect(within(panel).queryByRole('group', { name: '공고 정렬' })).toBeNull()
      expect(screen.getByTestId('location-search').textContent).not.toContain('announcementSort')
      await act(async () => { fireEvent.click(within(panel).getByRole('tab', { name: '접수 마감' })) })
      await waitFor(() => expect(within(panel).queryByRole('table')).toBeNull())
      expect(within(panel).queryByRole('button', { name: '달력' })).toBeNull()
    })

    it('정렬을 바꾸면 기존 목록과 커서를 비우고, 최신순은 처음부터 20개씩 이어서 조회한다', async () => {
      const observers = installAnnouncementIntersectionObserver()
      const repository = createRepository()
      repository.findAnnouncementPage
        .mockResolvedValueOnce(announcementBatch(1, 20, 'old-20', 40))
        .mockResolvedValueOnce(announcementBatch(101, 20, null, 20))
        .mockResolvedValueOnce(announcementBatch(201, 20, 'latest-20', 40))
        .mockResolvedValueOnce(announcementBatch(221, 20, null, 40))
      renderSearchedExplorer(repository, '/?announcementSort=LATEST')
      await act(async () => { openAnnouncements() })
      const panel = screen.getByRole('region', { name: '공고 목록' })
      await within(panel).findByRole('heading', { name: '자동 조회 공고 20' })
      const oldObserver = observers.findLast((entry) => panel.contains(entry.root))!
      const sortBy = async (name: string) => {
        await act(async () => { fireEvent.click(within(panel).getByRole('button', { name })) })
        expect(within(panel).getByRole('button', { name })).toHaveAttribute('aria-pressed', 'true')
      }
      await sortBy('마감 임박순')
      await within(panel).findByRole('heading', { name: '자동 조회 공고 120' })
      expect(within(panel).queryByRole('heading', { name: '자동 조회 공고 1' })).not.toBeInTheDocument()
      act(() => oldObserver.notify(true))
      expect(repository.findAnnouncementPage).toHaveBeenCalledTimes(2)
      await sortBy('최근 올라온 순')
      await within(panel).findByRole('heading', { name: '자동 조회 공고 220' })
      expect(repository.findAnnouncementPage).toHaveBeenLastCalledWith(
        null, 20, expect.any(AbortSignal),
        { applicationStatuses: ['BEFORE_APPLICATION', 'APPLYING'], sort: 'LATEST' },
      )
      const currentObserver = observers.findLast((entry) => panel.contains(entry.root))!
      await act(async () => currentObserver.notify(true))
      expect(repository.findAnnouncementPage).toHaveBeenLastCalledWith(
        'latest-20', 20, expect.any(AbortSignal),
        { applicationStatuses: ['BEFORE_APPLICATION', 'APPLYING'], sort: 'LATEST' },
      )
      expect(within(panel).getAllByRole('article')).toHaveLength(40)
    })

    it('추가 조회 실패는 목록 끝에서 재시도하며 자동 재요청을 반복하지 않는다', async () => {
      const observers = installAnnouncementIntersectionObserver()
      const repository = createRepository()
      repository.findAnnouncementPage
        .mockResolvedValueOnce(announcementBatch(1, 20, 'next-20', 21))
        .mockRejectedValueOnce(new Error('연결 실패'))
        .mockResolvedValueOnce(announcementBatch(21, 1, null, 21))
      renderSearchedExplorer(repository, '/?announcementSort=LATEST')
      await act(async () => { openAnnouncements() })
      const panel = screen.getByRole('region', { name: '공고 목록' })
      await within(panel).findByRole('heading', { name: '자동 조회 공고 20' })
      const observer = observers.find((entry) => panel.contains(entry.root))
      expect(observer).toBeDefined()
      await act(async () => observer!.notify(true))
      const retry = within(panel).getByRole('button', { name: '다시 시도' })
      const lastCard = within(panel).getByRole('heading', { name: '자동 조회 공고 20' })
      expect(lastCard.compareDocumentPosition(retry) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
      act(() => observer!.notify(true))
      expect(repository.findAnnouncementPage).toHaveBeenCalledTimes(2)
      expect(within(panel).getAllByRole('article')).toHaveLength(20)
      fireEvent.click(retry)
      await within(panel).findByRole('heading', { name: '자동 조회 공고 21' })
      expect(repository.findAnnouncementPage).toHaveBeenLastCalledWith(
        'next-20', 20, expect.any(AbortSignal),
        { applicationStatuses: ['BEFORE_APPLICATION', 'APPLYING'], sort: 'LATEST' },
      )
    })

    it('접힌 목록의 늦은 교차 알림으로 요청하지 않고 다시 열면 이어서 조회한다', async () => {
      const observers = installAnnouncementIntersectionObserver()
      const repository = createRepository()
      repository.findAnnouncementPage
        .mockResolvedValueOnce(announcementBatch(1, 20, 'next-20', 21))
        .mockResolvedValueOnce(announcementBatch(21, 1, null, 21))
      renderSearchedExplorer(repository, '/?announcementSort=LATEST')
      await act(async () => { openAnnouncements() })
      const panel = screen.getByRole('region', { name: '공고 목록' })
      await within(panel).findByRole('heading', { name: '자동 조회 공고 20' })
      const observer = observers.find((entry) => panel.contains(entry.root))
      expect(observer).toBeDefined()
      fireEvent.click(screen.getByRole('button', { name: '목록 접기' }))
      act(() => observer!.notify(true))
      expect(repository.findAnnouncementPage).toHaveBeenCalledTimes(1)
      await act(async () => { openAnnouncements() })
      const reopened = observers.findLast((entry) => panel.contains(entry.root))!
      await act(async () => reopened.notify(true))
      expect(within(panel).getByRole('heading', { name: '자동 조회 공고 21' })).toBeVisible()
    })
  })

  it('공고 탭을 처음 열 때 지도와 분리된 공고 cursor 목록을 불러와 유지한다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    await screen.findByRole('heading', { name: '서울가람 행복주택' })

    const announcementTab = screen.getByRole('button', { name: '공고 목록' })
    fireEvent.click(announcementTab)

    const announcementHeading = await screen.findByRole('heading', {
      name: '성남 청년 행복주택 입주자 모집 공고',
    })
    expect(announcementHeading).toBeVisible()
    expect(announcementTab).toHaveAttribute('aria-expanded', 'true')
    expect(screen.getByRole('tab', { name: '모집중', selected: true })).toBeVisible()
    expect(screen.getByText(/모집 75세대$/)).toBeVisible()
    expect(screen.queryByText('공급 단지')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: /입주자 모집 공고 상세 보기/ }))
      .toBeVisible()
    expect(screen.getByRole('region', { name: '공공임대주택 지도' })).toBeVisible()
    expect(repository.findAnnouncementPage).toHaveBeenCalledWith(
      null,
      LARGEST_PAGE_SIZE,
      expect.any(AbortSignal),
      { applicationStatuses: ['BEFORE_APPLICATION', 'APPLYING'] },
    )

    fireEvent.click(screen.getByRole('button', { name: '최근 본 단지' }))
    fireEvent.click(announcementTab)

    expect(repository.findAnnouncementPage).toHaveBeenCalledOnce()
    expect(screen.getByRole('heading', {
      name: '성남 청년 행복주택 입주자 모집 공고',
    })).toBeVisible()
  })

  it('공고 카드에서 상세 B를 열고 닫으면 URL과 focus가 원래 카드로 돌아간다', async () => {
    const repository = createRepository()
    renderExplorer(repository)
    openAnnouncements()

    const openButton = await screen.findByRole('button', {
      name: '성남 청년 행복주택 입주자 모집 공고 상세 보기',
    })
    openButton.focus()
    fireEvent.click(openButton)

    const detail = await screen.findByRole('complementary', {
      name: '성남 청년 행복주택 입주자 모집 공고 상세 정보',
    })
    await waitFor(() => expect(within(detail).getByRole('heading', {
      name: '성남 청년 행복주택 입주자 모집 공고',
      level: 2,
    })).toHaveFocus())
    expect(screen.getByTestId('location-search')).toHaveTextContent(
      '?announcementId=201',
    )

    fireEvent.click(screen.getByRole('button', { name: '공고 상세 닫기' }))

    await waitFor(() => expect(openButton).toHaveFocus())
    expect(screen.getByTestId('location-search')).toBeEmptyDOMElement()
    expect(screen.getByRole('button', { name: '공고 목록' }))
      .toHaveAttribute('aria-expanded', 'true')
  })

  it('공고 상세에서 단지를 열어도 공고 목록을 유지하고 명시적으로 공고로 돌아간다', async () => {
    const repository = createRepository()
    renderExplorer(repository)
    await act(async () => { openAnnouncements() })
    const openButton = await screen.findByRole('button', {
      name: '성남 청년 행복주택 입주자 모집 공고 상세 보기',
    })
    openButton.focus()
    await act(async () => { fireEvent.click(openButton) })

    const openComplex = await screen.findByRole('button', {
      name: '서울가람 행복주택 단지 상세 보기',
    })
    openComplex.focus()
    await act(async () => { fireEvent.click(openComplex) })
    expect(await screen.findByRole('complementary', {
      name: '서울가람 행복주택 단지 상세 정보',
    })).toBeVisible()
    expect(screen.getByTestId('location-search')).toHaveTextContent('complexId=17')
    expect(screen.getByRole('button', { name: '공고 목록' })).toHaveAttribute('aria-expanded', 'true')

    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '정밀 영역 알림' })) })
    const cameraRequest = screen.getByTestId('map-camera-request').textContent
    const back = screen.getByRole('button', { name: '← 공고로 돌아가기' })
    expect(back.querySelector('svg')).toBeInTheDocument()
    expect(back.closest('header')).toContainElement(screen.getByRole('button', { name: '단지 상세 닫기' }))
    await act(async () => { fireEvent.click(back) })
    expect(await screen.findByRole('complementary', {
      name: '성남 청년 행복주택 입주자 모집 공고 상세 정보',
    })).toBeVisible()
    const restoredOpenComplex = screen.getByRole('button', {
      name: '서울가람 행복주택 단지 상세 보기',
    })
    await waitFor(() => expect(restoredOpenComplex).toHaveFocus())
    expect(screen.getByTestId('location-search')).toHaveTextContent(
      'announcementId=201',
    )

    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '공고 상세 닫기' })) })
    await waitFor(() => expect(openButton).toHaveFocus())
    expect(screen.getByTestId('location-search')).toBeEmptyDOMElement()
    expect(screen.getByText('카메라 37.5666103,126.9783882')).toBeVisible()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('14.256')
    expect(screen.getByTestId('map-camera-request')).toHaveTextContent(cameraRequest ?? '')
  })

  it('부모 상세의 응답이 로딩 최소 표시 중에 끝나도 화면 표시 후 호출 버튼에 포커스를 돌려준다', async () => {
    vi.useFakeTimers()
    const repository = createRepository()
    const view = renderExplorer(repository, '/?announcementId=201')
    try {
      await act(async () => {})
      const openComplex = screen.getByRole('button', { name: '서울가람 행복주택 단지 상세 보기' })
      act(() => openComplex.focus())
      await act(async () => { fireEvent.click(openComplex) })
      expect(screen.getByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })).toBeVisible()
      const response = createDeferred<AnnouncementDetail>()
      repository.findAnnouncementDetail.mockReturnValueOnce(response.promise)

      await act(async () => { fireEvent.click(screen.getByRole('button', { name: '← 공고로 돌아가기' })) })
      await act(async () => { await vi.advanceTimersByTimeAsync(300) })
      expect(screen.getByText('공고 상세를 불러오고 있어요.')).toBeVisible()
      await act(async () => response.resolve(announcementDetail()))
      expect(screen.getByText('공고 상세를 불러오고 있어요.')).toBeVisible()
      await act(async () => { await vi.advanceTimersByTimeAsync(500) })
      await act(async () => { await vi.advanceTimersByTimeAsync(0) })

      expect(screen.getByRole('button', { name: '서울가람 행복주택 단지 상세 보기' })).toHaveFocus()
    } finally {
      view.unmount()
      vi.useRealTimers()
    }
  })

  it('다른 공고로 바꾸면 자료가 올 때까지 지도에 앞 공고의 단지를 그대로 둔다', async () => {
    const detail = announcementDetail()
    const withComplex = (announcementId: string, complexId: string) => ({ ...detail, announcementId,
      supplyRows: detail.supplyRows.map((row) => ({ ...row, complex: { ...row.complex!, complexId, latitude: 37.5, longitude: 126.9 } })) })
    const next = createDeferred<AnnouncementDetail>()
    const repository = createRepository()
    const first = announcementListItem()
    repository.findAnnouncementPage.mockResolvedValue({ items: [first, { ...first, announcementId: '999', title: '다른 공고' }], hasNext: false, nextCursor: null, totalCount: 2 })
    repository.findAnnouncementDetail.mockImplementation(async (id: string) => id === '999' ? next.promise : withComplex(id, '501'))
    renderExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    const shownComplexes = () => [...document.querySelectorAll('[data-map-complex-marker]')].map((marker) => marker.getAttribute('data-complex-id'))
    await act(async () => { openAnnouncements() })
    fireEvent.click(await screen.findByRole('button', { name: `${first.title} 상세 보기` }))
    await waitFor(() => expect(shownComplexes()).toEqual(['501']))

    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '다른 공고 상세 보기' })) })
    expect(shownComplexes()).toEqual(['501'])
    await act(async () => next.resolve(withComplex('999', '502')))
    await waitFor(() => expect(shownComplexes()).toEqual(['502']))
  })

  it('공고를 열면 넓은 배율에서도 모집하는 단지를 낱개로 보이고, 위치를 모르면 모집하는 지역을 보인다', async () => {
    const openAnnouncement = async (locations: readonly (readonly [number, number])[]) => {
      const detail = announcementDetail()
      const [row] = detail.supplyRows.map((supplied) => ({ ...supplied, complex: { ...supplied.complex!, latitude: null, longitude: null } }))
      const repository = createRepository()
      repository.findAnnouncementDetail.mockResolvedValue({ ...detail, supplyRows: locations.length === 0 ? [row]
        : locations.map(([latitude, longitude], index) => ({ ...row, supplyRowId: `${index}`, complex: { ...row.complex!, complexId: `${index + 501}`, latitude, longitude } })) })
      const view = renderExplorer(repository, '/?source=shared', undefined, undefined, createMapRepository(aggregateMapResult()))
      fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
      expect(await screen.findByRole('button', { name: '서울 3곳 지역 마커 선택' })).toBeVisible()
      await act(async () => { openAnnouncements() })
      const announcement = await screen.findByRole('button', { name: '성남 청년 행복주택 입주자 모집 공고 상세 보기' })
      await act(async () => { fireEvent.click(announcement) })
      return view
    }
    const shownComplexes = () => [...document.querySelectorAll('[data-map-complex-marker]')].map((marker) => marker.getAttribute('data-complex-id'))

    const one = await openAnnouncement([[37.5, 126.9]])
    expect(await screen.findByText('카메라 37.5,126.9')).toBeVisible()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent(/^15$/)
    expect(shownComplexes()).toEqual(['501'])
    one.unmount()

    const several = await openAnnouncement([[36, 128], [37, 129]])
    expect(await screen.findByText('카메라 36.5,128.5')).toBeVisible()
    expect(shownComplexes()).toEqual(['501', '502'])
    // 닫으면 공고를 열기 전에 보던 곳으로 돌아온다.
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '공고 상세 닫기' })) })
    expect(await screen.findByText(`카메라 ${INITIAL_CENTER.latitude},${INITIAL_CENTER.longitude}`)).toBeVisible()
    // 브라우저 뒤로 가기로 닫아도 같다.
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '성남 청년 행복주택 입주자 모집 공고 상세 보기' })) })
    expect(await screen.findByText('카메라 36.5,128.5')).toBeVisible()
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '브라우저 뒤로' })) })
    expect(await screen.findByText(`카메라 ${INITIAL_CENTER.latitude},${INITIAL_CENTER.longitude}`)).toBeVisible()
    several.unmount()

    boundsByRegionNames.mockReturnValue({ southWestLat: 37.25, southWestLng: 127, northEastLat: 37.75, northEastLng: 127.5 })
    await openAnnouncement([])
    expect(await screen.findByText('카메라 37.5,127.25')).toBeVisible()
    expect(shownComplexes()).toEqual([])
    boundsByRegionNames.mockReturnValue(null)
  })

  function locatedAnnouncementRepository() {
    const detail = announcementDetail()
    const [row] = detail.supplyRows
    const repository = createRepository()
    repository.findAnnouncementDetail.mockResolvedValue({ ...detail, listPhase: 'RECRUITING', supplyRows: [{ ...row!, complex: { ...row!.complex!, complexId: '501', latitude: 36, longitude: 128 } }] })
    return repository
  }

  it('공고를 닫으면 지도가 돌아가는 동안 넓은 지역의 수 대신 열기 전 마커를 바로 보인다', async () => {
    const mapRepository = createMapRepository(individualMapResult())
    renderExplorer(locatedAnnouncementRepository(), '/?source=shared', undefined, undefined, mapRepository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    expect(await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' })).toBeVisible()
    await act(async () => { openAnnouncements() })
    const announcement = await screen.findByRole('button', { name: '성남 청년 행복주택 입주자 모집 공고 상세 보기' })
    await act(async () => { fireEvent.click(announcement) })
    expect(await screen.findByText('카메라 36,128')).toBeVisible()
    // 공고의 단지를 다 보이려고 넓게 옮겨 간 자리의 자료
    mapRepository.findMap.mockResolvedValue(aggregateMapResult())
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '전국 영역 알림' })) })
    await waitFor(() => expect(mapRepository.findMap).toHaveBeenCalledTimes(2))
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '공고 상세 닫기' })) })
    expect(screen.getByRole('button', { name: '서울가람 행복주택 지도 마커 선택' })).toBeVisible()
    expect(screen.queryByRole('button', { name: '서울 3곳 지역 마커 선택' })).not.toBeInTheDocument()
    // 다 돌아간 뒤 사용자가 다시 넓게 보면 그 자리의 자료를 보인다.
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' })) })
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '전국 영역 알림' })) })
    expect(await screen.findByRole('button', { name: '서울 3곳 지역 마커 선택' })).toBeVisible()
  })

  it('시·도에서 시·군·구로 바꿀 때 지도가 옮겨 가기 전의 범위로는 자료를 받지 않는다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository, '/?boundaryRegionCode=41', searchRepository([], [searchItem('REGION', '41110', '경기도 수원시', 37.3, 127)]))
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledOnce())
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '수원' } })
    fireEvent.click(await screen.findByRole('button', { name: /^경기 수원시/ }))
    await waitFor(() => expectCurrentSearch({ boundaryRegionCode: '41110' }))
    await act(async () => { await new Promise((resolve) => window.setTimeout(resolve, 300)) })
    expect(repository.findMap).toHaveBeenCalledOnce()
    fireEvent.click(screen.getByRole('button', { name: '다음 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledTimes(2))
    expect(repository.findMap.mock.lastCall![0].bounds).toEqual(NEXT_BOUNDS)
  })

  it('상세를 연 채 목록에서 다른 공고를 고르고 닫으면 마지막에 고른 공고로 초점이 돌아간다', async () => {
    const repository = createRepository()
    repository.findAnnouncementPage.mockResolvedValue(announcementBatch(1, 2, null, 2))
    renderExplorer(repository, '/?source=shared')
    await act(async () => { openAnnouncements() })
    const [first, second] = [await screen.findByRole('button', { name: '자동 조회 공고 1 상세 보기' }), screen.getByRole('button', { name: '자동 조회 공고 2 상세 보기' })]
    for (const card of [first, second]) {
      card.focus()
      await act(async () => { fireEvent.click(card) })
      await screen.findByRole('button', { name: '공고 상세 닫기' })
    }
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '공고 상세 닫기' })) })
    await waitFor(() => expect(second).toHaveFocus())
  })

  it('공고를 보다가 검색으로 지역을 고르면 보던 자리로 되돌리지 않고 그 지역에 머문다', async () => {
    renderExplorer(locatedAnnouncementRepository(), '/?source=shared', searchRepository([], [{ ...searchItem('REGION', 'local-1', '서울 강남구 역삼동', 37.5, 127.03), regionCode: null }]))
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await act(async () => { openAnnouncements() })
    const announcement = await screen.findByRole('button', { name: '성남 청년 행복주택 입주자 모집 공고 상세 보기' })
    await act(async () => { fireEvent.click(announcement) })
    expect(await screen.findByText('카메라 36,128')).toBeVisible()
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '역삼동' } })
    const region = await screen.findByRole('button', { name: /^서울 강남구 역삼동/ })
    await act(async () => { fireEvent.click(region) })
    expect(screen.queryByRole('button', { name: '공고 상세 닫기' })).not.toBeInTheDocument()
    expect(screen.getByText('카메라 37.5,127.03')).toBeVisible()
  })

  it('공고에서 단지를 보고 뒤로 가면 단지를 열기 전에 보던 지도로 돌아온다', async () => {
    renderExplorer(locatedAnnouncementRepository(), '/?source=shared')
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await act(async () => { openAnnouncements() })
    const announcement = await screen.findByRole('button', { name: '성남 청년 행복주택 입주자 모집 공고 상세 보기' })
    await act(async () => { fireEvent.click(announcement) })
    expect(await screen.findByText('카메라 36,128')).toBeVisible()
    // 공고를 보는 동안 지도를 살짝 옮겨 두었고, 단지를 열면 지도가 멀리 옮겨 간다.
    fireEvent.click(screen.getByRole('button', { name: '정밀 영역 알림' }))
    await act(async () => { fireEvent.click(document.querySelector('[data-map-complex-marker][data-complex-id="501"]')!) })
    expect(await screen.findByRole('button', { name: '단지 상세 닫기' })).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '전국 영역 알림' }))
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '브라우저 뒤로' })) })
    expect(await screen.findByRole('button', { name: '공고 상세 닫기' })).toBeVisible()
    expect(screen.getByText(`카메라 ${PRECISION_CENTER.latitude},${PRECISION_CENTER.longitude}`)).toBeVisible()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('14.256')
  })

  it('공고 주소로 바로 들어오면 PC는 옆에 목록을 연 뒤 모집 단지로 옮기고, 모바일은 옮기지 않는다', async () => {
    const desktop = renderExplorer(locatedAnnouncementRepository(), '/?announcementId=201')
    expect(await screen.findByText('카메라 36,128')).toBeVisible()
    expect(screen.getByRole('region', { name: '공고 목록' })).toBeVisible()
    desktop.unmount()
    vi.stubGlobal('matchMedia', () => ({ matches: true, addEventListener() {}, removeEventListener() {} }))
    renderExplorer(locatedAnnouncementRepository(), '/?announcementId=201')
    expect(await screen.findByRole('button', { name: '공고 상세 닫기' })).toBeVisible()
    await act(() => new Promise((resolve) => setTimeout(resolve, 100)))
    expect(screen.queryByText('카메라 36,128')).not.toBeInTheDocument()
    vi.unstubAllGlobals()
  })

  it('공고에서 지역을 고르면 지도가 그 지역의 모집 단지로 옮겨 간다', async () => {
    const detail = announcementDetail()
    const row = detail.supplyRows[0]!
    const places = [['경기도 성남시 분당구 가로 1', 36, 128], ['서울특별시 강남구 나로 2', 38, 126]] as const
    const repository = createRepository()
    repository.findAnnouncementDetail.mockResolvedValue({ ...detail, supplyRows: Array.from({ length: 12 }, (_, index) => {
      const [address, latitude, longitude] = places[index % 2]!
      return { ...row, supplyRowId: `${index}`, complex: { ...row.complex!, complexId: `${index + 501}`, name: `단지${index}호`, address, latitude, longitude } }
    }) })
    renderExplorer(repository, '/?source=shared')
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await act(async () => { openAnnouncements() })
    const announcement = await screen.findByRole('button', { name: '성남 청년 행복주택 입주자 모집 공고 상세 보기' })
    await act(async () => { fireEvent.click(announcement) })
    expect(await screen.findByText('카메라 37,127')).toBeVisible()
    await act(async () => { fireEvent.change(screen.getByRole('combobox', { name: '지역' }), { target: { value: '강남구' } }) })
    expect(await screen.findByText('카메라 38,126')).toBeVisible()
  })

  it('모바일에서 단지 카드 바깥의 지도를 누르면 카드가 닫힌다', async () => {
    vi.stubGlobal('matchMedia', () => ({ matches: true }))
    try {
      renderExplorer(createRepository())
      fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
      fireEvent.click(await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' }))
      expect(await screen.findByRole('region', { name: '단지 요약' })).toBeVisible()
      fireEvent.click(screen.getByRole('button', { name: '지도 바탕 누르기' }))
      await waitFor(() => expect(screen.queryByRole('region', { name: '단지 요약' })).not.toBeInTheDocument())
      expect(currentSearch()).not.toHaveProperty('complexId')
    } finally { vi.unstubAllGlobals() }
  })

  it('모바일에서 공고를 열고 닫는 동안 공고 목록이 뒤에 그대로 남는다', async () => {
    vi.stubGlobal('matchMedia', () => ({ matches: true }))
    try {
      renderExplorer(createRepository(), '/?source=shared')
      await act(async () => { openAnnouncements() })
      const announcement = await screen.findByRole('button', { name: '성남 청년 행복주택 입주자 모집 공고 상세 보기' })
      const list = document.querySelector('#housing-list-page')!
      await act(async () => { fireEvent.click(announcement) })
      const close = await screen.findByRole('button', { name: '공고 상세 닫기' })
      expect(document.querySelector('.has-results-page')).not.toBeNull()
      expect(list).toContainElement(announcement)
      await act(async () => { fireEvent.click(close) })
      await waitFor(() => expect(screen.queryByRole('button', { name: '공고 상세 닫기' })).not.toBeInTheDocument())
      expect(screen.getByRole('region', { name: '공고 목록' })).toBeVisible()
      expect(announcement).toBeInTheDocument()
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it('공고에서 연 단지의 닫기는 부모 공고를 다시 열지 않고 현재 지도와 공고 목록을 유지한다', async () => {
    const repository = createRepository()
    renderExplorer(repository, '/?source=shared')
    await act(async () => { openAnnouncements() })
    const announcementAction = await screen.findByRole('button', { name: '성남 청년 행복주택 입주자 모집 공고 상세 보기' })
    announcementAction.focus()
    await act(async () => { fireEvent.click(announcementAction) })
    const complexAction = await screen.findByRole('button', { name: '서울가람 행복주택 단지 상세 보기' })
    complexAction.focus()
    await act(async () => { fireEvent.click(complexAction) })
    await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })
    expect(screen.getByRole('button', { name: '← 공고로 돌아가기' })).toBeVisible()
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '정밀 영역 알림' })) })
    const cameraRequest = screen.getByTestId('map-camera-request').textContent

    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' })) })

    await waitFor(() => expectCurrentSearch({ source: 'shared' }))
    expect(screen.queryByRole('complementary', { name: /상세 정보/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '← 공고로 돌아가기' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '공고 목록' })).toHaveAttribute('aria-expanded', 'true')
    expect(screen.getByText('카메라 37.5666103,126.9783882')).toBeVisible()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('14.256')
    expect(screen.getByTestId('map-camera-request')).toHaveTextContent(cameraRequest ?? '')
    await waitFor(() => expect(announcementAction).toHaveFocus())
  })

  it('단지에서 단지가 많은 공고를 열면 그 단지의 시·군·구를 고른 채로 보인다', async () => {
    const repository = createRepository()
    const announcement = announcementDetail()
    const [row] = announcement.supplyRows
    const districts = ['서울특별시 강남구 역삼로 1', '서울특별시 중구 세종대로 110']
    repository.findAnnouncementDetail.mockResolvedValue({
      ...announcement,
      supplyRows: Array.from({ length: 12 }, (_, index) => ({
        ...row, supplyRowId: `many-${index}`, complex: { ...row.complex!, complexId: `${100 + index}`, name: `단지${index}`, address: districts[index % 2] },
      })),
    })
    renderExplorer(repository, '/?complexId=17')
    fireEvent.click(await screen.findByRole('button', { name: '모집 공고 보기' }))
    expect(await screen.findByRole('combobox', { name: '지역' })).toHaveValue('중구')
  })

  it('지금 모집하는 단지와 아닌 단지를 나눠 보이고, 모집중만 볼 때는 나누지 않는다', async () => {
    const repository = createRepository()
    const recruiting = complexPageFor(17, '모집 단지').items[0]
    const resting = { ...complexPageFor(18, '쉬는 단지').items[0], representativeAnnouncement: null }
    repository.findComplexPage.mockResolvedValue({ ...complexPageFor(17, '모집 단지'), items: [recruiting, resting] })
    renderSearchedExplorer(repository)
    const list = await screen.findByRole('list', { name: '모집 중인 단지' })
    expect(within(list).getAllByRole('article')).toHaveLength(1)
    expect(within(screen.getByRole('list', { name: '지금은 모집하지 않는 단지' })).getByRole('article', { name: '쉬는 단지' })).toBeVisible()
    expect(screen.getByText('지금은 모집하지 않는 단지')).toBeVisible()
    fireEvent.click(within(screen.getByRole('toolbar', { name: '단지 검색 필터' })).getByRole('switch', { name: '모집중' }))
    await waitFor(() => expect(screen.queryByText('모집 중인 단지')).not.toBeInTheDocument())
  })

  it('단지 상세에서 공고를 열어도 단지 목록을 유지하고 명시적으로 단지로 돌아간다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    const complexButton = await screen.findByRole('button', {
      name: '서울가람 행복주택 단지 상세 보기',
    })
    complexButton.focus()
    fireEvent.click(complexButton)

    const openAnnouncement = await screen.findByRole('button', {
      name: /, 성남 청년 행복주택 입주자 모집 공고 공고 보기$/,
    })
    openAnnouncement.focus()
    fireEvent.click(openAnnouncement)
    expect(await screen.findByRole('complementary', {
      name: '성남 청년 행복주택 입주자 모집 공고 상세 정보',
    })).toBeVisible()
    expect(screen.getByRole('region', { name: '단지 목록' })).toBeVisible()

    fireEvent.click(screen.getByRole('button', { name: '정밀 영역 알림' }))
    const cameraRequest = screen.getByTestId('map-camera-request').textContent
    fireEvent.click(screen.getByRole('button', { name: '← 단지로 돌아가기' }))
    expect(await screen.findByRole('complementary', {
      name: '서울가람 행복주택 단지 상세 정보',
    })).toBeVisible()
    expect(screen.getByRole('region', { name: '단지 목록' })).toBeVisible()
    const restoredOpenAnnouncement = screen.getByRole('button', {
      name: /, 성남 청년 행복주택 입주자 모집 공고 공고 보기$/,
    })
    await waitFor(() => expect(restoredOpenAnnouncement).toHaveFocus())
    expect(repository.findAnnouncementPage).not.toHaveBeenCalled()
    expect(screen.getByText('카메라 37.5666103,126.9783882')).toBeVisible()
    expect(screen.getByTestId('map-camera-zoom')).toHaveTextContent('14.256')
    expect(screen.getByTestId('map-camera-request')).toHaveTextContent(cameraRequest ?? '')
  })

  it('다른 상세로 넘어가는 동안 직전 상세를 유지하고 응답이 늦을 때만 로딩을 알린다', async () => {
    const repository = createRepository()
    const announcementResponse = createDeferred<AnnouncementDetail>()
    renderExplorer(repository, '/?complexId=17')
    const complexPanel = await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })
    repository.findAnnouncementDetail.mockReturnValueOnce(announcementResponse.promise)

    fireEvent.click(within(complexPanel).getByRole('button', {
      name: /, 성남 청년 행복주택 입주자 모집 공고 공고 보기$/,
    }))

    expect(screen.getByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })).toBeVisible()
    expect(screen.queryByText('공고 상세를 불러오고 있어요.')).not.toBeInTheDocument()
    expect(await screen.findByText('공고 상세를 불러오고 있어요.')).toBeVisible()
    expect(screen.queryByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })).not.toBeInTheDocument()

    await act(async () => announcementResponse.resolve(announcementDetail()))
    expect(await screen.findByRole('complementary', { name: '성남 청년 행복주택 입주자 모집 공고 상세 정보' })).toBeVisible()
  })

  it('같은 종류의 다른 상세로 바로 넘어가도 이전 상세의 패널 상태를 이어받지 않는다', async () => {
    localStorage.setItem('toadzip.recent-complexes.v1', JSON.stringify([
      { complexId: '17', name: '서울가람 행복주택', address: null },
      { complexId: '18', name: '다른 단지', address: null },
    ]))
    const repository = createRepository()
    repository.findComplexDetail.mockImplementation(async (id: string) => id === '18'
      ? { ...complexDetail(), complexId: '18', name: '다른 단지' }
      : complexDetail())
    renderExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '최근 본 단지' }))
    const recent = screen.getByRole('region', { name: '최근 본 단지' })
    fireEvent.click(within(recent).getByRole('button', { name: /서울가람/ }))
    const firstPanel = await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })

    fireEvent.click(within(recent).getByRole('button', { name: /다른 단지/ }))

    const nextPanel = await screen.findByRole('complementary', { name: '다른 단지 단지 상세 정보' })
    expect(nextPanel).not.toBe(firstPanel)
    expect(firstPanel).not.toBeInTheDocument()
  })

  it('교차 상세를 두 번 중첩해도 각 부모 상세의 호출 버튼으로 차례로 돌아간다', async () => {
    vi.useFakeTimers()
    const repository = createRepository()
    renderSearchedExplorer(repository)
    await act(async () => { openAnnouncements() })
    await act(async () => {
      fireEvent.click(screen.getByRole('button', { name: '성남 청년 행복주택 입주자 모집 공고 상세 보기' }))
    })

    const firstOpenComplex = screen.getByRole('button', {
      name: '서울가람 행복주택 단지 상세 보기',
    })
    firstOpenComplex.focus()
    await act(async () => { fireEvent.click(firstOpenComplex) })
    const complexPanel = screen.getByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })
    const firstOpenAnnouncement = within(complexPanel).getByRole('button', {
      name: /, 성남 청년 행복주택 입주자 모집 공고 공고 보기$/,
    })
    firstOpenAnnouncement.focus()
    await act(async () => { fireEvent.click(firstOpenAnnouncement) })

    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '← 단지로 돌아가기' })) })
    const restoredComplexPanel = screen.getByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })
    const restoredOpenAnnouncement = within(restoredComplexPanel).getByRole('button', {
      name: /, 성남 청년 행복주택 입주자 모집 공고 공고 보기$/,
    })
    await act(async () => { await vi.advanceTimersByTimeAsync(0) })
    expect(restoredOpenAnnouncement).toHaveFocus()

    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '← 공고로 돌아가기' })) })
    const restoredOpenComplex = screen.getByRole('button', {
      name: '서울가람 행복주택 단지 상세 보기',
    })
    await act(async () => { await vi.advanceTimersByTimeAsync(0) })
    expect(restoredOpenComplex).toHaveFocus()
    expect(repository.findAnnouncementPage).toHaveBeenCalledOnce()
  })

  it('직접 announcementId URL은 목록 요청 전에 상세를 조회하고 닫을 때 무관 query를 보존한다', async () => {
    const repository = createRepository()
    renderExplorer(repository, '/?source=shared&announcementId=201')

    expect(await screen.findByRole('complementary', {
      name: '성남 청년 행복주택 입주자 모집 공고 상세 정보',
    })).toBeVisible()
    expect(repository.findAnnouncementDetail).toHaveBeenCalledWith(
      '201',
      expect.any(AbortSignal),
    )
    expect(repository.findAnnouncementPage).not.toHaveBeenCalled()

    fireEvent.click(screen.getByRole('button', { name: '공고 상세 닫기' }))
    await waitFor(() => {
      expect(screen.getByTestId('location-search')).toHaveTextContent(
        '?source=shared',
      )
    })
    await waitFor(() => expect(screen.getByRole('button', { name: '공고 목록' })).toHaveFocus())
  })

  it('두 상세 ID가 함께 있으면 정규화하고 상세 API를 호출하지 않는다', async () => {
    const repository = createRepository()
    renderExplorer(repository, '/?source=shared&complexId=17&announcementId=201')

    await waitFor(() => {
      expect(screen.getByTestId('location-search')).toHaveTextContent(
        '?source=shared',
      )
    })
    expect(repository.findComplexDetail).not.toHaveBeenCalled()
    expect(repository.findAnnouncementDetail).not.toHaveBeenCalled()
  })

  it('공고 상세 404와 일시 오류를 구분하고 일시 오류만 재시도한다', async () => {
    const repository = createRepository()
    repository.findAnnouncementDetail
      .mockRejectedValueOnce(new PublicHousingHttpError(404, {
        code: 'ANNOUNCEMENT_NOT_FOUND',
        message: '공고를 찾을 수 없어요.',
        traceId: 'trace-test',
      }))
    const view = renderExplorer(repository, '/?announcementId=999')

    expect(await screen.findByText('공고를 찾을 수 없어요.')).toBeVisible()
    expect(screen.queryByRole('button', { name: '다시 시도' }))
      .not.toBeInTheDocument()

    view.unmount()
    repository.findAnnouncementDetail
      .mockRejectedValueOnce(new Error('연결이 잠시 끊겼습니다.'))
      .mockResolvedValueOnce(announcementDetail())
    renderExplorer(repository, '/?announcementId=201')
    expect(await screen.findByText('공고 상세를 불러오지 못했어요.'))
      .toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '다시 시도' }))
    expect(await screen.findByRole('complementary', {
      name: '성남 청년 행복주택 입주자 모집 공고 상세 정보',
    })).toBeVisible()
  })

  it('닫힌 뒤 늦게 끝난 공고 상세 응답은 화면을 다시 열지 않는다', async () => {
    let resolveDetail: (detail: AnnouncementDetail) => void = () => undefined
    const repository = createRepository()
    repository.findAnnouncementDetail.mockReturnValueOnce(
      new Promise<AnnouncementDetail>((resolve) => {
        resolveDetail = resolve
      }),
    )
    renderExplorer(repository, '/?announcementId=201')

    expect(await screen.findByText('공고 상세를 불러오고 있어요.'))
      .toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '공고 상세 닫기' }))
    await act(async () => resolveDetail(announcementDetail()))

    expect(screen.queryByRole('complementary', {
      name: /공고 상세 정보/,
    })).not.toBeInTheDocument()
    expect(screen.getByTestId('location-search')).toBeEmptyDOMElement()
  })

  it('교차 상세의 브라우저 뒤로와 앞으로는 공고와 단지를 URL 순서대로 복원한다', async () => {
    vi.useFakeTimers()
    const repository = createRepository()
    renderExplorer(repository)
    await act(async () => { openAnnouncements() })
    await act(async () => {
      fireEvent.click(screen.getByRole('button', { name: '성남 청년 행복주택 입주자 모집 공고 상세 보기' }))
    })
    const openComplex = screen.getByRole('button', {
      name: '서울가람 행복주택 단지 상세 보기',
    })
    openComplex.focus()
    await act(async () => { fireEvent.click(openComplex) })
    expect(screen.getByRole('complementary', {
      name: '서울가람 행복주택 단지 상세 정보',
    })).toBeVisible()

    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '브라우저 뒤로' })) })
    expect(screen.getByRole('complementary', {
      name: '성남 청년 행복주택 입주자 모집 공고 상세 정보',
    })).toBeVisible()
    const firstRestoredOpenComplex = screen.getByRole('button', {
      name: '서울가람 행복주택 단지 상세 보기',
    })
    await act(async () => { await vi.advanceTimersByTimeAsync(0) })
    expect(firstRestoredOpenComplex).toHaveFocus()
    expect(screen.getByTestId('location-search')).toHaveTextContent(
      'announcementId=201',
    )

    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '브라우저 앞으로' })) })
    expect(screen.getByRole('complementary', {
      name: '서울가람 행복주택 단지 상세 정보',
    })).toBeVisible()
    expect(screen.getByTestId('location-search')).toHaveTextContent(
      '?complexId=17',
    )

    await act(async () => { fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' })) })
    expectCurrentSearch({})
    expect(screen.queryByRole('complementary', { name: /상세 정보/ })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '공고 목록' })).toHaveAttribute('aria-expanded', 'true')
  })

  it('공고 첫 로딩은 완료된 0건으로 알리지 않는다', () => {
    const repository = createRepository()
    repository.findAnnouncementPage.mockReturnValueOnce(
      new Promise<AnnouncementPage>(() => undefined),
    )
    renderExplorer(repository)

    openAnnouncements()

    expect(screen.getByRole('tab', { name: '모집중' })).toHaveTextContent(/^모집중$/)
    expect(screen.queryByText(/0건/)).not.toBeInTheDocument()
  })

  it('공고 메뉴는 키보드로 접근 가능한 기본 버튼으로 열림 상태와 제어 대상을 알린다', async () => {
    renderExplorer(createRepository(), '/?complexId=17')
    const button = screen.getByRole('button', { name: '공고 목록' })
    expect(button).toHaveAttribute('type', 'button')
    expect(button.tabIndex).toBe(0)
    expect(button).toHaveAttribute('aria-expanded', 'false')
    button.focus()
    fireEvent.click(button)
    expect(button).toHaveFocus()
    expect(button).toHaveAttribute('aria-expanded', 'true')
    const list = screen.getByRole('region', { name: '공고 목록' })
    expect(button).toHaveAttribute('aria-controls', list.id)
    await within(list).findByRole('heading', { name: '성남 청년 행복주택 입주자 모집 공고' })
    fireEvent.click(button)
    expect(button).toHaveFocus()
    expect(button).toHaveAttribute('aria-expanded', 'false')
  })

  it('공고 탭에서 현재 지도 영역을 검색해도 공고 목록은 유지한다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await waitFor(() => expect(repository.findMap).toHaveBeenCalled())
    await screen.findByRole('heading', { name: '서울가람 행복주택' })
    openAnnouncements()
    await screen.findByRole('heading', {
      name: '성남 청년 행복주택 입주자 모집 공고',
    })

    fireEvent.click(screen.getByRole('button', { name: '다음 영역 알림' }))

    await waitFor(() => {
      expect(repository.findMap).toHaveBeenCalledTimes(2)
      expect(repository.findComplexPage).toHaveBeenCalledOnce()
    })
    expect(repository.findAnnouncementPage).toHaveBeenCalledOnce()
    expect(screen.getByRole('heading', {
      name: '성남 청년 행복주택 입주자 모집 공고',
    })).toBeVisible()
  })

  it('공고 탭과 스크롤을 유지하며 지도 마커의 단지 상세를 연다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository)
    fireEvent.click(screen.getByRole('button', { name: '초기 영역 알림' }))
    await screen.findByRole('button', { name: '서울가람 행복주택 지도 마커 선택' })
    openAnnouncements()
    const announcementPanel = await screen.findByRole('region', {
      name: '공고 목록',
    })
    const scroll = announcementPanel.querySelector<HTMLElement>(
      '.housing-results__scroll',
    )
    if (scroll === null) {
      throw new Error('공고 목록 scroll container를 찾을 수 없습니다.')
    }
    scroll.scrollTop = 120
    fireEvent.click(screen.getByRole('button', { name: /단지 목록 보기$/ }))
    openAnnouncements()
    expect(scroll.scrollTop).toBe(120)

    fireEvent.click(within(
      screen.getByRole('region', { name: '공공임대주택 지도' }),
    ).getByRole('button', { name: '서울가람 행복주택 지도 마커 선택' }))

    expect(screen.getByRole('button', { name: '공고 목록' }))
      .toHaveAttribute('aria-expanded', 'true')
    expect(await screen.findByRole('complementary', {
      name: '서울가람 행복주택 단지 상세 정보',
    })).toBeVisible()
  })
})

/** PC에서는 지역을 고르기 전부터 공고 목록이 열려 있다. 닫혀 있을 때만 메뉴를 누른다. */
function openAnnouncements() {
  const menu = screen.getByRole('button', { name: '공고 목록' })
  if (menu.getAttribute('aria-expanded') !== 'true') fireEvent.click(menu)
}

function applyProvinceFilter(provinceCode: string) {
  fireEvent.click(screen.getByRole('button', { name: '지역 필터 열기' }))
  const detailFilter = screen.getByRole('region', { name: '지역' })
  fireEvent.click(within(detailFilter).getByRole('radio', {
    name: provinceCode === '41' ? '경기' : provinceCode === '11' ? '서울' : provinceCode === '26' ? '부산' : '전체',
  }))
  fireEvent.keyDown(document, { key: 'Escape' })
}

describe('상세 고유 주소', () => {
  function AddressProbe() {
    const location = useLocation()
    const navigate = useNavigate()
    return <>
      <output data-testid="address-path">{location.pathname}</output>
      <output data-testid="address-search">{location.search}</output>
      <button type="button" onClick={() => navigate(-1)}>주소 뒤로</button>
    </>
  }

  function renderAddressExplorer(initialEntry: string, configure?: (repository: ReturnType<typeof createRepository>) => void) {
    const repository = createRepository()
    configure?.(repository)
    const explorer = <PublicHousingExplorer repository={repository} mapRepository={repository} regionRepository={createRegionRepository()} />
    render(<MemoryRouter initialEntries={[initialEntry]}><Routes>
      <Route path="/explore" element={explorer} />
      <Route path="/complexes/:complexId" element={explorer} />
      <Route path="/announcements/:announcementId" element={explorer} />
      <Route path="/regions/:regionCode" element={explorer} />
    </Routes><AddressProbe /></MemoryRouter>)
    return repository
  }

  it('상세를 열면 주소창이 상세 주소로 바뀌고 닫거나 뒤로가면 지도 주소로 돌아가며 필터는 유지한다', async () => {
    renderAddressExplorer('/explore?boundaryRegionCode=11&complexRentalTypes=HAPPY_HOUSING')
    const searchbox = screen.getByRole('searchbox')
    fireEvent.click(await screen.findByRole('button', { name: '서울가람 행복주택 단지 상세 보기' }))
    await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })
    expect(screen.getByTestId('address-path')).toHaveTextContent('/complexes/17')
    const detailSearch = new URLSearchParams(screen.getByTestId('address-search').textContent ?? '')
    expect(detailSearch.get('complexRentalTypes')).toBe('HAPPY_HOUSING')
    expect(detailSearch.has('complexId')).toBe(false)
    // 같은 지도 화면 안의 이동이라 화면을 다시 만들지 않는다.
    expect(screen.getByRole('searchbox')).toBe(searchbox)

    fireEvent.click(screen.getByRole('button', { name: '단지 상세 닫기' }))
    await waitFor(() => expect(screen.getByTestId('address-path')).toHaveTextContent('/explore'))
    expect(new URLSearchParams(screen.getByTestId('address-search').textContent ?? '').get('complexRentalTypes')).toBe('HAPPY_HOUSING')
    expect(screen.queryByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })).not.toBeInTheDocument()

    fireEvent.click(await screen.findByRole('button', { name: '서울가람 행복주택 단지 상세 보기' }))
    await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })
    fireEvent.click(screen.getByRole('button', { name: '주소 뒤로' }))
    await waitFor(() => expect(screen.getByTestId('address-path')).toHaveTextContent('/explore'))
    await waitFor(() => expect(screen.queryByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })).not.toBeInTheDocument())
  })

  it('지역 주소로 들어오면 주소를 유지한 채 그 지역 단지를 보여 주고 상세에서 돌아오면 지역 주소로 돌아온다', async () => {
    renderAddressExplorer('/regions/11')
    await screen.findByRole('button', { name: '서울가람 행복주택 단지 상세 보기' })
    expect(screen.getByTestId('address-path')).toHaveTextContent('/regions/11')
    expect(new URLSearchParams(screen.getByTestId('address-search').textContent ?? '').has('boundaryRegionCode')).toBe(false)

    fireEvent.click(screen.getByRole('button', { name: '서울가람 행복주택 단지 상세 보기' }))
    await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })
    expect(screen.getByTestId('address-path')).toHaveTextContent('/complexes/17')
    fireEvent.click(screen.getByRole('button', { name: '주소 뒤로' }))
    await waitFor(() => expect(screen.getByTestId('address-path')).toHaveTextContent('/regions/11'))
  })

  it('데스크톱에서 모집 중 공고 주소로 들어오면 모집 중 목록을 펼치고 그 공고를 선택 표시한다', async () => {
    const repository = renderAddressExplorer('/announcements/201', (target) => {
      target.findAnnouncementDetail.mockResolvedValue({ ...announcementDetail(), listPhase: 'RECRUITING' })
    })
    const list = await screen.findByRole('region', { name: '공고 목록' })
    await waitFor(() => expect(list.querySelector('[aria-current="true"]')).not.toBeNull())
    expect(repository.findAnnouncementPage).toHaveBeenCalledWith(null, LARGEST_PAGE_SIZE, expect.anything(),
      expect.objectContaining({ applicationStatuses: ['BEFORE_APPLICATION', 'APPLYING'] }))
    expect(screen.getByTestId('address-path')).toHaveTextContent('/announcements/201')
    expect(screen.getByTestId('address-search')).not.toHaveTextContent('announcementTab')
  })

  it('접수마감 공고에서 다른 공고를 찾아도 접수중 목록에서 맞는 공고만 보인다', async () => {
    const repository = createRepository()
    repository.findAnnouncementDetail.mockResolvedValue({ ...announcementDetail(), listPhase: 'CLOSED' })
    const explorer = <PublicHousingExplorer repository={repository} mapRepository={repository} regionRepository={createRegionRepository()} />
    render(<ConditionsContext value={mismatchedMember(true)}><MemoryRouter initialEntries={['/announcements/201']}><Routes>
      <Route path="/explore" element={explorer} /><Route path="/announcements/:announcementId" element={explorer} />
    </Routes><AddressProbe /></MemoryRouter></ConditionsContext>)
    await waitFor(() => expect(screen.getByTestId('address-search')).toHaveTextContent('announcementTab=closed'))
    const list = screen.getByRole('region', { name: '공고 목록' })
    await within(list).findByRole('button', { name: /공고 상세 보기$/ })
    fireEvent.click(await screen.findByRole('button', { name: '나에게 맞는 다른 공고 찾기' }))
    expect(await within(list).findByText('모두 내 조건에 맞는 공고예요')).toBeVisible()
  })

  it('데스크톱에서 접수마감 공고 주소로 들어오면 접수마감 탭을 펼치고 주소에 탭을 남긴다', async () => {
    const repository = renderAddressExplorer('/announcements/201', (target) => {
      target.findAnnouncementDetail.mockResolvedValue({ ...announcementDetail(), listPhase: 'CLOSED' })
    })
    await screen.findByRole('region', { name: '공고 목록' })
    await waitFor(() => expect(repository.findAnnouncementPage).toHaveBeenLastCalledWith(null, 20, expect.anything(),
      expect.objectContaining({ applicationStatuses: ['CLOSED'], sort: 'CLOSED_RECENT' })))
    expect(screen.getByTestId('address-path')).toHaveTextContent('/announcements/201')
    expect(screen.getByTestId('address-search')).toHaveTextContent('announcementTab=closed')
    // 모집 중 탭을 먼저 불러왔다가 바꾸지 않는다.
    expect(repository.findAnnouncementPage).toHaveBeenCalledOnce()
  })

  it.each(['RECRUITING', 'CLOSED'] as const)('데스크톱에서 %s 공고 주소로 들어오면 목록과 상세가 한 번에 나온다', async (listPhase) => {
    const listWhenDetailAppears: (string | null)[] = []
    const observer = new MutationObserver(() => {
      // 응답이 늦으면 불러오는 중이라는 안내가 먼저 나온다. 상세 내용이 나온 순간만 본다.
      if (document.querySelector('.housing-detail-layer')?.textContent?.includes('공고 핵심 정보')) listWhenDetailAppears.push(document.querySelector('#housing-list-page')!.getAttribute('aria-hidden'))
    })
    observer.observe(document.body, { childList: true, subtree: true })
    try {
      renderAddressExplorer('/announcements/201', (target) => {
        target.findAnnouncementDetail.mockResolvedValue({ ...announcementDetail(), listPhase })
      })
      await screen.findByRole('region', { name: '공고 목록' })
      expect(listWhenDetailAppears[0]).toBe('false')
    } finally { observer.disconnect() }
  })

  it.each(['NONE', undefined])('목록 탭이 %s인 공고 주소로 들어오면 목록을 펼치지 않는다', async (listPhase) => {
    const repository = renderAddressExplorer('/announcements/201', (target) => {
      target.findAnnouncementDetail.mockResolvedValue({ ...announcementDetail(), listPhase })
    })
    await screen.findByRole('complementary', { name: '성남 청년 행복주택 입주자 모집 공고 상세 정보' })
    expect(screen.queryByRole('region', { name: '공고 목록' })).not.toBeInTheDocument()
    expect(repository.findAnnouncementPage).not.toHaveBeenCalled()
  })

  it('모바일에서는 공고 주소로 들어와도 목록을 펼치지 않고 상세를 먼저 보여 준다', async () => {
    vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === '(max-width: 767px)' || query === '(max-width: 1023px)' }))
    try {
      const repository = renderAddressExplorer('/announcements/201', (target) => {
        target.findAnnouncementDetail.mockResolvedValue({ ...announcementDetail(), listPhase: 'RECRUITING' })
      })
      await screen.findByRole('region', { name: '성남 청년 행복주택 입주자 모집 공고 상세 내용' })
      expect(repository.findAnnouncementPage).not.toHaveBeenCalled()
    } finally {
      vi.unstubAllGlobals()
    }
  })

  it('공고 상세 주소로 바로 들어오면 공고 상세를 연다', async () => {
    const repository = renderAddressExplorer('/announcements/201')
    await screen.findByRole('complementary', { name: '성남 청년 행복주택 입주자 모집 공고 상세 정보' })
    expect(repository.findAnnouncementDetail).toHaveBeenCalledWith('201', expect.anything())
    expect(screen.getByTestId('address-path')).toHaveTextContent('/announcements/201')
  })
})

function renderExplorer(
  repository: PublicHousingRepository & HousingMapRepository,
  initialEntry = '/',
  integratedSearchRepository?: IntegratedSearchRepository,
  regionRepository = createRegionRepository(),
  mapRepository: HousingMapRepository = repository,
  boundaryRepository?: RegionBoundaryRepository,
) {
  return render(
    <MemoryRouter initialEntries={[initialEntry]}>
      <PublicHousingExplorer
        boundaryRepository={boundaryRepository}
        mapRepository={mapRepository}
        regionRepository={regionRepository}
        repository={separateUnplacedLookup(repository)}
        searchRepository={integratedSearchRepository}
      />
      <LocationSearch />
    </MemoryRouter>,
  )
}

/** 단지 목록과 검색에 덧붙일 모집 공고를 묻는 조회. 공고 목록의 조회와 달리 접수중을 앞에 적는다. */
function isRecruitingLookup([, , , filters]: Parameters<PublicHousingRepository['findAnnouncementPage']>) {
  return filters?.applicationStatuses?.[0] === 'APPLYING'
}

/** 단지 목록이 따로 묻는 '지도에 없는 공고' 조회를 공고 목록의 호출 횟수·순서와 나눈다. */
function separateUnplacedLookup<T extends PublicHousingRepository>(repository: T, unplaced: AnnouncementListItem[] = []): T {
  return { ...repository, findAnnouncementPage: (...args: Parameters<PublicHousingRepository['findAnnouncementPage']>) => isRecruitingLookup(args)
    ? Promise.resolve({ ...announcementPage(), items: unplaced }) : repository.findAnnouncementPage(...args) }
}

function renderSearchedExplorer(...args: Parameters<typeof renderExplorer>) {
  const url = new URL(args[1] ?? '/', 'http://localhost')
  if (!url.searchParams.has('boundaryRegionCode')) url.searchParams.set('boundaryRegionCode', '11')
  args[1] = `${url.pathname}${url.search}${url.hash}`
  return renderExplorer(...args)
}

function createRegionRepository(): PublicHousingRegionRepository {
  return {
    search: vi.fn().mockImplementation((keyword: string) => Promise.resolve(
      TEST_REGIONS.filter(({ provinceName }) => provinceName === keyword),
    )),
  }
}

function searchRepository(
  results: readonly SearchResultItem[],
  regions: readonly SearchResultItem[],
): IntegratedSearchRepository {
  const response: IntegratedSearchResponse = {
    subwayStations: results.filter(({ type }) => type === 'SUBWAY_STATION'),
    announcements: results.filter(({ type }) => type === 'ANNOUNCEMENT'),
    complexes: results.filter(({ type }) => type === 'COMPLEX'),
    failures: [],
    hasNext: false,
    page: 0,
    query: '서울',
    regions,
    size: 8,
    totalCount: null,
  }
  return { search: vi.fn().mockResolvedValue(response) }
}

function searchItem(
  type: SearchResultItem['type'],
  id: string,
  title: string,
  latitude: number | null,
  longitude: number | null,
): SearchResultItem {
  return {
    applicationStatus: null,
    id,
    latitude,
    longitude,
    publishedAt: null,
    regionCode: type === 'REGION' ? id : null,
    subtitle: '서울특별시',
    title,
    type,
  }
}

function LocationPath() {
  const location = useLocation()
  return <output data-testid="location-path">{location.pathname}{location.search}</output>
}

function LocationSearch() {
  const location = useLocation()
  const navigate = useNavigate()
  return (
    <div>
      <output data-testid="location-search">{location.search}</output>
      <output data-testid="location-hash">{location.hash}</output>
      <output data-testid="location-key">{location.key}</output>
      <output data-testid="location-state">
        {JSON.stringify(location.state)}
      </output>
      <button type="button" onClick={() => navigate(-1)}>브라우저 뒤로</button>
      <button type="button" onClick={() => navigate(1)}>브라우저 앞으로</button>
      <button
        type="button"
        onClick={() => navigate({
          hash: location.hash,
          pathname: location.pathname,
          search: location.search,
        }, {
          replace: true,
          state: { source: 'shared-state' },
        })}
      >
        공유 상태 설정
      </button>
      <button type="button" onClick={() => navigate('/?complexId=18')}>
        단지 18 직접 열기
      </button>
    </div>
  )
}

function FakeNaverMap({
  aggregateMarkers = [],
  animateMarkerEntry = true,
  regionBoundary,
  cameraTarget,
  cameraRequestId,
  currentLocation,
  dataBusy = false,
  markers = [],
  onAggregateMarkerSelect,
  onBackgroundSelect,
  onMarkerHighlight,
  onMarkerSelect,
  onTransitionInterrupt,
  onUserInteraction,
  onViewportChange,
  transitioning = false,
}: NaverMapProps) {
  const [, setRevision] = useState(0)
  const currentCameraRef = useRef({ ...INITIAL_CENTER, zoom: 14 })
  const currentBoundsRef = useRef(INITIAL_BOUNDS)
  const appliedRequestRef = useRef<number | undefined>(undefined)
  if (cameraTarget && (appliedRequestRef.current !== cameraRequestId
    || appliedRequestRef.current === undefined)) {
    appliedRequestRef.current = cameraRequestId
    currentCameraRef.current = {
      latitude: cameraTarget.latitude,
      longitude: cameraTarget.longitude,
      zoom: cameraTarget.zoom ?? currentCameraRef.current.zoom,
    }
    currentBoundsRef.current = cameraTarget.bounds ?? boundsAt(cameraTarget.latitude, cameraTarget.longitude)
  }
  const currentCamera = currentCameraRef.current
  function reportViewport(bounds: MapBounds, center: typeof INITIAL_CENTER, zoom: number) {
    currentBoundsRef.current = bounds
    currentCameraRef.current = { ...center, zoom }
    setRevision((current) => current + 1)
    onViewportChange?.({ bounds, center, zoom })
  }

  return (
    <section
      className="map-surface"
      aria-label="공공임대주택 지도"
      aria-busy={dataBusy}
      data-animate-marker-entry={String(animateMarkerEntry)}
      data-transitioning={String(transitioning)}
    >
      <output>카메라 {currentCamera.latitude},{currentCamera.longitude}</output>
      <output data-testid="map-current-location">{currentLocation ? `${currentLocation.latitude},${currentLocation.longitude}` : 'none'}</output>
      <output data-testid="map-boundary">{regionBoundary?.regionCode ?? 'none'}</output>
      <output data-testid="map-camera-padding">{JSON.stringify(cameraTarget?.boundsPadding)}</output>
      <output data-testid="map-camera-offset">{JSON.stringify(cameraTarget?.screenOffset)}</output>
      <output data-testid="map-camera-max-zoom">{cameraTarget?.boundsMaxZoom}</output>
      <output data-testid="map-camera-bounds">{JSON.stringify(currentBoundsRef.current)}</output>
      <output data-testid="map-camera-zoom">{currentCamera.zoom}</output>
      <output data-testid="map-camera-request">{cameraRequestId}</output>
      <button type="button" onClick={() => onUserInteraction?.()}>지도 직접 조작</button>
      <button type="button" onClick={() => onBackgroundSelect?.()}>지도 바탕 누르기</button>
      <button
        type="button"
        onClick={() => onTransitionInterrupt?.()}
      >
        지도 전환 중단
      </button>
      <button type="button" onClick={() => reportViewport(INITIAL_BOUNDS, INITIAL_CENTER, 14)}>
        초기 영역 알림
      </button>
      <button type="button" onClick={() => reportViewport(NEXT_BOUNDS, NEXT_CENTER, 14)}>
        다음 영역 알림
      </button>
      <button type="button" onClick={() => reportViewport(JITTERED_INITIAL_BOUNDS, INITIAL_CENTER, 14)}>
        미세 이동 영역 알림
      </button>
      <button type="button" onClick={() => reportViewport(INITIAL_BOUNDS, PRECISION_CENTER, 14.256)}>
        정밀 영역 알림
      </button>
      <button type="button" onClick={() => reportViewport(
        currentBoundsRef.current, currentCameraRef.current, currentCameraRef.current.zoom,
      )}>
        현재 카메라 idle
      </button>
      <button type="button" onClick={() => reportViewport({
        southWestLat: 36, southWestLng: 125, northEastLat: 38, northEastLng: 128,
      }, { latitude: 37, longitude: 126.5 }, 14)}>
        넓은 영역 알림
      </button>
      <button type="button" onClick={() => reportViewport(KOREA_TEST_BOUNDS, { latitude: 36, longitude: 128 }, 7)}>
        전국 영역 알림
      </button>
      {markers.map((marker) => (
        <button
          key={`complex-${marker.id}`}
          className="housing-map-marker"
          type="button"
          data-complex-id={marker.id}
          data-highlighted={marker.highlighted || undefined}
          data-map-complex-marker="true"
          data-selected={marker.selected || undefined}
          data-agency-label={marker.agencyLabel}
          data-rental-type-label={marker.rentalTypeLabel}
          data-deposit-label={marker.deposit
            ? `${marker.deposit.digits}${marker.deposit.unit}~` : '공고문 확인'}
          data-monthly-rent-label={marker.monthlyRent
            ? `${marker.monthlyRent.digits}${marker.monthlyRent.unit}~` : '공고문 확인'}
          onMouseEnter={() => onMarkerHighlight?.(marker.id)}
          onMouseLeave={() => onMarkerHighlight?.(null)}
          onFocus={() => onMarkerHighlight?.(marker.id)}
          onBlur={() => onMarkerHighlight?.(null)}
          onClick={() => {
            onMarkerSelect?.(marker.id)
            setRevision((current) => current + 1)
          }}
        >
          {marker.name} 지도 마커 선택
        </button>
      ))}
      {aggregateMarkers.map((marker) => (
        <button
          key={`aggregate-${marker.groupKey}`}
          type="button"
          onClick={() => onAggregateMarkerSelect?.(marker)}
        >
          {marker.groupLabel} {marker.uniqueComplexCount}곳 지역 마커 선택
        </button>
      ))}
    </section>
  )
}

function boundsAt(latitude: number, longitude: number): MapBounds {
  return {
    southWestLat: latitude - 0.06,
    southWestLng: longitude - 0.1,
    northEastLat: latitude + 0.06,
    northEastLng: longitude + 0.1,
  }
}

function currentSearch() {
  return Object.fromEntries(new URLSearchParams(screen.getByTestId('location-search').textContent ?? ''))
}

function expectCurrentSearch(expected: Record<string, string>) {
  const search = screen.getByTestId('location-search').textContent ?? ''
  expect(Object.fromEntries(new URLSearchParams(search))).toEqual(expected)
}

function createRepository(): PublicHousingRepository & HousingMapRepository & {
  findAnnouncementDetail: ReturnType<typeof vi.fn>
  findAnnouncementPage: ReturnType<typeof vi.fn>
  findComplexDetail: ReturnType<typeof vi.fn>
  findComplexPage: ReturnType<typeof vi.fn>
  findMap: ReturnType<typeof vi.fn>
} {
  return {
    findAnnouncementDetail: vi.fn().mockResolvedValue(announcementDetail()),
    findAnnouncementPage: vi.fn().mockResolvedValue(announcementPage()),
    findComplexDetail: vi.fn().mockResolvedValue(complexDetail()),
    findComplexPage: vi.fn().mockResolvedValue(complexPage()),
    findMap: vi.fn().mockResolvedValue(individualMapResult()),
  }
}

function createMapRepository(result: HousingMapAggregateResult
  | HousingMapIndividualResult): HousingMapRepository & {
    findMap: ReturnType<typeof vi.fn>
  } {
  return { findMap: vi.fn().mockResolvedValue(result) }
}

function aggregateMapResult(): HousingMapAggregateResult {
  return {
    nodes: [{
      expansionZoom: 7,
      groupKey: 'SEOUL',
      groupLabel: '서울',
      latitude: 37.5665,
      longitude: 126.978,
      nextStage: 2,
      type: 'AGGREGATE',
      uniqueComplexCount: 3,
    }],
    policyVersion: '2026-09-03',
    regionDatasetVersion: '2026-09-03',
    representation: 'AGGREGATE',
    resolvedStage: 1,
  }
}

function individualMapResult(
  complexes: readonly MapComplex[] = [mapComplex()],
): HousingMapIndividualResult {
  return {
    nodes: complexes.map((complex) => ({ ...complex, type: 'INDIVIDUAL' })),
    policyVersion: '2026-09-03',
    regionDatasetVersion: '2026-09-03',
    representation: 'INDIVIDUAL',
    resolvedStage: 4,
  }
}

function announcementDetail(): AnnouncementDetail {
  return {
    agency: { code: 'LH', name: '한국토지주택공사' },
    announcementId: '201',
    applicationEndAt: '2026-08-30',
    applicationStartAt: '2026-08-28',
    applicationStatus: 'APPLYING',
    attachments: [],
    competition: null,
    supplyConfirmed: true,
    correctionOrCancellationReason: null,
    dDay: 2,
    documentLinkUrl: 'https://example.com/announcements/201',
    publicationType: 'ORIGINAL',
    publishedAt: '2026-08-20',
    raw: {} as RawAnnouncementDetail,
    receptionPlaces: [],
    recruitmentType: 'NEW',
    regionNames: ['경기도 성남시'],
    rentalType: 'HAPPY_HOUSING',
    schedules: [],
    supplyComplexCount: 1,
    supplyHouseholdCount: 75,
    supplyRows: [{
      complex: {
        address: '서울특별시 중구 세종대로 110',
        complexId: '17',
        latitude: 37.5,
        longitude: 126.9,
        name: '서울가람 행복주택',
        overviewImageUrl: null,
        totalHouseholdCount: 100,
      },
      housingType: {
        exclusiveArea: 36.12,
        floorPlan3dImageUrl: null,
        floorPlanImageUrl: null,
        housingTypeId: '301',
        name: '36A',
        supplyArea: 48.2,
      },
      occupancyExpectedYearMonth: '2026-12',
      sourceComplexName: '서울가람 행복주택',
      sourceHousingTypeName: '36A',
      supplyRowId: '401',
      supplyType: 'NEW',
      targets: [],
      totalSupplyHouseholdCount: 75,
    }],
    targets: ['청년'],
    title: '성남 청년 행복주택 입주자 모집 공고',
    viewCount: 614,
    winnerAnnouncementAt: '2026-09-10',
  }
}

function announcementPage(): AnnouncementPage {
  const item = announcementListItem()
  const raw: RawAnnouncementPage = {
    hasNext: false,
    items: [item.raw],
    nextCursor: null,
  }
  return { hasNext: false, items: [item], nextCursor: null, raw }
}

function announcementListItem(): AnnouncementListItem {
  const raw: RawAnnouncementListItem = {
    actualCompetitionRate: null,
    agency: { code: 'LH', name: '한국토지주택공사' },
    announcementId: 201,
    applicationEndAt: '2026-08-30',
    applicationStartAt: '2026-08-28',
    applicationStatus: 'APPLYING',
    dDay: 2,
    predictedCompetitionRate: null,
    publicationType: 'ORIGINAL',
    publishedAt: '2026-08-20',
    recruitmentType: 'NEW',
    regionNames: ['경기도 성남시'],
    rentalType: 'HAPPY_HOUSING',
    supplyComplexCount: 2,
    supplyHouseholdCount: 75,
    thumbnailImageUrl: null,
    title: '성남 청년 행복주택 입주자 모집 공고',
    viewCount: 614,
  }
  return { ...raw, announcementId: '201', calendarEvents: [], supplyConfirmed: true, raw }
}

function complexDetail(): ComplexDetail {
  const raw = {} as RawComplexDetail
  return {
    address: {
      latitude: 37.5,
      longitude: 126.9,
      regionName: '서울특별시 중구',
      roadAddress: '서울특별시 중구 세종대로 110',
    },
    agency: { code: 'LH', name: '한국토지주택공사' },
    buildingType: 'APARTMENT',
    completionDate: '2020-01-01',
    complexId: '17',
    corridorType: 'STAIR',
    currentAnnouncements: [{
      actualCompetitionRate: null,
      announcementId: '201',
      applicationEndAt: '2026-08-30',
      applicationStartAt: '2026-08-28',
      applicationStatus: 'APPLYING',
      dDay: 2,
      publicationType: 'ORIGINAL',
      targets: ['청년'],
      title: '성남 청년 행복주택 입주자 모집 공고',
      supplyConfirmed: true,
    }],
    hasElevator: true,
    heatingType: 'INDIVIDUAL',
    housingTypes: [],
    images: [],
    moveOutCountLastYear: 7,
    name: '서울가람 행복주택',
    overviewImageUrl: null,
    raw,
    rentalType: 'HAPPY_HOUSING',
    totalHouseholdCount: 100,
    totalParkingCount: 80,
    depositMin: 50_000_000,
    depositMax: 70_000_000,
    monthlyRentMin: 200_000,
    monthlyRentMax: 300_000,
  }
}

function complexPage(): ComplexPage {
  const rawItem = rawComplexListItem()
  const raw: RawComplexPage = {
    hasNext: false,
    items: [rawItem],
    nextCursor: null,
  }
  return {
    hasNext: false,
    items: [complexListItem(rawItem)],
    nextCursor: null,
    raw,
  }
}

function complexPageWithNext(): ComplexPage {
  const page = complexPage()
  return {
    ...page,
    hasNext: true,
    nextCursor: 'cursor-2',
    raw: {
      ...page.raw,
      hasNext: true,
      nextCursor: 'cursor-2',
    },
  }
}

function complexPageFor(complexId: number, name: string): ComplexPage {
  const rawItem = {
    ...rawComplexListItem(),
    complexId,
    name,
  }
  const raw: RawComplexPage = {
    hasNext: false,
    items: [rawItem],
    nextCursor: null,
  }
  return {
    hasNext: false,
    items: [complexListItem(rawItem)],
    nextCursor: null,
    raw,
  }
}

function complexListItem(raw: RawComplexListItem): ComplexListItem {
  return {
    agency: raw.agency,
    complexId: String(raw.complexId),
    depositMax: raw.depositMax,
    depositMin: raw.depositMin,
    exclusiveAreaMax: raw.exclusiveAreaMax,
    exclusiveAreaMin: raw.exclusiveAreaMin,
    monthlyRentMax: raw.monthlyRentMax,
    monthlyRentMin: raw.monthlyRentMin,
    name: raw.name,
    raw,
    regionName: raw.regionName,
    rentalType: raw.rentalType,
    representativeAnnouncement: {
      announcementId: '117',
      applicationEndAt: '2026-08-30',
      applicationStatus: 'APPLYING',
      dDay: 2,
      publicationType: 'ORIGINAL',
    },
    thumbnailImageUrl: null,
  }
}

function rawComplexListItem(): RawComplexListItem {
  return {
    agency: { code: 'LH', name: '한국토지주택공사' },
    complexId: 17,
    depositMax: 70_000_000,
    depositMin: 50_000_000,
    exclusiveAreaMax: 44.87,
    exclusiveAreaMin: 36.12,
    monthlyRentMax: 300_000,
    monthlyRentMin: 200_000,
    name: '서울가람 행복주택',
    regionName: '서울특별시 중구',
    rentalType: 'HAPPY_HOUSING',
    representativeAnnouncement: {
      announcementId: 117,
      applicationEndAt: '2026-08-30',
      applicationStatus: 'APPLYING',
      dDay: 2,
      publicationType: 'ORIGINAL',
    },
    thumbnailImageUrl: null,
  }
}

function mapComplex(): MapComplex {
  const raw: RawMapComplex = {
    agency: { code: 'LH', name: '한국토지주택공사' },
    complexId: 17,
    depositMax: 70_000_000,
    depositMin: 50_000_000,
    exclusiveAreaMax: 44.87,
    exclusiveAreaMin: 36.12,
    latitude: 37.56,
    longitude: 126.98,
    monthlyRentMax: 300_000,
    monthlyRentMin: 200_000,
    name: '서울가람 행복주택',
    rentalType: 'HAPPY_HOUSING',
  }
  return {
    ...raw,
    complexId: '17',
    raw,
  }
}

function mapComplexFor(complexId: number, name: string): MapComplex {
  const current = mapComplex()
  const raw = { ...current.raw, complexId, name }
  return {
    ...current,
    complexId: String(complexId),
    name,
    raw,
  }
}

function createDeferred<T>() {
  let resolvePromise: (value: T) => void = () => {
    throw new Error('Promise resolve 함수가 준비되지 않았습니다.')
  }
  let rejectPromise: (reason: unknown) => void = () => {
    throw new Error('Promise reject 함수가 준비되지 않았습니다.')
  }
  const promise = new Promise<T>((resolve, reject) => {
    resolvePromise = resolve
    rejectPromise = reject
  })
  return { promise, resolve: resolvePromise, reject: rejectPromise }
}

describe('PublicHousingExplorer 지도 영역 거리뷰', () => {
  const initialization = {
    searchPosition: { latitude: 37.5, longitude: 126.9 },
    lookAtPosition: { latitude: 37.5001, longitude: 126.9001 }, tilt: 0, fov: 90,
  }
  let events: StreetViewEvent[] = []

  beforeEach(() => {
    events = []
    vi.spyOn(streetViewApi, 'getStreetViewConfiguration').mockImplementation(async complexId => ({
      complexId, provider: 'NAVER', enabled: true, disabledReason: null, policyRevision: 3, initialization,
    }))
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, request) => {
      const url = String(input)
      if (url.endsWith('/api/auth/csrf')) return Response.json({ token: 'test-csrf', headerName: 'X-CSRF-TOKEN' })
      if (url.endsWith('/api/v1/street-view/events') && request?.method === 'POST' && typeof request.body === 'string') {
        events.push(JSON.parse(request.body) as StreetViewEvent)
        return new Response(null, { status: 204 })
      }
      throw new Error(`Unexpected integration request: ${url}`)
    })
  })

  async function openStreetView(name = '서울가람 행복주택') {
    const button = await screen.findByRole('button', { name: `${name} 주변 거리뷰 보기` })
    await waitFor(() => expect(button).toHaveAttribute('aria-disabled', 'false'))
    const previousStarts = events.filter(event => event.type === 'STARTED').length
    fireEvent.click(button)
    const frame = await screen.findByTitle<HTMLIFrameElement>('네이버 단지 주변 거리뷰')
    await waitFor(() => expect(events.filter(event => event.type === 'STARTED')).toHaveLength(previousStarts + 1))
    const attemptId = events.filter(event => event.type === 'STARTED').at(-1)?.attemptId
    if (!attemptId) throw new Error('Missing street-view attempt')
    const source = frame.contentWindow
    const send = (payload: Record<string, unknown>) => {
      fireEvent(window, new MessageEvent('message', {
        origin: window.location.origin, source,
        data: { channel: STREET_VIEW_CHANNEL, version: STREET_VIEW_VERSION, attemptId, ...payload },
      }))
    }
    return { button, frame, attemptId, send }
  }

  async function expectCancellation(attemptId: string, reasonCode: 'USER_CLOSED' | 'TARGET_CHANGED') {
    await waitFor(() => expect(events.filter(event => event.attemptId === attemptId)).toEqual([
      expect.objectContaining({ type: 'STARTED' }),
      expect.objectContaining({ type: 'CANCELLED', reasonCode }),
    ]))
  }

  it('열기와 지도 복귀가 지도·상세·목록 DOM, 카메라와 스크롤, URL·이력 키를 보존한다', async () => {
    const repository = createRepository()
    renderSearchedExplorer(repository, '/?complexId=17', searchRepository([], []))
    const detail = await screen.findByRole('region', { name: '서울가람 행복주택 단지 상세 내용' })
    const list = await screen.findByRole('region', { name: '단지 목록' })
    await within(list).findByRole('article', { name: '서울가람 행복주택' })
    const scroll = list.querySelector<HTMLElement>('.housing-results__scroll')
    if (!scroll) throw new Error('Missing list scroll area')
    const map = screen.getByRole('region', { name: '공공임대주택 지도' })
    const camera = map.querySelector('output')?.textContent
    const cameraRequest = screen.getByTestId('map-camera-request').textContent
    const zoom = screen.getByTestId('map-camera-zoom').textContent
    const query = screen.getByTestId('location-search').textContent
    const key = screen.getByTestId('location-key').textContent
    detail.scrollTop = 190
    scroll.scrollTop = 280

    const view = await openStreetView()
    expect(screen.getByRole('region', { name: '단지 주변 거리뷰' })).toBeVisible()
    expect(screen.getByRole('button', { name: '지도 보기' })).toHaveFocus()
    expect(view.button).toHaveAttribute('aria-pressed', 'true')
    expect(map.closest('.housing-map-base')).toHaveAttribute('inert')
    expect(map.closest('.housing-map-base')).toHaveAttribute('aria-hidden', 'true')
    expect(list.isConnected).toBe(true)
    expect(list.closest('.housing-results')).toHaveAttribute('inert')
    expect(screen.getByRole('region', { name: '서울가람 행복주택 단지 상세 내용' })).toBe(detail)
    view.send({ type: 'PHASE', phase: 'PANORAMA' })
    view.send({ type: 'READY', aligned: true })
    view.send({ type: 'LOCATION', photodate: '2026-09-08' })
    view.send({ type: 'MARKER_STATUS', status: 'ATTACHED' })
    fireEvent.click(screen.getByRole('button', { name: '지도 보기' }))

    expect(screen.queryByRole('region', { name: '단지 주변 거리뷰' })).not.toBeInTheDocument()
    expect(screen.getByRole('region', { name: '공공임대주택 지도' })).toBe(map)
    expect(screen.getByRole('region', { name: '단지 목록' })).toBe(list)
    expect(screen.getByRole('region', { name: '서울가람 행복주택 단지 상세 내용' })).toBe(detail)
    expect(map.querySelector('output')?.textContent).toBe(camera)
    expect(screen.getByTestId('map-camera-request').textContent).toBe(cameraRequest)
    expect(screen.getByTestId('map-camera-zoom').textContent).toBe(zoom)
    expect(detail.scrollTop).toBe(190)
    expect(scroll.scrollTop).toBe(280)
    expect(screen.getByTestId('location-search').textContent).toBe(query)
    expect(screen.getByTestId('location-key').textContent).toBe(key)
    await waitFor(() => expect(view.button).toHaveFocus())
    expect(repository.findComplexDetail).toHaveBeenCalledOnce()
    expect(repository.findComplexPage).toHaveBeenCalledOnce()
    await waitFor(() => expect(events.map(event => event.type)).toEqual(['STARTED', 'READY']))
  })

  it('거리뷰에서 선택한 다른 목록을 유지하고 옛 목록·탭으로 되돌리지 않는다', async () => {
    renderSearchedExplorer(createRepository(), '/?complexId=17')
    await screen.findByRole('region', { name: '단지 목록' })
    const view = await openStreetView()
    const announcements = screen.getByRole('button', { name: '공고 목록' })
    announcements.focus()
    fireEvent.click(announcements)
    expect(screen.queryByTitle('네이버 단지 주변 거리뷰')).not.toBeInTheDocument()
    const list = await screen.findByRole('region', { name: '공고 목록' })
    expect(announcements).toHaveAttribute('aria-expanded', 'true')
    expect(announcements).toHaveFocus()
    expect(screen.queryByRole('region', { name: '단지 목록' })).not.toBeInTheDocument()
    await expectCancellation(view.attemptId, 'USER_CLOSED')
    const reopened = await openStreetView()
    fireEvent.click(reopened.button)
    expect(screen.getByRole('region', { name: '공고 목록' })).toBe(list)
    expect(announcements).toHaveAttribute('aria-expanded', 'true')
    await expectCancellation(reopened.attemptId, 'USER_CLOSED')
  })

  it('배경 지도의 idle과 지도 응답은 거리뷰를 닫거나 새 시도를 만들지 않는다', async () => {
    const repository = createRepository()
    renderExplorer(repository, '/?complexId=17')
    await screen.findByRole('region', { name: '서울가람 행복주택 단지 상세 내용' })
    const idle = screen.getByRole('button', { name: '현재 카메라 idle' })
    const initialKey = screen.getByTestId('location-key').textContent
    const view = await openStreetView()
    // This callback represents an SDK idle notification, not interaction with the inert map.
    fireEvent.click(idle)
    await waitFor(() => expect(repository.findMap).toHaveBeenCalledOnce())
    expect(screen.getByTestId('location-key').textContent).toBe(initialKey)
    expectCurrentSearch({ complexId: '17' })
    expect(screen.getByTitle('네이버 단지 주변 거리뷰')).toBe(view.frame)
    expect(view.button).toHaveAttribute('aria-pressed', 'true')
    expect(events.map(event => event.type)).toEqual(['STARTED'])
    fireEvent.click(view.button)
    await expectCancellation(view.attemptId, 'USER_CLOSED')
  })

  it('검색창 포커스·한 글자는 유지하고 실제 두 글자 검색 활성화에서 한 번 취소한다', async () => {
    renderExplorer(createRepository(), '/?complexId=17', searchRepository([], []))
    const view = await openStreetView()
    const search = screen.getByRole('searchbox')
    search.focus()
    expect(view.frame).toBeInTheDocument()
    fireEvent.change(search, { target: { value: '서' } })
    expect(view.frame).toBeInTheDocument()
    fireEvent.change(search, { target: { value: '서울' } })
    expect(view.frame).not.toBeInTheDocument()
    expect(search).toHaveFocus()
    expect(screen.getByRole('button', { name: '단지 상세 닫기' })).toBeInTheDocument()
    await expectCancellation(view.attemptId, 'USER_CLOSED')
    view.send({ type: 'READY', aligned: true })
    view.send({ type: 'MARKER_STATUS', status: 'UNAVAILABLE' })
    expect(screen.queryByRole('region', { name: '단지 주변 거리뷰' })).not.toBeInTheDocument()
    expect(events.filter(event => event.attemptId === view.attemptId)).toHaveLength(2)
  })

  it('상세 Escape와 iframe Escape는 거리뷰만 닫고 상세 X는 둘 다 닫는다', async () => {
    renderExplorer(createRepository(), '/?complexId=17')
    const detail = await screen.findByRole('complementary', { name: '서울가람 행복주택 단지 상세 정보' })
    const first = await openStreetView()
    fireEvent.keyDown(within(detail).getByRole('button', { name: '단지 상세 닫기' }), { key: 'Escape' })
    expect(first.frame).not.toBeInTheDocument()
    expect(detail).toBeInTheDocument()
    await expectCancellation(first.attemptId, 'USER_CLOSED')
    await waitFor(() => expect(first.button).toHaveFocus())

    const second = await openStreetView()
    second.send({ type: 'CLOSE_REQUEST' })
    expect(second.frame).not.toBeInTheDocument()
    expect(detail).toBeInTheDocument()
    await expectCancellation(second.attemptId, 'USER_CLOSED')

    const third = await openStreetView()
    fireEvent.click(within(detail).getByRole('button', { name: '단지 상세 닫기' }))
    expect(third.frame).not.toBeInTheDocument()
    expect(detail).not.toBeInTheDocument()
    expectCurrentSearch({})
    await expectCancellation(third.attemptId, 'USER_CLOSED')
  })

  it('직접 단지 경로 변경은 이전 시도를 취소하며 늦은 iframe 결과가 새 단지를 바꾸지 않는다', async () => {
    const repository = createRepository()
    repository.findComplexDetail.mockImplementation(async (complexId: string) => ({
      ...complexDetail(), complexId, name: complexId === '18' ? '새 단지' : '서울가람 행복주택',
    }))
    renderExplorer(repository, '/?complexId=17')
    const previous = await openStreetView()
    fireEvent.click(screen.getByRole('button', { name: '단지 18 직접 열기' }))
    await screen.findByRole('region', { name: '새 단지 단지 상세 내용' })
    expect(previous.frame).not.toBeInTheDocument()
    expect(previous.button).not.toHaveFocus()
    await expectCancellation(previous.attemptId, 'TARGET_CHANGED')
    const current = await openStreetView('새 단지')
    previous.send({ type: 'READY', aligned: true })
    previous.send({ type: 'LOCATION', photodate: '이전 촬영일' })
    previous.send({ type: 'MARKER_STATUS', status: 'UNAVAILABLE' })
    previous.send({ type: 'FAILED', phase: 'SDK', reasonCode: 'SDK_LOAD_FAILED' })
    expect(current.frame).toHaveAttribute('aria-hidden', 'true')
    expect(screen.getByText('거리뷰를 불러오는 중이에요.')).toBeVisible()
    expect(screen.queryByText(/이전 촬영일|출입구 위치 표시를 불러오지/)).not.toBeInTheDocument()
    current.send({ type: 'PHASE', phase: 'PANORAMA' })
    current.send({ type: 'READY', aligned: true })
    expect(current.frame).toHaveAttribute('aria-hidden', 'false')
    fireEvent.click(current.button)
    await waitFor(() => expect(events.filter(event => event.attemptId === current.attemptId).map(event => event.type)).toEqual(['STARTED', 'READY']))
    expect(events.filter(event => event.attemptId === previous.attemptId)).toHaveLength(2)
  })

  it('지역 초기화와 동일 단지 history 왕복에서 종료하며 거리뷰는 자동 복원하지 않는다', async () => {
    renderSearchedExplorer(createRepository(), '/?complexId=17')
    const detail = await screen.findByRole('region', { name: '서울가람 행복주택 단지 상세 내용' })
    const first = await openStreetView()
    fireEvent.click(screen.getByRole('button', { name: '지역 해제' }))
    expect(first.frame).not.toBeInTheDocument()
    expect(screen.getByRole('region', { name: '서울가람 행복주택 단지 상세 내용' })).toBe(detail)
    expectCurrentSearch({ complexId: '17' })
    await expectCancellation(first.attemptId, 'USER_CLOSED')

    const second = await openStreetView()
    fireEvent.click(screen.getByRole('button', { name: '브라우저 뒤로' }))
    expect(second.frame).not.toBeInTheDocument()
    expectCurrentSearch({ boundaryRegionCode: '11', complexId: '17' })
    expect(screen.getByRole('region', { name: '서울가람 행복주택 단지 상세 내용' })).toBe(detail)
    await expectCancellation(second.attemptId, 'USER_CLOSED')
    second.send({ type: 'READY', aligned: true })
    fireEvent.click(screen.getByRole('button', { name: '브라우저 앞으로' }))
    expectCurrentSearch({ complexId: '17' })
    expect(screen.queryByRole('region', { name: '단지 주변 거리뷰' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '서울가람 행복주택 주변 거리뷰 보기' })).toHaveAttribute('aria-pressed', 'false')
    expect(events.filter(event => event.attemptId === second.attemptId)).toHaveLength(2)
  })

  it('실행 정보 재조회 중 대상을 바꾸면 늦은 API 응답으로 이전 iframe을 시작하지 않는다', async () => {
    const repository = createRepository()
    repository.findComplexDetail.mockImplementation(async (complexId: string) => ({
      ...complexDetail(), complexId, name: complexId === '18' ? '새 단지' : '서울가람 행복주택',
    }))
    renderExplorer(repository, '/?complexId=17')
    const button = await screen.findByRole('button', { name: '서울가람 행복주택 주변 거리뷰 보기' })
    await waitFor(() => expect(button).toHaveAttribute('aria-disabled', 'false'))
    const pending = createDeferred<EnabledStreetViewConfiguration>()
    vi.mocked(streetViewApi.getStreetViewConfiguration).mockImplementationOnce(() => pending.promise)
    fireEvent.click(button)
    expect(screen.getByText('거리뷰를 불러오는 중이에요.')).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: '단지 18 직접 열기' }))
    await screen.findByRole('region', { name: '새 단지 단지 상세 내용' })
    await act(async () => { pending.resolve({ complexId: 17, provider: 'NAVER', enabled: true,
      disabledReason: null, policyRevision: 3, initialization }) })
    expect(screen.queryByTitle('네이버 단지 주변 거리뷰')).not.toBeInTheDocument()
    expect(screen.queryByRole('region', { name: '단지 주변 거리뷰' })).not.toBeInTheDocument()
    expect(events).toEqual([])
    expectCurrentSearch({ complexId: '18' })
  })
})

function installAnnouncementIntersectionObserver() {
  const observers: Array<{ root: Element; rootMargin?: string; notify: (isIntersecting: boolean) => void }> = []
  vi.stubGlobal('IntersectionObserver', class {
    constructor(callback: (entries: Array<{ isIntersecting: boolean }>) => void, options?: IntersectionObserverInit) {
      if (options?.root instanceof Element) {
        observers.push({ root: options.root, rootMargin: options.rootMargin, notify: (isIntersecting) => callback([{ isIntersecting }]) })
      }
    }
    observe() {}
    disconnect() {}
  })
  return observers
}

function complexBatch(start: number, size: number, nextCursor: string | null, totalCount: number): ComplexPage {
  const sample = complexPageFor(1, '단지').items[0]
  const items = Array.from({ length: size }, (_, index) => {
    const raw = { ...sample.raw, complexId: start + index, name: `자동 조회 단지 ${start + index}` }
    return { ...sample, complexId: String(raw.complexId), name: raw.name, raw }
  })
  const raw = { items: items.map(item => item.raw), hasNext: nextCursor !== null, nextCursor, totalCount }
  return { ...raw, items, raw }
}

function announcementBatch(start: number, size: number, nextCursor: string | null, totalCount: number): AnnouncementPage {
  const items = Array.from({ length: size }, (_, index) => {
    const raw = { ...announcementListItem().raw, announcementId: start + index, title: `자동 조회 공고 ${start + index}` }
    return { ...raw, announcementId: String(raw.announcementId), calendarEvents: [], supplyConfirmed: true, raw }
  })
  const raw = { items: items.map((item) => item.raw), hasNext: nextCursor !== null, nextCursor, totalCount }
  return { ...raw, items, raw }
}
