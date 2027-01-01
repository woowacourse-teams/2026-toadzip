import { getApiBaseUrl } from '../../api/apiBaseUrl.ts'
import { Icon } from '../../design-system/components/Icon'
import { toHttpUrl } from '../../housing/httpUrl.ts'
import type { AnnouncementApplicationSchedule } from '../../housing/publicHousing'
import type { HousingAnnouncementSupplyComplexGroup } from './announcementDetailPresentation'
import { groupAnnouncementSchedules, groupApplicationSchedules, type ScheduleTarget } from './announcementSchedulePresentation'
import type { HousingAnnouncementDetailData, HousingAnnouncementDetailSchedule } from './HousingAnnouncementDetailPanel'
import { hasTime, mergesRanks, periodLabel, ranksTellPeriod, schedulePhase, withCheckedTimes } from './schedulePhrases'
import { yearPrefix } from '../../housing/yearPrefix'
import styles from './AnnouncementScheduleSection.module.css'

interface ScheduleRow {
  readonly key: string
  readonly term: string
  readonly startAt: string | null
  readonly endAt: string | null
  /** 접수 조건 */
  readonly note?: string | null
  readonly sourceUrl?: string | null
  readonly sourcePage?: number | null
  readonly application?: boolean
  /** 캘린더에 넣지 않는 줄. 이미 지난 게시일과, 순위별 접수가 모두 말해 주는 합친 기간이다. */
  readonly reference?: boolean
}

interface RowGroup {
  readonly key: string
  /** 공고 전체에 해당하면 null */
  readonly title: string | null
  readonly rows: readonly ScheduleRow[]
}

/** 접수와 그 뒤 일정 */
export function AnnouncementScheduleSection({ detail: source, complexes }: {
  readonly detail: HousingAnnouncementDetailData
  readonly complexes: readonly HousingAnnouncementSupplyComplexGroup[]
}) {
  const open = source.applicationStatus === 'APPLYING' || source.applicationStatus === 'BEFORE_APPLICATION'
  const detail = withCheckedTimes(source)
  const groups = scheduleGroups(detail, complexes)
  return (
    <section className={styles.section} aria-label="접수 일정">
      <div className={styles.heading}>
        <h3 className={styles.title}>접수 일정</h3>
        {source.applicationStatus !== 'CANCELLED' && groups.some(({ rows }) => rows.some(isRemaining))
          && <a className={styles.calendar} href={`${getApiBaseUrl()}/api/v1/announcements/${encodeURIComponent(source.announcementId)}/calendar.ics`}>
            <Icon name="calendar" size={18} />캘린더에 저장
          </a>}
      </div>
      {open && detail.supplyConfirmed === false && <p className={styles.explain}>공고문 대조 전 일정이에요. 접수 시각은 공고문에서 확인해 주세요.</p>}
      {open && hasUnsplitRanks(detail) && <p className={styles.explain}>순위별 접수일은 공고문에서 확인해 주세요.</p>}
      <div className={styles.groups}>
        {groups.map((group) => (
          <div className={styles.group} key={group.key}>
            {group.title && <h4>{group.title}</h4>}
            <ScheduleList rows={group.rows} />
          </div>
        ))}
      </div>
    </section>
  )
}

/** 서버가 캘린더 파일에 넣는 일정과 같은 기준이다. 남은 일정이 없으면 파일도 없다. */
function isRemaining({ startAt, endAt, reference }: ScheduleRow) {
  const phase = schedulePhase(startAt, endAt)
  return !reference && (phase === 'now' || phase === 'upcoming')
}

/** '2순위 접수'처럼 순위가 적힌 접수와 순위 없는 접수가 섞여, 순위 없는 줄이 어느 순위의 날짜인지 모르는 공고 */
function hasUnsplitRanks({ schedules, applicationSchedules }: HousingAnnouncementDetailData) {
  if (applicationSchedules?.length) return false
  const applications = schedules.filter(({ type }) => type === 'APPLICATION')
  const ranked = applications.filter(({ name }) => name?.includes('순위'))
  return ranked.length > 0 && ranked.length < applications.length
}

