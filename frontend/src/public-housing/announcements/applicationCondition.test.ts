import { expect, it } from 'vitest'
import { codeNameMeaning, conditionClauses, incomeRatioBasis, incomeSuffix, splitPeople, summarizeCondition } from './applicationCondition.ts'

const PERMANENT_RENTAL_GROUP = '생계급여 또는 의료급여 수급자인 무주택세대구성원 성년자 · 국가유공자 등으로 월평균소득 70%(1인 90%, 2인 80%) 이하, 자산요건 충족 · 일본군위안부 피해자인 무주택세대구성원 성년자 · 생계·의료급여수급자 등'

it('경우마다 사람과 기준을 나누고, 괄호와 금액 안의 쉼표에서는 나누지 않는다', () => {
  expect(conditionClauses('무주택자 19~39세 미혼, 소득 100%(1인 120%, 2인 110%) 이하, 총자산 25,100만원·차량 4,542만원 이하, 청약저축 가입 · 사회초년생, 미혼 · 소득無')).toEqual([
    { people: ['무주택자 19~39세 미혼'], limits: ['소득 100%(1인 120%, 2인 110%) 이하', '총자산 2억 5,100만원·자동차 4,542만원 이하', '청약저축 가입'] },
    { people: ['사회초년생', '미혼'], limits: [] },
  ])
})

it('사람과 소득 기준을 이어 적은 말은 둘로 나눈다', () => {
  expect(conditionClauses('북한이탈주민으로 세대 월평균소득 70%(1인 90%, 2인 80%) 이하, 자산요건 충족 · 65세 이상 직계존속을 부양하며 수급자 선정기준 소득인정액 이하')).toEqual([
    { people: ['북한이탈주민'], limits: ['세대 월평균소득 70%(1인 90%, 2인 80%) 이하', '자산요건 충족'] },
    { people: ['65세 이상 부모·조부모 등을 부양하는 사람'], limits: ['수급자 선정기준 소득인정액 이하'] },
  ])
})

it('사람 없이 기준만 적은 경우도 빠뜨리지 않는다', () => {
  expect(conditionClauses('소득 50%(1인 70%, 2인 60%) 이하, 자산요건 충족')).toEqual([{ people: ['소득 50%(1인 70%, 2인 60%) 이하'], limits: ['자산요건 충족'] }])
})

it('소득이 있는지로만 나뉜 대상은 이름 뒤에 붙일 말을 돌려주고 자격 줄에서는 뺀다', () => {
  expect(incomeSuffix('무주택자, 미혼 · 소득(×)')).toBe('(소득 없음)')
  expect(incomeSuffix('무주택자, 미혼 · 소득(○)')).toBe('(소득 있음)')
  expect(incomeSuffix('무주택자, 미혼 · 소득無')).toBe('(소득 없음)')
  expect(incomeSuffix('무주택자, 소득 100% 이하')).toBe('')
  expect(incomeSuffix(null)).toBe('')
  expect(conditionClauses('무주택자, 미혼 · 소득(×)')).toEqual([{ people: ['무주택자', '미혼'], limits: [] }])
})

it('기준을 저마다 되풀이해 적은 경우들만 하나에 해당하면 된다고 본다', () => {
  const qualifies = (condition: string) => summarizeCondition(condition).anyCase
  expect(qualifies('본인 무주택, 19~39세, 미혼, 청약저축 가입 · 본인 무주택, 소득 업무 종사 총 7년 이내, 미혼, 청약저축 가입')).toBe(true)
  // 적은 말이 조금 달라도 같은 기준을 되풀이한 것이다.
  expect(qualifies('무주택세대구성원, 혼인중, 자동차가액 4,542만원 이하, 청약저축 · 혼인 예정, 혼인세대 구성원 모두 무주택, 자동차 4,542만원 이하, 본인 청약저축 가입')).toBe(true)
  // 앞의 공통 조건은 누구나 갖춰야 하므로 고르는 경우가 아니다.
  expect(qualifies('무주택세대구성원, 자산요건 충족 · 19~39세, 미혼')).toBe(false)
  expect(qualifies('무주택세대구성원, 자산요건 충족 · 무주택세대구성원, 65세 이상')).toBe(false)
  expect(qualifies('본인 무주택, 미혼')).toBe(false)
})

