import { expect, it } from 'vitest'
import { extractionOf, scenario, sheetResponse } from './fixtures/workspace'
import { createReview, targetName } from './review'
import { applySuggestedTarget, suggestedTargetFor, suggestTarget } from './suggestedTarget'

it('추출이 신청 조건 칸에 적은 대상 이름을 공급대상 이름으로 권한다', () => {
  expect(suggestTarget('청년(소득無)')).toEqual({ name: '청년(소득 없음)', group: 'YOUTH', condition: '' })
  expect(suggestTarget('생계·의료급여 수급자 등')).toEqual({ name: '생계·의료급여 수급자 등', group: null, condition: '' })
})
it('소득 기준처럼 진짜 조건이면 조건을 둔 일반을, 조건이 없으면 일반만 권한다', () => {
  expect(suggestTarget('소득 50% 이하 및 자산기준 충족')).toEqual({ name: '일반', group: 'GENERAL', condition: '소득 50% 이하 및 자산기준 충족' })
  expect(suggestTarget('')).toEqual({ name: '일반', group: 'GENERAL', condition: '' })
})
it('누구인지 알 수 없는 소득 유무 표기에는 이름을 권하지 않는다', () => {
  expect(suggestTarget('소득有')).toBeNull()
})
it('이름 있는 대상이 이미 둘 이상인 주택형의 나머지 대상에는 일반을 권하지 않는다', () => {
  const suggested = (named: string[]) => {
    const response = sheetResponse('단지', [{ name: '36', area: 36.65, count: 16 }], 2), sheet = response.data.supplySheet
    const [target] = sheet.targets, [cell] = sheet.cells
    sheet.targets = [...named, ''].map((label, at) => ({ ...target, key: `t${at}`, label, applicationCondition: null, groups: [] }))
    sheet.cells = sheet.targets.map(({ key }) => ({ ...cell, target: key }))
    sheet.quotas = []
    sheet.leaseTerms = []
    return suggestedTargetFor(createReview(extractionOf(response), scenario('hansville').workspace, {}), named.length)
  }
  expect(suggested([])?.name).toBe('일반')
  expect(suggested(['주거약자용'])?.name).toBe('일반')
  expect(suggested(['청년', '고령자'])).toBeNull()
})
it('추출이 읽었지만 확인하지 못한 이름은 그 이름을 권하고, 같은 이름으로 읽힌 대상에 한 번에 넣되 신청 조건은 건드리지 않는다', () => {
  const response = sheetResponse('단지', [{ name: '31A', area: 31.84, count: 16 }], 2), sheet = response.data.supplySheet
  const [target] = sheet.targets, [cell] = sheet.cells
  sheet.targets = [['청년', '소득 1구간'], ['다자녀 가구 등', '소득 1구간'], ['다자녀 가구 등', '소득 2구간'], ['고령자', '소득 1구간'], ['장애인', '소득 1구간']]
    .map(([label, condition], at) => ({ ...target, key: `t${at}`, label, applicationCondition: condition, groups: [] })) as unknown as typeof sheet.targets
  sheet.cells = sheet.targets.map(({ key }) => ({ ...cell, target: key }))
  sheet.quotas = []
  sheet.leaseTerms = []
  sheet.unresolvedFields = [1, 2].map(at => ({ path: `targets[${at}].label`, reason: '원문 표 열에서 확인되지 않음' })) as unknown as typeof sheet.unresolvedFields
  const review = createReview(extractionOf(response), scenario('hansville').workspace, {}), names = (of: typeof review) => sheet.cells.map((_, at) => targetName(of, at))
  const suggestion = suggestedTargetFor(review, 1)!

  expect(names(review)[1]).toBe('')
  expect(suggestion).toMatchObject({ name: '다자녀 가구 등', readAs: [1, 2] })
  const applied = applySuggestedTarget(review, 1, suggestion)
  expect(names(applied)).toEqual(names(review).map((name, at) => [1, 2].includes(at) ? '다자녀 가구 등' : name))
  expect(applied.labels.map(item => item.cells.find(value => value.field === 'applicationCondition'))).toEqual(review.labels.map(item => item.cells.find(value => value.field === 'applicationCondition')))
})
