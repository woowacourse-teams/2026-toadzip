import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { expect, it, vi } from 'vitest'
import { ConditionsContext, type ConditionsContextValue, useConditions } from '../../user/conditions/ConditionsContext'
import { EMPTY_PROFILE } from '../../user/conditions/conditionsModel'
import { NotificationInterestButton, NotificationInterestProvider } from './NotificationInterest'
import { NotificationSettings } from './NotificationSettings'
import { NotificationRequestError, type NotificationInterestEvent, type NotificationInterestRepository, type NotificationInterestResult, type NotificationOutcome } from './notificationInterestRepository'

vi.mock('../../privacy/usePrivacy', async (importOriginal) => ({
  ...await importOriginal<typeof import('../../privacy/usePrivacy')>(),
  usePrivacyNotices: () => ({ notices: [{ key: 'NOTIFICATION_NOTICE', version: 'notification-2026-12-28-v1' }], error: false, retry: vi.fn() }),
}))

type Record = NotificationInterestRepository['record']

const UNDECIDED_EXCLUDED = '신청자격을 판단할 수 없는 공고는 제외돼요'

function resultFor(event: NotificationInterestEvent, outcome: NotificationOutcome, eligibleOnly: boolean): NotificationInterestResult {
  return { eventId: event.eventId, targetType: event.targetType, targetId: event.targetId, outcome, occurredAt: '2026-12-28T00:00:00Z',
    settingsRevision: (event.expectedSettingsRevision ?? 0) + 1,
    currentTarget: { active: true, expiresAt: '2027-06-26T00:00:00Z', noticeVersion: 'notification-2026-12-28-v1', requestedAt: '2026-12-28T00:00:00Z', eligibleOnly } }
}

function region(targetId: string, eligibleOnly: boolean) {
  return { targetType: 'REGION' as const, targetId, noticeVersion: null, requestedAt: null, expiresAt: '2027-06-26T00:00:00Z', eligibleOnly }
}

function WithConditions({ children, ...conditions }: Partial<ConditionsContextValue> & { readonly children: React.ReactNode }) {
  return <ConditionsContext value={{ ...useConditions(), mode: 'member', ...conditions }}>{children}</ConditionsContext>
}

function setup({ hasProfile, targets = [], record, ...conditions }: Partial<ConditionsContextValue> & { readonly hasProfile: boolean; readonly targets?: ReturnType<typeof region>[]; readonly record: Record }) {
  const openInput = vi.fn()
  const repository = { record: vi.fn(record), loadStatus: vi.fn().mockResolvedValue({ userId: '1', settingsRevision: 0, targets }) }
  const ui = (saved: boolean) => <MemoryRouter initialEntries={['/?type=REGION']}><WithConditions {...conditions} hasProfile={saved} openInput={openInput}>
    <NotificationInterestProvider repository={repository}>
      <NotificationInterestButton target={{ type: 'REGION', id: '26', name: '부산광역시' }} source="REGION_SEARCH" />
      <NotificationInterestButton target={{ type: 'COMPLEX', id: '1', name: '서울 단지' }} source="COMPLEX_DETAIL" />
      <NotificationSettings />
    </NotificationInterestProvider>
  </WithConditions></MemoryRouter>
  const { rerender } = render(ui(hasProfile))
  return { openInput, repository, saveProfile: () => rerender(ui(true)) }
}

async function open(name: string) {
  const button = screen.getByRole('button', { name })
  await waitFor(() => expect(button).toBeEnabled())
  fireEvent.click(button)
  return screen.getByRole('dialog')
}

