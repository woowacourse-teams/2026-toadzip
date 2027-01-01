import { announcementCountdown, type AnnouncementCountdown } from '../../housing/announcementCountdown.ts'
import { clockLabel } from '../../housing/clockLabel.ts'
import { yearPrefix } from '../../housing/yearPrefix.ts'
import type { HousingAnnouncementDetailData } from './HousingAnnouncementDetailPanel.tsx'

interface Moment {
  readonly year: number
  readonly month: number
  readonly day: number
  /** 자정과 23시 59분 59초는 시각을 모르는 날짜로 본다. */
  readonly time: string | null
}

/** 날짜를 사람이 말하는 순서로 적는다. 예: '1월 5일 오전 10시', '4월 29일 오후 4시 10분' */
export function momentLabel(value: string | null): string | null {
  const moment = parseMoment(value)
  return moment && [`${moment.month}월 ${moment.day}일`, moment.time].filter(Boolean).join(' ')
}

/** 기간에서 앞과 같은 월·일은 되풀이하지 않는다. 예: '1월 5일 오전 10시 ~ 8일 오후 4시' */
export function periodLabel(startAt: string | null, endAt: string | null, now = new Date()): string | null {
  const start = parseMoment(startAt)
  const end = parseMoment(endAt)
  if (!start || !end || startAt === endAt) return momentLabel(startAt) ?? momentLabel(endAt)
  const sameMonth = start.year === end.year && start.month === end.month
  const sameDay = sameMonth && start.day === end.day
  if (sameDay && !end.time) return momentLabel(startAt)
  const endLabel = [sameMonth ? null : `${start.year === end.year ? '' : yearPrefix(endAt, now)}${end.month}월`, sameDay ? null : `${end.day}일`, end.time].filter(Boolean).join(' ')
  return `${momentLabel(startAt)} ~ ${endLabel}`
}

export const dateOnly = (value: string | null) => value?.slice(0, 10) ?? null

type Schedules = HousingAnnouncementDetailData['schedules']

/** 같은 단지에 순위별 접수가 따로 있으면 이름 없는 '접수'는 기관 목록이 모든 순위를 합쳐 적은 기간이다. */
export function mergesRanks(schedule: Schedules[number], schedules: Schedules) {
  return schedule.type === 'APPLICATION' && (schedule.name === null || schedule.name === '접수')
    && ranksOf(schedule, schedules).length > 0
}

/** 순위별 접수가 합친 기간의 시작일과 마감일을 모두 말해 준다. 서버도 이때만 합친 기간을 캘린더 파일에서 뺀다. */
export function ranksTellPeriod(merged: Schedules[number], schedules: Schedules) {
  const ranks = ranksOf(merged, schedules)
  return ranks.some(({ startAt }) => dateOnly(startAt) === dateOnly(merged.startAt))
    && ranks.some(({ endAt }) => dateOnly(endAt) === dateOnly(merged.endAt))
}

function ranksOf({ complexName }: Schedules[number], schedules: Schedules) {
  return schedules.filter((other) => other.type === 'APPLICATION' && other.name?.includes('순위')
    && (complexName === null || other.complexName === null || complexName === other.complexName))
}

/**
 * 기관이 목록에 올린 시각은 공고문과 몇 분에서 한 시간까지 다르다.
 * 공고문과 맞춰 보기 전이거나 모든 순위를 합친 기간이면 날짜만 남긴다.
 */
export function withCheckedTimes(detail: HousingAnnouncementDetailData): HousingAnnouncementDetailData {
  return {
    ...detail,
    schedules: detail.schedules.map((schedule) => detail.supplyConfirmed === false || mergesRanks(schedule, detail.schedules)
      ? { ...schedule, startAt: dateOnly(schedule.startAt), endAt: dateOnly(schedule.endAt) } : schedule),
  }
}

/** '내년 1월 5일 오전 10시'처럼 적은 접수 시작과 마감. 모르면 null */
export function applicationMoments(detail: HeadlineSource, now = new Date()) {
  const label = (at: string | null) => at && `${yearPrefix(at, now)}${momentLabel(at)}`
  return { start: label(withKnownTime(detail, 'start')), end: label(withKnownTime(detail, 'end')) }
}

export interface ApplicationHeadline {
  readonly title: string
  /** 'D-23' */
  readonly countdown: AnnouncementCountdown | null
}

type HeadlineSource = Pick<HousingAnnouncementDetailData,
  'applicationStatus' | 'applicationStartAt' | 'applicationEndAt' | 'dDay' | 'schedules' | 'applicationSchedules'>

