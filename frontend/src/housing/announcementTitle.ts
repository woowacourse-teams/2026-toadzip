/**
 * 기관이 공고 이름 앞뒤에 붙인 표기를 떼고 읽을 이름만 남긴다.
 * 앞: [정정공고]·(정정)·20261207_·('26.10.21. 정정)·2026.10.15.
 * 뒤: (2026.12.03.공고)·[2026.11.16]·(입주자모집공고일 : 2026.11.30.)
 * 이름 가운데의 날짜와 '(무순위)' 같은 모집 조건은 그대로 둔다.
 */
const DATE = String.raw`['‘’\`]?(?:20)?\d{2}\.\s?\d{1,2}\.\s?\d{1,2}\.?`
const LEADING = new RegExp(String.raw`^\s*(?:\[정정공고\]|\(정정\)|\d{8}_|[([]${DATE}\s*(?:정정)?[)\]]|20\d{2}\.\d{1,2}\.\d{1,2}\.)\s*`)
const TRAILING = new RegExp(String.raw`\s*[([]\s*(?:(?:입주자\s?)?(?:모집)?공고일)?\s*:?\s*${DATE}\s*(?:공고일?)?\s*[)\]]\s*$`)

export function readableAnnouncementTitle(title: string) {
  let name = title.trim()
  while (LEADING.test(name)) name = name.replace(LEADING, '')
  name = name.replace(TRAILING, '').trim()
  // 떼고 나니 남는 것이 없으면 원래 이름을 보인다.
  return name || title.trim()
}

/** 정정공고인지. 기관이 유형 없이 이름에만 [정정공고]를 붙인 공고도 있다. */
export function isCorrectedAnnouncement({ publicationType, title }: {
  readonly publicationType?: string | null
  readonly title: string | null
}) {
  return publicationType === 'CORRECTION' || (title?.trim().startsWith('[정정공고]') ?? false)
}
