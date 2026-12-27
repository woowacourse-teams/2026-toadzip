import { collects, emptyDraft, fromProfile } from '../../user/conditions/conditionDraft'
import { FIELD_COPY } from '../../user/conditions/conditionFieldCopy'
import { askedLabels } from '../../user/conditions/conditionInput'
import type { MarkStatus } from '../../user/conditions/conditionMarks'
import {
  CHECK_STATUS_ORDER,
  type CheckView,
  type ConditionProfile,
  type EvidenceRef,
  type GuidanceKind,
  type ListConditionResult,
  type ProfileField,
  type TypeView,
} from '../../user/conditions/conditionsModel'

/**
 * 화면에 보일 유형 상태. API의 UNDETERMINED를 입력이 남았는지(NEED), 별도 신청자격만 남았는지(QUALIFICATION),
 * 공고문에서 확인할 항목이 남았는지(CHECK)로 나눈다. 맨 위 답과 유형 줄이 이 하나를 같이 쓴다.
 */
export type TypeState = 'MATCHED' | 'NEED' | 'QUALIFICATION' | 'CHECK' | 'NOT' | 'NONE'
const STATE_ORDER: Record<TypeState, number> = { MATCHED: 0, NEED: 1, QUALIFICATION: 2, CHECK: 3, NOT: 4, NONE: 5 }
export const MARK_OF_STATE: Record<TypeState, MarkStatus> = { MATCHED: 'ok', NEED: 'tri', QUALIFICATION: 'tri', CHECK: 'tri', NOT: 'no', NONE: 'na' }

function missingFieldsOf(type: TypeView): readonly ProfileField[] {
  return type.missingInputs ?? [...new Set(type.checks.filter((check) => check.status === 'INPUT_NEEDED').flatMap((check) => check.fields))]
}

function stateOf(type: TypeView): TypeState {
  switch (type.status) {
    case 'ELIGIBLE': return 'MATCHED'
    case 'INELIGIBLE': return 'NOT'
    case 'NOT_EVALUATED': return 'NONE'
    case 'UNDETERMINED':
      if (missingFieldsOf(type).length) return 'NEED'
      return type.qualifications?.length && !type.checks.some((check) => check.status === 'DIRECT_CHECK_REQUIRED') ? 'QUALIFICATION' : 'CHECK'
  }
}

/** 신청 유형 하나. 조건과 결과가 같은 선택지는 주택형만 다르므로 하나로 묶는다. */
export interface TypeGroup {
  readonly key: string
  readonly name: string
  readonly state: TypeState
  readonly type: TypeView
  readonly units: readonly string[]
  readonly regionCodes: readonly string[]
}

/** 입력만으로 답이 나오는지. 공고문에서 확인할 자격이나 조건이 따로 있으면 입력해도 답이 나오지 않는다. */
function answeredByInput({ state, type }: TypeGroup) {
  return state === 'NEED' && !type.qualifications?.length && !type.checks.some((check) => check.status === 'DIRECT_CHECK_REQUIRED')
}

/** 지원할 수 있는 유형, 입력만 하면 알 수 있는 유형부터 놓는다. 그다음은 공고에 적힌 순서를 지킨다. */
export function groupTypes(types: readonly TypeView[]): TypeGroup[] {
  const names = unitNames(types)
  const groups = new Map<string, { type: TypeView; units: Set<string>; regionCodes: Set<string> }>()
  types.forEach((type, index) => {
    const { key: _key, units: _units, regionCodes = [], ...content } = type
    const signature = JSON.stringify(content)
    const group = groups.get(signature) ?? { type, units: new Set(), regionCodes: new Set() }
    if (names[index]) group.units.add(names[index])
    regionCodes.forEach((code) => group.regionCodes.add(code))
    groups.set(signature, group)
  })
  const labels = [...groups.values()].map(({ type }) => typeName(type.label))
  return [...groups.values()].map(({ type, units, regionCodes }, index) => {
    // 이름이 같은 유형이 또 있거나 이름이 '신청자격'뿐이면 주택형으로 가른다.
    const ambiguous = !labels[index] || labels.filter((label) => label === labels[index]).length > 1
    const name = ambiguous ? [labels[index], summarize([...units], 2)].filter(Boolean).join(' ') : labels[index]
    return { key: type.key, name: name || type.label, state: stateOf(type), type, units: [...units], regionCodes: [...regionCodes] }
  }).sort((left, right) => STATE_ORDER[left.state] - STATE_ORDER[right.state] || Number(answeredByInput(right)) - Number(answeredByInput(left)))
}

