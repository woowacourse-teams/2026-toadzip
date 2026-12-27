import { firstQuestions, type ConditionDraft, type Question } from './conditionDraft'
import { STEP_NAMES } from './conditionFieldCopy'
import styles from './ConditionProgress.module.css'

/** 가족 형태를 고르기 전에는 가족 질문이 몇 개인지 몰라, 고른 뒤 막대가 줄지 않게 가장 긴 경우로 센다. */
const MOST_FAMILY_QUESTIONS = 5

/** 어디까지 왔는지 묶음별 막대로 보인다. 남은 질문 수는 답에 따라 달라져 적지 않는다. */
export function ConditionProgress({ question, draft, today }: {
  readonly question: Question
  readonly draft: ConditionDraft
  readonly today: string
}) {
  const steps = firstQuestions(draft, today)
  const known = draft.answers.FAMILY_TYPE !== undefined
  const current = ([1, 2, 3] as const).find((step) => steps[step].includes(question)) ?? 1
  const filled = (step: 1 | 2 | 3) => {
    if (step !== current) return step < current ? 1 : 0
    const total = step === 2 && !known ? MOST_FAMILY_QUESTIONS : steps[step].length
    return (steps[step].indexOf(question) + 1) / total
  }
  return <ol className={styles.progress} aria-label="입력 순서">
    {([1, 2, 3] as const).map((step) => <li key={step} aria-current={step === current ? 'step' : undefined}>
      <span className={styles.bar} aria-hidden="true"><span style={{ width: `${filled(step) * 100}%` }} /></span>{STEP_NAMES[step]}
    </li>)}
  </ol>
}
