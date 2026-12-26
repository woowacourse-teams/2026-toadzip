import { findCatalogRegion } from '../../housing/publicHousingRegion'
import { childrenOf, ownerOf, shownAnswer, situationOf } from './conditionAnswers'
import { isDateEvent, isFilled, livesAlone, NOT_APPLICABLE, type ConditionDraft, type Question } from './conditionDraft'
import { FAMILY_TYPE_COPY, FIELD_COPY } from './conditionFieldCopy'
import { formatAge, formatDots, formatMonths, formatWon } from './conditionFormat'
import { regionLabel } from './conditionRegions'
import type { DateEventKind, FamilyType } from './conditionsModel'

const EVENT_SHORT: Record<DateEventKind, string> = { REGISTERED: '신고', PLANNED: '신고 예정', BORN: '출생', EXPECTED: '출산 예정' }
const SITUATION = { student: '대학생', seeker: '취업준비생', none: '해당 없음' } as const
const OWNER = { none: '없음', me: '내 이름으로 있음', others: '다른 가족에게 있음' } as const

/** 질문의 답을 한 줄로. 비교에 쓸 값이 없거나 지금은 없는 지역이면 null. */
export function displayAnswer(question: Question, draft: ConditionDraft, today: string): string | null {
  if (!isFilled(question, draft)) return null
  if (question === 'IS_UNIVERSITY_STUDENT') return SITUATION[situationOf(draft) ?? 'none']
  if (question === 'FAMILY_OWNS_HOUSE' || question === 'FAMILY_OWNS_CAR') {
    const owner = ownerOf(draft, question)
    return owner && (owner === 'me' && livesAlone(draft) ? '있음' : OWNER[owner])
  }
  if (question === 'CHILDREN_COUNT_INCLUDING_FETUS' && childrenOf(draft) === 0) return '없음'
  const value = shownAnswer(draft, question)
  if (value === NOT_APPLICABLE) return '없음'
  const { kind, monthly } = FIELD_COPY[question]
  switch (kind) {
    case 'bool': return value ? '예' : '아니요'
    case 'date': return typeof value === 'string' ? question === 'BIRTH_DATE' ? `${formatDots(value)} (${formatAge(value, today)})` : formatDots(value) : null
    case 'region': return typeof value === 'string' && findCatalogRegion(value) ? regionLabel(value) : null
    case 'money': return value === 0 ? '없음' : typeof value === 'number' ? `${monthly ? '월 ' : ''}${formatWon(value)}` : null
    case 'count': return `${String(value)}명`
    case 'months': return typeof value === 'number' ? formatMonths(value) : null
    case 'familyType': return FAMILY_TYPE_COPY[value as FamilyType]?.label ?? null
    case 'dateEvent': return isDateEvent(value) && value.date ? `${formatDots(value.date)} ${EVENT_SHORT[value.kind]}` : null
  }
}
