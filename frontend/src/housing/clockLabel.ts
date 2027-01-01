/** '16:10:00'을 '오후 4시 10분'으로 적는다. */
export function clockLabel(time: string) {
  const [hour, minute] = time.split(':').map(Number)
  return `${hour < 12 ? '오전' : '오후'} ${hour % 12 === 0 ? 12 : hour % 12}시${minute > 0 ? ` ${minute}분` : ''}`
}