function ScheduleList({ rows }: { readonly rows: readonly ScheduleRow[] }) {
  const phases = rows.map((row) => schedulePhase(row.startAt, row.endAt))
  const next = phases.includes('now') ? -1 : phases.indexOf('upcoming')
  return (
    <dl className={styles.list}>
      {rows.map((row, index) => {
        const prefix = yearPrefix(row.startAt ?? row.endAt)
        const sourceUrl = toHttpUrl(row.sourceUrl ?? null)
        return (
          <div key={row.key} data-phase={index === next ? 'next' : phases[index]}>
            <dt>{row.term}{phases[index] === 'now' && row.application && <> <em>접수중</em></>}{index === next && <> <em>다음</em></>}</dt>
            <dd>
              <Period text={`${prefix}${periodLabel(row.startAt, row.endAt) ?? '공고문에서 확인'}`} />
              {row.note && <small>{row.note}</small>}
              {sourceUrl && <a href={row.sourcePage ? `${sourceUrl}#page=${row.sourcePage}` : sourceUrl} target="_blank" rel="noreferrer">
                {row.sourcePage ? `공고문 ${row.sourcePage}쪽` : '공고문 보기'}
              </a>}
            </dd>
          </div>
        )
      })}
    </dl>
  )
}

/** 좁은 화면에서는 날짜와 시각 사이가 아니라 '~' 앞에서만 줄을 바꿔, 둘째 줄이 끝나는 날임을 알게 한다. */
function Period({ text }: { readonly text: string }) {
  const [start, end] = text.split(' ~ ')
  return end === undefined ? <>{text}</> : <><span>{start}</span> <span>~ {end}</span></>
}

/** 단지마다 일정이 같으면 한 번만 적고, 다르면 해당하는 단지 이름 아래에 나눠 적는다. 단지를 하나도 모르는 공고는 제목 없이 적는다. */
function scheduleGroups(detail: HousingAnnouncementDetailData, complexes: readonly HousingAnnouncementSupplyComplexGroup[]): RowGroup[] {
  const verified = detail.applicationSchedules ?? []
  const legacy = detail.schedules.filter((schedule) => verified.length === 0 || schedule.type !== 'APPLICATION')
  const schedules = [...legacy, ...missingSchedules(detail, legacy, verified.length > 0)]
  const complexCount = Math.max(complexes.length, detail.supplyComplexCount)
  const applicationGroups = groupApplicationSchedules(verified, complexes)
  const announcementGroups = groupAnnouncementSchedules(schedules, complexes)
  const anyComplexKnown = complexes.length > 0 || [...applicationGroups, ...announcementGroups]
    .some(({ targets }) => targets.some((target) => target.scope === 'complex'))
  const title = (targets: readonly ScheduleTarget[], groups: readonly Scheduled[]) => anyComplexKnown ? groupTitle(targets, complexCount, groups) : null
  const groups: RowGroup[] = [
    ...applicationGroups.map((group) => ({
      key: `application:${group.key}`, title: title(group.targets, applicationGroups), rows: group.schedules.map(applicationRow),
    })),
    ...announcementGroups.map((group) => ({
      key: `schedule:${group.key}`, title: title(group.targets, announcementGroups), rows: scheduleRows(group.schedules),
    })),
  ]
  const common = groups.filter((group) => group.title === null).flatMap((group) => group.rows)
  const published: ScheduleRow[] = detail.publishedAt
    ? [{ key: 'published', term: '게시일', startAt: detail.publishedAt, endAt: null, reference: true }] : []
  const first = [...published, ...common]
  return [
    ...(first.length > 0 ? [{ key: 'common', title: null, rows: first }] : []),
    ...groups.filter((group) => group.title !== null),
  ]
}

/** 일정 목록에 없는 접수 기간·당첨 발표일을 공고의 기본 날짜로 채운다. */
function missingSchedules(detail: HousingAnnouncementDetailData, schedules: readonly HousingAnnouncementDetailSchedule[], hasVerified: boolean) {
  const base = { complexName: null, name: null }
  const missing: HousingAnnouncementDetailSchedule[] = []
  if (!hasVerified && !schedules.some((schedule) => schedule.type === 'APPLICATION') && (detail.applicationStartAt || detail.applicationEndAt)) {
    missing.push({ ...base, scheduleId: 'application-fallback', type: 'APPLICATION', typeLabel: '접수', startAt: detail.applicationStartAt, endAt: detail.applicationEndAt })
  }
  if (!schedules.some((schedule) => schedule.type === 'WINNER_ANNOUNCEMENT') && detail.winnerAnnouncementAt) {
    missing.push({ ...base, scheduleId: 'winner-fallback', type: 'WINNER_ANNOUNCEMENT', typeLabel: '당첨 발표', startAt: detail.winnerAnnouncementAt, endAt: null })
  }
  return missing
}

