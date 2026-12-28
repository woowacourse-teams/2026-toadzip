/**
 * 이번 공고의 모집수 문구. 모집수는 입주자(당첨자) 수라 '공급 N세대'로, 예비입주자는 '예비입주자 N명'으로 따로 보인다.
 * 예비입주자만 모집하는 공고는 모집수가 곧 예비입주자 수라 '예비입주자 N명'만 보인다(같은 수를 두 번 보이지 않는다).
 */
export function isWaitlistOnly(recruitmentType: string | null | undefined) {
  return recruitmentType === 'WAITLIST'
}

export function supplyCountLabel(count: number, waitlistOnly: boolean) {
  return waitlistOnly ? `예비입주자 ${count.toLocaleString('ko-KR')}명` : `공급 ${count.toLocaleString('ko-KR')}세대`
}
