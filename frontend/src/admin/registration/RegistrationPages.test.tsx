import { act, fireEvent, render, screen, within } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  AdminRegistrationApiError,
  type AnnouncementCreateResponse,
  type HousingComplexCreateResponse,
} from './api'
import { MemoryRouter, Route, Routes, Link } from 'react-router'
import { HousingComplexRegistrationPage } from './HousingComplexRegistrationPage'
import { AnnouncementRegistrationPage } from './AnnouncementRegistrationPage'

vi.mock('../management/api', async importOriginal => ({
  ...(await importOriginal<typeof import('../management/api')>()),
  getManagementDetail: vi.fn(async () => ({summary:{name:'두꺼비 행복주택',subtitle:'서울시 중구 세종대로 1',deleted:false}})),
}))

const apiMocks = vi.hoisted(() => ({
  createAnnouncement: vi.fn(),
  createHousingComplex: vi.fn(),
}))

vi.mock('./api', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./api')>()),
  ...apiMocks,
}))

beforeEach(() => {
  apiMocks.createAnnouncement.mockReset()
  apiMocks.createHousingComplex.mockReset()

})

describe('분리된 단지·공고 등록 흐름', () => {
  it('기존 JSON 입력 주소도 직접 입력을 열고 독립 JSON 입력은 제공하지 않는다', () => {
    renderPages('/admin/announcements?mode=json')
    expect(screen.getByRole('heading', { name: '직접 입력' })).toBeVisible()
    expect(screen.queryByRole('button', { name: 'JSON 가져오기' })).not.toBeInTheDocument()
    expect(screen.queryByLabelText('공고 JSON')).not.toBeInTheDocument()
  })

  it('공고 직접 입력은 단지 확인 전 저장을 막고 다른 업무 폼은 표시하지 않는다', () => {
    renderPages('/admin/announcements?mode=direct')
    expect(screen.getByRole('heading', { name: '직접 입력' })).toBeVisible()
    expect(screen.queryByRole('heading', { name: '단지 등록' })).not.toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'JSON 가져오기' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '공고 저장' })).toBeDisabled()
  })

  it('매입임대는 단지를 고르지 않고 공급 정보 없이 기본정보만 저장한다', async () => {
    apiMocks.createAnnouncement.mockResolvedValue({ announcementId: 31, supplyRowId: null, housingComplexId: null, name: '매입임대 모집' })
    renderPages('/admin/announcements?mode=direct')

    fireEvent.change(screen.getByLabelText('공급 유형'), { target: { value: 'PURCHASED_RENTAL' } })
    expect(screen.queryByRole('group', { name: '공급 정보' })).not.toBeInTheDocument()
    submitWithButton('공고 저장')

    expect(await screen.findByText('매입임대 모집 공고를 저장했습니다.')).toBeVisible()
    expect(apiMocks.createAnnouncement).toHaveBeenCalledWith(expect.objectContaining({ housingComplexId: null, supplyRow: null, rentalType: 'PURCHASED_RENTAL' }))
    expect(screen.getByRole('group', { name: '공급 정보' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '공고 저장' })).toBeDisabled()
  })

  it('단지 저장 중 버튼을 잠그고 성공한 단지를 공고 폼에 자동 선택한다', async () => {
    const response = deferred<HousingComplexCreateResponse>()
    apiMocks.createHousingComplex.mockReturnValue(response.promise)
    renderPages()
    fillHousingForm()

    submitWithButton('단지 저장')

    expect(screen.getByRole('button', { name: '단지 저장 중…' })).toBeDisabled()
    expect(apiMocks.createHousingComplex).toHaveBeenCalledWith(
      expect.objectContaining({
        name: '두꺼비 행복주택',
        address: expect.objectContaining({
          roadAddress: '서울시 중구 세종대로 1',
          latitude: 37.5665,
          longitude: 126.978,
        }),
        totalHouseholdCount: 100,
      }),
    )

    await act(async () => {
      response.resolve(housingResponse())
    })

    expect(screen.getByRole('heading', {name:'등록한 단지 상세'})).toBeVisible()
    fireEvent.click(screen.getByRole('link', { name: '이 단지에 공고 입력 →' }))
    expect(await screen.findByText(/선택 단지:/)).toHaveTextContent('두꺼비 행복주택 · 서울시 중구 세종대로 1')
    expect(screen.getByRole('button', { name: '공고 저장' })).toBeEnabled()

  })

  it('전체 세대수를 비우면 0 대신 미확인으로 등록한다', async () => {
    apiMocks.createHousingComplex.mockResolvedValue(housingResponse())
    renderPages()
    fillHousingForm()
    change('전체 세대수', '')
    expect(screen.getByLabelText('전체 세대수')).not.toBeRequired()
    submitWithButton('단지 저장')
    expect(apiMocks.createHousingComplex).toHaveBeenCalledWith(expect.objectContaining({ totalHouseholdCount: null }))
    expect(await screen.findByRole('heading', { name: '등록한 단지 상세' })).toBeVisible()
  })

  it('단지 저장 실패 시 입력값과 필드 오류를 유지한다', async () => {
    apiMocks.createHousingComplex.mockRejectedValue(
      new AdminRegistrationApiError(400, '요청값이 올바르지 않습니다.', {
        name: '필수 값입니다.',
      }),
    )
    renderPages()
    fillHousingForm()

    submitWithButton('단지 저장')

    expect(await screen.findByRole('alert')).toHaveTextContent('요청값이 올바르지 않습니다.')
    expect(screen.getByLabelText('단지명')).toHaveValue('두꺼비 행복주택')
    expect(screen.getByLabelText('단지명')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByText('필수 값입니다.')).toBeVisible()
  })

  it('당첨자를 개별 안내하는 공고는 당첨자 발표일을 비워 저장한다', async () => {
    apiMocks.createHousingComplex.mockResolvedValue(housingResponse())
    apiMocks.createAnnouncement.mockReturnValue(new Promise(() => {}))
    renderPages()
    fillHousingForm()
    submitWithButton('단지 저장')
    fireEvent.click(await screen.findByRole('link', { name: '이 단지에 공고 입력 →' }))
    await screen.findByText(/선택 단지:/)
    fillAnnouncementForm()
    change('당첨자 발표일', '')

    submitWithButton('공고 저장')

    expect(apiMocks.createAnnouncement).toHaveBeenCalledWith(expect.objectContaining({ winnerAnnouncementDate: null }))
  })

  it('선택된 단지 ID와 단일 공급행으로 공고를 저장하고 성공할 때만 초기화한다', async () => {
    apiMocks.createHousingComplex.mockResolvedValue(housingResponse())
    const announcementResponse = deferred<AnnouncementCreateResponse>()
    apiMocks.createAnnouncement.mockReturnValue(announcementResponse.promise)
    renderPages()
    fillHousingForm()
    submitWithButton('단지 저장')
    fireEvent.click(await screen.findByRole('link', { name: '이 단지에 공고 입력 →' }))
    await screen.findByText(/선택 단지:/)
    fillAnnouncementForm()

    submitWithButton('공고 저장')

    expect(screen.getByRole('button', { name: '공고 저장 중…' })).toBeDisabled()
    expect(apiMocks.createAnnouncement).toHaveBeenCalledWith({
      housingComplexId: 42,
      name: '2026년 두꺼비 행복주택 입주자 모집',
      rentalType: 'HAPPY_HOUSING',
      recruitmentType: 'NEW',
      agencyCode: 'LH',
      postedDate: '2026-08-01',
      applicationStartDate: '2026-08-10',
      applicationEndDate: '2026-08-14',
      winnerAnnouncementDate: '2026-09-01',
      originalUrl: 'https://example.com/announcement',
      receptionPlaces: [{
        name: 'LH 청약센터',
        method: 'ONLINE',
        address: null,
        contact: '1600-1004',
        url: null,
        guidance: null,
      }],
      supplyRow: {
        sourceComplexName: '원문 두꺼비 단지',
        sourceHousingTypeName: '36A',
        supplyPnu: '1114010100100010000',
        expectedMoveInMonth: '2027-03',
        supplyCategory: 'NEW_SUPPLY',
        totalSupplyHouseholdCount: 20,
      },
    })

    await act(async () => {
      announcementResponse.resolve({
        announcementId: 7,
        supplyRowId: 9,
        housingComplexId: 42,
        name: '2026년 두꺼비 행복주택 입주자 모집',
      })
    })

    expect(screen.getByText('2026년 두꺼비 행복주택 입주자 모집 공고를 저장했습니다.')).toHaveAttribute(
      'role',
      'status',
    )
    expect(screen.getByLabelText('공고명')).toHaveValue('')
  })

  it('공고 저장 중에는 선택 단지를 바꿀 수 없다', async () => {
    apiMocks.createHousingComplex.mockResolvedValue(housingResponse())
    const announcementResponse = deferred<AnnouncementCreateResponse>()
    apiMocks.createAnnouncement.mockReturnValue(announcementResponse.promise)
    renderPages()
    fillHousingForm()
    submitWithButton('단지 저장')
    fireEvent.click(await screen.findByRole('link', { name: '이 단지에 공고 입력 →' }))
    await screen.findByText(/선택 단지:/)
    fillAnnouncementForm()

    submitWithButton('공고 저장')

    expect(screen.getByRole('button', { name: '단지 검색' })).toBeDisabled()
    expect(screen.getByLabelText('단지명·주소 검색')).toBeDisabled()

    await act(async () => {
      announcementResponse.resolve({
        announcementId: 7,
        supplyRowId: 9,
        housingComplexId: 42,
        name: '2026년 두께비 행복주택 입주자 모집',
      })
    })

    expect(screen.getByRole('button', { name: '단지 검색' })).toBeEnabled()
  })

  it('접수처를 공고문 순서대로 여러 곳 넣고, 삭제한 접수처는 빼고 보내며 오류는 그 접수처 칸에 붙인다', async () => {
    apiMocks.createHousingComplex.mockResolvedValue(housingResponse())
    apiMocks.createAnnouncement.mockRejectedValue(new AdminRegistrationApiError(400, '요청값이 올바르지 않습니다.', {
      'receptionPlaces[1].url': 'HTTP(S) URL이어야 합니다.',
    }))
    renderPages()
    fillHousingForm()
    submitWithButton('단지 저장')
    fireEvent.click(await screen.findByRole('link', { name: '이 단지에 공고 입력 →' }))
    await screen.findByText(/선택 단지:/)
    fillAnnouncementForm()
    expect(screen.getByRole('button', { name: '접수처 1 삭제' })).toBeDisabled()
    expect(screen.getByLabelText('접수처 연락처')).not.toBeRequired()

    fireEvent.click(screen.getByRole('button', { name: '접수처 추가' }))
    fireEvent.click(screen.getByRole('button', { name: '접수처 추가' }))
    const second = screen.getByRole('group', { name: '접수처 2' })
    expect(within(second).getByLabelText('접수 방식')).toHaveValue('VISIT')
    fireEvent.change(within(second).getByLabelText('접수처명'), { target: { value: '지울 접수처' } })
    const third = screen.getByRole('group', { name: '접수처 3' })
    fireEvent.change(within(third).getByLabelText('접수처명'), { target: { value: '두꺼비 주거복지지사' } })
    fireEvent.change(within(third).getByLabelText('접수처 주소'), { target: { value: '서울시 중구 세종대로 1' } })
    fireEvent.change(within(third).getByLabelText('접수처 안내'), { target: { value: '인터넷 취약계층만 현장 접수' } })
    fireEvent.click(within(second).getByRole('button', { name: '접수처 2 삭제' }))

    const moved = screen.getByRole('group', { name: '접수처 2' })
    expect(within(moved).getByLabelText('접수처명')).toHaveValue('두꺼비 주거복지지사')
    expect(screen.queryByRole('group', { name: '접수처 3' })).not.toBeInTheDocument()
    submitWithButton('공고 저장')

    expect(apiMocks.createAnnouncement).toHaveBeenCalledWith(expect.objectContaining({
      receptionPlaces: [
        { name: 'LH 청약센터', method: 'ONLINE', address: null, contact: '1600-1004', url: null, guidance: null },
        { name: '두꺼비 주거복지지사', method: 'VISIT', address: '서울시 중구 세종대로 1', contact: null, url: null, guidance: '인터넷 취약계층만 현장 접수' },
      ],
    }))
    await screen.findByRole('alert')
    expect(within(screen.getByRole('group', { name: '접수처 2' })).getByLabelText('접수처 URL')).toHaveAttribute('aria-invalid', 'true')
    expect(within(screen.getByRole('group', { name: '접수처 1' })).getByLabelText('접수처 URL')).not.toHaveAttribute('aria-invalid')
  })

  it('공고 저장 실패 시 입력값을 유지한다', async () => {
    apiMocks.createHousingComplex.mockResolvedValue(housingResponse())
    apiMocks.createAnnouncement.mockRejectedValue(
      new AdminRegistrationApiError(400, '접수 기간이 올바르지 않습니다.'),
    )
    renderPages()
    fillHousingForm()
    submitWithButton('단지 저장')
    fireEvent.click(await screen.findByRole('link', { name: '이 단지에 공고 입력 →' }))
    await screen.findByText(/선택 단지:/)
    fillAnnouncementForm()

    submitWithButton('공고 저장')

    expect(await screen.findByRole('alert')).toHaveTextContent('접수 기간이 올바르지 않습니다.')
    expect(screen.getByLabelText('공고명')).toHaveValue(
      '2026년 두꺼비 행복주택 입주자 모집',
    )
  })
})

