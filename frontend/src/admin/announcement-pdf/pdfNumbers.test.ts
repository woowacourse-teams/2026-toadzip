import { expect, it } from 'vitest'
import { amountUnit, numberAt, type PdfWord } from './pdfNumbers'

/** 높이 10인 글 조각. x는 왼쪽 끝, line은 줄 번호(0.5면 두 줄 사이)다. */
const word = (text: string, x: number, line = 0): PdfWord => ({ text, left: x, right: x + text.length * 5, top: line * 14, bottom: line * 14 + 10 })
const at = (words: PdfWord[], text: string, unit: number | null = 1000) => {
  const { left, top } = words.find(item => item.text === text)!
  const found = numberAt(words, left + 2, top + 5, unit)
  return found && { value: found.value, amount: found.amount, lease: found.lease }
}

// 익산 행복주택 임대조건표. 보증금 칸은 증액 줄과 감액 줄에 걸쳐 병합돼 그 사이에 적힌다.
const iksan = [
  word('대학생', 0, 0.5), word('180', 60, 4), word('12,920', 100, 0.5), word('646', 140, 0.5), word('12,274', 170, 0.5), word('80,750', 210, 0.5),
  word('(+)', 250, 0), word('4,000', 280, 0), word('16,920', 320, 0), word('60,750', 360, 0),
  word('(-)', 250, 1), word('10,000', 280, 1), word('2,920', 320, 1), word('109,910', 360, 1),
  word('13,680', 100, 2.5), word('684', 140, 2.5), word('12,996', 170, 2.5), word('85,500', 210, 2.5),
  word('(+)', 250, 2), word('5,000', 280, 2), word('18,680', 320, 2), word('60,500', 360, 2),
]

it('보증금을 누르면 식으로 확인한 그 줄의 월세와 증액 한도를 함께 읽는다', () => {
  expect(at(iksan, '12,920')).toEqual({ value: 12920, amount: 12_920_000, lease: { rentalDeposit: 12_920_000, monthlyRent: 80_750, convertedDeposit: 4_000_000 } })
  expect(at(iksan, '13,680')?.lease).toEqual({ rentalDeposit: 13_680_000, monthlyRent: 85_500, convertedDeposit: 5_000_000 })
})

it('보증금이 아닌 수에는 임대조건을 붙이지 않는다', () => {
  expect(at(iksan, '80,750')).toEqual({ value: 80750, amount: 80_750_000, lease: null })
  expect(at(iksan, '180')).toEqual({ value: 180, amount: 180_000, lease: null })
  expect(at(iksan, '12,274')?.lease).toBeNull()
})

it('식이 맞지 않는 줄에서는 누른 수만 읽는다', () => {
  const broken = iksan.map(item => item.text === '646' ? { ...item, text: '999' } : item.text === '16,920' ? { ...item, text: '17,920' } : item)

  expect(at(broken, '12,920')).toEqual({ value: 12920, amount: 12_920_000, lease: null })
})

it('증액 한도와 원 단위 금액, 여러 조각으로 나뉜 수를 읽는다', () => {
  expect(at([word('(+)7,000', 0)], '(+)7,000')?.amount).toBe(7_000_000)
  expect(at([word('34,542,000', 0)], '34,542,000', null)?.amount).toBe(34_542_000)
  expect(at([word('12', 0), word(',920', 10.5)], '12')?.value).toBe(12920)
})

it('원 단위 표에서는 100만 원보다 작은 전환보증금도 적힌 그대로 읽는다', () => {
  const line = ['2,520,000', '126,000', '2,394,000', '49,180', '(+)900,000', '3,420,000', '44,680'].map((text, index) => word(text, index * 60))

  expect(at(line, '(+)900,000', amountUnit('임대보증금(원)'))?.amount).toBe(900_000)
})

it('단위를 적지 않은 천원 표의 금액을 다른 표에 적힌 원 단위로 읽지 않는다', () => {
  const line = ['19,760', '500', '19,260', '99,780'].map((text, index) => word(text, index * 60))

  expect(at(line, '19,760', amountUnit('임대보증금 월임대료 … 월평균소득 기준 (단위: 원)'))).toEqual({ value: 19760, amount: null, lease: null })
})

it('면적·날짜·글자는 수로 읽지 않는다', () => {
  for (const text of ['16.85', '2026.12.15', '대학생', '(+)']) expect(at([word(text, 0)], text)).toBeNull()
})

it('금액 단위를 쪽의 글에서 정하고, 적혀 있지 않거나 섞여 있으면 정하지 않는다', () => {
  expect(amountUnit('임대보증금(천원) 월임대료(원)')).toBe(1000)
  expect(amountUnit('(단위 : 천원)')).toBe(1000)
  expect(amountUnit('(단위 : 세대, 천원) 월임대료(원)')).toBe(1000)
  expect(amountUnit('임대보증금(원) 월임대료(원)')).toBe(1)
  expect(amountUnit('( 단위 : 원 )')).toBe(1)
  expect(amountUnit('( 단위 : 만원 )')).toBe(10_000)
  expect(amountUnit('임대보증금 월임대료')).toBeNull()
  expect(amountUnit('임대보증금(만원) … (단위: 천원)')).toBeNull()
  expect(at([word('1,292', 0)], '1,292', null)?.amount).toBeNull()
})