interface Scheduled {
  readonly targets: readonly ScheduleTarget[]
}

/**
 * 모든 단지의 일정이면 제목이 없다. 대상을 모르는 일정은 공통으로 짐작하지 않고 모른다고 밝힌다.
 * 우리 단지와 이어지지 않은 단지도 일정에는 이름이 나오므로, 공급 단지 수를 채워도 다른 일정에만 나온 단지가 있으면 공통이 아니다.
 */
function groupTitle(targets: readonly ScheduleTarget[], complexCount: number, groups: readonly Scheduled[]) {
  if (targets.some((target) => target.scope === 'common')) return null
  const scheduled = new Set(groups.flatMap((group) => group.targets.flatMap(({ scope, key }) => scope === 'complex' ? [key] : [])))
  if (complexCount > 0 && targets.every((target) => target.scope === 'complex') && targets.length >= Math.max(complexCount, scheduled.size)) return null
  if (targets.some((target) => target.scope === 'unknown')) return '대상 단지는 공고문에서 확인'
  return targets.map((target) => target.name).join(' · ')
}

const TERMS: Readonly<Record<string, string>> = {
  APPLICATION: '접수', DOCUMENT_SUBMISSION: '서류 제출', WINNER_ANNOUNCEMENT: '당첨 발표', CONTRACT: '계약', MOVE_IN: '입주',
}

/** 기관 목록과 공고문이 같은 일정을 '서류제출 대상자 발표'와 '서류제출 대상자발표'로 두 번 보내면, 시각을 아는 쪽만 남긴다. */
function withoutRepeats(schedules: readonly HousingAnnouncementDetailSchedule[]) {
  const key = ({ name, startAt }: HousingAnnouncementDetailSchedule) => `${name?.replace(/\s/g, '')}:${startAt?.slice(0, 10)}`
  return schedules.filter((schedule) => schedule.name === null || hasTime(schedule.startAt)
    || !schedules.some((other) => key(other) === key(schedule) && hasTime(other.startAt)))
}

function scheduleRows(all: readonly HousingAnnouncementDetailSchedule[]): ScheduleRow[] {
  const schedules = withoutRepeats(all)
  return schedules.map((schedule) => {
    const term = TERMS[schedule.type ?? '']
    const application = schedule.type === 'APPLICATION'
    const name = schedule.name?.trim() || null
    const siblings = schedules.filter((other) => other.type === schedule.type).length
    // 누구나 그 기간에 넣을 수 있다고 읽히지 않게 한다.
    if (mergesRanks(schedule, schedules)) {
      return { key: schedule.scheduleId, term: '전체 순위 접수 기간', startAt: schedule.startAt, endAt: schedule.endAt, application, reference: ranksTellPeriod(schedule, schedules) }
    }
    return {
      key: schedule.scheduleId,
      // 같은 종류가 여럿이면('인터넷 접수', '현장 접수 김천평화') 원문 이름으로 가른다.
      term: (term && siblings === 1 ? term : name ?? term ?? schedule.typeLabel).replace(/서류제출/g, '서류 제출').replace(/자발표/g, '자 발표'),
      startAt: schedule.startAt, endAt: schedule.endAt,
      application,
      note: application && !hasTime(schedule.startAt) && !hasTime(schedule.endAt) ? '접수 시각은 공고문에서 확인' : null,
    }
  })
}

function applicationRow(schedule: AnnouncementApplicationSchedule): ScheduleRow {
  const rank = schedule.supplyRank?.trim()
  return {
    key: schedule.scheduleId,
    term: rank ? `${rank} 접수` : '접수',
    note: [schedule.state === 'CONDITIONAL' ? '조건부' : null, schedule.condition?.trim()].filter(Boolean).join(' · ') || null,
    startAt: schedule.startTime ? `${schedule.startDate}T${schedule.startTime}` : schedule.startDate,
    endAt: schedule.endTime ? `${schedule.endDate}T${schedule.endTime}` : schedule.endDate,
    sourceUrl: schedule.sourceUrl, sourcePage: schedule.sourcePage,
    application: true,
  }
}
