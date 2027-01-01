import { expect, it } from 'vitest'
import { extractionOf, scenario, sheetResponse } from './fixtures/workspace'
import { createReview, type Review } from './review'
import { fillSourceRows, sourceRows } from './sourceRows'

/** 이름·전용면적·보증금을 읽지 못하고 표 줄만 근거로 남은 주택형들. */
function unread(quotes: string[], known: { name?: string; commonArea?: number } = {}): Review {
  const response = sheetResponse('단지', quotes.map(() => ({ name: '', area: 0, count: 1 })), 13), sheet = response.data.supplySheet
  sheet.housingTypes.forEach(type => Object.assign(type, { name: known.name ?? null, exclusiveArea: null, commonArea: known.commonArea ?? null }))
  sheet.leaseTerms = []
  sheet.evidence = quotes.map((quote, at) => ({ path: `housingTypes[${at}]`, page: 13, quote }))
  return createReview(extractionOf(response), scenario('hansville').workspace, {})
}
const seohan = '올림픽파크 서한포레스트 (강동구 둔촌동)\t49\t10\t7\t3\t418,080\t41,808\t376,272\t49.45\t19.66\t53.69\t122.80\t개별 난방\t‘27.11'

it('주택형 칸과 정수부가 맞는 면적과, 계약금·잔금의 합인 보증금만 줄에서 읽는다', () => {
  expect(sourceRows(unread([seohan]))).toEqual([{ index: 0, page: 13, quote: seohan, name: '49', exclusiveArea: 49.45, deposit: { cell: expect.any(Number), value: '418080000' }, counts: [] }])
})
it('같은 쪽에 백만 천원이 넘는 보증금이 섞여 있어도 천원 단위로 읽는다', () => {
  const large = '강남 단지\t84\t5\t1,045,200\t104,520\t940,680\t84.97\t30.10\t50.20\t165.27'
  expect(sourceRows(unread([seohan, large])).map(row => row.deposit?.value)).toEqual(['418080000', '1045200000'])
})
it('십만 미만 금액이 섞인 쪽은 만원 표일 수 있어 보증금을 채우지 않는다', () => {
  const tenThousands = '단지\t49\t10\t12,000\t1,200\t10,800\t49.45\t19.66'
  expect(sourceRows(unread([tenThousands]))[0]).toMatchObject({ exclusiveArea: 49.45, deposit: null })
})
it('단위를 정할 수 없는 금액과 합이 맞지 않는 금액은 채우지 않는다', () => {
  const alone = '강남 단지\t84\t5\t1,045,200\t104,520\t940,680\t84.97\t30.10', mismatch = '강남 단지\t84\t5\t418,080\t41,808\t376,000\t84.97\t30.10'
  expect(sourceRows(unread([alone]))[0]).toMatchObject({ name: '84', exclusiveArea: 84.97, deposit: null })
  expect(sourceRows(unread([mismatch]))[0]).toMatchObject({ exclusiveArea: 84.97, deposit: null })
})
it('한 줄에 면적이 다른 주택형이 둘 붙었거나 주택형 기호가 있거나 읽은 공용면적과 어긋나면 면적을 정하지 않는다', () => {
  const two = '단지\t49\t10\t49.45\t19.66 단지\t59\t10\t59.98\t22.51', code = '단지\t24A\t24\t10\t24.95\t12.10'
  expect(sourceRows(unread([two]))).toEqual([])
  expect(sourceRows(unread([code]))).toEqual([])
  expect(sourceRows(unread([seohan], { commonArea: 22.51 }))[0]).toMatchObject({ name: null, exclusiveArea: null })
})
it('이미 읽은 이름은 두고 빈 칸만 채우며, 공급면적은 전용과 주거공용의 합으로 채운다', () => {
  const review = unread([seohan], { name: '49형', commonArea: 19.66 }), found = sourceRows(review)
  expect(found[0].name).toBeNull()
  const filled = fillSourceRows(review, found), value = (field: string) => filled.rows[0].cells.find(cell => cell.field === field)?.value
  expect([value('name'), value('exclusiveArea'), value('supplyArea')].map(String)).toEqual(['49형', '49.45', '69.11'])
  expect(filled.rows[0].targets[0].cells.find(cell => cell.field === 'rentalDeposit')).toMatchObject({ value: '418080000', edited: true })
  expect(sourceRows(filled)).toEqual([])
})

/** 줄마다 읽은 모집수를 정한다. null이면 읽지 못한 줄이다. */
function withWinners(rows: [string, number | null][], change: (sheet: ReturnType<typeof sheetResponse>['data']['supplySheet']) => void = () => {}): Review {
  const response = sheetResponse('단지', rows.map(([, count]) => ({ name: '', area: 0, count: count ?? 0 })), 13), sheet = response.data.supplySheet
  sheet.housingTypes.forEach(type => Object.assign(type, { name: null, exclusiveArea: null, commonArea: null }))
  sheet.quotas = sheet.quotas.filter((_, at) => rows[at][1] !== null)
  sheet.leaseTerms = []
  sheet.evidence = rows.map(([quote], at) => ({ path: `housingTypes[${at}]`, page: 13, quote }))
  change(sheet)
  return createReview(extractionOf(response), scenario('hansville').workspace, {})
}
const line = (count: number) => `단지\t59\t일반\t${count}\t526,500\t52,650\t473,850\t59.40\t22.82`
it('같은 쪽 줄들이 모두 보증금 바로 앞 칸을 모집수로 읽었을 때만 빈 모집수를 그 칸으로 채운다', () => {
  const review = withWinners([[line(5), 5], [line(3), 3], [line(43), null]]), found = sourceRows(review)
  expect(found.map(row => row.counts.map(({ kind, value }) => [kind, value]))).toEqual([[], [], [['WINNER', '43']]])
  const filled = fillSourceRows(review, found)
  expect(filled.rows[2].targets[0].cells.find(cell => cell.field === 'winner')).toMatchObject({ value: 43, edited: true })
  expect(sourceRows(withWinners([[line(5), 5], [line(3), 7], [line(43), null]]))[2].counts).toEqual([])
  expect(sourceRows(withWinners([[line(5), 5], [line(43), null]]))[1].counts).toEqual([])
})
it('대상별 줄 둘이 한 줄로 붙어 있으면 모집수를 채우지 않는다', () => {
  expect(sourceRows(withWinners([[line(5), 5], [line(3), 3], [`${line(24)} 59\t주거약자\t10\t526,500\t52,650\t473,850\t59.40\t22.82`, null]]))[2].counts).toEqual([])
})
it('한 주택형에 근거가 여럿이어도 읽은 주택형 하나로 세어, 하나뿐이면 모집수를 채우지 않는다', () => {
  const review = withWinners([[line(5), 5], [line(43), null]], sheet => { sheet.evidence.push({ path: 'housingTypes[0].exclusiveArea', page: 13, quote: line(5) }) })
  expect(sourceRows(review)[1].counts).toEqual([])
})
it('읽은 줄마다 모집 수와 예비 수가 같으면 어느 수의 칸인지 몰라 둘 다 채우지 않는다', () => {
  const review = withWinners([[line(5), 5], [line(3), 3], [line(43), null]], sheet => { sheet.quotas.push(...sheet.quotas.map(quota => ({ ...quota, kind: 'RESERVE' as const }))) })
  expect(sourceRows(review)[2].counts).toEqual([])
})
