export type PastedLease = { rentalDeposit: number; monthlyRent: number; /** 증액 한도. 적혀 있지 않거나 식으로 확인하지 못했으면 null */ convertedDeposit: number | null }
/** 이보다 적은 월세는 없다. 만원 단위 표의 금액을 천원 단위로 잘못 읽은 것이다. */
const leastRent = 10_000
/** 이보다 많은 월세는 없다. 월세가 없는 전세형 줄의 잔금이나 전환한 보증금을 읽은 것이다. */
const mostRent = 5_000_000
export const isRent = (won: number) => won >= leastRent && won <= mostRent
/** 보증금이 이보다 적은 임대주택은 없다. 더 작게 적은 보증금은 천원이나 만원 단위다. */
export const leastDeposit = 1_000_000
/** 감액 금액 앞에 붙는 표시. 정규식 문자 모음 안에 넣어 쓴다. */
export const decreaseMarks = '\\-–−－△▲▽▼'
type Amount = { value: number; sign: '+' | '-' | null; commas: boolean }

const amountPattern = new RegExp(`([+${decreaseMarks}])\\s*\\)?\\s*(?=\\d)|(\\d{1,3}(?:,\\d{3})+|\\d+(?:\\.\\d+)?)`, 'g')

function amounts(text: string): Amount[] {
  const found: Amount[] = []
  let sign: Amount['sign'] = null
  for (const [, mark, number] of text.matchAll(amountPattern)) {
    if (mark) { sign = mark === '+' ? '+' : '-'; continue }
    found.push({ value: Number(number.replaceAll(',', '')), sign, commas: number.includes(',') })
    sign = null
  }
  return found
}

/** 수가 둘 넘게 든 글. 금액 한 칸이 아니라 표에서 복사한 글이다. */
export const holdsSeveralNumbers = (text: string) => amounts(text).length > 1
/** 글에 적힌 첫 금액 */
export const firstAmount = (text: string): Amount | undefined => amounts(text)[0]

/**
 * 공고문 임대조건표에서 복사한 글의 임대조건. PDF에서 한 줄을 복사하면 계약금·잔금·최대전환 금액이 섞여 나오므로 칸의 순서가 아니라 식으로 읽는다.
 * `보증금 = 계약금 + 잔금`이면 그다음 수가 월세이고, `보증금 + 증액 한도 = 최대전환 보증금`이면 한도 바로 앞의 수가 월세다. 식이 맞지 않는 금액은 돌려주지 않는다.
 * 읽은 임대조건의 금액이 아닌 금액이 남으면 unread다. 식이 어긋난 다른 줄이 함께 복사된 것이라, 읽은 임대조건이 하나여도 어느 줄의 것인지 모른다.
 * unit은 100만보다 작게 적은 보증금의 단위다. 모르면(null) 천원으로 읽고 guessedUnit으로 알린다. 만원 표도 식이 맞아 글만으로는 구별되지 않는다.
 * 만원으로 읽은 보증금이 있으면 inManwon이다. 쪽에 적힌 만원은 자산 기준 같은 다른 표의 단위일 수 있어 10배로 읽었을 수 있다.
 * 월세는 식으로 확인하지 못하므로, 월세일 수 없는 금액이거나 보증금 바로 뒤에서 잔금으로도 보이는 금액이면 그 줄을 읽지 않는다.
 * 계약금 없이 읽은 줄이 있으면 withoutDown이다. 앞줄의 보증금만 고르고 뒷줄과 함께 복사한 글과 구별되지 않아 월세가 다른 줄의 것일 수 있다.
 */
