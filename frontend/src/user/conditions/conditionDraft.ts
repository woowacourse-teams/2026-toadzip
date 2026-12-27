import { FAMILY_DETAIL_FIELDS, FIELD_COPY, type StepNumber } from './conditionFieldCopy'
import { ageAt } from './conditionFormat'
import {
  PROFILE_FIELDS,
  type ConditionProfile,
  type DateEvent,
  type DateEventKind,
  type Fact,
  type FactValue,
  type ProfileField,
} from './conditionsModel'

export const LATER = 'LATER' as const
export const NOT_APPLICABLE = 'NOT_APPLICABLE' as const
export type DraftAnswer = FactValue | typeof LATER | typeof NOT_APPLICABLE

export interface ConditionDraft {
  /** 입력 중에는 숨겨진 분기의 답도 기억한다(잘못 누른 뒤 되돌려도 유지). 저장할 때만 뺀다. */
  readonly answers: Partial<Record<ProfileField, DraftAnswer>>
  readonly familyDetails: 'PROVIDED' | 'SKIPPED' | null
  /** 시·군·구를 고르기 전 시·도 */
  readonly provinceCode: string | null
}

export function emptyDraft(): ConditionDraft {
  return { answers: {}, familyDetails: null, provinceCode: null }
}

export function isDateEvent(value: unknown): value is DateEvent {
  return typeof value === 'object' && value !== null && 'kind' in value && 'date' in value
}

/** 비교에 쓸 수 있는 실제 값인지 */
export function hasValue(value: DraftAnswer | undefined): value is FactValue {
  if (value === undefined || value === LATER || value === NOT_APPLICABLE || value === '') return false
  if (isDateEvent(value)) return Boolean(value.kind && value.date)
  return true
}

/** 지금 답으로 볼 때 서버가 받는 항목인지. 가족 형태나 '없음'이라는 답에 딸려 묻지 않는 항목은 저장하지 않는다. */
export function collects(field: ProfileField, { answers: a }: ConditionDraft): boolean {
  const couple = a.FAMILY_TYPE === 'COUPLE_OR_ENGAGED'
  switch (field) {
    case 'APPLICANT_CAR_VALUE': return a.APPLICANT_OWNS_CAR !== false
    case 'FAMILY_CAR_VALUE': return a.FAMILY_OWNS_CAR !== false
    case 'IS_HOUSEHOLD_SEPARATED': return a.FAMILY_TYPE === 'UNMARRIED'
    case 'PARENTS_MONTHLY_INCOME': return a.FAMILY_TYPE === 'UNMARRIED' && a.IS_UNIVERSITY_STUDENT === true && a.IS_HOUSEHOLD_SEPARATED === true && a.APPLICANT_MONTHLY_INCOME === 0
    case 'MARRIAGE_EVENT':
    case 'IS_DUAL_INCOME':
    case 'HAS_CHILDREN_OR_PREGNANCY': return couple
    case 'CHILDREN_COUNT_INCLUDING_FETUS':
    case 'YOUNGEST_CHILD': return a.FAMILY_TYPE === 'SINGLE_PARENT' || couple && a.HAS_CHILDREN_OR_PREGNANCY !== false
    default: return true
  }
}

export function isCouple({ answers }: ConditionDraft): boolean {
  return answers.FAMILY_TYPE === 'COUPLE_OR_ENGAGED'
}

/** 등본에 혼자인 미혼이면 가족 기준 값과 본인 값이 같은 것을 가리킨다. */
export function livesAlone({ answers }: ConditionDraft): boolean {
  return answers.FAMILY_TYPE === 'UNMARRIED' && answers.REGISTERED_FAMILY_COUNT === 1
}

