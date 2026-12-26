/** '서울역 센트럴자이(만리2구역)'처럼 이름 끝 괄호로 붙은 다른 이름을 따로 떼어 보인다. */
export function splitComplexName(value: string): { readonly name: string, readonly alias: string | null } {
  const match = /^(.*\S)\s*\(([^()]+)\)$/.exec(value.trim())
  return match ? { name: match[1], alias: match[2] } : { name: value, alias: null }
}