export function pastedLeases(text: string, unit: number | null = null): { leases: PastedLease[]; unread: boolean; withoutDown: boolean; guessedUnit: boolean; inManwon: boolean } {
  if (unit === null && /만\s*원/.test(text)) return { leases: [], unread: true, withoutDown: false, guessedUnit: false, inManwon: false }
  const all = amounts(text), leases: PastedLease[] = []
  const plain = (at: number) => all[at] && all[at].sign === null && all[at].commas ? all[at].value : null
  // '원'은 다른 표의 단위일 수 있다. 원 단위 표라면 함께 복사한 글에 100만 이상인 금액이 있다.
  const smallUnit = unit === 1 && !all.some(item => item.value >= leastDeposit) ? null : unit
  let from = 0, unread = false, withoutDown = false, guessedUnit = false, inManwon = false
  /** 계약금을 뺀 잔금으로 볼 수 있는 금액인지. 잔금은 보증금의 70% 이상이다. */
  const isBalance = (deposit: number, value: number) => value < deposit && value >= deposit * 0.7
  /** 보증금과 월세 사이의 금액이 그 보증금의 계약금과 잔금인지. 병합된 계약금이 빠졌으면 잔금만 있다. 아니면 다른 줄의 금액이다. */
  const isPaid = (deposit: number, between: Amount[]) => {
    const [first, second] = between.map(item => item.value)
    if (between.length === 2) return Math.abs(first + second - deposit) <= 1
    return first === undefined || isBalance(deposit, first)
  }
  /** 임대조건 뒤에 이어지는 같은 줄의 금액(증액한 월세, 감액 한도와 감액한 금액, 전환하지 못해 다시 적은 금액)을 지난 자리 */
  const afterLine = (start: number, deposit: number, rent: number, increased: boolean) => {
    let at = increased && plain(start) !== null ? start + 1 : start
    for (; all[at]; at++) {
      const amount = all[at], next = all[at + 1]?.value
      if (!amount.commas) continue
      if (!increased && amount.value === deposit && next === rent) at += 1
      else if (amount.sign === '-' && deposit - amount.value === next) at += plain(at + 2) === null ? 1 : 2
      else break
    }
    return at
  }
  const read = (start: number, deposit: number, rent: number, limit: number | null, next: number) => {
    // 월세는 어느 표나 원 단위다.
    const scale = deposit >= leastDeposit ? 1 : smallUnit ?? 1000
    guessedUnit ||= deposit < leastDeposit && smallUnit === null
    inManwon ||= scale === 10_000
    leases.push({ rentalDeposit: deposit * scale, monthlyRent: rent, convertedDeposit: limit === null ? null : limit * scale })
    unread ||= all.slice(from, start).some(item => item.commas)
    from = afterLine(next, deposit, rent, limit !== null)
  }
  all.forEach((amount, at) => {
    if (at < from) return
    const deposit = plain(at), down = all[at + 1], balance = all[at + 2], rent = plain(at + 3), limit = all[at + 4]
    if (deposit !== null && rent !== null && isRent(rent) && down.sign === null && balance.sign === null && down.value >= 100 && down.value + balance.value === deposit) {
      const increased = limit !== undefined && limit.sign !== '-' && limit.value >= 1000 && deposit + limit.value === all[at + 5]?.value
      return read(at, deposit, rent, increased ? limit.value : null, at + (increased ? 6 : 4))
    }
    // 계약금이 여러 줄에 병합된 표는 한 줄만 복사하면 계약금이 없다. 최대전환 보증금으로 거꾸로 확인한다.
    const before = plain(at - 1), total = all[at + 1]
    if (amount.sign !== '+' || before === null || !isRent(before) || !total) return
    const known = total.value - amount.value
    const start = [at - 2, at - 3, at - 4].find(index => index >= from && all[index].sign === null && all[index].value === known)
    if (known >= 1000 && start !== undefined && isPaid(known, all.slice(start + 1, at - 1)) && !(start === at - 2 && isBalance(known, before))) {
      withoutDown ||= at - 1 - start === 2
      read(start, known, before, amount.value, at + 2)
    }
  })
  return { leases, withoutDown, guessedUnit, inManwon, unread: unread || all.slice(from).some(item => item.commas) }
}