/** '일반입주자 신청자격'은 '일반입주자'로 부른다. '신청자격'뿐이면 빈 이름이다. */
function typeName(label: string) {
  return label.replace(/\s*신청자격$/, '').trim()
}

/** 주택형 이름. 모든 이름이 같은 앞부분(단지·유형 이름)을 가지면 떼어 내고 주택형만 남긴다("29형"). */
function unitNames(types: readonly TypeView[]): string[] {
  const words = types.map((type) => type.units.split(/\s+/).filter(Boolean))
  const [first] = words
  let shared = 0
  if (new Set(types.map((type) => type.units)).size > 1 && words.every((list) => list.length > 1)) {
    const shortest = Math.min(...words.map((list) => list.length))
    while (shared < shortest - 1 && words.every((list) => list[shared] === first[shared])) shared += 1
  }
  return words.map((list) => withTypeSuffix(list.slice(shared).join(' ')))
}

/** 앞의 몇 개만 적고 나머지는 수로 적는다. */
export function summarize(items: readonly string[], limit: number): string {
  return items.length > limit ? `${items.slice(0, limit).join(', ')} 외 ${items.length - limit}개` : items.join(', ')
}

const TRAILING_TYPE = /(^|\s)(\d+[A-Za-z]{0,2}\d*(?:-\d+)?)\s*(\([^()]+\))?$/

/** 주택형 이름 끝의 형 기호에 '형'을 붙인다("송산5단지 국민임대 29 (주거약자)" → "송산5단지 국민임대 29형(주거약자)"). */
export function withTypeSuffix(units: string): string {
  // 여러 표기를 이은 이름("55A1 · 55C(주거약자)")은 표기마다 붙인다.
  return units.split(' · ').map((part) => part.replace(TRAILING_TYPE,
    (_, space: string, code: string, mark?: string) => `${space}${code}형${mark ?? ''}`)).join(' · ')
}

export function sortChecks(checks: readonly CheckView[]): CheckView[] {
  return checks.map((check, index) => ({ check, index }))
    .sort((left, right) => CHECK_STATUS_ORDER[left.check.status] - CHECK_STATUS_ORDER[right.check.status] || left.index - right.index)
    .map(({ check }) => check)
}

/**
 * 지금 고치면 저장되는 항목. 미혼의 혼인신고일처럼 묻지 않는 항목은 저장할 때 빠지므로, 고치게 하면 넣은 값이 저장된 줄 안다.
 * 자녀가 없다고 답한 사람의 자녀 수와 나이는 자녀가 있는지부터 고친다.
 */
export function editableFields(profile: ConditionProfile | undefined, fields: readonly ProfileField[]): ProfileField[] {
  if (!profile) return [...fields]
  const draft = fromProfile(profile)
  return [...new Set(fields.flatMap((field): ProfileField[] => {
    // 자동차가액은 입력 창이 자동차가 있는지와 함께 묻는다.
    if (collects(field, draft) || field === 'APPLICANT_CAR_VALUE' || field === 'FAMILY_CAR_VALUE') return [field]
    const aboutChildren = field === 'CHILDREN_COUNT_INCLUDING_FETUS' || field === 'YOUNGEST_CHILD'
    return aboutChildren && collects('HAS_CHILDREN_OR_PREGNANCY', draft) ? ['HAS_CHILDREN_OR_PREGNANCY'] : []
  }))]
}

export interface ComparisonAnswer {
  readonly state: TypeState
  readonly title: string
  readonly message: string
  /** 채우면 판정할 수 있는 입력. NEED가 아니면 비어 있다. */
  readonly fields: readonly ProfileField[]
  /** 그 입력을 묻는 질문의 이름. 한 질문이 여러 항목을 정하기도 해 항목보다 적을 수 있다. */
  readonly questions: readonly string[]
}

/** 저장한 조건으로 볼 때 이 항목들을 채우려면 답할 질문 */
export function questionsFor(fields: readonly ProfileField[], profile: ConditionProfile | undefined): string[] {
  return askedLabels(fields, profile ? fromProfile(profile) : emptyDraft())
}

