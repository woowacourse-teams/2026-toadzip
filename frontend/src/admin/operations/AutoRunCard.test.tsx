import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { AutoRunCard } from './AutoRunCard'
import { changeAutoRun, loadAutoRun } from './api'

vi.mock('./api', () => ({ changeAutoRun: vi.fn(), loadAutoRun: vi.fn() }))
const asOf = '2026-11-07T00:00:00Z'
const autoRun = { enabled: false, updatedBy: null, updatedAt: null, publicationMode: 'APPLY' as const, notExtracted: 85, inFlight: 0, maxInFlight: 2, asOf }
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(loadAutoRun).mockResolvedValue(autoRun)
})

it('자동 수집·추출을 켤 때 유료로 추출될 추출 전 공고 수와 동시 처리 수를 확인 창으로 묻고, 취소하면 바꾸지 않는다', async () => {
  const confirm = vi.spyOn(window, 'confirm')
  render(<AutoRunCard />)
  const card = screen.getByRole('region', { name: '자동 수집·추출' })
  expect(await within(card).findByText('꺼짐')).toBeVisible()
  expect(card).toHaveTextContent('검증 통과 시 자동 공개')
  expect(card).toHaveTextContent('최대 85건')
  expect(card).not.toHaveTextContent('마지막 변경')
  fireEvent.click(within(card).getByRole('switch', { name: '자동 수집·추출' }))
  const dialog = screen.getByRole('dialog', { name: '자동 수집·추출을 켤까요?' })
  expect(dialog).toHaveTextContent('LH·SH·GH 공고를 서버가 스스로 수집하고, 마감 전 추출 전 공고 최대 85건이 차례로 유료 추출됩니다(동시 2건).')
  expect(changeAutoRun).not.toHaveBeenCalled()
  fireEvent.click(within(dialog).getByRole('button', { name: '취소' }))
  await waitFor(() => expect(screen.queryByRole('dialog', { name: '자동 수집·추출을 켤까요?' })).not.toBeInTheDocument())
  expect(changeAutoRun).not.toHaveBeenCalled()
  expect(within(card).getByText('꺼짐')).toBeVisible()
  expect(confirm).not.toHaveBeenCalled()
  confirm.mockRestore()
})
it('켜기는 확인 창에서 실행을 눌러야 바뀌고 바꾼 사람을 보이며, 끌 때는 묻지 않는다', async () => {
  vi.mocked(changeAutoRun).mockResolvedValueOnce({ ...autoRun, enabled: true, updatedBy: 'admin-7', updatedAt: asOf, inFlight: 2, notExtracted: 83 })
    .mockResolvedValueOnce({ ...autoRun, updatedBy: 'admin-7', updatedAt: asOf })
  render(<AutoRunCard />)
  const card = screen.getByRole('region', { name: '자동 수집·추출' })
  fireEvent.click(await within(card).findByRole('switch', { name: '자동 수집·추출' }))
  fireEvent.click(within(screen.getByRole('dialog', { name: '자동 수집·추출을 켤까요?' })).getByRole('button', { name: '켜기' }))
  expect(await within(card).findByText('켜짐')).toBeVisible()
  expect(changeAutoRun).toHaveBeenCalledWith(true)
  expect(card).toHaveTextContent('마지막 변경 admin-7')
  expect(card).toHaveTextContent('2 / 동시 2건')
  fireEvent.click(within(card).getByRole('switch', { name: '자동 수집·추출' }))
  expect(screen.queryByRole('dialog', { name: /자동 수집·추출/ })).not.toBeInTheDocument()
  expect(await within(card).findByText('꺼짐')).toBeVisible()
  expect(changeAutoRun).toHaveBeenLastCalledWith(false)
})
it('자동 수집·추출을 바꾸지 못하면 이전 상태를 그대로 두고 실패를 알린다', async () => {
  vi.mocked(changeAutoRun).mockRejectedValueOnce(new Error('로그인 상태를 확인해 주세요.'))
  render(<AutoRunCard />)
  const card = screen.getByRole('region', { name: '자동 수집·추출' })
  fireEvent.click(await within(card).findByRole('switch', { name: '자동 수집·추출' }))
  fireEvent.click(within(screen.getByRole('dialog', { name: '자동 수집·추출을 켤까요?' })).getByRole('button', { name: '켜기' }))
  expect(await within(card).findByRole('alert')).toHaveTextContent('변경 실패: 로그인 상태를 확인해 주세요.')
  expect(within(card).getByText('꺼짐')).toBeVisible()
  expect(within(card).getByRole('switch', { name: '자동 수집·추출' })).toBeEnabled()
})

it('운영 홈 토글은 유료 추출 확인 후에만 켜고 끄기에 실패하면 켜진 상태를 유지한다', async () => {
  vi.mocked(changeAutoRun).mockResolvedValueOnce({ ...autoRun, enabled: true }).mockRejectedValueOnce(new Error('연결 실패'))
  render(<AutoRunCard compact />)
  const toggle = await screen.findByRole('switch', { name: '자동 수집·추출' })
  fireEvent.click(toggle)
  const dialog = screen.getByRole('dialog')
  expect(dialog).toHaveTextContent('최대 85건')
  expect(changeAutoRun).not.toHaveBeenCalled()
  fireEvent.click(within(dialog).getByRole('button', { name: '켜기' }))
  await waitFor(() => expect(toggle).toBeChecked())
  fireEvent.click(toggle)
  expect(await screen.findByRole('alert')).toHaveTextContent('연결 실패')
  expect(toggle).toBeChecked()
  expect(toggle).toBeEnabled()
})