function fillHousingForm() {
  change('단지명', '두꺼비 행복주택')
  change('준공일', '2026-01-01')
  change('도로명주소', '서울시 중구 세종대로 1')
  change('PNU', '1114010100100010000')
  change('법정동 코드', '11140101')
  change('시·도 코드', '11')
  change('시·군·구 코드', '140')
  change('위도', '37.566500')
  change('경도', '126.978000')
  change('전체 세대수', '100')
  change('주차대수', '80')
  change('최근 1년 퇴거자 수', '5')
}

function fillAnnouncementForm() {
  change('공고명', '2026년 두꺼비 행복주택 입주자 모집')
  change('게시일', '2026-08-01')
  change('접수 시작일', '2026-08-10')
  change('접수 종료일', '2026-08-14')
  change('당첨자 발표일', '2026-09-01')
  change('공식 원문 URL', 'https://example.com/announcement')
  change('접수처명', 'LH 청약센터')
  change('접수처 연락처', '1600-1004')
  change('원문 단지명', '원문 두꺼비 단지')
  change('원문 주택형명', '36A')
  change('공급 PNU', '1114010100100010000')
  change('입주 예정 연월', '2027-03')
  change('공급세대수', '20')
}

function change(label: string, value: string) {
  fireEvent.change(screen.getByLabelText(label), { target: { value } })
}

