import { expect, it } from 'vitest'
import { firstAmount, holdsSeveralNumbers, pastedLeases } from './pastedLease'

// 공고문 PDF에서 임대조건표를 복사한 글 그대로다.
it.each([
  ['천원 단위 보증금과 계약금·잔금(양산 26형)', '26 고령자\n(주거약자용 外) 39 3 20 19,760\n500\n(정액)\n19,260 99,780\n(+)7,000 26,760 64,780\n26.17 15.8754', [19_760_000, 99_780, 7_000_000]],
  ['계약금이 윗줄과 병합된 줄(양산 39형 신혼부부)', '179 0 50\n32,000 31,500 161,600\n(+)19,000 51,000 66,600\n39.68 24.0710\n10~14\n(-)26,000 6,000 237,430', [32_000_000, 161_600, 19_000_000]],
  ['원 단위이고 전환 조건이 없는 줄(익산부송 분양전환)', '059.9288A\n59A\n72,000,000\n14,400,000\n57,600,000\n489,000\n', [72_000_000, 489_000, null]],
  ['증액 한도에 부호가 없는 줄(충북혁신4)', '(59A)\n33,148,000\n6,600,000\n26,548,000\n292,150 42,000,000\n75,148,000 117,150\n-24,000,000\n9,148,000\n362,150', [33_148_000, 292_150, 42_000_000]],
  ['증액할 수 없는 줄(대구연호 1구간)', '1구간\n13,494,000\n674,700 \n12,819,300 \n108,590\n+\n-\n13,494,000\n108,590\n-\n10,000,000\n3,494,000\n137,750', [13_494_000, 108_590, null]],
])('%s에서 보증금·월세·증액 한도를 읽는다', (_, text, [rentalDeposit, monthlyRent, convertedDeposit]) => {
  expect(pastedLeases(text as string)).toMatchObject({ leases: [{ rentalDeposit, monthlyRent, convertedDeposit }], unread: false })
})

it('여러 줄을 복사한 글은 줄마다 읽는다', () => {
  const { leases, unread } = pastedLeases('32,000 31,500 161,600\n(+)19,000 51,000 66,600\n(-)26,000 6,000 237,430\n고령자\n30,400 29,900 153,520\n(+)18,000 48,400 63,520')
  expect([leases.map(lease => lease.rentalDeposit), unread]).toEqual([[32_000_000, 30_400_000], false])
})

it.each(['32,000 31,500 161,600', '19,760\n500', '179 0 50', '3,404 170 3,233 67,760',
  // 앞줄의 보증금과 뒷줄의 월세를 한 줄로 섞지 않는다.
  '32,000 161,600\n30,400 153,520\n(+)19,000 51,000 66,600',
  // 만원 단위 표
  '3,000 300 2,700 1,200',
  '임대보증금(만원) 3,000 300 2,700 월임대료(원) 120,000'])('식이 맞지 않는 금액은 짐작하지 않는다(%s)', text => {
  expect(pastedLeases(text).leases).toEqual([])
  expect(holdsSeveralNumbers(text)).toBe(true)
})

it.each([
  ['앞줄에 전환 금액이 없는 글', '32,000 31,500 161,600\n30,400 29,900 153,520\n(+)18,000 48,400 63,520', 30_400_000],
  ['앞줄의 계약금·잔금이 천원 반올림으로 어긋난 글', '3,404 170 3,233 67,760\n19,760 500 19,260 99,780', 19_760_000],
  ['뒷줄의 식이 어긋난 글', '19,760 500 19,260 99,780\n(+)7,000 26,760 64,780\n(-)16,000 3,760 146,440\n3,404 170 3,233 67,760', 19_760_000],
  ['보증금이 같은 뒷줄의 식이 어긋난 글', '72,000,000 14,400,000 57,600,000 489,000\n72,000,000 14,400,000 57,500,000 512,000', 72_000_000],
  ['뒷줄에 전환 금액이 없는 글', '32,000 31,500 161,600\n(+)19,000 51,000 66,600\n(-)26,000 6,000 237,430\n30,400 29,900 153,520', 32_000_000],
])('%s은 한 줄만 읽혀도 읽지 못한 금액이 있다고 알린다', (_, text, rentalDeposit) => {
  const { leases, unread } = pastedLeases(text)
  expect([leases.map(lease => lease.rentalDeposit), unread]).toEqual([[rentalDeposit], true])
})

it('금액 한 칸은 표에서 복사한 글이 아니다', () => {
  expect(holdsSeveralNumbers(' 19,760,000원\n')).toBe(false)
})

it('계약금 없이 읽은 글은 다른 줄이 섞였을 수 있다고 알린다', () => {
  // 앞줄은 보증금과 한도만, 뒷줄은 보증금과 월세만 고른 글이다. 앞줄의 월세는 161,600이다.
  expect(pastedLeases('32,000 30,400 153,520 (+)19,000 51,000')).toMatchObject({ leases: [{ rentalDeposit: 32_000_000, monthlyRent: 153_520 }], withoutDown: true })
  expect(pastedLeases('32,000 500 31,500 161,600 (+)19,000 51,000')).toMatchObject({ leases: [{ monthlyRent: 161_600 }], withoutDown: false })
})

it('100만보다 작게 적은 보증금과 한도는 받은 단위로 읽고, 단위를 모르면 천원으로 읽었다고 알린다', () => {
  const row = '3,000 300 2,700 120,000\n(+)2,000 5,000 70,000', read = (text: string, unit: number | null) => {
    const { leases: [lease], guessedUnit } = pastedLeases(text, unit)
    return [lease.rentalDeposit, lease.monthlyRent, lease.convertedDeposit, guessedUnit]
  }
  expect(read(row, 10_000)).toEqual([30_000_000, 120_000, 20_000_000, false])
  expect(read(row, 1000)).toEqual([3_000_000, 120_000, 2_000_000, false])
  expect(read(row, null)).toEqual([3_000_000, 120_000, 2_000_000, true])
  // 쪽에 적힌 '원'은 다른 표의 단위일 수 있다.
  expect(read(row, 1)).toEqual([3_000_000, 120_000, 2_000_000, true])
  // 원 단위로 적은 금액은 단위와 상관없이 그대로다.
  expect(read('11,801,000 500,000 11,301,000 163,600', null)).toEqual([11_801_000, 163_600, null, false])
})

it.each([
  ['계약금이 빠져 잔금이 보증금 바로 뒤에 있는 전세형 줄', '72,000,000 57,600,000 (+)40,000,000 112,000,000'],
  ['같은 줄을 천원으로 적은 글', '72,000 57,600 (+)40,000 112,000'],
  ['월세 자리에 전환한 보증금이 있는 줄', '100,000,000 5,000,000 95,000,000 200,000,000'],
])('%s의 금액을 월세로 읽지 않는다', (_, text) => {
  expect(pastedLeases(text)).toMatchObject({ leases: [], unread: true })
})

it('공고문이 쓰는 빼기표와 삼각형을 모두 감액으로 읽는다', () => {
  for (const mark of ['-', '–', '−', '－', '△', '▲', '▽', '▼']) expect([mark, firstAmount(`${mark}16,000`)?.sign, firstAmount(`(${mark})16,000`)?.sign]).toEqual([mark, '-', '-'])
})