it('같은 줄에 면적과 호수가 함께 적혀 있어도 그 줄의 임대조건을 읽는다', () => {
  // 양산 행복주택 임대조건표. 계약금은 네 줄에 병합돼 이 줄에 없고, 면적은 월세 줄에 적혀 있다.
  const yangsan = [
    word('26', 0, 0.5), word('39', 20, 0.5), word('3', 40, 0.5), word('20', 60, 0.5), word('19,760', 80, 0.5), word('19,260', 120, 0.5), word('99,780', 160, 0.5),
    word('(+)7,000', 200, 0), word('26,760', 250, 0), word('64,780', 290, 0), word('26.17', 330, 0.5), word('15.8754', 360, 0.5), word('56.9508', 400, 0.5), word('20', 440, 0.5),
    word('(-)16,000', 200, 1), word('3,760', 250, 1), word('146,440', 290, 1),
  ]

  expect(at(yangsan, '19,760')?.lease).toEqual({ rentalDeposit: 19_760_000, monthlyRent: 99_780, convertedDeposit: 7_000_000 })
})

it('소득 구간마다 다른 임대조건을 한 줄에 나란히 적은 표에서는 누른 보증금의 것을 읽는다', () => {
  // 공주옥룡 영구임대 임대조건표. 왼쪽은 수급자, 오른쪽은 일반 임대조건이다.
  const okryong = ['26', '2,520,000', '126,000', '2,394,000', '49,180', '3,420,000', '171,000', '3,249,000', '76,090'].map((text, index) => word(text, index * 60))

  expect(at(okryong, '2,520,000')?.lease).toEqual({ rentalDeposit: 2_520_000, monthlyRent: 49_180, convertedDeposit: null })
  expect(at(okryong, '3,420,000')?.lease).toEqual({ rentalDeposit: 3_420_000, monthlyRent: 76_090, convertedDeposit: null })
  expect(at(okryong, '3,249,000')?.lease).toBeNull()
})

it('다른 표의 단위가 쪽에 함께 적혀 있어도 원 단위 표의 작은 금액은 적힌 그대로 읽는다', () => {
  const line = ['2,520,000', '126,000', '2,394,000', '49,180', '(+)900,000', '3,420,000', '44,680'].map((text, index) => word(text, index * 60))

  for (const page of ['임대보증금(원) … (단위: 천원)', '임대보증금(원) 총자산 (단위: 만원)', '임대보증금 월임대료']) expect(at(line, '(+)900,000', amountUnit(page))?.amount).toBe(900_000)
  // 천원 표의 바로 위아래에 100만이 넘는 금액이 있으면 어느 표의 줄인지 모른다.
  expect(at([word('19,760', 0), word('2,520,000', 0, 1)], '19,760', 1000)?.amount).toBeNull()
})

it('월세가 100만 원을 넘어도 천원 표의 보증금을 원 단위로 읽지 않는다', () => {
  const line = ['150,000', '7,500', '142,500', '1,050,000'].map((text, index) => word(text, index * 60))

  expect(at(line, '150,000')).toMatchObject({ amount: 150_000_000, lease: { rentalDeposit: 150_000_000, monthlyRent: 1_050_000 } })
  // 계약금이 없어 1,050,000이 월세인지 원 단위 보증금인지 확인하지 못하면 단위를 모르는 금액이다.
  expect(at([word('150,000', 0), word('1,050,000', 60)], '150,000')?.amount).toBeNull()
  // 월세일 수 없는 금액이 있으면 원 단위 표다.
  expect(at([word('900,000', 0), word('12,520,000', 60)], '900,000')?.amount).toBe(900_000)
})

it('감액 금액과 만원으로 읽은 금액을 알린다', () => {
  const read = (words: PdfWord[], text: string, unit = 1000) => { const { left, top } = words.find(item => item.text === text)!; return numberAt(words, left + 2, top + 5, unit) }

  expect(read([word('(-)16,000', 0)], '(-)16,000')).toMatchObject({ amount: 16_000_000, decrease: true })
  expect(read([word('−16,000', 0)], '−16,000')?.decrease).toBe(true)
  // 익산 표는 부호와 금액이 떨어져 있다.
  expect([read(iksan, '10,000')?.decrease, read(iksan, '4,000')?.decrease, read(iksan, '16,920')?.decrease]).toEqual([true, false, false])
  // 괄호 없는 '-'는 옆 열이 비었다는 표시다.
  expect(read([word('-', 0), word('13,494', 40)], '13,494')?.decrease).toBe(false)
  expect([read([word('1,976', 0)], '1,976', 10_000)?.inManwon, read([word('1,976', 0)], '1,976')?.inManwon, read([word('19,760,000', 0)], '19,760,000', 10_000)?.inManwon]).toEqual([true, false, false])
})

it('계약금이 없고 월세가 다른 줄에 있으면 임대조건으로 묶지 않는다', () => {
  const words = [word('32,000', 0), word('31,500', 60), word('153,520', 60, 1), word('(+)19,000', 120, 1), word('51,000', 180, 1)]

  expect(at(words, '32,000')).toEqual({ value: 32000, amount: 32_000_000, lease: null })
})
