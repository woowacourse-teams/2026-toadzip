export interface AnnouncementCountdown {
  readonly visible: string
  /** 화면을 읽어 주는 도구에는 'D-23' 대신 무엇까지 며칠인지 알린다. */
  readonly accessible: string
}

/** 접수중이면 마감까지, 접수 전이면 시작까지 남은 날. 날짜를 모르거나 지난 공고는 null */
export function announcementCountdown(status: string | null, dDay: number | null): AnnouncementCountdown | null {
  if (dDay === null || !Number.isInteger(dDay) || dDay < 0) return null
  const event = status === 'APPLYING' ? '접수 마감' : status === 'BEFORE_APPLICATION' ? '접수 시작' : null
  if (event === null) return null
  return dDay === 0
    ? { visible: 'D-DAY', accessible: `오늘 ${event}` }
    : { visible: `D-${dDay}`, accessible: `${event}까지 ${dDay}일` }
}