it('내 조건을 저장한 회원은 지역 알림을 내 조건에 맞는 공고만으로 신청한다', async () => {
  const { repository } = setup({ hasProfile: true, record: async event => resultFor(event, 'ACTIVATED', true) })
  const dialog = await open('부산광역시 알림 받기')
  expect(within(dialog).queryByText(UNDECIDED_EXCLUDED)).not.toBeInTheDocument()
  expect(within(dialog).getByText('새 공고가 올라오면 알림 보관함에 알려 드려요.')).toBeVisible()
  fireEvent.click(within(dialog).getByRole('checkbox', { name: '내 조건에 맞는 공고만 받기' }))
  expect(within(dialog).getByText('내 조건에 맞는 공고가 올라오면 알림 보관함에 알려 드려요.')).toBeVisible()
  expect(within(dialog).getByText(UNDECIDED_EXCLUDED)).toBeVisible()
  fireEvent.click(within(dialog).getByRole('button', { name: '신청하기' }))

  expect(await screen.findByRole('dialog', { name: '알림을 설정했어요' })).toHaveTextContent('부산광역시에서 내 조건에 맞는 공고를')
  expect(repository.record).toHaveBeenCalledWith(expect.objectContaining({ eventType: 'CONFIRMED', eligibleOnly: true }))
  expect(screen.getByRole('switch', { name: '부산광역시 내 조건에 맞는 공고만 받기' })).toBeChecked()
})

it('고르지 않으면 범위를 보내지 않고 모든 새 공고로 신청한다', async () => {
  const { repository } = setup({ hasProfile: true, record: async event => resultFor(event, 'ACTIVATED', false) })
  fireEvent.click(within(await open('부산광역시 알림 받기')).getByRole('button', { name: '신청하기' }))

  expect(await screen.findByRole('dialog', { name: '알림을 설정했어요' })).toHaveTextContent('부산광역시의 새 공고를')
  expect(repository.record.mock.calls[0]?.[0]).not.toHaveProperty('eligibleOnly')
})

it('내 조건이 없으면 고를 수 없고 입력하러 갈 수 있다', async () => {
  const { openInput } = setup({ hasProfile: false, record: vi.fn() })
  const dialog = await open('부산광역시 알림 받기')
  expect(within(dialog).getByRole('checkbox', { name: '내 조건에 맞는 공고만 받기' })).toBeDisabled()
  fireEvent.click(within(dialog).getByRole('button', { name: '내 조건 입력' }))
  expect(openInput).toHaveBeenCalledOnce()
})

it('이 범위로 받으려고 조건을 넣고 돌아오면 고른 채로 보인다', async () => {
  const { saveProfile } = setup({ hasProfile: false, record: vi.fn() })
  const dialog = await open('부산광역시 알림 받기')
  fireEvent.click(within(dialog).getByRole('button', { name: '내 조건 입력' }))
  expect(within(dialog).getByRole('checkbox')).not.toBeChecked()

  saveProfile()
  expect(within(dialog).getByRole('checkbox', { name: '내 조건에 맞는 공고만 받기' })).toBeChecked()
  expect(within(dialog).getByText(UNDECIDED_EXCLUDED)).toBeVisible()
})

it('관리 화면에서 조건을 넣고 돌아오면 이어서 할 일을 남긴다', async () => {
  const { saveProfile } = setup({ hasProfile: false, targets: [region('11', false)], record: async event => resultFor(event, 'UPDATED', true) })
  fireEvent.click(await screen.findByRole('button', { name: /내 조건에 맞는 공고만 알림 받기/ }))

  saveProfile()
  expect(screen.getByText('내 조건에 맞는 공고만 받을 지역을 켜 주세요')).toBeVisible()
  fireEvent.click(screen.getByText('내 조건에 맞는 공고만', { selector: 'label' }))
  expect(await screen.findByText('서울 전체 · 내 조건에 맞는 새 공고만')).toBeVisible()
})

it('단지 알림에는 내 조건에 맞는 공고만 받기를 보이지 않는다', async () => {
  setup({ hasProfile: true, record: vi.fn() })
  expect(within(await open('서울 단지 알림 받기')).queryByRole('checkbox')).not.toBeInTheDocument()
})

