import { findCatalogRegion } from '../../housing/publicHousingRegion'
import { FAMILY_DETAIL_FIELDS } from './conditionFieldCopy'
import { LATER, answerOf, fieldsOf, hasValue, isCouple, livesAlone, setAnswer, type ConditionDraft, type DraftAnswer, type Question } from './conditionDraft'
import { formatWon } from './conditionFormat'
import type { ProfileField } from './conditionsModel'

export type OwnerQuestion = 'FAMILY_OWNS_HOUSE' | 'FAMILY_OWNS_CAR'
/** 가족 가운데 누가 가졌는지. 답 하나로 본인 항목과 가족 항목이 함께 정해진다. */
export type Owner = 'none' | 'me' | 'others'
export type Situation = 'student' | 'seeker' | 'none'

const APPLICANT_OWNS = { FAMILY_OWNS_HOUSE: 'APPLICANT_OWNS_HOUSE', FAMILY_OWNS_CAR: 'APPLICANT_OWNS_CAR' } as const
const HOUSEHOLD_FIELDS: readonly ProfileField[] = [...FAMILY_DETAIL_FIELDS, 'HOUSEHOLD_MONTHLY_INCOME']

/** 가족 기준 질문이 가리키는 사람들. 이것이 바뀌면 가족 기준 답과 칸에 적던 글자를 비우고 다시 묻는다. */
export function householdOf(draft: ConditionDraft): 'alone' | 'couple' | 'family' {
  if (isCouple(draft)) return 'couple'
  return livesAlone(draft) ? 'alone' : 'family'
}

/** `householdOf`에 따라 묻는 사람이 달라지는 질문 */
export function asksHousehold(question: Question): boolean {
  return HOUSEHOLD_FIELDS.includes(question)
}

function write(draft: ConditionDraft, values: readonly (readonly [ProfileField, DraftAnswer | undefined])[]): ConditionDraft {
  let next = draft
  if (values.some(([field, value]) => value !== undefined && FAMILY_DETAIL_FIELDS.includes(field))) next = { ...next, familyDetails: 'PROVIDED' }
  for (const [field, value] of values) next = setAnswer(next, field, value)
  // 가족 수에 배우자를 넣는지가 바뀌면 가족 수부터 다시 묻는다.
  if (isCouple(next) !== isCouple(draft)) next = setAnswer(next, 'REGISTERED_FAMILY_COUNT', undefined)
  if (householdOf(next) !== householdOf(draft)) for (const field of HOUSEHOLD_FIELDS) next = setAnswer(next, field, undefined)
  return next
}

/** 질문이 정하는 항목에 같은 값을 적는다. 혼자 살면 본인 값과 가족 값이 함께 정해진다. */
export function answer(draft: ConditionDraft, question: Question, value: DraftAnswer | undefined): ConditionDraft {
  return write(draft, fieldsOf(question, draft).map((field) => [field, value]))
}

/** 지금은 답하지 않기로 한다. 전에 본인 값만 적어 두었으면 그 값은 남긴다. */
export function answerLater(draft: ConditionDraft, question: Question): ConditionDraft {
  const fields = fieldsOf(question, draft)
  const empty = fields.filter((field) => !hasValue(answerOf(field, draft)))
  return write(draft, (empty.length > 0 ? empty : fields).map((field) => [field, LATER]))
}

export function ownerOf(draft: ConditionDraft, question: OwnerQuestion): Owner | null {
  const family = answerOf(question, draft)
  const mine = draft.answers[APPLICANT_OWNS[question]]
  if (mine === true) return 'me'
  if (family === false) return 'none'
  if (mine !== false) return null
  if (family === true) return 'others'
  return livesAlone(draft) ? 'none' : null
}

export function answerOwner(draft: ConditionDraft, question: OwnerQuestion, owner: Owner): ConditionDraft {
  return write(draft, [[APPLICANT_OWNS[question], owner === 'me'], [question, owner !== 'none']])
}

