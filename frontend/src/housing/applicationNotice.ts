import { announcementCountdown, type AnnouncementCountdown } from './announcementCountdown.ts'
import { yearPrefix } from './yearPrefix.ts'

export interface ApplicationNotice {
  readonly label: '접수중' | '공고중'
  readonly tone: 'applying' | 'upcoming'
  /** 오늘이나 내일 접수가 끝나는지 */
  readonly urgent: boolean
  /** '오늘 접수 마감', '1월 5일 접수 시작'. 날짜를 모르면 null */
  readonly schedule: string | null
  /** 배지 바로 옆에 적는 날짜. 배지에 이미 '접수 시작'이 있으면 날짜만 적는다. */
  readonly besideBadge: string | null
  /** 상태 옆에 보이는 'D-23' */
  readonly countdown: AnnouncementCountdown | null
}

/** 모집 중인 공고의 상태와 다음 날짜. days는 오늘부터 남은 날수다. */
export function applicationNotice(status: 'APPLYING' | 'BEFORE_APPLICATION', date: string | null, days = date === null ? null : daysUntil(date)): ApplicationNotice {
  const countdown = announcementCountdown(status, days)
  const day = dayLabel(date, days)
  const schedule = day && `${day} ${status === 'APPLYING' ? '접수 마감' : '접수 시작'}`
  return status === 'APPLYING'
    ? { countdown, label: '접수중', tone: 'applying', urgent: days === 0 || days === 1, schedule, besideBadge: schedule }
    : { countdown, label: '공고중', tone: 'upcoming', urgent: false, schedule, besideBadge: countdown ? day : schedule }
}

function dayLabel(date: string | null, days: number | null) {
  if (days === 0) return '오늘'
  if (days === 1) return '내일'
  const match = /^\d{4}-(\d{2})-(\d{2})/.exec(date ?? '')
  return match && `${yearPrefix(date)}${Number(match[1])}월 ${Number(match[2])}일`
}

export function isoDate(date: Date) {
  return [date.getFullYear(), date.getMonth() + 1, date.getDate()].map((part) => String(part).padStart(2, '0')).join('-')
}

export function daysUntil(date: string, today = isoDate(new Date())) {
  return Math.round((Date.parse(date.slice(0, 10)) - Date.parse(today)) / 86_400_000)
}
