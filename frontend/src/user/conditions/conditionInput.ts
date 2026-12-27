import { carValueProblem, settle } from './conditionAnswers'
import { FIELD_COPY, type StepNumber } from './conditionFieldCopy'
import {
  fieldsOf,
  firstQuestions,
  isAnswered,
  isApplicable,
  isCouple,
  isFilled,
  laterQuestions,
  livesAlone,
  questionOf,
  questionOrder,
  toProfile,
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
  return unansweredQuestions(draft, today)[0] ?? 'summary'
}

function unansweredQuestions(draft: ConditionDraft, today: string): Question[] {
  return questionOrder(draft, today).filter((question) => !isAnswered(question, draft) || carValueProblem(question, draft) !== null)
}

/**
 * 고친 답 때문에 새로 묻게 된 질문. 지역을 바꿔 비운 거주기간처럼 전에 답했던 것도 다시 묻는다.
 * 부부인지가 바뀌면 가족 수는 전에 비어 있었어도 묻는다. 그 뒤에 묻는 집·소득이 가족 수에 따라 달라진다.
 */
function broughtQuestions(before: ConditionDraft, draft: ConditionDraft, today: string): Question[] {
  const recount = isCouple(before) !== isCouple(draft)
  const emptyBefore = unansweredQuestions(before, today).filter((question) => !(recount && question === 'REGISTERED_FAMILY_COUNT'))
  return [
    ...unansweredQuestions(draft, today).filter((question) => !emptyBefore.includes(question)),
    ...laterQuestions(draft, today).filter((question) => !isAnswered(question, draft) && isApplicable(question, before) && isFilled(question, before)),
  ]
}

/**
 * 답한 뒤 갈 곳. 처음 입력할 때는 다음 질문이다.
 * 모아 본 화면에서 하나만 고치러 왔으면 고치기 전(`before`)과 견줘 새로 묻게 된 질문만 더 묻고 돌아간다.
 */
export function nextView(view: Question, draft: ConditionDraft, before: ConditionDraft | null, today: string): View {
  if (before) return broughtQuestions(before, draft, today)[0] ?? 'summary'
  const order = questionOrder(draft, today)
  return order[order.indexOf(view) + 1] ?? 'summary'
}

