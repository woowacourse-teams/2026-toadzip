/** 공고 제목에 적힌 이름만으로 공급유형이 정해지는 표기. '공공임대'·'매입임대'처럼 여러 유형에 쓰는 말은 넣지 않는다. */
const titleNames: [type: string, name: RegExp][] = [
  ['LONG_TERM_JEONSE', /장기전세/], ['HAPPY_HOUSING', /행복주택/], ['NATIONAL_RENTAL', /국민임대/], ['PERMANENT_RENTAL', /영구임대/],
  ['INTEGRATED_PUBLIC_RENTAL', /통합공공임대/], ['REDEVELOPMENT_RENTAL', /재개발임대/], ['PUBLIC_RENTAL_50Y', /50년(?:공공)?임대/],
]
/** 공고 제목이 말하는 공급유형. 유형 이름이 없거나 둘 이상이면 정하지 않는다('영구임대·국민임대 통합 모집'). */
export function rentalTypeOfTitle(title: unknown): string {
  if (typeof title !== 'string') return ''
  const compact = title.replace(/\s/g, ''), found = titleNames.filter(([, name]) => name.test(compact))
  return found.length === 1 ? found[0][0] : ''
}
/**
 * 공고 제목이 말하는 모집 유형. '예비입주자'만 모집하면 예비, 입주자를 함께 모집하거나 잔여세대·추가 모집이면 신규다. '입주자 모집'처럼
 * 어느 쪽에도 쓰는 말이거나 '입주자(예비입주자 포함)'처럼 둘을 다르게 엮었으면 정하지 않는다.
 */
export function recruitmentTypeOfTitle(title: unknown): string {
  if (typeof title !== 'string') return ''
  const compact = title.replace(/\s/g, '')
  if (/예비입주자/.test(compact)) {
    if (/입주자(?:및|[·,/])예비|예비입주자(?:및|[·,/])(?:신규)?입주자(?!격)/.test(compact)) return 'NEW'
    return /입주자(?!격|모집공고일)/.test(compact.replaceAll('예비입주자', '')) ? '' : 'WAITLIST'
  }
  return /잔여세대.*입주자모집|추가모집/.test(compact) ? 'NEW' : ''
}
