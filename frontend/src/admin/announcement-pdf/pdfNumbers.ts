import { decreaseMarks, isRent, leastDeposit, pastedLeases, type PastedLease } from './pastedLease'

/** 공고문 글자 층의 글 조각 하나와 그 자리. 조각마다 수는 많아야 하나다. */
export type PdfWord = { text: string; left: number; right: number; top: number; bottom: number }
/** 공고문에서 누른 수 */
export type PdfNumber = {
  /** 적힌 그대로의 수 */
  value: number
  /** 보증금·전환보증금으로 읽은 원 단위 금액. 단위를 모르면 null */
  amount: number | null
  /** amount를 만원 단위로 읽었는지. 쪽에 적힌 만원은 자산 기준 같은 다른 표의 단위일 수 있어 10배로 읽었을 수 있다. */
  inManwon: boolean
  /** 빼기표가 붙은 감액 금액인지 */
  decrease: boolean
  /** 누른 수가 보증금일 때 식으로 확인한 그 줄의 임대조건 */
  lease: PastedLease | null
}

/** 같은 줄로 보는 세로 거리(글자 높이의 배수). 두 줄에 걸쳐 병합된 보증금 칸은 증액·감액 줄 사이에 놓인다. */
const reaches = [0.5, 1.7]
const middle = (word: PdfWord) => (word.top + word.bottom) / 2
const height = (word: PdfWord) => word.bottom - word.top
const beside = (word: PdfWord, reach: number) => (other: PdfWord) => Math.abs(middle(other) - middle(word)) <= height(word) * reach

function numberIn(text: string) {
  const number = text.match(/\d[\d,.]*/)?.[0].replace(/[.,]+$/, '')
  return number && /^(?:\d{1,3}(?:,\d{3})+|\d+)$/.test(number) ? Number(number.replaceAll(',', '')) : null
}

const minus = new RegExp(`[${decreaseMarks}]\\)?$`)
/** 빼기표가 붙은 수인지. 괄호 없는 빼기표는 옆 열이 비었다는 표시일 수 있어 수에 붙어 있을 때만 본다. words는 왼쪽부터다. */
function isDecrease(words: PdfWord[], word: PdfWord) {
  const before = word.text.match(/^\D*/)![0]
  if (before) return minus.test(before)
  const left = words.filter(beside(word, reaches[0])).findLast(item => item !== word && item.left < word.left)
  return left !== undefined && minus.test(left.text) && (left.text.endsWith(')') || word.left - left.right < height(word) * 0.5)
}

/** 한 수가 여러 조각으로 나뉘어 있으면(12 | ,920) 하나로 잇는다. */
function joined(words: PdfWord[]) {
  const found: PdfWord[] = []
  for (const word of [...words].sort((one, other) => one.left - other.left)) {
    const last = found.findLast(item => Math.abs(middle(item) - middle(word)) < height(word) * 0.3)
    if (last && word.left - last.right < height(word) * 0.15 && /[\d,]$/.test(last.text) && /^[\d,]/.test(word.text)) {
      Object.assign(last, { text: last.text + word.text, right: word.right })
    } else found.push({ ...word })
  }
  return found
}

/**
 * 그 쪽이 적은 보증금 단위. 천원과 만원이 함께 있으면 어느 표의 것인지 모르고, 단위를 적지 않은 쪽은 짐작하지 않는다.
 * 보증금은 천원, 월세는 원으로 적는 표가 많아 원은 다른 단위가 없을 때만 보증금 단위다.
 */
export function amountUnit(pageText: string): number | null {
  const written = new Set([...pageText.replace(/\s/g, '').matchAll(/(?:\(|단위[^)]{0,10}?(?<![가-힣]))(천|백만|만|억)?원(?=[),]|$)/g)].map(match => match[1] ?? ''))
  if (written.has('만')) return written.has('천') ? null : 10_000
  return written.has('천') ? 1000 : written.has('') ? 1 : null
}

/** 그 자리에 적힌 수. 금액이면 그 줄의 다른 금액과 견줘 임대조건도 읽는다. words는 같은 쪽의 글 조각이고, unit은 100만보다 작은 금액의 단위(amountUnit)다. */
export function numberAt(words: PdfWord[], x: number, y: number, unit: number | null): PdfNumber & { word: PdfWord } | null {
  const all = joined(words), word = all.find(item => x >= item.left && x <= item.right && y >= item.top && y <= item.bottom)
  const value = word ? numberIn(word.text) : null
  if (!word || value === null) return null
  // 같은 줄에 적힌 면적과 호수·햇수는 금액 사이에 끼어 식을 끊는다.
  const amounts = all.filter(item => !/\d/.test(item.text) || (numberIn(item.text) ?? 0) >= 100)
  const reads = reaches.map(reach => {
    const near = amounts.filter(beside(word, reach))
    const line = (item: PdfWord) => Math.round((middle(item) - middle(word)) / (height(word) * 0.5))
    // 보증금이 적힌 줄을 먼저, 그 위아래에 걸친 증액·감액 줄을 다음에 읽는다.
    const text = near.sort((one, other) => Math.abs(Math.sign(line(one))) - Math.abs(Math.sign(line(other))) || line(one) - line(other) || one.left - other.left).map(item => item.text).join(' ')
    return pastedLeases(text, unit)
  })
  // 100만이 넘는 금액은 단위 표기를 몰라도 원 단위다. 천원 단위라면 10억 원이 넘는다. 월세는 천원 표에서도 원으로 적으므로 뺀다.
  const rents = new Set(reads.flatMap(read => read.leases.map(lease => lease.monthlyRent)))
  const large = (reach: number) => all.filter(beside(word, reach)).map(item => numberIn(item.text) ?? 0).filter(number => number >= leastDeposit && !rents.has(number))
  const sameLine = large(reaches[0]), scaled = unit !== null && unit > 1
  // 임대조건으로 확인하지 못한 줄의 1~5백만은 원 단위 보증금일 수도, 천원 표의 월세일 수도 있다.
  const unsure = scaled && rents.size === 0 && value < leastDeposit && sameLine.length > 0 && sameLine.every(isRent)
  // 쪽에 적힌 단위는 다른 표의 것일 수 있다. 원 단위 표라면 보증금이나 전환한 보증금이 같은 줄에 100만 이상으로 적혀 있다.
  const inWon = sameLine.length > 0 || unit === 1 && large(reaches[1]).length > 0
  const readAmount = () => {
    if (unsure) return null
    if (inWon) return value
    return !scaled || large(reaches[1]).length > 0 ? null : value * unit
  }
  const amount = readAmount()
  const leases = reads.flatMap(({ leases: read, unread, withoutDown }) => {
    // 소득 구간마다 다른 임대조건을 한 줄에 나란히 적은 표가 있어, 여럿이면 누른 보증금의 것을 고른다.
    const own = read.filter(lease => lease.rentalDeposit === amount)
    // 계약금으로 확인하지 못한 줄은 월세가 보증금과 같은 줄에 있을 때만 믿는다.
    const rentBeside = () => amounts.filter(beside(word, reaches[0])).some(item => numberIn(item.text) === own[0].monthlyRent)
    return own.length === 1 && !unread && (!withoutDown || rentBeside()) ? own : []
  })
  return { word, value, amount, inManwon: amount !== null && !inWon && unit === 10_000, decrease: isDecrease(all, word), lease: leases.find(lease => lease.convertedDeposit !== null) ?? leases[0] ?? null }
}