/** 상세 맨 위에서 지금 신청할 수 있는지, 언제까지인지 한 줄로 말한다. */
export function applicationHeadline(detail: HeadlineSource, now = new Date()): ApplicationHeadline {
  const plain = (title: string): ApplicationHeadline => ({ title, countdown: null })
  const days = detail.dDay !== null && Number.isInteger(detail.dDay) && detail.dDay >= 0 ? detail.dDay : null
  const countdown = announcementCountdown(detail.applicationStatus, days)
  const near = days === 0 ? '오늘' : days === 1 ? '내일' : null
  const say = (at: string | null, verb: string) => {
    const moment = parseMoment(at)
    if (!moment) return null
    return [near ?? `${yearPrefix(at, now)}${moment.month}월 ${moment.day}일`, moment.time, verb].filter(Boolean).join(' ')
  }
  switch (detail.applicationStatus) {
    case 'APPLYING': {
      const title = say(withKnownTime(detail, 'end'), '접수 마감')
      return title
        ? { title, countdown }
        : plain('접수중')
    }
    case 'BEFORE_APPLICATION': {
      const title = say(withKnownTime(detail, 'start'), '접수 시작')
      return title
        ? { title, countdown }
        : plain('접수 예정')
    }
    case 'CLOSED': {
      // 마감 시각이 지나 오늘 끝난 공고는 언제 끝났는지 함께 말한다.
      const time = detail.applicationEndAt?.slice(0, 10) === seoulDate(now) ? parseMoment(withKnownTime(detail, 'end'))?.time : null
      return plain(time ? `오늘 ${time} 접수 마감` : '접수 마감')
    }
    case 'CANCELLED': return plain('공고취소')
    case 'CONDITIONAL': return plain('조건부 접수')
    default: return plain('접수 일정은 공고문에서 확인')
  }
}

export type SchedulePhase = 'past' | 'now' | 'upcoming' | 'unknown'

/** 일정이 지났는지, 지금 하고 있는지. 시각을 모르는 마지막 날은 그날이 끝날 때까지 하고 있는 것으로 본다. */
export function schedulePhase(startAt: string | null, endAt: string | null, now = new Date()): SchedulePhase {
  const start = seoulTime(startAt, '00:00:00')
  const end = seoulTime(endAt ?? startAt, '23:59:59')
  if (end !== null && now.getTime() > end) return 'past'
  if (start !== null) return now.getTime() < start ? 'upcoming' : 'now'
  return end === null ? 'unknown' : 'upcoming'
}

function seoulTime(value: string | null, dayEdge: string) {
  if (!parseMoment(value)) return null
  const time = parseMoment(value)?.time ? value!.slice(11, 19).padEnd(8, ':00') : dayEdge
  return Date.parse(`${value!.slice(0, 10)}T${time}+09:00`)
}

function seoulDate(now: Date) {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Seoul' }).format(now)
}

/** 공고의 접수 시작일·마감일에는 시각이 없어서, 날짜가 같은 접수 일정에서 시각을 찾는다. */
function withKnownTime(detail: HeadlineSource, edge: 'start' | 'end'): string | null {
  const date = edge === 'start' ? detail.applicationStartAt : detail.applicationEndAt
  if (!date) return null
  const day = date.slice(0, 10)
  const moments = [
    ...detail.schedules.filter((schedule) => schedule.type === 'APPLICATION')
      .map((schedule) => edge === 'start' ? schedule.startAt : schedule.endAt),
    ...(detail.applicationSchedules ?? []).map((schedule) => edge === 'start'
      ? schedule.startTime && `${schedule.startDate}T${schedule.startTime}`
      : schedule.endTime && `${schedule.endDate}T${schedule.endTime}`),
  ].filter((value): value is string => Boolean(value?.startsWith(day) && parseMoment(value)?.time)).sort()
  return (edge === 'start' ? moments[0] : moments.at(-1)) ?? date
}

/** 자정과 23시 59분 59초는 시각을 모르는 날짜로 본다. */
export function hasTime(value: string | null) {
  return Boolean(parseMoment(value)?.time)
}

/** 23시 59분 59초는 그날 끝이라고 채운 값이고, 23시 59분은 공고에 적힌 시각일 수 있다. */
function parseMoment(value: string | null): Moment | null {
  const match = /^(\d{4})-(\d{2})-(\d{2})(?:T(\d{2}):(\d{2})(?::(\d{2}))?)?/.exec(value ?? '')
  if (!match) return null
  const hour = match[4] === undefined ? 0 : Number(match[4])
  const minute = match[5] === undefined ? 0 : Number(match[5])
  return {
    year: Number(match[1]), month: Number(match[2]), day: Number(match[3]),
    time: (hour === 0 && minute === 0) || (hour === 23 && minute === 59 && match[6] === '59') ? null : clockLabel(`${hour}:${minute}`),
  }
}
