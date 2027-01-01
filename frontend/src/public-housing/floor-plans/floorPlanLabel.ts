import type { ComplexFloorPlan } from '../../housing/publicHousing.ts'

export interface FloorPlanLabel {
  /** 제목과 고르기에 앞세우는 이름. '26A-1형' */
  readonly name: string
  /** 기관이 이름 뒤 괄호에 덧붙인 말. '주거약자용' */
  readonly note: string | null
}

/** 기관이 적은 이름을 주택형과 덧붙인 말로 나눈다. 숫자뿐인 이름은 면적이나 층으로 읽히므로 무엇인지 밝힌다. */
export function floorPlanLabel({ typeName, exclusiveArea }: Pick<ComplexFloorPlan, 'typeName' | 'exclusiveArea'>): FloorPlanLabel {
  if (/^\d+$/.test(typeName)) return { name: `${typeName}형`, note: null }
  // 형 이름에 공급면적을 적은 공고가 있어, 전용면적과 다르면 집의 면적으로 읽히지 않게 한다.
  if (/^\d+\.\d+$/.test(typeName)) return { name: `${typeName}${exclusiveArea === null || Math.abs(Number(typeName) - exclusiveArea) < 0.01 ? '㎡' : '형'}`, note: null }
  const [, name, note] = /^([^([]*[^([\s])\s*[([](.+)[)\]]$/.exec(typeName) ?? []
  // '26A(청년) (주거약자용)'처럼 괄호가 이어지면 가운데에서 잘리므로 그대로 둔다.
  return name && note && closesInOrder(note) ? { name, note } : { name: typeName, note: null }
}

function closesInOrder(text: string) {
  let open = 0
  for (const letter of text) {
    if ('(['.includes(letter)) open += 1
    if (')]'.includes(letter)) open -= 1
    if (open < 0) return false
  }
  return open === 0
}

/** 한 주택형에 평면도가 여럿이면 몇 장인지 밝힌다. 기관이 면적만 같은 집을 나누지 않은 것이다. */
export function floorPlanCountLabel(count: number) {
  return count > 1 ? `평면도 ${count}장` : '평면도'
}
