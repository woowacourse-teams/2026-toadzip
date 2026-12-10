import { fireEvent, render, screen } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { LhAnnouncementQualityPanel } from './LhAnnouncementQualityPanel'
import type { DataPipelineExecution, LhAnnouncementQuality } from './api'

const apiMocks = vi.hoisted(() => ({
  getLhAnnouncementQuality: vi.fn(),
}))

vi.mock('./api', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./api')>()),
  ...apiMocks,
}))

beforeEach(() => {
  apiMocks.getLhAnnouncementQuality.mockReset()
  apiMocks.getLhAnnouncementQuality.mockResolvedValue(quality())
})

it('수집 성공률과 제품 충족률 및 미연결 사유를 서로 구분해 표시한다', async () => {
  render(<LhAnnouncementQualityPanel collectionExecution={collectionExecution()} />)

  expect(await screen.findByText('1/2 (50%)')).toBeVisible()
  expect(screen.getByText('2/2 (100%)')).toBeVisible()
  expect(screen.getAllByText('1/3 (33%)')).toHaveLength(2)
  expect(screen.getByText('주택형 후보 모호: 2행')).toBeVisible()
  expect(screen.getByText('원천 선택 충돌 1건')).toBeVisible()
  expect(screen.queryByText('공급 원천 확보')).not.toBeInTheDocument()
  expect(screen.queryByText(/최근 LH 공급 수집/)).not.toBeInTheDocument()
  expect(screen.queryByText(/기존 공급 원천 유지/)).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: '확인한 정정 반영' })).not.toBeInTheDocument()
  expect(screen.getByText('상세 원천 확보')).toBeVisible()
  expect(screen.getByText(/과거 성공도 포함하며 이번 실행의 성공률이나 현재 값의 최신성을 뜻하지 않습니다/)).toBeVisible()
  expect(screen.getAllByText(/^가장 최근 실제 수집 /)).toHaveLength(1)
  expect(screen.queryByText(/기존 숫자 금액 유지/)).not.toBeInTheDocument()
  expect(screen.getByText('미수집 LH 임대 공고 조사 후보 4건')).toBeVisible()
  fireEvent.click(screen.getByText('미수집 LH 임대 공고 조사 후보 4건'))
  expect(screen.getByText(/수집 대상 중 상세 원천이 현재 조회 조건으로 아직 수집되지 않은 공고입니다/)).toBeVisible()
  expect(screen.getByText('공고 번호 pan-2')).toBeVisible()
  expect(screen.getByText('원천 식별자 03:06:063:pan-2')).toBeVisible()
})

it('품질 조회 실패를 빈 결과로 표시하지 않는다', async () => {
  apiMocks.getLhAnnouncementQuality.mockRejectedValue(new Error('품질 조회 실패'))
  render(<LhAnnouncementQualityPanel collectionExecution={collectionExecution()} />)

  expect(await screen.findByRole('alert')).toHaveTextContent('품질 조회 실패')
  expect(screen.queryByText('대상 없음')).not.toBeInTheDocument()
})

function quality(): LhAnnouncementQuality {
  return {
    observedAt: '2026-09-28T00:00:00Z',
    connection: { total: 3, complexLinked: 2, housingTypeLinked: 1,
      unlinkedReasons: { '주택형 후보 모호': 2 } },
    amounts: { total: 3, fulfilled: 1 },
    schedules: { total: 1, reviewed: 1, withApplicationSchedule: 1 },
    detailCollection: { totalRequests: 2, collectedRequests: 2, latestCollectedAt: '2026-09-28T00:00:00Z' },
    unlinkedLhLeaseCatalogCount: 4,
    unlinkedLhCandidates: [{ panId: 'pan-2', sourceKey: '03:06:063:pan-2',
      changedAt: '2026-09-28T00:00:00Z' }],
  }
}

function collectionExecution(): DataPipelineExecution {
  return {
    executionId: 'run-1', type: 'ANNOUNCEMENT_COLLECTION', status: 'COMPLETED',
    currentStepName: null, currentStepIndex: 0, totalStepCount: 4,
    completedSteps: [], skippedSteps: [], partiallyFailedSteps: [], failure: null,
    completedStepResults: [{ step: 'COLLECT_LH_ANNOUNCEMENT_DETAILS',
      stepName: 'LH 공고 상세 원본 수집', report: { successfulRequestCount: 1, failedRequestCount: 2, selectionFailedRequestCount: 1 } }],
  }
}