it('받고 있는 지역 알림의 범위를 바꿔도 목록 순서와 다른 지역은 그대로다', async () => {
  const { repository } = setup({ hasProfile: true, targets: [region('11', false), region('41', false)], record: async event => resultFor(event, 'UPDATED', true) })
  const seoul = await screen.findByRole('switch', { name: '서울특별시 전체 내 조건에 맞는 공고만 받기' })
  fireEvent.click(seoul)

  expect(await screen.findByText('서울 전체 · 내 조건에 맞는 새 공고만')).toBeVisible()
  expect(repository.record).toHaveBeenCalledWith(expect.objectContaining({ eventType: 'CONFIRMED', targetId: '11', eligibleOnly: true }))
  expect(screen.getAllByRole('switch').map(item => [item.getAttribute('aria-label'), item.getAttribute('aria-checked')])).toEqual([
    ['서울특별시 전체 내 조건에 맞는 공고만 받기', 'true'], ['경기도 전체 내 조건에 맞는 공고만 받기', 'false'],
  ])
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
})

it('범위를 바꾸지 못하면 원래 상태로 되돌리고 다시 시도할 수 있다', async () => {
  const { repository } = setup({ hasProfile: true, targets: [region('11', true)], record: async () => { throw new NotificationRequestError(503) } })
  const seoul = await screen.findByRole('switch', { name: '서울특별시 전체 내 조건에 맞는 공고만 받기' })
  fireEvent.click(seoul)

  const error = await screen.findByRole('dialog', { name: '알림 요청 오류' })
  expect(screen.getByRole('switch', { hidden: true })).toBeChecked()
  repository.record.mockImplementation(async event => resultFor(event, 'UPDATED', false))
  fireEvent.click(within(error).getByRole('button', { name: '다시 시도' }))
  expect(await screen.findByText('서울 전체 · 모든 새 공고')).toBeVisible()
  expect(repository.record.mock.calls[1]?.[0].eventId).toBe(repository.record.mock.calls[0]?.[0].eventId)
})

it('켜 둔 채 조건을 지웠으면 끌 수 있고 조건을 다시 입력할 수 있다', async () => {
  const { openInput } = setup({ hasProfile: false, targets: [region('11', true), region('41', false)], record: vi.fn() })
  expect(await screen.findByRole('switch', { name: '서울특별시 전체 내 조건에 맞는 공고만 받기' })).toBeEnabled()
  expect(screen.queryByRole('switch', { name: '경기도 전체 내 조건에 맞는 공고만 받기' })).not.toBeInTheDocument()
  expect(screen.getByText('내 조건을 다시 입력할 때까지 알림이 중단돼요')).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: /내 조건에 맞는 공고만 알림 받기/ }))
  expect(openInput).toHaveBeenCalledOnce()
})

/** 답을 직접 풀어 줄 때까지 기다리는 저장 */
function heldRecord() {
  const waiting: (() => void)[] = []
  const record: Record = (event) => new Promise((resolve) => waiting.push(() => resolve(resultFor(event, 'UPDATED', event.eligibleOnly === true))))
  return { record: vi.fn(record), answer: async () => { await waitFor(() => expect(waiting).not.toHaveLength(0)); waiting.shift()!() } }
}
const scopeOf = (name: string) => screen.getByRole('switch', { name: `${name} 내 조건에 맞는 공고만 받기` })

it('여러 지역을 이어서 켜면 앞의 저장이 끝난 뒤 차례로 모두 저장한다', async () => {
  const { record, answer } = heldRecord()
  const { repository } = setup({ hasProfile: true, targets: [region('11', false), region('26', false), region('41', false)], record })
  await waitFor(() => expect(scopeOf('서울특별시 전체')).toBeEnabled())
  for (const name of ['서울특별시 전체', '부산광역시 전체', '경기도 전체']) fireEvent.click(scopeOf(name))
  expect(screen.getAllByRole('switch').every((item) => item.getAttribute('aria-checked') === 'true')).toBe(true)
  expect(repository.record).toHaveBeenCalledTimes(1)

  await answer(); await answer(); await answer()
  expect(await screen.findByText('경기 전체 · 내 조건에 맞는 새 공고만')).toBeVisible()
  expect(repository.record.mock.calls.map(([event]) => [event.targetId, event.eligibleOnly, event.expectedSettingsRevision])).toEqual([['11', true, 0], ['26', true, 1], ['41', true, 2]])
  expect(screen.getAllByRole('switch').every((item) => item.getAttribute('aria-checked') === 'true')).toBe(true)
})

