import { isWaitlistOnly, supplyCountLabel } from './supplyCountLabel'
import { momentLabel, periodLabel } from './schedulePhrases'
import { yearPrefix } from '../../housing/yearPrefix'
import { announcementCountdown } from '../../housing/announcementCountdown.ts'
import { isCorrectedAnnouncement, readableAnnouncementTitle } from '../../housing/announcementTitle.ts'
import { MISSING_DATA_LABEL } from '../../housing/missingData.ts'
import { regionSummary } from '../../housing/regionLabel.ts'
import { rentalTypeLabel } from '../../housing/rentalTypeLabel.ts'
import type { HousingAnnouncementCardData } from './HousingAnnouncementCard.tsx'
import type { AnnouncementCalendarEvent, AnnouncementListItem } from '../../housing/publicHousing.ts'

/** events는 달력에서 고른 날짜에 놓인 일정이다. */
export function toHousingAnnouncementCardData(announcement: AnnouncementListItem, events?: readonly AnnouncementCalendarEvent[]): HousingAnnouncementCardData {
  return {
    schedules: events?.map(({ kind, name, startAt, endAt }) => {
      const period = `${yearPrefix(startAt)}${periodLabel(startAt, endAt)}`
      return { name: name === '접수' ? '접수 기간' : name, period: kind === 'APPLICATION' && isSameDay(startAt, endAt) ? onlyThatDay(period) : period }
    }),
    announcementId: announcement.announcementId,
    title: announcement.title?.trim() ? readableAnnouncementTitle(announcement.title) : MISSING_DATA_LABEL,
    corrected: isCorrectedAnnouncement(announcement),
    agencyCode: announcement.agency?.code ?? null,
    status: cardStatus(announcement),
    rentalTypeLabel: rentalTypeLabel(announcement.rentalType),
    recruitmentLabel: recruitmentLabel(announcement),
    regionLabel: regionSummary(announcement.regionNames),
    applicationPeriod: applicationPeriod(announcement),
    winnerAnnouncement: announcement.applicationStatus === 'CLOSED' && announcement.winnerAnnouncementAt
      ? `${yearPrefix(announcement.winnerAnnouncementAt)}${momentLabel(announcement.winnerAnnouncementAt)}` : null,
    publishedAt: announcement.publishedAt,
    viewCount: announcement.viewCount,
  }
}

function cardStatus({ applicationStatus: status, dDay }: AnnouncementListItem): HousingAnnouncementCardData['status'] {
  if (status === 'APPLYING') return { label: '접수중', tone: 'applying', countdown: announcementCountdown(status, dDay) }
  if (status === 'BEFORE_APPLICATION') return { label: '공고중', tone: 'upcoming', countdown: announcementCountdown(status, dDay) }
  return status === 'CLOSED' ? { label: '접수 마감', tone: 'closed', countdown: null } : null
}

/** '12월 28일 ~ 30일'. 하루만 받으면 '12월 29일 하루', 한쪽만 알면 '1월 15일까지', 모르면 null */
function applicationPeriod({ applicationStartAt: start, applicationEndAt: end }: AnnouncementListItem) {
  const dates = periodLabel(start, end)
  if (dates === null) return null
  const period = `${yearPrefix(start ?? end)}${dates}`
  if (start === null) return `${period}까지`
  if (end === null) return `${period}부터`
  return isSameDay(start, end) ? onlyThatDay(period) : period
}

const isSameDay = (start: string, end: string) => start.slice(0, 10) === end.slice(0, 10)

/** 하루만 받는 접수는 마감일로 읽히지 않게 날짜 뒤에 밝힌다. '1월 5일 하루 · 오전 10시 ~ 오후 4시' */
const onlyThatDay = (period: string) => period.replace(/일( |$)/, (_, time) => time ? '일 하루 · ' : '일 하루')

/** 모집 수가 있으면 수로, 없으면 모집 종류로 보인다. 둘 다 모르면 null. */
function recruitmentLabel({ supplyHouseholdCount: count, waitlistCount, recruitmentType, rentalType, title }: AnnouncementListItem) {
  // 공급표로 확인한 예비입주자 수가 있으면 바로 입주할 집과 나눠 적고, 확인하기 전에만 원천의 분류를 쓴다.
  if (count !== null && waitlistCount != null) {
    if (waitlistCount === 0) return supplyCountLabel(count, false)
    if (waitlistCount >= count) return supplyCountLabel(count, true)
    return `${supplyCountLabel(count - waitlistCount, false)} · ${supplyCountLabel(waitlistCount, true)}`
  }
  const waitlistOnly = isWaitlistOnly(recruitmentType)
  // 원천은 바로 계약하는 집을 함께 모집해도 예비입주자 모집으로 분류한다. 공고 이름이 예비라고 하지 않으면 단정하지 않는다.
  if (waitlistOnly && !title?.includes('예비')) return count === null ? null : `모집 ${count.toLocaleString('ko-KR')}명`
  if (count !== null && Number.isInteger(count) && count >= 0) return supplyCountLabel(count, waitlistOnly)
  if (waitlistOnly) return '예비입주자'
  // 매입임대는 신규 모집으로 분류돼도 예비입주자만 뽑기도 해서 수를 모르면 단정하지 않는다.
  return recruitmentType === 'NEW' && rentalType !== 'PURCHASED_RENTAL' ? '신규 모집' : null
}
