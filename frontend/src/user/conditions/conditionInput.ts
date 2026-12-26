import { carValuesConflict } from './conditionAnswers'
import { FIELD_COPY, type StepNumber } from './conditionFieldCopy'
import {
  fieldsOf,
  firstQuestions,
  isAnswered,
  isApplicable,
  isFilled,
  laterQuestions,
  questionOf,
  questionOrder,
  type ConditionDraft,
  type Question,
} from './conditionDraft'
import { questionCopy } from './conditionQuestions'
import type { ProfileField } from './conditionsModel'

/** 입력 창을 연 곳. 완료 버튼 문구와 저장 뒤 동작이 달라진다. */
export type InputOrigin = 'detail' | 'list' | 'mypage'

export type InputRequest =
  /** step은 여는 자리다. 저장한 조건을 고칠 때 3은 가족 형태부터, 나머지는 입력한 내용을 모아 본 화면부터 연다. */
  | { readonly mode: 'full'; readonly step: StepNumber | 4; readonly origin: InputOrigin }
  | { readonly mode: 'partial'; readonly fields: readonly ProfileField[]; readonly origin: InputOrigin }

/** 창에 보이는 것: 질문 하나, 또는 입력한 내용을 모아 본 화면 */
export type View = Question | 'summary'

export type QuestionErrors = Partial<Record<Question, string>>

export function firstView(request: InputRequest, draft: ConditionDraft, { editing, today }: { readonly editing: boolean; readonly today: string }): View {
  if (request.mode === 'full' && editing && request.step === 3) return 'FAMILY_TYPE'
  if (editing || request.mode === 'full' && request.step === 4) return 'summary'
  return questionOrder(draft, today).find((question) => !isAnswered(question, draft)) ?? 'summary'
}

export function unansweredQuestions(draft: ConditionDraft, today: string): Question[] {
  return questionOrder(draft, today).filter((question) => !isAnswered(question, draft))
}

/**
 * 답한 뒤 갈 곳. 처음 입력할 때는 다음 질문이다.
 * 모아 본 화면에서 하나만 고치러 왔으면(`skipped`) 그 답 때문에 새로 생긴 질문만 더 묻고 돌아간다.
 */
export function nextView(view: Question, draft: ConditionDraft, skipped: readonly Question[] | null, today: string): View {
  if (skipped) return unansweredQuestions(draft, today).find((question) => !skipped.includes(question)) ?? 'summary'
  const order = questionOrder(draft, today)
  return order[order.indexOf(view) + 1] ?? 'summary'
}

/** 몇 번째 묶음을 답하는 중인지. 4는 입력을 마친 것 */
export function stepOf(view: View, draft: ConditionDraft, today: string): StepNumber | 4 {
  if (view === 'summary') return 4
  const steps = firstQuestions(draft, today)
  return ([1, 2, 3] as const).find((step) => steps[step].includes(view)) ?? 4
}

export function missingMessage(question: Question): string {
  switch (FIELD_COPY[question].kind) {
    case 'date':
    case 'dateEvent': return '날짜를 여덟 자리로 입력해 주세요.'
    case 'region': return '시·군·구까지 골라 주세요.'
    case 'money': return '금액을 입력해 주세요.'
    case 'months': return '기간을 입력해 주세요.'
    default: return '하나를 골라 주세요.'
  }
}

/** 요청한 항목을 정하는 질문. 차량 가격은 차가 있는지와 함께 묻는다. */
function askedQuestions(requested: readonly ProfileField[], draft: ConditionDraft): Question[] {
  return requested.flatMap((field): Question[] => {
    const question = questionOf(field, draft)
    return question === 'FAMILY_CAR_VALUE' || question === 'APPLICANT_CAR_VALUE' ? ['FAMILY_OWNS_CAR', question] : [question]
  })
}

/** 부분 입력 창에 보일 질문. 고친 답 때문에 새로 생긴 질문은 이어서 보인다. */
export function partialQuestions(requested: readonly ProfileField[], start: ConditionDraft, draft: ConditionDraft, today: string): Question[] {
  const asked = askedQuestions(requested, draft)
  const order = questionOrder(draft, today)
  const emptyBefore = unansweredQuestions(start, today)
  const changed = (question: Question) => fieldsOf(question, draft).some((field) => JSON.stringify(start.answers[field]) !== JSON.stringify(draft.answers[field]))
  const brought = order.filter((question) => !emptyBefore.includes(question) && (!isAnswered(question, draft) || changed(question)))
  return [...order, ...laterQuestions(draft, today)].filter((question) => isApplicable(question, draft) && (asked.includes(question) || brought.includes(question)))
}

/** 비어 있던 질문 가운데 하나라도 답해야 저장한다. 여럿을 한 번에 물을 때 모르는 것은 비워 둘 수 있다. */
export function partialErrors(requested: readonly ProfileField[], start: ConditionDraft, draft: ConditionDraft, current: QuestionErrors, today: string): QuestionErrors {
  const questions = partialQuestions(requested, start, draft, today)
  const errors: QuestionErrors = {}
  for (const question of questions) if (current[question]) errors[question] = current[question]
  if (questions.includes('FAMILY_CAR_VALUE') && questions.includes('APPLICANT_CAR_VALUE') && carValuesConflict(draft)) {
    errors.APPLICANT_CAR_VALUE = '가족 차량 최고 가격보다 높을 수 없어요.'
  }
  const asked = askedQuestions(requested, draft)
  const empty = questions.filter((question) => asked.includes(question) && !isFilled(question, start))
  if (!Object.keys(errors).length && empty.length && !empty.some((question) => isFilled(question, draft))) errors[empty[0]] = missingMessage(empty[0])
  return errors
}

export function partialTitle(requested: readonly ProfileField[], original: ConditionDraft): string {
  const questions = [...new Set(requested.map((field) => questionOf(field, original)))]
  const editing = questions.every((question) => isFilled(question, original))
  if (questions.length === 1) return `${questionCopy(questions[0], original).label} ${editing ? '수정' : '입력'}`
  return editing ? '정보 수정' : '추가 정보 입력'
}

export function submitLabel(request: InputRequest, editing: boolean, member: boolean): string {
  if (request.mode === 'partial') return request.origin === 'detail' ? '저장하고 다시 비교' : '저장하기'
  if (editing || request.origin === 'mypage') return '저장하기'
  const goal = request.origin === 'list' ? '지원 가능한 공고 확인하기' : '이 공고와 비교하기'
  return member ? goal : `로그인하고 ${goal}`
}
