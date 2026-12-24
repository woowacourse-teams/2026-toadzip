/**
 * 공급대상 분류(서버 SupplyTargetGroup과 같은 상수·순서). 공급대상 하나에 여러 개를 고른다('신혼부부 예비신혼부부 한부모가족'은 셋).
 * 신청자격 경로 이름이 공급대상 표기와 맞지 않을 때 분류로 경로를 잇는다. 주거약자용은 다른 분류와 함께 붙는 구분이다.
 */
export const targetGroups = ['GENERAL', 'YOUTH', 'UNIVERSITY_STUDENT', 'NEWLYWED', 'PRE_NEWLYWED', 'SINGLE_PARENT', 'ELDERLY',
  'HOUSING_BENEFIT_RECIPIENT', 'GA_CLASS', 'NA_CLASS', 'EXISTING_RESIDENT', 'INDUSTRIAL_WORKER', 'HOUSING_VULNERABLE'] as const
export type TargetGroup = typeof targetGroups[number]
export const targetGroupLabels: Record<TargetGroup, string> = {
  GENERAL: '일반', YOUTH: '청년', UNIVERSITY_STUDENT: '대학생', NEWLYWED: '신혼부부', PRE_NEWLYWED: '예비신혼부부', SINGLE_PARENT: '한부모가족',
  ELDERLY: '고령자', HOUSING_BENEFIT_RECIPIENT: '주거급여수급자', GA_CLASS: '가군', NA_CLASS: '나군', EXISTING_RESIDENT: '기존 거주자',
  INDUSTRIAL_WORKER: '산업단지 근로자', HOUSING_VULNERABLE: '주거약자용',
}

const known = (value: unknown): value is TargetGroup => targetGroups.includes(value as TargetGroup)
/** 상수 순서로 맞춘 분류. */
export const orderedGroups = (groups: readonly TargetGroup[]) => targetGroups.filter(group => groups.includes(group))

/** 관리자 공급표 응답의 분류. 목록이 아니거나 모르는 이름이 있으면 null이다. */
export function parseTargetGroups(value: unknown): TargetGroup[] | null {
  return Array.isArray(value) && value.every(known) ? orderedGroups(value) : null
}

/** AI 워커 추출의 분류. 이 화면이 모르는 이름(새 워커 상수)과 형식이 틀린 값은 버린다. */
export const extractedGroups = (value: unknown): TargetGroup[] => Array.isArray(value) ? orderedGroups(value.filter(known)) : []

export const sameGroups = (left: readonly TargetGroup[], right: readonly TargetGroup[]) =>
  orderedGroups(left).join(',') === orderedGroups(right).join(',')

export const toggledGroup = (groups: readonly TargetGroup[], group: TargetGroup, on: boolean) =>
  orderedGroups(on ? [...groups, group] : groups.filter(item => item !== group))

/** 화면 표기("신혼부부·예비신혼부부"). 분류가 없으면 '분류 없음'이다. */
export const groupsText = (groups: readonly TargetGroup[]) =>
  groups.length ? orderedGroups(groups).map(group => targetGroupLabels[group]).join('·') : '분류 없음'

/** 공급대상 이름이 분류 이름과 같으면('일반', '청년') 그 분류. 새로 만드는 대상의 분류를 이름에 맞춰 둘 때 쓴다. */
export function groupOfName(name: string): TargetGroup | null {
  const compact = name.replace(/\s+/g, '')
  return targetGroups.find(group => targetGroupLabels[group].replace(/\s+/g, '') === compact) ?? null
}

const compact = (text: string) => text.replace(/\s+/g, '')
const groupNames = new Map<string, TargetGroup>([...targetGroups.map(group => [compact(targetGroupLabels[group]), group] as const),
  ['일반공급', 'GENERAL'], ['일반공급대상', 'GENERAL'], ['취업준비생', 'UNIVERSITY_STUDENT'], ['신혼', 'NEWLYWED'], ['한부모', 'SINGLE_PARENT'],
  ['생계의료급여수급자', 'GA_CLASS'], ['산단근로자', 'INDUSTRIAL_WORKER']])
const joinedNames: [RegExp, string][] = [[/「\s*([가나])\s*」\s*군/g, '$1군'], [/생계\s*[·ㆍ・,]?\s*의료급여\s*수급자/g, '생계의료급여수급자'], [/주거급여\s*수급자/g, '주거급여수급자'],
  [/예비\s+신혼부부/g, '예비신혼부부'], [/한부모\s+가족/g, '한부모가족'], [/일반\s+공급/g, '일반공급'], [/산업단지\s*근로자/g, '산업단지근로자'], [/기존\s+거주자/g, '기존거주자'],
  // 주거약자용이 아닌 대상이라는 표기(주거약자용 外, 주거약자X)
  [/주거약자용?\s*(?:外|외|제외|[Xx×])(?![가-힣A-Za-z])/g, ' ']]
/**
 * 공고문 공급대상 표기가 말하는 분류. AI 워커(target_groups.groups)와 같은 규칙이고 함께 쓰는 계약 예시로 확인한다.
 * 모르는 낱말이 섞이면('청년 창업인') 분류를 정하지 않고 빈 목록을 돌려준다.
 */
export function groupsOfLabel(label: string): TargetGroup[] {
  const text = joinedNames.reduce((value, [pattern, name]) => value.replace(pattern, name), label)
  // 괄호 안은 같은 대상의 설명·구분이다(가군(생계·의료급여수급자 등), 고령자(주거약자용)).
  const words = text.replace(/\([^)]*\)|\[[^\]]*\]/g, ' ').replace(/주거약자용?/g, ' ').split(/[\s·ㆍ・․,/_]+/).filter(word => word && !['등', '소득', '계층'].includes(word))
  const groups = words.map(word => groupNames.get(word))
  return groups.includes(undefined) ? [] : orderedGroups([...groups as TargetGroup[], ...text.includes('주거약자') ? ['HOUSING_VULNERABLE' as const] : []])
}
