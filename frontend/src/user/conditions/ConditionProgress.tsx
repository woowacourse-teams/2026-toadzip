import { firstQuestions, type ConditionDraft, type Question } from './conditionDraft'
import { STEP_NAMES } from './conditionFieldCopy'
import { QUESTION_RANGE } from './conditionQuestions'
import styles from './ConditionProgress.module.css'

/** 가족 형태를 고르기 전에는 가족 질문이 몇 개인지 몰라, 고른 뒤 막대가 줄지 않게 가장 긴 경우로 센다. */
const MOST_FAMILY_QUESTIONS = 5

/** 지금 어느 묶음이고 질문이 몇 개 남았는지 */
export function ConditionProgress({ question, draft, today }: { readonly question: Question; readonly draft: ConditionDraft; readonly today: string }) {
  const steps = firstQuestions(draft, today)
  const order = Object.values(steps).flat()
  const left = order.length - order.indexOf(question)
  const known = draft.answers.FAMILY_TYPE !== undefined
  const text = !known ? `질문은 모두 ${QUESTION_RANGE.min}~${QUESTION_RANGE.max}개예요` : left === 1 ? '마지막 질문이에요' : `남은 질문 ${left}개`
  const current = ([1, 2, 3] as const).find((step) => steps[step].includes(question)) ?? 1
  const filled = (step: 1 | 2 | 3) => {
    if (step !== current) return step < current ? 1 : 0
    const total = step === 2 && !known ? MOST_FAMILY_QUESTIONS : steps[step].length
    return (steps[step].indexOf(question) + 1) / total
  }
  return <div className={styles.progress}>
    <p>{text}</p>
    <ol aria-label="입력 순서">
      {([1, 2, 3] as const).map((step) => <li key={step} aria-current={step === current ? 'step' : undefined}>
        <span className={styles.bar} aria-hidden="true"><span style={{ width: `${filled(step) * 100}%` }} /></span>{STEP_NAMES[step]}
      </li>)}
    </ol>
  </div>
}
