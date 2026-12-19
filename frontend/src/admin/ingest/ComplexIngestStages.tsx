import { Button } from '../../design-system/components/Button'
import type { DataPipelineExecution, DataPipelineType } from './api'
import type { PipelineViewState } from './pipelineSteps'
import { ComplexExecutionResult, ComplexExecutionSummary, ComplexExecutionStop } from './ComplexExecutionResult'
import { pipelineStepDefinitions, pipelineStepSequences } from './pipelineSteps'
import styles from './ComplexIngest.module.css'
import { ComplexStageHelp } from './ComplexStageHelp'

export function ComplexIngestStages({ states, disabled, collectionBlocked = false, startingType, stopping, onStart, onStop, onRefresh }: {
  states: Record<DataPipelineType, PipelineViewState>; disabled: boolean; collectionBlocked?: boolean; startingType: DataPipelineType | null
  stopping: Partial<Record<DataPipelineType, boolean>>; onStart: (type: DataPipelineType) => void
  onStop: (type: DataPipelineType) => void; onRefresh: (type: DataPipelineType) => void
}) {
  const combined = states.COMPLEX_SYNC.execution
  function latest(type: 'COMPLEX_COLLECTION' | 'COMPLEX_REFINEMENT'): DataPipelineExecution {
    const own = states[type].execution
    if (startingType === type) return own
    return combined.status === 'RUNNING' || (Date.parse(combined.startedAt ?? '') || 0) > (Date.parse(own.startedAt ?? '') || 0)
      ? combined : own
  }
  const collection = latest('COMPLEX_COLLECTION')
  const collecting = collection.status === 'RUNNING' && (collection.type !== 'COMPLEX_SYNC'
    || pipelineStepSequences.COMPLEX_COLLECTION.some(step => pipelineStepDefinitions[step] === collection.currentStepName)
    || !collection.currentStepName)
  const refinement = latest('COMPLEX_REFINEMENT')
  const refining = refinement.status === 'RUNNING' && (refinement.type === 'COMPLEX_REFINEMENT'
    || pipelineStepSequences.COMPLEX_REFINEMENT.some(step => pipelineStepDefinitions[step] === refinement.currentStepName))
  function result(type: 'COMPLEX_COLLECTION' | 'COMPLEX_REFINEMENT') {
    const execution = latest(type)
    return <>
      <ComplexExecutionResult key={`${execution.executionId}-${type}`} execution={execution} showSummary={false}
        phase={type === 'COMPLEX_COLLECTION' ? 'collection' : 'refinement'} pending={startingType === type}
        stopping={stopping[execution.type]} />
      {[type, 'COMPLEX_SYNC' as const].map(value => states[value].requestError && <div role="alert" className={styles.notice} key={value}>
        <p>{states[value].requestError}</p><button type="button" onClick={() => onRefresh(value)}>상태 다시 확인</button>
      </div>)}
    </>
  }
  return <div className={styles.stages}>
    {refining && <section className={styles.stage} aria-label="이전 정제 실행">
      <header><h2>이전 정제 실행</h2><ComplexExecutionSummary execution={refinement} stopping={stopping[refinement.type]} /></header>
      <ComplexExecutionStop execution={refinement} label="정제 중지" stopping={stopping[refinement.type]} onStop={() => onStop(refinement.type)} />
      {result('COMPLEX_REFINEMENT')}
    </section>}
    <section className={styles.stage} id="complex-collection" aria-labelledby="complex-collection-title">
      <header><div className={styles.stageTitle}><div className={styles.helpLabel}><h2 id="complex-collection-title">단지 원천 수집</h2>
        <ComplexStageHelp stage="단지 원천 수집">마이홈 단지와 LH 임대 카탈로그를 수집해 원본을 저장합니다.</ComplexStageHelp></div></div>
        <ComplexExecutionSummary execution={collection} pending={startingType === 'COMPLEX_COLLECTION'} stopping={stopping[collection.type]} /></header>
      <div className={styles.executionActions} role="group" aria-label="단지 원천 수집 실행 제어">
        <Button data-design-system disabled={disabled || collectionBlocked} onClick={() => onStart('COMPLEX_COLLECTION')}>단지 원천 수집 실행</Button>
        {collecting && <ComplexExecutionStop execution={collection} label="수집 중지" stopping={stopping[collection.type]} onStop={() => onStop(collection.type)} />}
      </div>
      {result('COMPLEX_COLLECTION')}
    </section>
  </div>
}
