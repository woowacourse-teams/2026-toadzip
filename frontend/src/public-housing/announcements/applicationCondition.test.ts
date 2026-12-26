import { expect, it } from 'vitest'
import { anyCaseQualifies, conditionClauses, incomeRatioBasis, incomeSuffix } from './applicationCondition.ts'

it('경우마다 누가와 기준을 나누고, 괄호와 금액 안의 쉼표에서는 나누지 않는다', () => {
  expect(conditionClauses('무주택자 19~39세 미혼, 소득 100%(1인 120%, 2인 110%) 이하, 총자산 25,100만원·차량 4,542만원 이하, 청약저축 가입 · 사회초년생, 미혼 · 소득無')).toEqual([
    { who: '무주택자 19~39세 미혼', limits: ['소득 100%(1인 120%, 2인 110%) 이하', '총자산 2억 5,100만원·차량 4,542만원 이하', '청약저축 가입'] },
    { who: '사회초년생', limits: ['미혼'] },
  ])
})

it('나눌 곳이 없는 문장은 그대로 한 줄로 둔다', () => {
  expect(conditionClauses('무주택세대구성원')).toEqual([{ who: '무주택세대구성원', limits: [] }])
})

it('소득이 있는지로만 나뉜 대상은 이름 뒤에 붙일 말을 돌려주고 자격 줄에서는 뺀다', () => {
  expect(incomeSuffix('무주택자, 미혼 · 소득(×)')).toBe('(소득 없음)')
  expect(incomeSuffix('무주택자, 미혼 · 소득(○)')).toBe('(소득 있음)')
  expect(incomeSuffix('무주택자, 미혼 · 소득無')).toBe('(소득 없음)')
  expect(incomeSuffix('무주택자, 소득 100% 이하')).toBe('')
  expect(incomeSuffix(null)).toBe('')
  expect(conditionClauses('무주택자, 미혼 · 소득(×)')).toEqual([{ who: '무주택자', limits: ['미혼'] }])
})

it('문장을 나누고 남은 잇는 말은 뺀다', () => {
  expect(conditionClauses('무주택세대구성원인 성년자이며, 자동차가액 4,542만원 이하')).toEqual([
    { who: '무주택세대구성원인 성년자', limits: ['자동차가액 4,542만원 이하'] },
  ])
})

it('기준을 저마다 되풀이해 적은 경우들만 하나에 해당하면 된다고 본다', () => {
  const qualifies = (condition: string) => anyCaseQualifies(conditionClauses(condition))
  expect(qualifies('본인 무주택, 19~39세, 미혼, 청약저축 가입 · 본인 무주택, 소득 업무 종사 총 7년 이내, 미혼, 청약저축 가입')).toBe(true)
  // 앞의 공통 조건은 누구나 갖춰야 하므로 고르는 경우가 아니다.
  expect(qualifies('무주택세대구성원, 자산요건 충족 · 19~39세, 미혼')).toBe(false)
  expect(qualifies('무주택세대구성원, 자산요건 충족 · 무주택세대구성원, 65세 이상')).toBe(false)
  expect(qualifies('본인 무주택, 미혼')).toBe(false)
})

it('어려운 말은 쉬운 말로 바꾼다', () => {
  expect(conditionClauses('본인 무주택, 소득 업무 종사 총 7년 이내')[0]!.limits).toEqual(['소득 있는 일을 한 기간 총 7년 이내'])
})

it('소득 비율이 있으면 무엇을 100%로 보는지 임대유형에 맞게 알린다', () => {
  expect(incomeRatioBasis('무주택자, 소득 100%(1인 120%, 2인 110%) 이하', '행복주택')).toContain('도시근로자 가구의 월평균소득')
  expect(incomeRatioBasis('국가유공자 등으로 세대 월평균소득 70% 이하', '영구임대')).toContain('도시근로자')
  expect(incomeRatioBasis('소득 150% 이하', '통합공공임대')).toContain('기준 중위소득')
  expect(incomeRatioBasis('무주택세대구성원, 소득 기준 충족, 임대료 80%', '국민임대')).toBeNull()
})
