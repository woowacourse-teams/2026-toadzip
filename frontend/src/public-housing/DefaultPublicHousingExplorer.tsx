import { type ReactNode, useEffect, useState } from 'react'
import {
  defaultPublicHousingRepository,
  loadLocalPublicHousingMock,
  localPublicHousingMockEnabled,
} from '../housing/defaultPublicHousingRepository.ts'
import { findComplexFloorPlans } from '../housing/complexFloorPlans.ts'
import {
  housingMapRepository,
  type HousingMapRepository,
} from '../housing/housingMapRepository.ts'
import type { PublicHousingRepository } from '../housing/publicHousingRepository.ts'
import type { PublicHousingRegionRepository } from '../housing/publicHousingRegionRepository.ts'
import {
  createSnapshotPublicHousingRepositories,
  decodePublicHousingSnapshot,
} from '../housing/snapshotPublicHousingRepository.ts'
import { createSnapshotPublicHousingRegionRepository } from '../housing/snapshotPublicHousingRegionRepository.ts'
import { createSnapshotIntegratedSearchRepository } from './search/snapshotIntegratedSearchRepository.ts'
import type { IntegratedSearchRepository } from './search/integratedSearchRepository.ts'
import { ComplexFloorPlansContext, createComplexFloorPlanStore } from './floor-plans/ComplexFloorPlansContext.ts'
import { PublicHousingExplorer } from './PublicHousingExplorer.tsx'

type LocalSnapshotState =
  | { readonly status: 'loading' }
  | {
    readonly searchRepository: IntegratedSearchRepository
    readonly repository: PublicHousingRepository
    readonly mapRepository: HousingMapRepository
    readonly regionRepository: PublicHousingRegionRepository
    readonly status: 'ready'
  }
  | { readonly status: 'error' }

interface LocalPublicHousingExplorerProps {
  readonly showWelcome?: boolean
  readonly loadSnapshot?: () => Promise<unknown>
  readonly repository?: PublicHousingRepository
}

export function DefaultPublicHousingExplorer({ showWelcome = true }: { readonly showWelcome?: boolean }) {
  const [floorPlans] = useState(() => createComplexFloorPlanStore(findComplexFloorPlans))
  if (!localPublicHousingMockEnabled) {
    return (
      <ComplexFloorPlansContext value={floorPlans}>
        <PublicHousingExplorer
          showWelcome={showWelcome}
          mapRepository={housingMapRepository}
          repository={defaultPublicHousingRepository}
        />
      </ComplexFloorPlansContext>
    )
  }
  return <LocalPublicHousingExplorer showWelcome={showWelcome} />
}

export function LocalPublicHousingExplorer({
  showWelcome = true,
  loadSnapshot = loadLocalPublicHousingMock,
  repository,
}: LocalPublicHousingExplorerProps) {
  const [retryRevision, setRetryRevision] = useState(0)
  const [state, setState] = useState<LocalSnapshotState>({
    status: 'loading',
  })

  useEffect(() => {
    let active = true
    setState({ status: 'loading' })
    loadSnapshot()
      .then(decodePublicHousingSnapshot)
      .then((snapshot) => {
        if (active) {
          setState({
            ...createSnapshotPublicHousingRepositories(snapshot),
            searchRepository: createSnapshotIntegratedSearchRepository(snapshot),
            regionRepository:
              createSnapshotPublicHousingRegionRepository(snapshot),
            status: 'ready',
          })
        }
      })
      .catch(() => {
        if (active) {
          setState({ status: 'error' })
        }
      })
    return () => {
      active = false
    }
  }, [loadSnapshot, retryRevision])

  if (state.status === 'ready') {
    return (
      <PublicHousingExplorer
        showWelcome={showWelcome}
        streetViewSupported={false}
        mapRepository={state.mapRepository}
        regionRepository={state.regionRepository}
        searchRepository={state.searchRepository}
        repository={repository ?? state.repository}
      />
    )
  }

  if (state.status === 'error') {
    return (
      <LocalMockState role="alert">
        <strong>로컬 mock 데이터를 불러오지 못했습니다.</strong>
        <span>로컬 개발 데이터 파일과 실행 설정을 확인해 주세요.</span>
        <button
          type="button"
          onClick={() => setRetryRevision((current) => current + 1)}
        >
          다시 시도
        </button>
      </LocalMockState>
    )
  }

  return (
    <LocalMockState role="status">
      <strong>로컬 mock 데이터를 준비하고 있습니다.</strong>
    </LocalMockState>
  )
}

function LocalMockState({
  children,
  role,
}: {
  readonly children: ReactNode
  readonly role: 'alert' | 'status'
}) {
  return (
    <div className="local-public-housing-state" role={role}>
      {children}
    </div>
  )
}
