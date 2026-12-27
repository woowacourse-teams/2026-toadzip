import { supplyConfirmed, type ManagementSummary } from './managementContract'

const publication: Record<string, string> = { ORIGINAL: '원공고', CORRECTION: '정정공고', CANCELLATION: '취소공고' }

/** 공고 구분. 다른 칸처럼 글자로만 적고, 값이 없는 이전 응답은 아무것도 표시하지 않는다. */
export function PublicationType({ summary }: { summary: ManagementSummary }) {
  const type = summary.announcement?.publicationType
  if (!type || !publication[type]) return null
  return <span>{publication[type]}</span>
}

const origins: Record<string, string> = { LH_SOURCE: '출처: LH 원천', ADMIN_ENTRY: '출처: 직접 등록', GH_SOURCE: '출처: GH 원천', SH_SOURCE: '출처: SH 원천' }
const supplyStates = {
  unconfirmed: { label: '공급정보: 공고문 확인 전', title: '공고문으로 확인한 공급표가 아직 없어 사용자 화면에 공급정보가 보이지 않습니다. PDF 보정을 적용하거나 공급정보를 직접 추가해 저장하면 확정됩니다.' },
  confirmed: { label: '공급정보: 공고문 확정', title: '공고 공급표가 있습니다. 기관 공고 정제는 이 공급표를 바꾸지 않습니다.' },
}
/** 매입임대는 공고문이 아니라 주택목록 엑셀로 공급표를 만든다. */
const homeListStates = {
  unconfirmed: { label: '공급정보: 확인 전', title: '아직 공급표가 없어 사용자 화면에 공급정보가 보이지 않습니다. 주택목록 탭에서 엑셀을 확인해 저장하면 확정됩니다.' },
  confirmed: { label: '공급정보: 확정', title: supplyStates.confirmed.title },
}
const usesHomeList = (summary: ManagementSummary) => summary.rental === 'PURCHASED_RENTAL'
/** 기관 원천으로 만든 공고(LH·GH)만 공급정보 확정 여부를 표시한다. */
const agencyOrigins = ['LH_SOURCE', 'GH_SOURCE']

/**
 * 공고 출처와 공급정보 확정 여부. 사용자 화면에 공급정보가 아직 보이지 않는 공고인지 구분하게 하고, 값이 없는 이전 응답은 표시하지 않는다.
 */
export function AnnouncementOwnership({ summary }: { summary: ManagementSummary }) {
  const announcement = summary.announcement
  const origin = origins[announcement?.origin ?? '']
  const confirmed = supplyConfirmed(announcement)
  const state = announcement && agencyOrigins.includes(announcement.origin ?? '') && confirmed !== undefined ? (usesHomeList(summary) ? homeListStates : supplyStates)[confirmed ? 'confirmed' : 'unconfirmed'] : undefined
  return <>{origin ? <span>{origin}</span> : null}{state ? <span title={state.title}>{state.label}</span> : null}</>
}

/** 관리자가 확인해야 할 상태만 보여 준다. 평소 상태(등록됨)는 표시하지 않는다. */
export function ManagementStatus({ summary, placeholder }: { summary: ManagementSummary; placeholder?: string }) {
  const badges: { label: string; tone: string; title: string }[] = []
  if (summary.announcement?.releaseStatus === 'UNCONFIRMED') badges.push({ label: '미확정', tone: 'review', title: usesHomeList(summary) ? '아직 공개하지 않아 사용자에게 보이지 않습니다. 주택목록 탭에서 저장하고 공개하면 곧바로 보입니다.'
    : '일정·유형을 아직 확정하지 않아 사용자에게 보이지 않습니다. PDF 보정에서 공급행을 단지에 연결하고 필수값을 채운 뒤 보정을 적용하면 곧바로 공개됩니다.' })
  if (summary.deleted) badges.push({ label: '휴지통', tone: 'deleted', title: '휴지통에 있는 데이터입니다. 서비스에 보이지 않습니다.' })
  else if (summary.reviewRequired) badges.push({ label: '원천 변경 확인', tone: 'review', title: '수집 원천이 바뀌어 등록값과 다시 대조해야 합니다.' })
  else if (summary.modified) badges.push({ label: '관리자 수정', tone: 'modified', title: '관리자가 고친 값이 있어 다음 수집이 덮어쓰지 않습니다.' })
  if (!badges.length) return placeholder ? <span className="admin-status-empty" aria-label="특이 상태 없음">{placeholder}</span> : null
  return <span className="admin-status-list">{badges.map(badge => <span key={badge.label} className="admin-status" data-tone={badge.tone} title={badge.title}>{badge.label}</span>)}</span>
}
