import { firstQuestions, questionRange, type ConditionDraft, type Question } from './conditionDraft'
import { STEP_NAMES } from './conditionFieldCopy'
import { displayAnswer } from './conditionDisplay'
import { TickIcon } from './conditionIcons'
import { questionCopy } from './conditionQuestions'
import styles from './ConditionProgress.module.css'

/** 가족 형태를 고르기 전에는 가족 질문이 몇 개인지 몰라, 고른 뒤 막대가 줄지 않게 가장 긴 경우로 센다. */
const MOST_FAMILY_QUESTIONS = 5

/** 지금 어느 묶음이고 질문이 몇 개 남았는지. 고른 답은 다음 질문이 뜨며 사라지므로 방금 한 답(`answered`)을 한 줄로 남긴다. */
export function ConditionProgress({ question, answered, draft, today }: {
  readonly question: Question
  readonly answered: Question | null
  readonly draft: ConditionDraft
  readonly today: string
}) {
  const steps = firstQuestions(draft, today)
  const place = Object.values(steps).flat().indexOf(question)
  const [least, most] = questionRange(draft, today).map((total) => total - place)
  const text = most === 1 ? '마지막 질문이에요' : `남은 질문 ${least === most ? most : `${least}~${most}`}개`
  const known = draft.answers.FAMILY_TYPE !== undefined
  const current = ([1, 2, 3] as const).find((step) => steps[step].includes(question)) ?? 1
  const value = answered && displayAnswer(answered, draft, today)
  const filled = (step: 1 | 2 | 3) => {
    if (step !== current) return step < current ? 1 : 0
    const total = step === 2 && !known ? MOST_FAMILY_QUESTIONS : steps[step].length
    return (steps[step].indexOf(question) + 1) / total
  }
  return <div className={styles.progress}>
    <div className={styles.line}>
      <p>{text}</p>
      <p className={styles.answered} role="status">{answered && <>{value !== null && <TickIcon size={12} />}<span>{questionCopy(answered, draft).label}</span>{' '}<b>{value ?? '나중에 입력'}</b></>}</p>
    </div>
    <ol aria-label="입력 순서">
      {([1, 2, 3] as const).map((step) => <li key={step} aria-current={step === current ? 'step' : undefined}>
        <span className={styles.bar} aria-hidden="true"><span style={{ width: `${filled(step) * 100}%` }} /></span>{STEP_NAMES[step]}
      </li>)}
    </ol>
  </div>
}