const ASKED_TOGETHER = {
  IS_JOB_SEEKER: 'IS_UNIVERSITY_STUDENT',
  HAS_CHILDREN_OR_PREGNANCY: 'CHILDREN_COUNT_INCLUDING_FETUS',
  APPLICANT_OWNS_HOUSE: 'FAMILY_OWNS_HOUSE',
  APPLICANT_OWNS_CAR: 'FAMILY_OWNS_CAR',
} as const satisfies Partial<Record<ProfileField, ProfileField>>
/** 질문 하나가 여러 항목을 정하면 대표 항목의 이름으로 부른다. */
export type Question = Exclude<ProfileField, keyof typeof ASKED_TOGETHER>
const SAME_WHEN_ALONE: Partial<Record<ProfileField, Question>> = {
  APPLICANT_MONTHLY_INCOME: 'HOUSEHOLD_MONTHLY_INCOME',
  APPLICANT_ASSETS: 'FAMILY_TOTAL_ASSETS',
  APPLICANT_CAR_VALUE: 'FAMILY_CAR_VALUE',
}

/** 이 항목을 정하는 질문 */
export function questionOf(field: ProfileField, draft: ConditionDraft): Question {
  const together: Partial<Record<ProfileField, Question>> = ASKED_TOGETHER
  return together[field] ?? (livesAlone(draft) ? SAME_WHEN_ALONE[field] : undefined) ?? field as Question
}

/** 질문 하나가 정하는 항목 */
export function fieldsOf(question: Question, draft: ConditionDraft): ProfileField[] {
  return PROFILE_FIELDS.filter((field) => questionOf(field, draft) === question && collects(field, draft))
}

/** 신혼부부·자녀 기준을 볼 일이 거의 없는 65세 이상 부부에게는 혼인신고일과 자녀를 처음부터 묻지 않는다. */
const SENIOR_AGE = 65

/**
 * 처음 입력할 때 묻는 질문을 단계별로 돌려준다. 여러 공고가 함께 보는 조건만 둔다.
 * 나머지는 비교 결과에서 그 조건이 필요할 때 묻는다(`laterQuestions`).
 */
export function firstQuestions(draft: ConditionDraft, today = todayInSeoul()): Record<StepNumber, readonly Question[]> {
  const { BIRTH_DATE: birth, FAMILY_TYPE: type, HAS_CHILDREN_OR_PREGNANCY: hasChildren, FAMILY_OWNS_CAR: hasCar } = draft.answers
  const couple = type === 'COUPLE_OR_ENGAGED'
  const youngCouple = couple && !(typeof birth === 'string' && ageAt(birth, today) >= SENIOR_AGE)
  const family: Question[] = ['FAMILY_TYPE']
  if (youngCouple) family.push('MARRIAGE_EVENT')
  if (youngCouple || type === 'SINGLE_PARENT') family.push('CHILDREN_COUNT_INCLUDING_FETUS')
  if (youngCouple && hasChildren === true || type === 'SINGLE_PARENT') family.push('YOUNGEST_CHILD')
  const money: Question[] = ['FAMILY_OWNS_HOUSE', 'FAMILY_OWNS_CAR']
  if (hasCar === true) money.push('FAMILY_CAR_VALUE')
  if (couple) money.push('IS_DUAL_INCOME')
  return {
    1: ['BIRTH_DATE', 'RESIDENCE_REGION', 'IS_UNIVERSITY_STUDENT'],
    2: [...family, 'REGISTERED_FAMILY_COUNT'],
    3: [...money, 'HOUSEHOLD_MONTHLY_INCOME', 'FAMILY_TOTAL_ASSETS'],
  }
}

export function questionOrder(draft: ConditionDraft, today?: string): Question[] {
  return Object.values(firstQuestions(draft, today)).flat()
}

/** 전체 질문 수의 가장 적은 경우와 많은 경우. 가족 형태·자녀·자동차를 답할수록 좁혀진다. */
export function questionRange(draft: ConditionDraft, today?: string): readonly [number, number] {
  const count = (guess: ConditionDraft['answers']) => questionOrder({ ...draft, answers: { ...guess, ...draft.answers } }, today).length
  const most = { HAS_CHILDREN_OR_PREGNANCY: true, FAMILY_OWNS_CAR: true }
  return [
    count({ FAMILY_TYPE: 'UNMARRIED' }),
    Math.max(count({ FAMILY_TYPE: 'COUPLE_OR_ENGAGED', ...most }), count({ FAMILY_TYPE: 'SINGLE_PARENT', ...most })),
  ]
}