it('어려운 말은 뜻이 같은 쉬운 말로 바꾼다', () => {
  const words = (condition: string) => conditionClauses(condition).flatMap(({ people, limits }) => [...people, ...limits])
  expect(words('무주택세대구성원, 65세 이상')).toEqual(['세대원 모두 무주택', '65세 이상'])
  expect(words('무주택세대구성원인 성년자이며, 세대구성원 개별 자동차가액 4,542만원 이하')).toEqual(['무주택 세대 구성원인 성인', '세대원마다 자동차 4,542만원 이하'])
  expect(words('소득 업무 종사기간 5년 이내(재직·구직급여·예술인 중 하나), 자동차 미소유, 본인 청약저축')).toEqual(['소득 있는 일을 한 기간 5년 이내(재직·구직급여·예술인 중 하나)', '자동차 없음', '본인 청약저축 가입'])
  expect(words('장애인등록증 교부자로 소득 70% 이하 · 65세 이상으로 수급권자 또는 차상위계층인 사람')).toEqual(['등록 장애인', '소득 70% 이하', '65세 이상 수급권자·차상위계층'])
})

it('요약은 경우마다 다른 사람만 줄로 남기고, 무주택과 나머지 기준은 모든 경우에 있는지로 나눠 이름만 모은다', () => {
  expect(summarizeCondition('무주택자, 19~39세, 미혼, 소득 100% 이하, 총자산 25,100만원 이하, 자동차 4,542만원 이하, 청약저축 가입 · 무주택자, 소득 업무 종사 총 5년 이내, 미혼, 소득·자산 기준, 청약저축 가입')).toEqual({
    people: ['19~39세, 미혼', '소득 있는 일을 한 기간 총 5년 이내, 미혼'],
    criteria: ['본인 무주택', '소득', '자산', '청약저축'], partialCriteria: ['자동차'], waived: [], anyCase: true, note: '빠진 조건이 있을 수 있어요.',
  })
  expect(summarizeCondition('무주택세대구성원 혼인 중, 6세 이하 자녀, 청약저축 · 혼인 예정, 구성될 세대 전원 무주택, 청약저축')).toMatchObject({
    people: ['혼인 중, 6세 이하 자녀', '혼인 예정'], criteria: ['무주택', '청약저축'],
  })
})

it('앞 경우의 요건을 가리키는 경우를 기준이 없는 경우로 세지 않는다', () => {
  expect(summarizeCondition('혼인 중, 소득 100%·자산 3억원 이하 · 혼인 예정, 소득 100%·자산 3억원 이하 · 일반공급 신혼부부 요건과 주거약자 요건을 모두 갖춘 자')).toMatchObject({
    people: ['혼인 중', '혼인 예정', '일반공급 신혼부부 요건과 주거약자 요건을 모두 갖춘 자'], criteria: ['소득', '자산'], partialCriteria: [],
  })
})

it('예비신혼부부의 무주택은 지금 세대가 아니라 결혼해서 꾸릴 세대를 본다고 적는다', () => {
  const common = (condition: string) => conditionClauses(condition).map((clause) => splitPeople(clause).common)
  expect(common('혼인 예정, 혼인세대 구성원 모두 무주택')).toEqual([['결혼해서 꾸릴 세대 모두 무주택']])
  expect(common('혼인 계획 중, 구성될 세대 전원 무주택')).toEqual([['결혼해서 꾸릴 세대 모두 무주택']])
  expect(common('혼인 예정, 혼인 구성 세대 모두 무주택')).toEqual([['결혼해서 꾸릴 세대 모두 무주택']])
  expect(common('무주택세대구성원, 혼인 중')).toEqual([['세대원 모두 무주택']])
})

it('요약에서 본인만 보는 무주택과 세대원 모두 보는 무주택이 섞이면 한쪽으로 단정하지 않는다', () => {
  expect(summarizeCondition('만 19~39세 무주택자, 예비창업자 · 무주택세대구성원인 만 65세 이상')).toMatchObject({
    people: ['만 19~39세, 예비창업자', '만 65세 이상'], criteria: ['무주택'],
  })
})

it('무주택을 뺀 사람이 남지 않으면 무주택과 성인이 곧 신청할 수 있는 사람이고, 보지 않는 기준은 있다고 하지 않는다', () => {
  expect(summarizeCondition('성년자인 무주택세대구성원으로서 자동차가액 4,542만원 이하(소득·총자산 요건 배제)')).toEqual({
    people: ['성인, 세대원 모두 무주택'], criteria: ['자동차'], partialCriteria: [], waived: ['소득', '총자산'], anyCase: false, note: '빠진 조건이 있을 수 있어요.',
  })
  expect(summarizeCondition('무주택세대구성원인 주거급여수급자')).toMatchObject({ people: ['주거급여 수급자'], criteria: ['세대원 모두 무주택'] })
  // 일부 경우만 보지 않는 기준은 없다고 하지 않는다.
  expect(summarizeCondition('철거민, 자동차 4,542만원 이하(소득 배제) · 신혼부부, 소득 100% 이하')).toMatchObject({ partialCriteria: ['소득', '자동차'], waived: [] })
})

