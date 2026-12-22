import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { ScheduleEditor } from './ScheduleEditor'
import { getManagementDetail, requestManagementApi } from './api'
import type { ManagementDetailData } from './managementContract'
import { housingType } from '../supply/fixtures/sheet'

const json = vi.hoisted(() => ({ loadJsonWorkspace: vi.fn() }))
vi.mock('../announcement-json/api', () => json)
vi.mock('./api', async original => ({
  ...await original<typeof import('./api')>(), getManagementDetail: vi.fn(), requestManagementApi: vi.fn(),
}))

function detail(): ManagementDetailData {
  return {
    summary: { id: 7, name: '공고', subtitle: '', provider: 'LH', rental: 'HAPPY_HOUSING', deleted: false, modified: false, reviewRequired: false, updatedAt: null },
    sourceIdentifier: 'LH-7', data: { version: 0, applicationStartDate: '2026-10-01', applicationEndDate: '2026-10-02', originalUrl: 'https://example.com/notice' },
    housingTypes: [], announcements: [], supplySheet: { housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] }, scheduleReviewed: false,
    schedules: [{ housingComplexId: null, supplyRank: '1순위', state: 'CONFIRMED', condition: null, startDate: '2026-10-01', endDate: '2026-10-02', startTime: null, endTime: null, sourceUrl: 'https://example.com/notice', sourcePage: 3, preserved: { count: 0, verified: false } }],
  }
}

beforeEach(() => {
  vi.mocked(getManagementDetail).mockReset().mockResolvedValue(detail())
  vi.mocked(requestManagementApi).mockReset().mockResolvedValue(null)
  json.loadJsonWorkspace.mockReset().mockResolvedValue({ events: [] })
})

it('일정 저장은 버전과 숨은 필드를 보존하고 입력 공백·빈값·숫자를 정규화한다', async () => {
  const onSaved = vi.fn()
  render(<ScheduleEditor value={detail()} id="7" onSaved={onSaved} />)
  fireEvent.click(screen.getByRole('button', { name: /^직접 입력/ }))
  fireEvent.change(screen.getByLabelText('공급 순위'), { target: { value: '  2순위  ' } })
  fireEvent.change(screen.getByLabelText('접수 조건'), { target: { value: '   ' } })
  fireEvent.change(screen.getByLabelText('공고문 페이지 (선택)'), { target: { value: '12' } })
  fireEvent.click(screen.getByRole('button', { name: '접수 일정 저장' }))
  await waitFor(() => expect(onSaved).toHaveBeenCalledWith(detail()))
  expect(requestManagementApi).toHaveBeenCalledWith('/api/admin/announcements/7/application-schedules?version=0', 'PUT', {
    schedules: [{ ...detail().schedules[0], supplyRank: '2순위', condition: null, sourcePage: 12 }],
  })
})

