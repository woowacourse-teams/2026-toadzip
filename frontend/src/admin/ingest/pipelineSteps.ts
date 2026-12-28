import type { DataPipelineExecution, DataPipelineType } from './api'
import type { AdminIconName } from '../shared/AdminIcon'

const definitions = {
  COLLECT_MYHOME_COMPLEXES: '마이홈 단지 수집',
  COLLECT_LH_LEASE_CATALOG: 'LH 임대 카탈로그 수집',
  REGISTER_MYHOME_COMPLEXES: '준비된 신규 단지 등록',
  MAP_MYHOME_COMPLEXES: '마이홈 단지 정제',
  ENRICH_LH_HOUSING_TYPE_HOUSEHOLDS: 'LH 주택형 세대수 보강',
  COLLECT_REFINE_SH_ANNOUNCEMENTS: 'SH 공고 수집·정제',
  COLLECT_REFINE_GH_ANNOUNCEMENTS: 'GH 공고 수집·정제',
  COLLECT_REFINE_LH_ANNOUNCEMENTS: 'LH 공고 수집·정제',
  COLLECT_REFINE_FLOOR_PLANS: '평면도 수집·정제',
  COLLECT_RECRUITMENT_RESULTS: '지난 모집 결과 수집',
  COLLECT_REFINE_MAINTENANCE_FEES: '관리비 수집·정제',
  COLLECT_LH_ANNOUNCEMENT_CATALOG: 'LH 공고 목록 수집',
  COLLECT_LH_ANNOUNCEMENT_SUPPLIES: 'LH 공고 공급 원본 수집',
  COLLECT_LH_ANNOUNCEMENT_DETAILS: 'LH 공고 상세 원본 수집',
  MAP_LH_ANNOUNCEMENTS: 'LH 공고 정제',
  // 지원 종료한 단계다. 지난 실행 이력의 단계 이름을 읽도록 남긴다.
  COLLECT_MYHOME_ANNOUNCEMENTS: '마이홈 공고 수집',
  MAP_MYHOME_ANNOUNCEMENTS: '마이홈 공고 정제',
  ENRICH_LH_ANNOUNCEMENTS: 'LH 공고 상세·공급 정보 보강',
  // SH·GH 공고 수집과 정제를 한 단계로 합치기 전의 두 단계다.
  COLLECT_SH_ANNOUNCEMENTS: 'SH 공고 원천 수집',
  COLLECT_GH_ANNOUNCEMENTS: 'GH 공고 원천 수집',
  MAP_SH_ANNOUNCEMENTS: 'SH 공고 정제',
  MAP_GH_ANNOUNCEMENTS: 'GH 공고 정제',
} as const
type Step = keyof typeof definitions
const complexCollection: Step[] = ['COLLECT_MYHOME_COMPLEXES', 'COLLECT_LH_LEASE_CATALOG']
const complexRefinement: Step[] = ['MAP_MYHOME_COMPLEXES', 'ENRICH_LH_HOUSING_TYPE_HOUSEHOLDS']
const announcementCollection: Step[] = ['COLLECT_LH_ANNOUNCEMENT_CATALOG', 'COLLECT_LH_ANNOUNCEMENT_DETAILS']
const announcementRefinement: Step[] = ['MAP_LH_ANNOUNCEMENTS']
const sequences: Record<DataPipelineType, Step[]> = {
  COMPLEX_REGISTRATION: ['REGISTER_MYHOME_COMPLEXES'],
  COMPLEX_COLLECTION: complexCollection, COMPLEX_REFINEMENT: complexRefinement,
  COMPLEX_SYNC: [...complexCollection, ...complexRefinement],
  ANNOUNCEMENT_COLLECTION: announcementCollection, ANNOUNCEMENT_REFINEMENT: announcementRefinement,
  ANNOUNCEMENT_SYNC: ['COLLECT_LH_ANNOUNCEMENT_CATALOG', 'COLLECT_REFINE_LH_ANNOUNCEMENTS'],
  SH_ANNOUNCEMENT_COLLECTION: ['COLLECT_REFINE_SH_ANNOUNCEMENTS'],
  GH_ANNOUNCEMENT_COLLECTION: ['COLLECT_REFINE_GH_ANNOUNCEMENTS'],
  FLOOR_PLAN_COLLECTION: ['COLLECT_REFINE_FLOOR_PLANS'],
  RECRUITMENT_RESULT_COLLECTION: ['COLLECT_RECRUITMENT_RESULTS'],
  MAINTENANCE_FEE_COLLECTION: ['COLLECT_REFINE_MAINTENANCE_FEES'],
  // 지원 종료한 마이홈 공고 단건 등록이다. 지난 실행 이력을 보여 주려고 단계 구성을 남긴다.
  ANNOUNCEMENT_REGISTRATION: ['COLLECT_MYHOME_ANNOUNCEMENTS', 'COLLECT_LH_ANNOUNCEMENT_SUPPLIES',
    'COLLECT_LH_ANNOUNCEMENT_DETAILS', 'MAP_MYHOME_ANNOUNCEMENTS'],
}
// 공고 정제가 LH 공고 정제 한 단계로 바뀌기 전의 실행 이력은 기록된 옛 정제 단계로 보여 준다.
const legacyAnnouncementRefinement: Step[] = ['MAP_MYHOME_ANNOUNCEMENTS', 'ENRICH_LH_ANNOUNCEMENTS']
// 공고 수집에서 마이홈 공고 수집을 빼기 전의 실행 이력은 그 단계를 맨 앞에 보여 준다.
const legacyAnnouncementCollection: Step = 'COLLECT_MYHOME_ANNOUNCEMENTS'
// SH·GH 공고 수집과 정제를 한 단계로 합치기 전의 실행 이력은 그때 기록된 두 단계로 보여 준다.
const legacyBoardSteps: Partial<Record<DataPipelineType, Step[]>> = {
  SH_ANNOUNCEMENT_COLLECTION: ['COLLECT_SH_ANNOUNCEMENTS', 'MAP_SH_ANNOUNCEMENTS'],
  GH_ANNOUNCEMENT_COLLECTION: ['COLLECT_GH_ANNOUNCEMENTS', 'MAP_GH_ANNOUNCEMENTS'],
}
// 공고 수집이 LH 공급 API 수집을 하던 때의 실행 이력은 그때 기록된 공급 수집 단계를 상세 앞에 보여 준다.
const legacyAnnouncementSupplyCollection: Step[] = ['COLLECT_LH_ANNOUNCEMENT_CATALOG',
  'COLLECT_LH_ANNOUNCEMENT_SUPPLIES', 'COLLECT_LH_ANNOUNCEMENT_DETAILS']