/** 넘기기 버튼에 적을 말. 누르면 어디로 가는지 알린다. */
export function nextLabel(view: Question, draft: ConditionDraft, before: ConditionDraft | null, today: string): string {
  const target = before ? broughtQuestions(before, draft, today).find((question) => question !== view) ?? 'summary' : nextView(view, draft, null, today)
  if (target !== 'summary') return `다음: ${questionCopy(target, draft).label}`
  if (!before) return '입력한 내용 확인하기'
  return isFilled(view, before) ? '이 답으로 바꾸기' : '이 답 넣기'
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

/** 항목을 채우려면 먼저 답할 질문. 자녀가 있는지 모르는 부부에게는 막내 생년월일보다 자녀를 먼저 묻는다. */
function questionFor(field: ProfileField, draft: ConditionDraft): Question {
  const childrenUnknown = field === 'YOUNGEST_CHILD' && draft.answers.FAMILY_TYPE === 'COUPLE_OR_ENGAGED' && !isApplicable('YOUNGEST_CHILD', draft)
  return childrenUnknown ? 'CHILDREN_COUNT_INCLUDING_FETUS' : questionOf(field, draft)
}

/** 요청한 항목을 정하는 질문. 차량 가격은 차가 있는지와 함께 묻는다. */
function askedQuestions(requested: readonly ProfileField[], draft: ConditionDraft): Question[] {
  return requested.flatMap((field): Question[] => {
    const question = questionFor(field, draft)
    return question === 'FAMILY_CAR_VALUE' || question === 'APPLICANT_CAR_VALUE' ? ['FAMILY_OWNS_CAR', question] : [question]
  })
}

/** 부분 입력 창에 보일 질문. 고친 답 때문에 새로 묻게 된 질문은 이어서 보이고, 한 번 보인 질문(`shown`)은 답한 뒤에도 남긴다. */
export function partialQuestions(requested: readonly ProfileField[], shown: readonly Question[], start: ConditionDraft, draft: ConditionDraft, today: string): Question[] {
  const wanted = [...askedQuestions(requested, draft), ...shown, ...broughtQuestions(start, draft, today)]
  return [...questionOrder(draft, today), ...laterQuestions(draft, today)]
    .filter((question) => isApplicable(question, draft) && (wanted.includes(question) || carValueProblem(question, draft) !== null))
}

/** 비교에 쓰는 값이 달라졌는지. 모르는 값은 답하지 않은 것과 같다. */
export function changedFrom(start: ConditionDraft, draft: ConditionDraft): boolean {
  const known = (target: ConditionDraft) => JSON.stringify(Object.entries(toProfile(target).facts).filter(([, fact]) => fact.state !== 'UNKNOWN'))
  return known(start) !== known(draft)
}

/** 모르면 나중에 입력하기로 넘길 수 있는 질문인지. 혼자 살면 내 집과 내 차만 묻는 것이라 모를 일이 없다. */
export function isSkippable(question: Question, draft: ConditionDraft): boolean {
  if (livesAlone(draft) && FIELD_COPY[question].kind === 'bool') return false
  return fieldsOf(question, draft).every((field) => FIELD_COPY[field].skippable)
}

/** 부분 입력 창을 열 때부터 비어 있어 이번에도 비워 둘 수 있는 질문인지 */
export function isOptional(question: Question, start: ConditionDraft): boolean {
  return isApplicable(question, start) && !isFilled(question, settle(start, question))
}

/**
 * 부분 입력 창에서 저장을 막는 이유. `errors`는 질문마다, `nothing`은 답한 것이 하나도 없을 때다.
 * 전에 답했거나 바꾼 답 때문에 새로 묻는 질문은 비워 둘 수 없다. 비운 채 저장하면 적어 둔 답이 말없이 사라진다.
 * `typed`는 칸에 적은 값의 오류, `unfinished`는 날짜를 적다 만 질문이다.
 */
export function partialProblems({ requested, questions, start, draft, typed, unfinished }: {
  readonly requested: readonly ProfileField[]
  readonly questions: readonly Question[]
  readonly start: ConditionDraft
  readonly draft: ConditionDraft
  readonly typed: QuestionErrors
  readonly unfinished: readonly Question[]
}): { readonly errors: QuestionErrors; readonly nothing: boolean } {
  const errors: QuestionErrors = {}
  for (const question of questions) {
    const blank = unfinished.includes(question) || !isOptional(question, start) && !isAnswered(question, draft)
    const message = typed[question] ?? (blank ? missingMessage(question) : undefined)
    if (message) errors[question] = message
  }
  const conflict = questions.findLast((question) => carValueProblem(question, draft) !== null)
  if (conflict) errors[conflict] = carValueProblem(conflict, draft) ?? undefined
  if (Object.keys(errors).length > 0) return { errors, nothing: false }
  const asked = askedQuestions(requested, draft)
  const empty = questions.filter((question) => asked.includes(question) && !isFilled(question, draft))
  if (empty.length === 0 || changedFrom(start, draft)) return { errors, nothing: false }
  return empty.length > 1 ? { errors, nothing: true } : { errors: { [empty[0]]: missingMessage(empty[0]) }, nothing: false }
}

export function partialTitle(requested: readonly ProfileField[], original: ConditionDraft): string {
  const questions = [...new Set(requested.map((field) => questionFor(field, original)))]
  const editing = questions.every((question) => isFilled(question, original))
  if (questions.length === 1) return `${questionCopy(questions[0], original).label} ${editing ? '수정' : '입력'}`
  return editing ? '정보 수정' : '추가 정보 입력'
}

/** 항목들을 채우려면 답할 질문의 이름. 한 질문이 여러 항목을 정하면 한 번만 적는다. */
export function askedLabels(fields: readonly ProfileField[], draft: ConditionDraft): string[] {
  const labels = new Map<Question, string>()
  for (const field of fields) {
    const question = questionFor(field, draft)
    // 고르는 질문의 이름('주택', '맞벌이')은 떼어 놓으면 무엇을 답하는지 모호해 항목 이름을 쓴다.
    if (!labels.has(question)) labels.set(question, FIELD_COPY[question].kind === 'bool' ? FIELD_COPY[field].label : questionCopy(question, draft).label)
  }
  return [...labels.values()]
}

export function submitLabel(request: InputRequest, editing: boolean, member: boolean): string {
  if (request.mode === 'partial') return request.origin === 'detail' ? '저장하고 다시 비교' : '저장하기'
  if (editing || request.origin === 'mypage') return '저장하기'
  const goal = request.origin === 'list' ? '지원 가능한 공고 확인하기' : '이 공고와 비교하기'
  return member ? goal : `로그인하고 ${goal}`
}