it.each([
  ['무주택세대구성원이며 성년자이고 세대구성원 개별 자동차가액 4,542만원 이하(소득·총자산 배제)', '무주택 세대 구성원이며 성인이고 세대원마다 자동차 4,542만원 이하'],
  ['65세 이상 무주택세대구성원(단독세대주는 무주택자)으로 소득·자산·자동차 기준 충족', '65세 이상 무주택 세대 구성원(단독세대주는 무주택자)으로 소득·자산·자동차 기준 충족'],
  ['공고일 현재 무주택세대구성원으로서 소득 및 자산보유 기준을 충족하는 사람', '공고일 현재 무주택 세대 구성원으로서 소득 및 자산보유 기준을 충족하는 사람'],
  ['공고일 현재 성년자인 무주택세대구성원으로서 기준을 충족해야 하며, 모집공고일부터 입주 시까지 무주택세대구성원을 유지해야 합니다.',
    '공고일 현재 성인인 무주택 세대 구성원으로서 기준을 충족해야 하며, 모집공고일부터 입주 시까지 무주택 세대 구성원을 유지해야 합니다.'],
  ['수도권 거주 무주택세대구성원인 성년자 또는 정해진 요건에 해당하는 미성년자', '수도권 거주 무주택 세대 구성원인 성인 또는 정해진 요건에 해당하는 미성년자'],
  ['일본군위안부 피해자인 성년 무주택세대구성원으로 해당 지역에 거주', '일본군위안부 피해자인 성년 무주택 세대 구성원으로 해당 지역에 거주'],
])('문장으로 적은 자격은 낱말을 떼지 않고, 이미 적힌 조건을 기준으로 되풀이하지 않는다: %s', (condition, sentence) => {
  const [clause] = conditionClauses(condition)
  expect(splitPeople(clause!)).toMatchObject({ own: sentence, common: [] })
  expect(summarizeCondition(condition)).toMatchObject({ people: [sentence], criteria: [], partialCriteria: [] })
})

it('일부 경우만 문장으로 적혔어도 모든 경우에 있는 무주택을 일부 경우의 기준이라고 하지 않는다', () => {
  expect(summarizeCondition('무주택세대구성원, 65세 이상 · 만 9세 이하 자녀를 둔 한부모가족으로 무주택세대구성원일 것')).toMatchObject({
    people: ['65세 이상', '만 9세 이하 자녀를 둔 한부모가족으로 무주택 세대 구성원일 것'], criteria: ['세대원 모두 무주택'], partialCriteria: [],
  })
})

it("'가군'의 뜻은 공고문의 금액 표가 붙인 '…등'에서 읽고, 없으면 맨 앞에 적힌 사람을 적는다", () => {
  expect(codeNameMeaning('가군', PERMANENT_RENTAL_GROUP)).toBe('생계·의료급여 수급자 등')
  expect(codeNameMeaning('나군', '전주시 거주 성년자인 무주택세대구성원 · 일반 등')).toBe('일반 신청자 등')
  expect(codeNameMeaning('가군', '생계급여 또는 의료급여 수급자 · 국가유공자')).toBe('생계·의료급여 수급자 등')
  // 자격 문장이 하나뿐이면 '등'으로 끝나도 그 문장이 자격이다.
  expect(codeNameMeaning('가군', '국가유공자 등')).toBe('국가유공자 등')
  expect(codeNameMeaning('나군(일반 등)', '북한이탈주민 · 장애인')).toBeNull()
})

it('소득 비율이 있으면 무엇을 100%로 보는지 임대유형에 맞게 알린다', () => {
  expect(incomeRatioBasis('무주택자, 소득 100%(1인 120%, 2인 110%) 이하', '행복주택')).toContain('도시근로자 가구의 월평균소득')
  expect(incomeRatioBasis('국가유공자 등으로 세대 월평균소득 70% 이하', '영구임대')).toContain('도시근로자')
  expect(incomeRatioBasis('소득 150% 이하', '통합공공임대')).toContain('기준 중위소득')
  expect(incomeRatioBasis('무주택세대구성원, 소득 기준 충족, 임대료 80%', '국민임대')).toBeNull()
})
