import { expect, it } from 'vitest'
import { recruitmentTypeOfTitle, rentalTypeOfTitle } from './rentalTypeTitle'

it.each([
  ['제9차 장기전세주택2(미리내집) 입주자 모집공고', 'LONG_TERM_JEONSE'],
  ['광주첨단 행복 주택 예비입주자 모집', 'HAPPY_HOUSING'],
  ['익산한스빌 국민임대주택 예비입주자 모집', 'NATIONAL_RENTAL'],
  ['50년공공임대 예비입주자 모집', 'PUBLIC_RENTAL_50Y'],
])('제목에 유형 이름이 하나면 그 공급유형으로 본다: %s', (title, type) => {
  expect(rentalTypeOfTitle(title)).toBe(type)
})
it.each(['영구임대·국민임대 통합 예비입주자 모집', '공공임대주택 입주자 모집', '', null])('유형 이름이 둘이거나 없으면 정하지 않는다: %s', title => {
  expect(rentalTypeOfTitle(title)).toBe('')
})
it.each([
  ['다산메트로3단지 국민임대주택 예비입주자 모집공고', 'WAITLIST'], ["'26년 하반기 경기행복주택 예비입주자 추가모집 공고", 'WAITLIST'],
  ['힐스테이트 구리역(59형) 장기전세주택 입주자 및 예비입주자 모집', 'NEW'], ['신내의료안심주택 잔여세대 입주자 모집공고', 'NEW'],
  ['예비입주자 및 입주자 모집', 'NEW'], ['국민임대 입주자(예비입주자 포함) 모집공고', ''], ['신규 입주자 모집 및 예비입주자 모집', ''], ['입주자격 완화 예비입주자 모집', 'WAITLIST'], ['영구임대주택 예비입주자 모집 (입주자모집공고일 : 2026.11.30.)', 'WAITLIST'],
  ['제51차 장기전세주택 입주자 모집공고', ''], ['김포한강 호수마을 잔여세대 일반매각 공고', ''], [null, ''],
])('제목으로 모집 유형이 분명할 때만 정한다: %s', (title, type) => {
  expect(recruitmentTypeOfTitle(title)).toBe(type)
})