it('일정이 없으면 공고 날짜·원문 URL로 시작하고 행 추가·제거와 저장 실패 후 입력을 보존한다', async () => {
  vi.mocked(requestManagementApi).mockRejectedValue(new Error('수정 충돌'))
  render(<ScheduleEditor value={{ ...detail(), schedules: [] }} id="7" onSaved={vi.fn()} />)
  fireEvent.click(screen.getByRole('button', { name: /^직접 입력/ }))
  expect(screen.getByLabelText('시작일')).toHaveValue('2026-10-01')
  expect(screen.getByLabelText('근거 URL')).toHaveValue('https://example.com/notice')
  expect(screen.getByRole('button', { name: '일정 제거' })).toBeDisabled()
  fireEvent.change(screen.getByLabelText('공고문 페이지 (선택)'), { target: { value: '1' } })
  fireEvent.click(screen.getByRole('button', { name: '일정 추가' }))
  fireEvent.change(within(screen.getByRole('group', { name: '접수 일정 2' })).getByLabelText('공급 순위'), { target: { value: '2순위' } })
  fireEvent.click(within(screen.getByRole('group', { name: '접수 일정 1' })).getByRole('button', { name: '일정 제거' }))
  expect(screen.getByLabelText('공급 순위')).toHaveValue('2순위')
  fireEvent.click(screen.getByRole('button', { name: '접수 일정 저장' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('수정 충돌')
  expect(screen.getByLabelText('공급 순위')).toHaveValue('2순위')
})

it('취소 후 다시 열면 수정·추가한 초안과 오류를 버리고 현재 저장된 일정을 편집한다', async () => {
  vi.mocked(requestManagementApi).mockRejectedValue(new Error('수정 충돌'))
  const { rerender } = render(<ScheduleEditor value={detail()} id="7" onSaved={vi.fn()} />)
  fireEvent.click(screen.getByRole('button', { name: /^직접 입력/ }))
  fireEvent.change(screen.getByLabelText('공급 순위'), { target: { value: '버릴 초안' } })
  fireEvent.click(screen.getByRole('button', { name: '일정 추가' }))
  fireEvent.click(screen.getByRole('button', { name: '접수 일정 저장' }))
  await screen.findByRole('alert')
  fireEvent.click(screen.getByRole('button', { name: '취소' }))
  const latest = { ...detail(), schedules: [{ ...detail().schedules[0], supplyRank: '최신 순위' }] }
  rerender(<ScheduleEditor value={latest} id="7" onSaved={vi.fn()} />)
  fireEvent.click(screen.getByRole('button', { name: /^직접 입력/ }))
  expect(screen.getAllByLabelText('공급 순위')).toHaveLength(1)
  expect(screen.getByLabelText('공급 순위')).toHaveValue('최신 순위')
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  expect(requestManagementApi).toHaveBeenCalledTimes(1)
})

it('외부 일정의 표시할 수 없는 필드는 빈 값으로 저장하되 목록에 없는 단지는 그대로 둔다', async () => {
  const schedule = {
    ...detail().schedules[0], condition: { unexpected: true }, supplyRank: ['잘못된 값'],
    startDate: 'invalid-date', startTime: 'invalid-time', sourcePage: 'invalid-number',
    housingComplexId: 999,
  }
  const onSaved = vi.fn()
  render(<ScheduleEditor value={{ ...detail(), schedules: [schedule] }} id="7" onSaved={onSaved} />)
  fireEvent.click(screen.getByRole('button', { name: /^직접 입력/ }))
  expect(screen.getByLabelText('접수 조건')).toHaveValue('')
  expect(screen.getByLabelText('공급 순위')).toHaveValue('')
  expect(screen.getByLabelText('시작일')).toHaveValue('')
  expect(screen.getByLabelText('시작 시각')).toHaveValue('')
  expect(screen.getByLabelText('공고문 페이지 (선택)')).toHaveValue(null)
  expect(screen.getByLabelText('적용 단지')).toHaveValue('999')
  const form = screen.getByRole('button', { name: '접수 일정 저장' }).closest('form')
  if (!form) throw new Error('일정 폼이 없습니다.')
  fireEvent.submit(form)
  await waitFor(() => expect(onSaved).toHaveBeenCalled())
  expect(requestManagementApi).toHaveBeenCalledWith('/api/admin/announcements/7/application-schedules?version=0', 'PUT', {
    schedules: [{ ...schedule, condition: null, supplyRank: null, startDate: null, startTime: null, sourcePage: null, housingComplexId: 999 }],
  })
})

it('공고문 일정 문구를 줄마다 일정으로 채우고 근거 URL·페이지는 모든 일정에 함께 저장한다', async () => {
  const onSaved = vi.fn()
  render(<ScheduleEditor value={detail()} id="7" onSaved={onSaved} />)
  fireEvent.click(screen.getByRole('button', { name: /^직접 입력/ }))
  fireEvent.change(screen.getByLabelText('공고문 일정 붙여넣기'), { target: { value: '2026.10.27(화) 10:00 ~ 10.30(금) 17:00\n서류 제출 11.3 ~ 5일' } })
  fireEvent.click(screen.getByRole('button', { name: '날짜 채우기' }))
  expect(screen.getByRole('status')).toHaveTextContent('일정 2개의 날짜를 채웠습니다.')
  const second = within(screen.getByRole('group', { name: '접수 일정 2' }))
  expect(second.getByLabelText('시작일')).toHaveValue('2026-11-03')
  expect(second.getByLabelText('종료일')).toHaveValue('2026-11-05')
  fireEvent.change(screen.getByLabelText('공고문 페이지 (선택)'), { target: { value: '4' } })
  fireEvent.click(screen.getByRole('button', { name: '접수 일정 저장' }))
  await waitFor(() => expect(onSaved).toHaveBeenCalled())
  const saved = vi.mocked(requestManagementApi).mock.calls[0][2] as { schedules: Record<string, unknown>[] }
  expect(saved.schedules).toHaveLength(2)
  expect(saved.schedules[0]).toMatchObject({ startDate: '2026-10-27', startTime: '10:00', endDate: '2026-10-30', endTime: '17:00', sourcePage: 4, supplyRank: '1순위' })
  expect(saved.schedules[1]).toMatchObject({ startDate: '2026-11-03', endDate: '2026-11-05', sourcePage: 4, sourceUrl: 'https://example.com/notice', supplyRank: null })
})

it('직접 입력한 일정이 없으면 공고의 접수 기간을 보이고, 공급정보 확정 여부에 따라 접수 알림 안내를 달리한다', async () => {
  const announcement = (supplyConfirmed: boolean, releaseStatus = 'PUBLISHED') => ({ supplyConfirmed, releaseStatus } as NonNullable<ManagementDetailData['summary']['announcement']>)
  const confirmed: ManagementDetailData = { ...detail(), schedules: [], summary: { ...detail().summary, announcement: announcement(true) } }
  const { rerender } = render(<ScheduleEditor value={confirmed} id="7" onSaved={vi.fn()} />)
  expect(await screen.findByText('2026-10-01 ~ 2026-10-02')).toBeVisible()
  expect(screen.getByText(/접수 상태와 접수 알림은 공고의 이 접수 기간을 씁니다/)).not.toHaveClass('admin-warning')
  expect(screen.queryByRole('button', { name: /확정/ })).not.toBeInTheDocument()
  rerender(<ScheduleEditor value={{ ...confirmed, summary: { ...confirmed.summary, announcement: announcement(false) } }} id="7" onSaved={vi.fn()} />)
  // 접수 알림이 나가지 않는 상태는 정상 안내와 다른 경고 모양으로 보인다.
  expect(await screen.findByText(/공급정보 확정 전이라 접수 알림은 보내지 않습니다/)).toHaveClass('admin-warning')
  // 공급정보를 확정했어도 아직 공개하지 않은 공고는 서버가 알리지 않으므로 정상 안내를 보이지 않는다.
  rerender(<ScheduleEditor value={{ ...confirmed, summary: { ...confirmed.summary, announcement: announcement(true, 'UNCONFIRMED') } }} id="7" onSaved={vi.fn()} />)
  expect(await screen.findByText(/아직 공개하지 않은 공고라 접수 알림은 보내지 않습니다. 공개하면 이 접수 기간으로 알립니다/)).toHaveClass('admin-warning')
  expect(screen.queryByText(/접수 상태와 접수 알림은 공고의 이 접수 기간을 씁니다/)).not.toBeInTheDocument()
  rerender(<ScheduleEditor value={{ ...confirmed, data: { ...confirmed.data, applicationStartDate: null } }} id="7" onSaved={vi.fn()} />)
  expect(await screen.findByText('접수 기간이 비어 있습니다')).toBeVisible()
  expect(screen.getByText(/접수 상태를 보일 수 없고 접수 알림도 보내지 않습니다/)).toHaveClass('admin-warning')
})
it('직접 입력을 열면 누른 버튼이 사라지므로 초점을 폼의 첫 입력으로 옮긴다', async () => {
  render(<ScheduleEditor value={{ ...detail(), schedules: [] }} id="7" onSaved={vi.fn()} />)
  fireEvent.click(await screen.findByRole('button', { name: '직접 입력' }))
  expect(screen.getByLabelText('근거 URL')).toHaveFocus()
})

it('직접 입력한 일정이 있으면 그 일정을 단지·시각과 함께 보이고, 공고문·수집 일정으로 다시 채워 입력할 수 있다', async () => {
  const value: ManagementDetailData = { ...detail(), supplySheet: { targets: [], cells: [], quotas: [], leaseTerms: [], housingTypes: [
    housingType({ key: 'row:1', name: '26', complexName: '대전판암4', housingComplexId: 11, housingComplexName: '판암4단지' }),
    housingType({ key: 'row:2', name: '26', complexName: '대전둔산1', housingComplexId: 12, housingComplexName: '둔산1단지', displayOrder: 1 }),
  ] }, schedules: [{ ...detail().schedules[0], housingComplexId: 11, startTime: '10:00:00', endTime: '17:00:00' }] }
  const event = (id: number, complexName: string, scheduleType: string, startAt: string, endAt: string) => ({ id, complexName, data: { scheduleType, name: '현장 접수', startAt, endAt } })
  json.loadJsonWorkspace.mockResolvedValue({ events: [
    event(1, '대전판암4 영구임대', 'APPLICATION', '2026-10-20T10:00:00', '2026-10-22T17:00:00'),
    event(2, '대전둔산1 영구임대', 'APPLICATION', '2026-10-21T00:00:00', '2026-10-23T00:00:00'),
    event(3, '대전판암4 영구임대', 'WINNER_ANNOUNCEMENT', '2027-02-26T14:00:00', '2027-02-26T14:00:00'),
  ] })
  render(<ScheduleEditor value={value} id="7" onSaved={vi.fn()} />)
  expect(await screen.findByRole('heading', { name: '공고문·수집 일정 3개' })).toBeVisible()
  expect(within(screen.getByRole('list', { name: '직접 입력한 접수 일정' })).getByRole('listitem'))
    .toHaveTextContent('2026-10-01 10:00 ~ 2026-10-02 17:00 · 판암4단지 · 1순위')
  fireEvent.click(await screen.findByRole('button', { name: '이 일정으로 채워 입력' }))
  expect(screen.getByRole('status')).toHaveTextContent('접수 일정 2개를 채웠습니다')
  expect(screen.getByLabelText('공고문 페이지 (선택)')).not.toBeRequired()
  fireEvent.submit(screen.getByRole('button', { name: '접수 일정 저장' }).closest('form')!)
  await waitFor(() => expect(requestManagementApi).toHaveBeenCalledWith('/api/admin/announcements/7/application-schedules?version=0', 'PUT', { schedules: [
    expect.objectContaining({ housingComplexId: 11, startDate: '2026-10-20', startTime: '10:00', endDate: '2026-10-22', endTime: '17:00', state: 'CONFIRMED', sourceUrl: 'https://example.com/notice', sourcePage: null }),
    expect.objectContaining({ housingComplexId: 12, startDate: '2026-10-21', startTime: null, endTime: null, sourcePage: null }),
  ] }))
})

it('같은 일정이 단지마다 반복돼도 제목의 개수는 화면에 그려진 줄 수와 같다', async () => {
  const event = (id: number, complexName: string) => ({ id, complexName, data: { scheduleType: 'APPLICATION', name: '현장 접수', startAt: '2026-10-20T10:00:00', endAt: '2026-10-22T17:00:00' } })
  json.loadJsonWorkspace.mockResolvedValue({ events: [event(1, '가단지'), event(2, '나단지'), event(3, '다단지')] })
  render(<ScheduleEditor value={detail()} id="7" onSaved={vi.fn()} />)
  const heading = await screen.findByRole('heading', { name: '공고문·수집 일정 1개' })
  expect(within(heading.closest('section')!).getAllByRole('listitem')).toHaveLength(1)
})

it('접수 기간 값에 이름을 붙이고, 확정이 아닌 직접 입력 일정에는 알림 제외를 표시한다', async () => {
  render(<ScheduleEditor value={{ ...detail(), schedules: [] }} id="7" onSaved={vi.fn()} />)
  expect(await screen.findByText('접수 기간')).toBeVisible()
  const value: ManagementDetailData = { ...detail(), schedules: [
    detail().schedules[0], { ...detail().schedules[0], state: 'CONDITIONAL', condition: '잔여 시', supplyRank: '2순위' }] }
  render(<ScheduleEditor value={value} id="7" onSaved={vi.fn()} />)
  const items = within(screen.getByRole('list', { name: '직접 입력한 접수 일정' })).getAllByRole('listitem')
  expect(items[0]).not.toHaveTextContent('알림 제외')
  expect(items[1]).toHaveTextContent('조건부 · 잔여 시 · 알림 제외')
})

it('편집 폼을 취소하거나 저장해 닫으면 초점이 폼을 여는 버튼으로 돌아온다', async () => {
  render(<ScheduleEditor value={detail()} id="7" onSaved={vi.fn()} />)
  fireEvent.click(screen.getByRole('button', { name: '직접 입력한 일정 수정' }))
  fireEvent.click(screen.getByRole('button', { name: '취소' }))
  expect(screen.getByRole('button', { name: '직접 입력한 일정 수정' })).toHaveFocus()
  fireEvent.click(screen.getByRole('button', { name: '직접 입력한 일정 수정' }))
  fireEvent.click(screen.getByRole('button', { name: '접수 일정 저장' }))
  await waitFor(() => expect(screen.getByRole('button', { name: '직접 입력한 일정 수정' })).toHaveFocus())
})

it('공고 단지가 부른 구성 단지의 일정도 그 단지로 보이고, 고치지 않고 저장하면 단지를 그대로 보낸다', async () => {
  json.loadJsonWorkspace.mockResolvedValue({ events: [], supply: { announcementComplexes: [
    { housingComplexId: null, housingComplexes: [{ id: 41, name: '마곡1단지' }, { id: 42, name: '마곡2단지' }] }] } })
  const value = { ...detail(), schedules: [{ ...detail().schedules[0], housingComplexId: 42 }] }
  const onSaved = vi.fn()
  render(<ScheduleEditor value={value} id="7" onSaved={onSaved} />)
  expect(await screen.findByText(/· 마곡2단지 ·/)).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: /^직접 입력/ }))
  expect(within(screen.getByLabelText('적용 단지')).getAllByRole('option').map(option => option.textContent)).toEqual(['공고 전체', '마곡1단지', '마곡2단지'])
  fireEvent.click(screen.getByRole('button', { name: '접수 일정 저장' }))
  await waitFor(() => expect(onSaved).toHaveBeenCalled())
  expect(vi.mocked(requestManagementApi).mock.calls[0][2]).toMatchObject({ schedules: [{ housingComplexId: 42 }] })
})

it('목록에 없는 단지의 일정을 고치지 않고 저장해도 공고 전체로 바꾸지 않는다', async () => {
  const value = { ...detail(), schedules: [{ ...detail().schedules[0], housingComplexId: 99 }] }
  const onSaved = vi.fn()
  render(<ScheduleEditor value={value} id="7" onSaved={onSaved} />)
  fireEvent.click(screen.getByRole('button', { name: /^직접 입력/ }))
  expect(screen.getByLabelText('적용 단지')).toHaveDisplayValue('연결이 끊긴 단지')
  fireEvent.click(screen.getByRole('button', { name: '접수 일정 저장' }))
  await waitFor(() => expect(onSaved).toHaveBeenCalled())
  expect(vi.mocked(requestManagementApi).mock.calls[0][2]).toMatchObject({ schedules: [{ housingComplexId: 99 }] })
})