/** 이 공고에 지원할 수 있는지 한 줄로 답한다. 서버가 낸 유형별 결과만 쓰고 자격을 다시 판정하지 않는다. */
export function comparisonAnswer(groups: readonly TypeGroup[], profile?: ConditionProfile, unconfirmed: readonly string[] = []): ComparisonAnswer {
  const state = groups[0]?.state ?? 'NONE'
  const best = groups.filter((group) => group.state === state)
  const single = groups.length === 1
  const where = single ? '이 공고' : nameTypes(best)
  // 아래에 맞지 않는 유형도 함께 보이므로 어느 유형 이야기인지 밝힌다.
  const subject = single ? '' : `${where}은 `
  const answer = (title: string, message: string, fields: readonly ProfileField[] = [], questions: readonly string[] = []): ComparisonAnswer => ({ state, title, message, fields, questions })
  switch (state) {
    case 'MATCHED':
      return answer(`${where}에 지원할 수 있어요`, `입력한 조건이 모두 맞${single ? '아요' : '는 유형이에요'}. 최종 자격은 공고문에서 확인해 주세요.`)
    case 'NEED': {
      const answerable = best.filter(answeredByInput)
      const asked = answerable.length ? answerable : best
      const fields = [...new Set(asked.flatMap(({ type }) => missingFieldsOf(type)))]
      const questions = questionsFor(fields, profile)
      const what = questions.length === 1 ? `${questions[0]}만` : questions.length > 3 ? `${questions.length}가지를` : `${questions.length}가지만`
      return answerable.length
        ? answer(`${what} 입력하면 알 수 있어요`, `${single ? '이 공고' : nameTypes(asked)}에 지원할 수 있는지 바로 알려 드릴게요.`, fields, questions)
        : answer(`${what} 입력해 주세요`, '입력한 조건을 비교한 뒤 공고문에서 자격도 확인해야 해요.', fields, questions)
    }
    case 'QUALIFICATION': {
      const titles = best.flatMap(({ type }) => type.qualifications?.map(({ title }) => title) ?? [])
      return answer('공고문에서 자격을 확인해 주세요', `${subject}입력한 조건이 맞아요. ${titles.length > 1 ? '아래 자격에 해당하는지 확인해 주세요.'
        : `${!single && titles[0] === best[0].name ? '이 자격' : titles[0]}에 해당하면 지원할 수 있어요.`}`)
    }
    case 'CHECK':
      return answer('공고문에서 확인할 조건이 남았어요', `${subject}맞지 않는 조건이 없어요. 남은 조건은 공고문에서 확인해 주세요.`)
    case 'NOT': {
      const [first, ...rest] = groups.map(({ type }) => new Set(unmetLabels(type)))
      const shared = [...first].filter((label) => rest.every((labels) => labels.has(label)))
      // 비교하지 못한 유형이 있으면 공고 전체가 맞지 않는다고 말하지 않는다.
      const title = unconfirmed.length ? '비교한 유형은 내 조건과 맞지 않아요' : single ? '이 공고는 내 조건과 맞지 않아요' : '내 조건에 맞는 유형이 없어요'
      return answer(title, shared.length
        ? `${single ? '' : unconfirmed.length ? '비교한 유형 모두 ' : '모든 유형에서 '}${shared.join(', ')} 조건이 맞지 않아요.`
        : '유형마다 맞지 않는 조건을 확인해 주세요.')
    }
    case 'NONE':
      return answer('비교한 조건이 없어요', '이번 모집 여부를 공고문에서 확인해 주세요.')
  }
}

/** 비교하지 않은 유형을 말없이 빼지 않고 알린다. 이름이 '신청자격'뿐인 유형은 이름을 적지 않는다. */
export function unconfirmedText(labels: readonly string[]): string {
  const names = labels.map(typeName).filter(Boolean)
  const what = names.length ? `${summarize(names, 3)} 유형` : '일부 유형'
  return `${what}은 이번에 모집하는지 확인하지 못해 비교하지 않았어요. 공고문에서 확인해 주세요.`
}

function nameTypes(groups: readonly TypeGroup[]) {
  return `${groups.length > 2 ? `${groups[0].name} 등 ${groups.length}개` : groups.map((group) => group.name).join(', ')} 유형`
}

function unmetLabels(type: TypeView) {
  return [...new Set(type.checks.filter((check) => check.status === 'NOT_SATISFIED').map((check) => check.label))]
}