export function situationOf({ answers }: ConditionDraft): Situation | null {
  if (answers.IS_UNIVERSITY_STUDENT === true) return 'student'
  if (answers.IS_JOB_SEEKER === true) return 'seeker'
  return answers.IS_UNIVERSITY_STUDENT === false && answers.IS_JOB_SEEKER === false ? 'none' : null
}

export function answerSituation(draft: ConditionDraft, situation: Situation): ConditionDraft {
  return write(draft, [['IS_UNIVERSITY_STUDENT', situation === 'student'], ['IS_JOB_SEEKER', situation === 'seeker']])
}

/** 태아를 포함한 자녀 수. 없으면 0 */
export function childrenOf({ answers }: ConditionDraft): number | null {
  if (answers.FAMILY_TYPE === 'COUPLE_OR_ENGAGED' && answers.HAS_CHILDREN_OR_PREGNANCY === false) return 0
  return typeof answers.CHILDREN_COUNT_INCLUDING_FETUS === 'number' ? answers.CHILDREN_COUNT_INCLUDING_FETUS : null
}

export function answerChildren(draft: ConditionDraft, count: number): ConditionDraft {
  return write(draft, [['HAS_CHILDREN_OR_PREGNANCY', count > 0], ['CHILDREN_COUNT_INCLUDING_FETUS', count > 0 ? count : undefined]])
}

/** 칸에 먼저 보일 값. 혼자 사는 사람이 본인 값만 적어 두었으면 그 값을 보인다. */
export function shownAnswer(draft: ConditionDraft, question: Question): DraftAnswer | undefined {
  const known = fieldsOf(question, draft).map((field) => draft.answers[field]).findLast(hasValue)
  return known ?? draft.answers[question]
}

/** 저장한 뒤 없어진 지역 코드는 지워 새로 고르게 한다. */
export function dropUnknownRegion(draft: ConditionDraft): ConditionDraft {
  const { RESIDENCE_REGION: region, ...answers } = draft.answers
  return typeof region !== 'string' || findCatalogRegion(region) ? draft : { ...draft, answers, provinceCode: null }
}

/** 내 차가 가족의 가장 비싼 차보다 비쌀 수는 없다. 서버도 받지 않는다. */
export function carValueProblem(question: Question, { answers }: ConditionDraft): string | null {
  const { APPLICANT_CAR_VALUE: mine, FAMILY_CAR_VALUE: family } = answers
  if (answers.APPLICANT_OWNS_CAR !== true || typeof mine !== 'number' || typeof family !== 'number' || mine <= family) return null
  if (question === 'FAMILY_CAR_VALUE') return `내 자동차(${formatWon(mine)})보다 낮을 수 없어요.`
  return question === 'APPLICANT_CAR_VALUE' ? `가족의 가장 비싼 자동차(${formatWon(family)})보다 높을 수 없어요.` : null
}

/** 화면에 보이는 답으로 질문을 마친다. 그 질문이 정하는 항목 가운데 빈 것을 채우고, 답이 없으면 그대로 돌려준다. */
export function settle(draft: ConditionDraft, question: Question): ConditionDraft {
  if (question === 'FAMILY_OWNS_HOUSE' || question === 'FAMILY_OWNS_CAR') {
    const owner = ownerOf(draft, question)
    return owner ? answerOwner(draft, question, owner) : draft
  }
  if (question === 'IS_UNIVERSITY_STUDENT' || question === 'CHILDREN_COUNT_INCLUDING_FETUS') return draft
  const shown = shownAnswer(draft, question)
  if (shown === undefined || shown === LATER) return draft
  // 예전에 본인 값과 가족 값을 다르게 적어 두었으면, 새로 고르기 전에는 바꾸지 않는다.
  return write(draft, fieldsOf(question, draft).filter((field) => !hasValue(answerOf(field, draft))).map((field) => [field, shown]))
}