// LH 공고 갱신이 목록 수집 뒤 공급·상세 수집과 전체 정제를 따로 하던 때의 실행 이력은 그때 기록된 단계로 보여 준다.
const legacyAnnouncementSyncSteps: Step[] = ['COLLECT_LH_ANNOUNCEMENT_SUPPLIES', 'COLLECT_LH_ANNOUNCEMENT_DETAILS', 'MAP_LH_ANNOUNCEMENTS']
function sequenceOf(execution: DataPipelineExecution): Step[] {
  const recorded = new Set([...execution.completedSteps, execution.currentStepName, execution.failure?.stepName,
    ...execution.skippedSteps.map(item => item.stepName),
    ...[...execution.partiallyFailedSteps, ...(execution.completedStepResults ?? [])].flatMap(item => [item.step, item.stepName])])
  const wasRecorded = (step: Step) => recorded.has(step) || recorded.has(definitions[step])
  let steps = sequences[execution.type]
  if (execution.type === 'ANNOUNCEMENT_SYNC' && legacyAnnouncementSyncSteps.some(wasRecorded)) {
    steps = [...legacyAnnouncementSupplyCollection, ...announcementRefinement]
  }
  if (execution.type === 'ANNOUNCEMENT_COLLECTION' && wasRecorded('COLLECT_LH_ANNOUNCEMENT_SUPPLIES')) {
    steps = legacyAnnouncementSupplyCollection
  }
  const legacyBoard = legacyBoardSteps[execution.type]
  if (legacyBoard) {
    if (!legacyBoard.some(wasRecorded)) return steps
    // 정제 연결 전 성공 이력에는 실제 수행한 수집만 보여 준다.
    return execution.status === 'COMPLETED' && execution.completedSteps.length === 1 ? legacyBoard.slice(0, 1) : legacyBoard
  }
  if (!steps.includes('COLLECT_LH_ANNOUNCEMENT_CATALOG') && !steps.includes('MAP_LH_ANNOUNCEMENTS')) return steps
  const collection = steps.includes('COLLECT_LH_ANNOUNCEMENT_CATALOG') && wasRecorded(legacyAnnouncementCollection)
    ? [legacyAnnouncementCollection, ...steps] : steps
  if (!steps.includes('MAP_LH_ANNOUNCEMENTS') || !legacyAnnouncementRefinement.some(wasRecorded)) return collection
  return [...collection.filter(step => step !== 'MAP_LH_ANNOUNCEMENTS'), ...legacyAnnouncementRefinement]
}
// 표시 아이콘은 ComplexStatusBadge와 같은 이름을 써서 수집 화면 두 곳이 같은 상태를 같은 모양으로 보인다.
const states = {
  waiting: ['clock', '대기'], running: ['progress', '진행'], success: ['check', '성공'],
  partial: ['alert', '부분 실패'], failed: ['close', '실패'], skipped: ['dash', '생략'],
  stopped: ['square', '중지'], unexecuted: ['dash', '미실행'],
} as const satisfies Record<string, readonly [AdminIconName, string]>

function stepState(execution: DataPipelineExecution, step: Step): keyof typeof states {
  const name = definitions[step]
  if (execution.partiallyFailedSteps.some(item => item.step === step || item.stepName === name)) return 'partial'
  if (execution.skippedSteps.some(item => item.stepName === name)) return 'skipped'
  if (execution.completedSteps.includes(name)) return 'success'
  if (execution.status === 'FAILED' && execution.failure?.stepName === name) return 'failed'
  if (execution.currentStepName === name && execution.status === 'RUNNING') return 'running'
  if (execution.currentStepName === name && execution.status === 'STOPPED') return 'stopped'
  return execution.status === 'RUNNING' || execution.status === 'IDLE' ? 'waiting' : 'unexecuted'
}

// 단지 실행에서 조회할 수 있는 오류는 외부 수집 실패뿐이라 수집 단계가 있는 실행에만 오류 조회를 둔다.
function hasRunErrors(type: DataPipelineType, phase?: 'collection' | 'refinement') {
  if (phase) return phase === 'collection'
  return type === 'COMPLEX_COLLECTION' || type === 'COMPLEX_SYNC'
}

export { definitions as pipelineStepDefinitions, sequences as pipelineStepSequences, sequenceOf as pipelineStepSequenceOf, stepState as pipelineStepState, states as pipelineStepStates, hasRunErrors }
export type { Step }

/** 실행 하나의 화면 상태. 마지막으로 확인한 실행과, 그 뒤 요청이 실패했을 때의 안내를 함께 둔다. */
export type PipelineViewState = {
  execution: DataPipelineExecution
  requestError: string | null
}
