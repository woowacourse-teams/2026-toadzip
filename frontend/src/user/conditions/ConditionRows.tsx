import { Icon } from '../../design-system/components/Icon'
import { displayAnswer } from './conditionDisplay'
import { isFilled, type ConditionDraft, type Question } from './conditionDraft'
import { questionCopy } from './conditionQuestions'
import styles from './ConditionRows.module.css'

/** 입력한 답을 한 줄씩 보인다. 줄을 누르면 그 질문을 고친다. */
export function ConditionRows({ questions, draft, today, onOpen }: {
  readonly questions: readonly Question[]
  readonly draft: ConditionDraft
  readonly today: string
  readonly onOpen: (question: Question) => void
}) {
  return <ul className={styles.rows}>
    {questions.map((question) => {
      const value = displayAnswer(question, draft, today)
      const action = value !== null ? '수정' : isFilled(question, draft) ? '다시 고르기' : '입력하기'
      return <li key={question}><button type="button" data-condition-row={question} onClick={() => onOpen(question)}>
        <span className={styles.label}>{questionCopy(question, draft).label}</span>{' '}
        {value !== null
          ? <><span className={styles.value}>{value}</span>{' '}<span className="visually-hidden">{action}</span></>
          : <span className={styles.empty}>{action}</span>}
        <Icon name="right" size={18} />
      </button></li>
    })}
  </ul>
}