/** 아직 답하지 않은 사람에게 알리는 질문 수. 예: '9~14개' */
export function questionCountText(): string {
  return `${questionRange(emptyDraft()).join('~')}개`
}

/** 일부 공고만 보는 항목. 처음에는 묻지 않고, 비교 결과와 마이페이지에서 채운다. */
export function laterQuestions(draft: ConditionDraft, today?: string): Question[] {
  const asked = new Set(questionOrder(draft, today))
  const questions = new Set(PROFILE_FIELDS.filter((field) => collects(field, draft)).map((field) => questionOf(field, draft)))
  return [...questions].filter((question) => !asked.has(question) && isApplicable(question, draft))
}

/** 차가 있는지, 자녀가 있는지 답한 뒤에야 물을 수 있는 질문을 가린다. */
export function isApplicable(question: Question, draft: ConditionDraft): boolean {
  const { answers } = draft
  if (question === 'APPLICANT_CAR_VALUE') return answers.APPLICANT_OWNS_CAR === true
  if (question === 'FAMILY_CAR_VALUE') return answers.FAMILY_OWNS_CAR === true
  if (question === 'YOUNGEST_CHILD') return answers.FAMILY_TYPE === 'SINGLE_PARENT' || answers.HAS_CHILDREN_OR_PREGNANCY === true
  return fieldsOf(question, draft).length > 0
}

/** 가족 정보를 입력하지 않기로 한 예전 답에는 가족 항목이 없는 것과 같다. */
export function answerOf(field: ProfileField, draft: ConditionDraft): DraftAnswer | undefined {
  return FAMILY_DETAIL_FIELDS.includes(field) && draft.familyDetails !== 'PROVIDED' ? undefined : draft.answers[field]
}

/** 답했거나 나중에 입력하기로 한 질문 */
export function isAnswered(question: Question, draft: ConditionDraft): boolean {
  return fieldsOf(question, draft).every((field) => {
    const value = answerOf(field, draft)
    return value === LATER ? FIELD_COPY[field].skippable === true : value === NOT_APPLICABLE || hasValue(value)
  })
}

/** 비교에 쓸 값이 있는 질문 */
export function isFilled(question: Question, draft: ConditionDraft): boolean {
  return fieldsOf(question, draft).every((field) => {
    const value = answerOf(field, draft)
    return value === NOT_APPLICABLE || hasValue(value)
  })
}

/** 값이 바뀐 뒤 따라오는 기본값과 잠금을 맞춘다. */
export function withDefaults(draft: ConditionDraft): ConditionDraft {
  const answers = { ...draft.answers }
  const next = { ...draft, answers }
  if (next.familyDetails === 'PROVIDED') {
    if (answers.APPLICANT_OWNS_HOUSE === true) answers.FAMILY_OWNS_HOUSE = true
    if (answers.APPLICANT_OWNS_CAR === true) answers.FAMILY_OWNS_CAR = true
  }
  return next
}

export function setAnswer(draft: ConditionDraft, field: ProfileField, value: DraftAnswer | undefined): ConditionDraft {
  const answers = { ...draft.answers }
  if (field === 'RESIDENCE_REGION' && value !== draft.answers.RESIDENCE_REGION) delete answers.CURRENT_REGION_RESIDENCE_MONTHS
  if (value === undefined) delete answers[field]
  else answers[field] = value
  return withDefaults({ ...draft, answers })
}

export function setFamilyDetails(draft: ConditionDraft, familyDetails: 'PROVIDED' | 'SKIPPED'): ConditionDraft {
  return withDefaults({ ...draft, familyDetails })
}

export function draftHasAnswers(draft: ConditionDraft): boolean {
  return Object.keys(draft.answers).length > 0 || draft.provinceCode !== null
}

/** 처음 묻는 질문 가운데 비교에 쓸 값이 없는 것. 나중에 입력하기로 한 항목을 포함한다. */
export function missingFields(draft: ConditionDraft, today?: string): Question[] {
  return questionOrder(draft, today).filter((question) => !isFilled(question, draft))
}

