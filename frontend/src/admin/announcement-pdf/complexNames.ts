import type { Evidence, ExtractedComplex, ExtractedSheet } from './extraction'

const squeezed = (value: string) => value.replace(/\s+/g, ' ').trim()

/** 단지명과 주소가 함께 적힌 표 줄의 단지('강남\t대치1\t1,623\t25\t…\t서울시 강남구 개포로 109길5(개포동12) (☎ …)'). 첫 숫자 칸 바로 앞이 단지명이고, 그 칸이 숫자로 시작하면('39A') 주택형이라 읽지 않는다. */
function complexInLine(quote: string): ExtractedComplex | null {
  const cells = quote.split('\t').map(squeezed), first = cells.findIndex(cell => /^[\d,.]+$/.test(cell)), name = cells[first - 1]
  const address = cells.at(-1)!.replace(/\s*\(☎.*$/, '')
  return name && !/^\d/.test(name) && first <= 2 && /^[가-힣]+[시도] [가-힣]+[시군구] .*\d/.test(address) ? { name, address, totalHouseholdCount: null, parkingCount: null } : null
}
/** 추출이 단지 개요를 하나도 내지 못한 공고의 단지들. 단지명이 빈 주택형의 표 줄에 단지명과 주소가 함께 적혀 있을 때만 읽는다. 같은 이름에 주소가 둘이면 서로 다른 단지라 어느 쪽으로도 정하지 않는다. */
export function complexesInLines(housingTypes: ExtractedSheet['housingTypes'], evidence: Evidence[]): ExtractedComplex[] {
  const found = housingTypes.flatMap((type, index) => type.complexName ? [] : evidence.filter(item => item.path === `housingTypes[${index}]`).flatMap(item => complexInLine(item.quote) ?? []))
  return found.filter((complex, at) => found.findIndex(other => other.name === complex.name) === at && found.every(other => other.name !== complex.name || other.address === complex.address))
}
/**
 * 추출이 비워 둔 주택형의 단지명을 근거로 남은 공고문 표 줄에서 되살린다. 줄 첫 칸이나 그다음 칸(첫 칸이 지역인 표)이 단지 개요의 이름과 같을 때만 그 이름으로 본다. 단지명
 * 칸이 아래로 병합된 표라 첫 칸이 주택형 숫자인 다음 줄은, 바로 앞 주택형의 이름을 같은 쪽에서 되살렸을 때만 그 이름을 잇는다.
 * 되살리지 않으면 서로 다른 단지의 주택형이 이름 없는 단지 하나로 묶여 따로 연결할 수 없다.
 */
export function withComplexNames(housingTypes: ExtractedSheet['housingTypes'], complexes: ExtractedComplex[], evidence: Evidence[]): { housingTypes: ExtractedSheet['housingTypes']; named: number[] } {
  const known = new Map(complexes.map(complex => [squeezed(complex.name), complex.name])), named: number[] = []
  let above: { name: string; page: number } | null = null
  const filled = housingTypes.map((type, index) => {
    const line = type.complexName ? undefined : evidence.find(item => item.path === `housingTypes[${index}]`)
    if (!line) { above = null; return type }
    const first = squeezed(line.quote.split('\t')[0]), own = known.get(first) ?? known.get(squeezed(line.quote.split('\t')[1] ?? ''))
    const name: string | null = own ?? (/^\d{2,3}[A-Z]?$/.test(first) && above?.page === line.page ? above.name : null)
    above = name === null ? null : { name, page: line.page }
    if (name === null) return type
    named.push(index)
    return { ...type, complexName: name, ...own ? {} : { complexNameAbove: true } }
  })
  return { housingTypes: filled, named }
}

/** 새 단지로 등록할 이름. 공고문이 이름 뒤에 덧붙인 위치('오티에르 포레 (성동구 성수동)')는 단지 이름이 아니므로 뺀다. */
export function registrationName(announced: string): string {
  return announced.replace(/\s*\([가-힣]+[시군구]\s+[가-힣0-9]+[읍면동가리]\)$/, '').trim()
}

const areaSeparator = /\s+(?:-\s+|[·ㆍ]\s*)(?![\s\d])/
/** 지구 이름을 뗀 단지 이름들('마곡지구 9단지 - 마곡엠밸리 9단지' → '마곡엠밸리 9단지', '신내3지구 ·신내우디안1단지 ·신내데시앙포레' → 둘). */
function ownNames(announced: string): string[] {
  const [first, ...rest] = registrationName(announced).split(areaSeparator)
  return rest.length ? rest : [first]
}
/** 한 이름에 단지 여러 곳을 묶어 적었는지('강일리버파크 2,3,4단지', '이펜하우스 3~6단지', '천왕연지타운1·2단지'). 이런 이름으로는 단지를 등록할 수 없다. */
export function namesSeveralComplexes(announced: string): boolean {
  const names = ownNames(announced)
  return names.length > 1 || /[,~]|\d\s*[·ㆍ/]\s*\d/.test(announced.replace(/\([^)]*\)/g, ''))
}
/** 등록된 단지를 찾을 검색어. 여러 단지를 묶은 이름이면 번호를 뗀 첫 이름으로 찾아 묶인 단지들이 함께 나오게 한다. */
export function complexSearchName(announced: string): string {
  const [name] = ownNames(announced)
  return namesSeveralComplexes(announced) ? name.split(/[,~(·ㆍ/]/)[0].replace(/\s*[\d-]+\s*(?:단지)?\s*$/, '').trim() || name : name
}
/** 지구 이름을 뗀 이름으로 찾지 못했을 때 쓸 앞쪽 이름('세곡2지구3단지 ·레미안포레' → '세곡2지구3단지'). 등록된 단지는 지구 이름으로 적혀 있기도 하다. */
export function complexAreaName(announced: string): string {
  const name = registrationName(announced), own = ownNames(announced)[0]
  return own === name ? '' : name.split(areaSeparator)[0].trim()
}
