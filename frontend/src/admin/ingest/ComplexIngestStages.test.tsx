import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { beforeEach, expect, it, vi } from 'vitest'
import { DataPipelineControl } from './DataPipelineControl'
import { getDataPipelineStatus, startDataPipeline, stopDataPipeline, type DataPipelineExecution, type DataPipelineType } from './api'

vi.mock('./api', async original => ({ ...await original<typeof import('./api')>(),
  getDataPipelineStatus: vi.fn(), startDataPipeline: vi.fn(), stopDataPipeline: vi.fn(),
}))
beforeEach(() => {
  vi.resetAllMocks()
  vi.mocked(getDataPipelineStatus).mockImplementation(async type => execution(type))
})
function execution(type: DataPipelineType, extra: Partial<DataPipelineExecution> = {}): DataPipelineExecution {
  return { executionId: null, type, status: 'IDLE', currentStepName: null, currentStepIndex: 0,
    totalStepCount: 2, completedSteps: [], skippedSteps: [], partiallyFailedSteps: [], failure: null, ...extra }
}
async function show() {
  const view = render(<MemoryRouter><DataPipelineControl domain="complex" /></MemoryRouter>)
  await waitFor(() => expect(screen.getByRole('button', { name: '단지 원천 수집 실행' })).toBeEnabled())
  return view
}
function stage() {
  return screen.getByRole('region', { name: '단지 원천 수집' })
}
it('마지막 실행 상태와 종료 시각을 단계 제목 옆에 한 번만 묶어 표시한다', async () => {
  vi.mocked(getDataPipelineStatus).mockImplementation(async type => execution(type, type === 'COMPLEX_COLLECTION'
    ? { executionId: 'collect-1', status: 'COMPLETED', startedAt: '2026-10-22T00:00:00Z', finishedAt: '2026-10-22T01:06:00Z' } : {}))
  await show()
  const panel = stage()
  const heading = within(panel).getByRole('heading', { name: '단지 원천 수집' }).closest('header')!
  const summary = within(heading).getByRole('group', { name: '실행 상태' })
  expect(summary).toHaveTextContent('완료')
  expect(summary).toHaveTextContent('종료 시각')
  expect(summary.querySelector('time')).toHaveAttribute('dateTime', '2026-10-22T01:06:00Z')
  expect(within(panel).getAllByRole('group', { name: '실행 상태' })).toHaveLength(1)
})
it('단지 원천 수집 한 단계만 두고 지원을 종료한 주소·좌표 준비와 신규 단지 등록은 보이지 않는다', async () => {
  await show()
  expect(screen.queryByRole('tab')).not.toBeInTheDocument()
  expect(screen.getAllByRole('button', { name: '단지 원천 수집 실행' })).toHaveLength(1)
  expect(screen.queryByRole('button', { name: '단지 정제·저장 실행' })).not.toBeInTheDocument()
  expect(screen.queryByRole('heading', { name: /주소·좌표 준비|신규 단지 등록/ })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: '좌표 데이터 업로드' })).not.toBeInTheDocument()
  expect(screen.queryByLabelText('위치정보요약DB 월 전체분 ZIP')).not.toBeInTheDocument()
  expect(startDataPipeline).not.toHaveBeenCalled()
})
it('수집 안내를 호버·포커스·클릭으로 열고 Escape나 영역 이탈로 닫으며 실행하지 않는다', async () => {
  await show()
  {
    const stage = '단지 원천 수집'
    const text = '마이홈 단지와 LH 임대 카탈로그를 수집해 원본을 저장합니다.'
    const button = screen.getByRole('button', { name: `${stage} 안내` })
    const wrapper = button.parentElement!
    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()
    fireEvent.mouseEnter(wrapper)
    expect(screen.getByRole('tooltip')).toHaveTextContent(text)
    expect(button).toHaveAttribute('aria-describedby', screen.getByRole('tooltip').id)
    fireEvent.mouseLeave(wrapper)
    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()
    act(() => button.focus())
    expect(screen.getByRole('tooltip')).toHaveTextContent(text)
    fireEvent.keyDown(button, { key: 'Escape' })
    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()
    fireEvent.click(button)
    expect(screen.getByRole('tooltip')).toBeVisible()
    act(() => button.blur())
    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()
  }
  expect(startDataPipeline).not.toHaveBeenCalled()
})
it('키를 입력받지 않고 서버 설정으로 수집을 접수한다', async () => {
  let resolve: (value: DataPipelineExecution) => void = () => {}
  vi.mocked(startDataPipeline).mockReturnValue(new Promise(complete => { resolve = complete }))
  await show()
  expect(screen.queryByLabelText('공공데이터포털 API 키')).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /API 키/ })).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '단지 원천 수집 실행' }))
  expect(startDataPipeline).toHaveBeenCalledExactlyOnceWith('COMPLEX_COLLECTION')
  expect(screen.getByText(/실행 접수를 확인/)).toBeVisible()
  await act(async () => resolve(execution('COMPLEX_COLLECTION', { executionId: 'collect-1', status: 'RUNNING', currentStepName: '마이홈 단지 수집' })))
  expect(screen.getByRole('button', { name: '수집 중지' })).toBeVisible()
})
it('재진입 시 진행 중 수집을 복구하고 끝난 정제 결과는 따로 보이지 않는다', async () => {
  vi.mocked(getDataPipelineStatus).mockImplementation(async type => execution(type, type === 'COMPLEX_COLLECTION'
    ? { executionId: 'collect-1', status: 'RUNNING', currentStepName: '마이홈 단지 수집', workProgress: {
      label: '마이홈 지역', unit: '개 지역', completedCount: 20, totalCount: 250, startedAt: '2026-10-22T00:00:00Z', updatedAt: '2026-10-22T00:01:00Z',
    } } : type === 'COMPLEX_REFINEMENT' ? { executionId: 'refine-1', status: 'COMPLETED' } : {}))
  render(<MemoryRouter><DataPipelineControl domain="complex" /></MemoryRouter>)
  await screen.findByRole('button', { name: '수집 중지' })
  expect(screen.getByText(/20 \/ 250 개 지역/)).toBeVisible()
  expect(screen.queryByRole('region', { name: '이전 정제 실행' })).not.toBeInTheDocument()
  expect(within(stage()).getAllByRole('group', { name: '실행 상태' })).toHaveLength(1)
})
it('시작 응답 유실은 서버 상태로 복구하며 중지 요청도 해당 실행에만 보낸다', async () => {
  const view = await show()
  vi.mocked(startDataPipeline).mockRejectedValue(new Error('연결 실패'))
  vi.mocked(getDataPipelineStatus).mockImplementation(async type => execution(type, type === 'COMPLEX_COLLECTION'
    ? { executionId: 'collect-1', status: 'RUNNING', currentStepName: '마이홈 단지 수집' } : {}))
  vi.mocked(stopDataPipeline).mockResolvedValue(execution('COMPLEX_COLLECTION', { executionId: 'collect-1', status: 'STOPPED' }))
  fireEvent.click(screen.getByRole('button', { name: '단지 원천 수집 실행' }))
  fireEvent.click(await screen.findByRole('button', { name: '수집 중지' }))
  fireEvent.click(screen.getByRole('button', { name: '실행 중지' }))
  await screen.findByText('중지됨')
  expect(stopDataPipeline).toHaveBeenCalledExactlyOnceWith('collect-1')
  view.unmount()
})
it('진행 중인 이전 통합 정제는 별도 안내에서 복구하고 중지할 수 있다', async () => {
  vi.mocked(getDataPipelineStatus).mockImplementation(async type => execution(type, type === 'COMPLEX_SYNC'
    ? { executionId: 'legacy-sync', status: 'RUNNING', currentStepName: '마이홈 단지 정제', totalStepCount: 4,
      completedSteps: ['마이홈 단지 수집', 'LH 임대 카탈로그 수집'] } : {}))
  render(<MemoryRouter><DataPipelineControl domain="complex" /></MemoryRouter>)
  const legacy = await screen.findByRole('region', { name: '이전 정제 실행' })
  expect(within(legacy).getByRole('group', { name: '실행 상태' })).toHaveTextContent('진행 중')
  expect(within(stage()).queryByRole('button', { name: '수집 중지' })).not.toBeInTheDocument()
  expect(within(legacy).getByRole('button', { name: '정제 중지' })).toBeVisible()
  expect(screen.getAllByRole('button', { name: '정제 중지' })).toHaveLength(1)
})
it('새 실행을 접수할 때 과거 통합 실행의 결과를 이번 결과로 표시하지 않는다', async () => {
  vi.mocked(getDataPipelineStatus).mockImplementation(async type => execution(type, type === 'COMPLEX_SYNC'
    ? { executionId: 'old-sync', status: 'COMPLETED', startedAt: '2026-10-21T00:00:00Z', totalStepCount: 4,
      completedStepResults: [{ step: 'COLLECT_MYHOME_COMPLEXES', stepName: '마이홈 단지 수집', report: { storedRowCount: 999 } }] } : {}))
  let resolve: (value: DataPipelineExecution) => void = () => {}
  vi.mocked(startDataPipeline).mockReturnValue(new Promise(complete => { resolve = complete }))
  await show()
  const collection = stage()
  expect(within(collection).getByText('999')).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '단지 원천 수집 실행' }))
  expect(within(collection).queryByText('999')).not.toBeInTheDocument()
  expect(within(collection).getByText(/실행 접수를 확인/)).toBeVisible()
  expect(within(collection).queryByRole('group', { name: '실행 상태' })).not.toBeInTheDocument()
  await act(async () => resolve(execution('COMPLEX_COLLECTION', { executionId: 'new-collect', status: 'COMPLETED', startedAt: '2026-10-22T00:00:00Z' })))
})
