const LETTERS = '([a-z]{0,3}(?:\\d{1,2}[a-z]{0,2})?(?:-\\d{1,2})?)'
const FIRST = new RegExp(`^0*\\d{2,3}(?:\\.\\d+)?(?:m2)?${LETTERS}(?!\\d|평)`)
/** 가운뎃점은 원천마다 문자가 다르다(·, ・, ㆍ). ㆍ는 NFKC를 거치면 U+119E가 된다. */
const NEXT = new RegExp(`^\\s*[,/\\u00B7\\u30FB\\u119E]\\s*(?:0*\\d{2,3})?(?=[a-z])${LETTERS}`)

/** 두 이름의 형 글자가 서로 다른지('26A'와 '26B'). 한쪽에 글자가 없으면('26', '청년') 다르다고 보지 않는다. */
export function hasOtherLetters(left: string, right: string) {
  const [mine, theirs] = [unitLetters(left), unitLetters(right)]
  return mine.length > 0 && theirs.length > 0 && !mine.some((letter) => letter === '' || theirs.includes('') || theirs.includes(letter))
}

/** 면적 숫자 뒤의 형 글자. '46A,B형'은 a와 b다. 서버가 평면도를 주택형에 이을 때 읽는 방법(UnitCode)을 따르되, 공고가 띄어 적은 '55A1 · 55C'도 읽고 '22A-1'과 '22A1'은 같은 형으로 본다. */
function unitLetters(name: string) {
  let rest = name.normalize('NFKC').trim().toLowerCase()
  const letters: string[] = []
  for (let match = FIRST.exec(rest); match; match = NEXT.exec(rest)) {
    letters.push(match[1]!.replace('-', ''))
    rest = rest.slice(match[0].length)
  }
  return letters
}
