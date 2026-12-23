import { expect, it } from 'vitest'
import { scenario } from './fixtures/workspace'
import { reviewChecks } from './reviewChecks'

const nameCell = (index: number) => `cell:housingTypes[${index}].name`

it('원문 대조 경고는 앞부분에 적힌 주택형 칸으로만 옮기고 내용의 연도·숫자를 주택형 이름으로 읽지 않는다', () => {
  const { review } = scenario('hansville')
  const [first, second] = review.extraction.sheet.housingTypes
  first.name = '26'; second.name = '36'
  const place = first.complexName
  const targets = (...warnings: string[]) => reviewChecks(review, warnings, false).map(check => check.target)
  expect(targets(`${place} 36 입주 예정 연월: 공고일보다 이른 연월(2026-05)`)).toEqual([nameCell(1)])
  expect(targets(`${place} 26 청년: 근거 인용문의 36이(가) 3쪽 원문에 없음`)).toEqual([nameCell(0)])
  expect(targets(`${place} 26(2번째 표): 근거 인용문의 36이(가) 3쪽 원문에 없음`)).toEqual([nameCell(0)])
  expect(targets('housingTypes[1].name: 근거 인용에 없는 주택형 이름(26)')).toEqual([nameCell(1)])
  expect(targets('원본 2쪽 임대조건 행을 공급행과 잇지 못했습니다(2026).', 'announcement.postedDate: 날짜 형식이 아님(26)')).toEqual([null, null])
  expect(targets('신청자격: 26개를 뺐습니다.')).toEqual(['eligibility'])
})

it('다른 단지에 같은 이름의 주택형이 있으면 경고에 적힌 단지의 칸으로 옮기고, 그 주택형을 삭제했으면 옮기지 않는다', () => {
  const { review } = scenario('hansville')
  const [first, second] = review.extraction.sheet.housingTypes
  first.name = second.name = '26'; first.complexName = '가람'; second.complexName = '나래'
  const warning = ['가람 26 청년: 근거 인용문의 170이(가) 3쪽 원문에 없음']
  expect(reviewChecks(review, warning, false)[0].target).toBe(nameCell(0))
  expect(reviewChecks({ ...review, removedTypes: [0] }, warning, false)[0].target).toBeNull()
})
it('추출 과정만 알리는 문장은 빼고, 주택형마다 같은 입주 연월 경고는 한 줄로 묶으며, 숫자 경고는 할 일만 적는다', () => {
  const { review } = scenario('gwangju'), moveIns = ['가 26A 입주 예정 연월: 공고일보다 이른 연월(2021-03)', '가 36A 입주 예정 연월: 공고일보다 이른 연월(2021-03)', '가 46A 입주 예정 연월: 공고일보다 이른 연월(2020-01)']
  const warnings = ['공급 표인지 판단이 불확실한 표를 공급·본문 단계 양쪽에 전달했습니다.', '공급표·임대조건표 쪽을 찾지 못해 전체 28쪽을 보냈습니다.', ...moveIns,
    '신청자격 소득: 숫자 확인 필요. 모델이 적은 문구와 원문 p.25 글에 대조했지만 이 숫자가 맞는지 확정하지 못해 판정하지 않고 목록으로 남깁니다(3인 100%).']
  const checks = reviewChecks(review, warnings, false)
  expect(checks.map(check => check.message)).toEqual(['입주 예정 연월이 공고일보다 이릅니다: 2021-03(가 26A, 가 36A) / 2020-01(가 46A)',
    '신청자격 소득: 숫자 확인 필요. 공고문 25쪽에서 확인하세요. 자동 판정에는 쓰지 않습니다(3인 100%).'])
  expect(reviewChecks({ ...review, acknowledgedChecks: [checks[0].key] }, warnings, false)).toHaveLength(1)
})