/** 유형 줄에 적는 상태와 그 까닭. 펼치지 않아도 무엇이 걸리는지 알 수 있게 한다. */
export function typeSummary({ name, state, type, units }: TypeGroup, profile?: ConditionProfile): { readonly status: string; readonly reason: string } {
  const titles = [...new Set(type.qualifications?.map(({ title }) => title) ?? [])]
  switch (state) {
    case 'MATCHED': return { status: '지원 가능', reason: [summarize(units, 3), // 줄 끝에 '있음'만 떨어지지 않게 한 덩어리로 넘긴다.
      type.guidances.length ? '확인할\u00a0것\u00a0있음' : ''].filter(Boolean).join(' · ') }
    case 'NEED': return { status: '입력 필요', reason: summarize(questionsFor(missingFieldsOf(type), profile), 2) }
    case 'QUALIFICATION': return { status: '자격 확인 필요', reason: titles.join() === name ? '' : summarize(titles, 2) }
    case 'CHECK': return { status: '공고문 확인 필요', reason: summarize([...titles,
      ...type.checks.filter((check) => check.status === 'DIRECT_CHECK_REQUIRED').map((check) => check.label)], 2) }
    // '대학생' 유형의 '대학생' 조건처럼 유형 이름과 같으면 까닭으로 읽히지 않아 묻는 항목 이름으로 적는다.
    case 'NOT': return { status: '맞지 않음', reason: summarize([...new Set(type.checks.filter((check) => check.status === 'NOT_SATISFIED')
      .map((check) => check.label === name && check.fields[0] ? FIELD_COPY[check.fields[0]].label : check.label))], 3) }
    case 'NONE': return { status: '비교 없음', reason: '' }
  }
}

export interface EvidenceGroup { readonly evidence: EvidenceRef; readonly labels: readonly string[] }

/** 같은 쪽을 근거로 하는 조건을 묶는다. 조건마다 같은 쪽수를 되풀이하지 않게 한다. */
export function evidenceGroups(type: TypeView): EvidenceGroup[] {
  const groups = new Map<string, { evidence: EvidenceRef; labels: string[] }>()
  const sources = [...(type.qualifications ?? []).map(({ title, evidence }) => ({ label: title, evidence })), ...sortChecks(type.checks)]
  for (const { label, evidence } of sources) {
    if (!evidence) continue
    const key = `${evidence.fileName ?? ''}:${evidenceLabel(evidence)}`
    const group = groups.get(key) ?? { evidence, labels: [] }
    if (!group.labels.includes(label)) group.labels.push(label)
    groups.set(key, group)
  }
  return [...groups.values()].sort((left, right) => left.evidence.page - right.evidence.page)
}

/** 공고 카드의 비교 결과 한 줄 */
export function listResultText(result: ListConditionResult): string | null {
  if (result.availability === 'CANCELLED') return '취소된 모집이에요'
  if (result.availability === 'NOT_PUBLISHED') return '공개되지 않은 공고예요'
  if (result.availability === 'NOT_STRUCTURED') return '아직 비교할 수 없는 공고예요'
  if (result.freshness === 'RECHECKING') return '현재 정보로 다시 확인 중'
  if (result.freshness === 'NOT_AVAILABLE') return '현재 신청자격 판정 대상이 아니에요'
  if (!result.best) return null
  const name = typeName(result.best.label)
  switch (result.best.status) {
    case 'ELIGIBLE': return ['지원할 수 있어요', name].filter(Boolean).join(' · ')
    case 'UNDETERMINED': return ['확인이 더 필요해요', name].filter(Boolean).join(' · ')
    // 가장 나은 유형이 맞지 않으면 나머지도 맞지 않는다. 유형 하나의 이름만 적으면 다른 유형은 될 것처럼 읽힌다.
    case 'INELIGIBLE': return result.hasUnconfirmedTypes ? '비교한 유형은 맞지 않아요' : '내 조건과 맞지 않아요'
    case 'NOT_EVALUATED': return '비교한 조건이 없어요'
  }
}

/** 근거 쪽수 문구. PDF 추출로 만든 근거의 위치는 추출 데이터 경로(eligibility.common.requirements[1])라 보이지 않는다. */
export function evidenceLabel(evidence: EvidenceRef): string {
  const readable = evidence.location && !/^[A-Za-z_]+[.[]/.test(evidence.location)
  return readable ? `${evidence.page}쪽 ${evidence.location}` : `${evidence.page}쪽`
}

export const GUIDANCE_KIND_LABEL: Record<GuidanceKind, string> = {
  REQUIRED_QUALIFICATION: '필수 자격',
  APPLICATION_EXCLUSION: '신청 불가능한 특수 경우',
  REQUIRED_CHECK: '신청 전 확인',
  OTHER_ROUTE: '다른 신청 경로',
  PRIORITY_OPPORTUNITY: '우선공급',
  PROCEDURE: '신청 절차',
}

export const CHECK_STATUS_LABEL = { SATISFIED: '맞아요', NOT_SATISFIED: '맞지 않아요', INPUT_NEEDED: '입력 필요', DIRECT_CHECK_REQUIRED: '공고문 확인' } as const