it('저장하는 동안 같은 지역을 다시 끄면 끈 상태로 끝난다', async () => {
  const { record, answer } = heldRecord()
  const { repository } = setup({ hasProfile: true, targets: [region('11', false)], record })
  await waitFor(() => expect(scopeOf('서울특별시 전체')).toBeEnabled())
  fireEvent.click(scopeOf('서울특별시 전체'))
  fireEvent.click(scopeOf('서울특별시 전체'))

  await answer(); await answer()
  expect(await screen.findByText('서울 전체 · 모든 새 공고')).toBeVisible()
  expect(repository.record.mock.calls.map(([event]) => event.eligibleOnly)).toEqual([true, false])
  expect(scopeOf('서울특별시 전체')).not.toBeChecked()
})

it('앞의 저장이 실패하면 기다리던 지역도 보내지 않고 함께 되돌린다', async () => {
  let fail = () => {}
  const { repository } = setup({ hasProfile: true, targets: [region('11', false), region('26', false)],
    record: () => new Promise((_, reject) => { fail = () => reject(new NotificationRequestError(503)) }) })
  await waitFor(() => expect(scopeOf('서울특별시 전체')).toBeEnabled())
  fireEvent.click(scopeOf('서울특별시 전체'))
  fireEvent.click(scopeOf('부산광역시 전체'))
  fail()

  await screen.findByRole('dialog', { name: '알림 요청 오류' })
  expect(screen.getAllByRole('switch', { hidden: true }).some((item) => item.getAttribute('aria-checked') === 'true')).toBe(false)
  expect(repository.record).toHaveBeenCalledTimes(1)
})

it('해제한 자리로 올라온 다음 지역을 바로 이어서 눌러도 함께 해제하지 않는다', async () => {
  const { repository } = setup({ hasProfile: true, targets: [region('11', false), region('41', false)],
    record: async (event) => ({ ...resultFor(event, 'CANCELLED', false), currentTarget: { ...resultFor(event, 'CANCELLED', false).currentTarget!, active: false } }) })
  const seoul = await screen.findByRole('button', { name: '서울특별시 전체 알림 해제' })
  await waitFor(() => expect(seoul).toBeEnabled())
  const now = vi.spyOn(performance, 'now').mockReturnValue(10_000)
  fireEvent.click(seoul)
  expect(await screen.findByText('서울특별시 전체 알림 설정을 해제했어요.')).toBeVisible()

  now.mockReturnValue(10_400)
  fireEvent.click(screen.getByRole('button', { name: '경기도 전체 알림 해제' }))
  expect(repository.record).toHaveBeenCalledTimes(1)
  now.mockReturnValue(10_700)
  fireEvent.click(screen.getByRole('button', { name: '경기도 전체 알림 해제' }))
  expect(repository.record).toHaveBeenCalledTimes(2)
  now.mockRestore()
})

it('비어 있는 조건이 있으면 안내에서 바로 채우러 간다', async () => {
  const { openInput } = setup({ hasProfile: true, stored: { version: 1, savedAt: null, profile: EMPTY_PROFILE }, targets: [region('11', false)], record: vi.fn() })
  expect(await screen.findByText(`내 조건에 맞는 공고만 받으면 ${UNDECIDED_EXCLUDED}`)).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: /^빈 항목 \d+개 입력하기$/ }))
  expect(openInput).toHaveBeenCalledWith(expect.objectContaining({ mode: 'partial', origin: 'mypage' }), {})
})

it('내 조건을 불러오는 동안에는 지역 줄을 먼저 그리지 않는다', async () => {
  setup({ hasProfile: false, mode: 'loading', targets: [region('11', false)], record: vi.fn() })
  expect(await screen.findByText('불러오는 중…')).toBeVisible()
  expect(screen.queryByRole('button', { name: '서울특별시 전체 알림 해제' })).not.toBeInTheDocument()
})
