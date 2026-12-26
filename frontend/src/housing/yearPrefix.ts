/** 올해가 아닌 날짜 앞에 붙이는 말 */
export function yearPrefix(value: string | null, now = new Date()) {
  const year = /^(\d{4})-\d{2}-\d{2}/.exec(value ?? '')?.[1]
  if (year === undefined) return ''
  const difference = Number(year) - now.getFullYear()
  return difference === 0 ? '' : difference === 1 ? '내년 ' : difference === -1 ? '작년 ' : `${year}년 `
}