export function toProfile(draft: ConditionDraft): ConditionProfile {
  const facts: Partial<Record<ProfileField, Fact>> = {}
  for (const field of PROFILE_FIELDS) {
    if (!collects(field, draft)) continue
    const value = answerOf(field, draft)
    if (value === LATER) facts[field] = { state: 'UNKNOWN' }
    else if (value === NOT_APPLICABLE) facts[field] = { state: 'NOT_APPLICABLE' }
    else if (hasValue(value)) facts[field] = { state: 'PROVIDED', value }
  }
  const a = draft.answers
  if (a.APPLICANT_OWNS_CAR === false) facts.APPLICANT_CAR_VALUE = { state: 'NOT_APPLICABLE' }
  if (draft.familyDetails === 'PROVIDED' && a.FAMILY_OWNS_CAR === false) facts.FAMILY_CAR_VALUE = { state: 'NOT_APPLICABLE' }
  if (a.FAMILY_TYPE === 'SINGLE_PARENT') facts.HAS_CHILDREN_OR_PREGNANCY = { state: 'PROVIDED', value: true }
  if (a.FAMILY_TYPE === 'COUPLE_OR_ENGAGED' && a.HAS_CHILDREN_OR_PREGNANCY === false) {
    facts.CHILDREN_COUNT_INCLUDING_FETUS = { state: 'NOT_APPLICABLE' }
    facts.YOUNGEST_CHILD = { state: 'NOT_APPLICABLE' }
  }
  return { familyDetailsState: draft.familyDetails ?? 'NOT_STARTED', facts }
}

export function fromProfile(profile: ConditionProfile): ConditionDraft {
  const answers: Partial<Record<ProfileField, DraftAnswer>> = {}
  for (const field of PROFILE_FIELDS) {
    const fact = profile.facts[field]
    if (!fact) continue
    if (fact.state === 'UNKNOWN' && FIELD_COPY[field].skippable) answers[field] = LATER
    // 차가 없어 붙은 '해당 없음'처럼 다른 답에서 나온 것은 저장할 때 다시 정한다. 답으로 남기면 차가 생겨도 가격을 묻지 않는다.
    if (fact.state === 'NOT_APPLICABLE' && FIELD_COPY[field].notApplicableLabel) answers[field] = NOT_APPLICABLE
    if (fact.state === 'PROVIDED' && fact.value !== undefined) answers[field] = fact.value
  }
  // 한부모는 자녀 있음이 고정이라 입력 화면에는 따로 두지 않는다.
  if (answers.FAMILY_TYPE === 'SINGLE_PARENT') delete answers.HAS_CHILDREN_OR_PREGNANCY
  const region = answers.RESIDENCE_REGION
  return {
    answers,
    familyDetails: profile.familyDetailsState === 'NOT_STARTED' ? null : profile.familyDetailsState,
    provinceCode: typeof region === 'string' ? region.slice(0, 2) : null,
  }
}

function validIso(iso: string) {
  const date = new Date(`${iso}T00:00:00Z`)
  return !Number.isNaN(date.getTime()) && date.toISOString().slice(0, 10) === iso
}

export function validateDate(field: ProfileField, iso: string, kind: DateEventKind | null, today: string): string | null {
  if (!validIso(iso)) return '올바른 날짜를 입력해 주세요.'
  const actual = field === 'BIRTH_DATE' || kind === 'REGISTERED' || kind === 'BORN'
  if (actual && iso > today) return '미래 날짜는 입력할 수 없어요.'
  if (kind === 'PLANNED' && iso < today) return "지난 날짜예요. 이미 신고했으면 '신고했어요'를 골라 주세요."
  if (kind === 'EXPECTED' && iso < today) return "지난 날짜예요. 이미 태어났으면 '태어났어요'를 골라 주세요."
  if (field === 'BIRTH_DATE' && iso < '1900-01-01') return '생년월일을 다시 확인해 주세요.'
  if (field === 'BIRTH_DATE' && ageAt(iso, today) < 19) return '만 19세 이상부터 이용할 수 있어요.'
  return null
}

export function todayInSeoul(now: Date = new Date()): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit' }).format(now)
}