function submitWithButton(name: string) {
  const form = screen.getByRole('button', { name }).closest('form')
  if (!form) {
    throw new Error(`${name} 버튼의 폼을 찾을 수 없습니다.`)
  }
  fireEvent.submit(form)
}

function housingResponse(): HousingComplexCreateResponse {
  return {
    housingComplexId: 42,
    name: '두꺼비 행복주택',
    roadAddress: '서울시 중구 세종대로 1',
  }
}

function deferred<T>(): { promise: Promise<T>; resolve: (value: T) => void } {
  let resolvePromise: (value: T) => void
  const promise = new Promise<T>((resolve) => {
    resolvePromise = resolve
  })
  return { promise, resolve: resolvePromise! }
}

function renderPages(path = '/admin/complexes') {
  return render(<MemoryRouter initialEntries={[path]}><Routes>
    <Route path="/admin/complexes" element={<HousingComplexRegistrationPage />} />
    <Route path="/admin/complexes/:id" element={<><h1>등록한 단지 상세</h1><Link to="/admin/announcements/new?mode=direct&complexId=42">이 단지에 공고 입력 →</Link></>} />
    <Route path="/admin/announcements/new" element={<AnnouncementRegistrationPage />} />
    <Route path="/admin/announcements" element={<AnnouncementRegistrationPage />} />
  </Routes></MemoryRouter>)
}
