import { expect, it } from 'vitest'
import { complexAreaName, registrationName, complexSearchName, namesSeveralComplexes } from './complexNames'
import { supplyChecks } from './extraction'
import { extractionOf, sheetResponse } from './fixtures/workspace'

/** 단지명을 읽지 못한 주택형 줄들과 공고문 단지 개요. */
function sheetOf(lines: { quote: string; page?: number; name?: string }[], complexes: string[]) {
  const response = sheetResponse('', lines.map(() => ({ name: '49', area: 49.5, count: 1 }))), sheet = response.data.supplySheet
  sheet.housingTypes.forEach((type, at) => Object.assign(type, { complexName: lines[at].name ?? '' }))
  sheet.evidence = lines.map(({ quote, page = 13 }, at) => ({ path: `housingTypes[${at}]`, page, quote }))
  Object.assign(response.data, { complexes: complexes.map(sourceComplexName => ({ sourceComplexName, address: null, totalHouseholdCount: null, parkingCount: null })) })
  return extractionOf(response).sheet.housingTypes
}
const names = (...input: Parameters<typeof sheetOf>) => sheetOf(...input).map(type => type.complexName ?? '')

it('줄 첫 칸이 단지 개요 이름과 같으면 그 단지로 되살리고, 이름 칸이 병합된 다음 줄까지 잇는다', () => {
  expect(names([{ quote: '힐스테이트  마포더퍼스트 (마포구 신수동)\t44\t13' }, { quote: '59\t54\t45' }, { quote: '73\t13\t9' }, { quote: '오티에르 포레 (성동구 성수동)\t49\t5' }],
    ['힐스테이트 마포더퍼스트 (마포구 신수동)', '오티에르 포레 (성동구 성수동)']))
    .toEqual(['힐스테이트 마포더퍼스트 (마포구 신수동)', '힐스테이트 마포더퍼스트 (마포구 신수동)', '힐스테이트 마포더퍼스트 (마포구 신수동)', '오티에르 포레 (성동구 성수동)'])
})
it('개요에 없는 이름, 쪽이 바뀐 다음 줄, 이름을 이미 읽은 단지 다음 줄은 비워 둔다', () => {
  expect(names([{ quote: '모르는 단지\t44\t13' }, { quote: '59\t54' }], ['다른 단지'])).toEqual(['', ''])
  expect(names([{ quote: '가 단지\t44\t13' }, { quote: '59\t54', page: 14 }], ['가 단지'])).toEqual(['가 단지', ''])
  expect(names([{ quote: '가 단지\t44\t13', name: '읽은 단지' }, { quote: '59\t54' }], ['가 단지'])).toEqual(['읽은 단지', ''])
})
it('새 단지 이름에서 공고문이 덧붙인 위치만 빼고 이름의 괄호는 둔다', () => {
  expect(['오티에르 포레 (성동구 성수동)', '구로경남아너스빌(임대)', '엘리프미아역(미아역 세권활성화사업)'].map(registrationName)).toEqual(['오티에르 포레', '구로경남아너스빌(임대)', '엘리프미아역(미아역 세권활성화사업)'])
})
it('윗줄에서 이어받은 단지명만 공고문과 대조하라고 알린다', () => {
  const types = sheetOf([{ quote: '가 단지\t44\t13' }, { quote: '59\t54' }], ['가 단지'])
  expect(supplyChecks(types, []).map(check => [types.indexOf(check.type), check.field])).toEqual([[1, 'name']])
})
it.each([['강일지구 - 강일리버파크 2,3,4,6,9,10단지', true, '강일리버파크'], ['천왕지구 - 천왕이펜하우스 3~6단지', true, '천왕이펜하우스'], ['세곡2지구 - 레미안포레, 강남한양수자인, 강남한신휴플러스 6,8단지', true, '레미안포레'],
  ['신내3지구 ·신내우디안1단지 ·신내데시앙포레', true, '신내우디안'], ['은평1지구 · 상림마을6-1~ 상림마을8-3단지', true, '상림마을'], ['마곡지구 ·마곡엠벨리 1~15단지 (9단지 제외)', true, '마곡엠벨리'], ['세곡2지구4단지 ·강남한양수자인', false, '강남한양수자인'],
  ['천왕연지타운1·2단지', true, '천왕연지타운'], ['은뜰마을 1 · 2단지', true, '은뜰마을'], ['은뜰마을 1/2단지', true, '은뜰마을'], ['상림마을 6-1단지', false, '상림마을 6-1단지'],
  ['마곡지구 9단지 - 마곡엠밸리 9단지', false, '마곡엠밸리 9단지'], ['프레비스타 (수유동 486-682)', false, '프레비스타 (수유동 486-682)'], ['오티에르 포레 (성동구 성수동)', false, '오티에르 포레']])(
  '%s에서 묶음 여부와 등록된 단지를 찾을 검색어를 정한다', (announced, several, query) => {
    expect([namesSeveralComplexes(announced), complexSearchName(announced)]).toEqual([several, query])
  })
it('단지 개요가 하나도 없으면 단지명과 주소가 함께 적힌 표 줄에서 단지를 나누고, 이름 칸이 병합된 줄은 윗줄 단지로 잇는다', () => {
  const lines = [{ quote: '강남\t대치1\t1,623\t25\t155\t1,700,000\t서울시 강남구 개포로 109길5(개포동12) (☎ 02-451-4000~1)' }, { quote: '33\t30\t30\t2,230,000' },
    { quote: '세곡2-3\t86\t49\t10\t4,600,000\t서울시 강남구 밤고개로21길25(자곡동) (☎ 02-2086-9800)' }]
  expect(names(lines, [])).toEqual(['대치1', '대치1', '세곡2-3'])
  const response = sheetResponse('', lines.map(() => ({ name: '49', area: 49.5, count: 1 }))), sheet = response.data.supplySheet
  sheet.housingTypes.forEach(type => { type.complexName = '' })
  sheet.evidence = lines.map(({ quote }, at) => ({ path: `housingTypes[${at}]`, page: 7, quote }))
  Object.assign(response.data, { complexes: [] })
  expect(extractionOf(response).complexes.map(({ name, address }) => [name, address])).toEqual([['대치1', '서울시 강남구 개포로 109길5(개포동12)'], ['세곡2-3', '서울시 강남구 밤고개로21길25(자곡동)']])
  // 주소가 없는 줄의 앞 칸은 신청자 이름일 수 있어 단지로 보지 않는다.
  expect(names([{ quote: '신혼부부\t78\t36.02\t21.20' }, { quote: '26A\t청년\t21' }], [])).toEqual(['', ''])
})
it('주소가 다른 두 단지를 한 단지로 묶지 않는다: 이름 칸이 주택형 기호이거나 같은 이름에 주소가 둘이면 비워 둔다', () => {
  expect(names([{ quote: '대치1\t39A\t25\t10\t서울시 강남구 개포로 1' }, { quote: '수서2\t39A\t30\t11\t서울시 강남구 광평로 2' }], [])).toEqual(['', ''])
  expect(names([{ quote: '강남\t행복빌\t25\t서울시 강남구 개포로 1' }, { quote: '송파\t행복빌\t30\t서울시 송파구 오금로 2' }], [])).toEqual(['', ''])
})
it.each([['세곡2지구3단지 ·레미안포레', '세곡2지구3단지'], ['마곡지구 9단지 - 마곡엠밸리 9단지', '마곡지구 9단지'], ['첨단H-1BL', '']])('%s의 앞쪽 지구 이름을 돌려준다', (announced, area) => {
  expect(complexAreaName(announced)).toBe(area)
})
