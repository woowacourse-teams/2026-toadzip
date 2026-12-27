import { agencyLabel } from '../../housing/agencyLabel'
import { depositLabel, formatHousingMoneyWon, mixedRentLabel } from '../../housing/housingMoney'
import { regionSummary } from '../../housing/regionLabel'
import { hasMonthlyRent } from '../../housing/rentalTypeLabel'
import type { HousingAnnouncementSupplyComplexGroup } from './announcementDetailPresentation'
import { conditionClauses, type ConditionClause } from './applicationCondition'
import type { HousingAnnouncementDetailData } from './HousingAnnouncementDetailPanel'
import { recruitsOnlyWaitlist, splitRecruitment } from './recruitmentCount'
import { applicationHeadline, applicationMoments, dateOnly, momentLabel, withCheckedTimes } from './schedulePhrases'
import { sharedCondition } from './supplyEligibility'
import { yearPrefix } from '../../housing/yearPrefix'
import styles from './AnnouncementCoreSection.module.css'

const UNKNOWN = '공고문에서 확인'

/** 며칠 남았는지와, 신청할지 정하는 데 필요한 값 */
export function AnnouncementCoreSection({ detail: source, groups, eligibilityUnread }: {
  readonly detail: HousingAnnouncementDetailData
  readonly groups: readonly HousingAnnouncementSupplyComplexGroup[]
  /** 신청 자격을 읽지 못했으면 '일반' 같은 이름만 보고 누구나 된다고 여기지 않게 공고문으로 안내한다. */
  readonly eligibilityUnread: boolean
}) {
  const detail = withCheckedTimes(source)
  const headline = applicationHeadline(detail)
  const { start, end } = applicationMoments(detail)
  const ranked = detail.schedules.some(({ type, name }) => type === 'APPLICATION' && name?.includes('순위'))
  const amounts = amountFacts(groups, detail.rentalTypeLabel)
  const homeCount = groups.reduce((sum, { rows }) => sum + rows.filter(({ home }) => home).length, 0)
  const facts: readonly (readonly [string, string | null])[] = [
    ['접수 시작', start && unbrokenTime(start)],
    ['접수 마감', end && unbrokenTime(end)],
    homeCount > 0 ? ['모집하는 집', `건물 ${detail.supplyComplexCount.toLocaleString('ko-KR')}곳 · 집 ${homeCount.toLocaleString('ko-KR')}채`] : ['공급 단지', detail.supplyComplexCount > 0 ? `${detail.supplyComplexCount.toLocaleString('ko-KR')}곳` : null],
    // 집마다 따로 신청하는 공고는 모집하는 집 수가 곧 모집 수다.
    ...(homeCount > 0 && groups.every(({ unit }) => !unit) && detail.supplyHouseholdCount === null ? [] : [recruitmentFact(detail)]),
    ...amounts,
    ['지역', regionSummary(detail.regionNames)],
    ['공사', agencyLabel(detail.agencyCode, detail.agencyName)],
    ['신청 대상', eligibilityUnread ? null : targetSummary(detail.targets, groups)],
  ]
  return <section className={styles.section} aria-label="공고 핵심 정보">
    <h3 className={styles.title}>공고 핵심 정보</h3>
    <p className={styles.headline} data-status={detail.applicationStatus ?? undefined}>
      <span>{unbrokenTime(headline.title)}</span>
      {headline.countdown && <strong aria-label={headline.countdown.accessible}>{headline.countdown.visible}</strong>}
    </p>
    {ranked && <p className={styles.explain}>순위마다 접수일이 달라요. 접수 일정에서 내 순위를 확인해 주세요.</p>}
    {!ranked && splitsByComplex(detail) && <p className={styles.explain}>단지마다 접수일이 달라요. 접수 일정에서 내가 신청할 단지를 확인해 주세요.</p>}
    <dl className={styles.facts}>
      {facts.map(([term, value]) => <div key={term}><dt>{term}</dt><dd data-unknown={value === null || undefined} data-amount={(value !== null && amounts.some(([name]) => name === term)) || undefined}>{value ?? UNKNOWN}</dd></div>)}
    </dl>
    <p className={styles.explain}>공고문에서 옮긴 내용이라 빠지거나 다를 수 있어요. 신청하기 전에 공고문을 확인해 주세요.</p>
    <p className={styles.meta}>
      {detail.publishedAt && <span>게시 {yearPrefix(detail.publishedAt)}{momentLabel(detail.publishedAt)}</span>}
      <span>조회 {detail.viewCount.toLocaleString('ko-KR')}</span>
    </p>
  </section>
}

/** 접수하는 날이 단지마다 나뉜 공고인지. 위에는 가장 이른 시작과 가장 늦은 마감만 있어 자기 단지의 날짜를 놓칠 수 있다. */
function splitsByComplex({ schedules, applicationSchedules }: HousingAnnouncementDetailData) {
  const periods = new Map<string, string[]>()
  const add = (complex: string | null | undefined, period: string) => {
    if (complex) periods.set(complex, [...periods.get(complex) ?? [], period])
  }
  if (applicationSchedules?.length) {
    for (const { housingComplexId, complexName, startDate, endDate } of applicationSchedules) add(housingComplexId ?? complexName, `${startDate}~${endDate}`)
  } else {
    for (const { type, complexName, startAt, endAt } of schedules) {
      if (type === 'APPLICATION') add(complexName, `${dateOnly(startAt)}~${dateOnly(endAt)}`)
    }
  }
  return new Set([...periods.values()].map((dates) => dates.sort().join())).size > 1
}

/** 신청할 수 있는 사람. '가군'처럼 뜻을 알 수 없는 이름이면 공고문이 맨 앞에 적은 사람을 덧붙인다. */
function targetSummary(names: readonly string[], groups: readonly HousingAnnouncementSupplyComplexGroup[]) {
  const targets = names.map((name) => name.trim()).filter(Boolean)
  if (targets.length === 0) return conditionClauses(sharedCondition(groups) ?? '').map(personOnly).join(' · ') || null
  if (!targets.some((name) => /^[가-힣]군$/.test(name))) return targets.join(' · ')
  const rows = groups.flatMap((group) => group.rows.flatMap((row) => row.targets))
  if (!rows.some(({ applicationCondition }) => applicationCondition?.trim())) return `${targets.join(' · ')} (자격은 공고문에서 확인)`
  return targets.map((name) => {
    const condition = rows.find(({ target, applicationCondition }) => target?.trim() === name && applicationCondition?.trim())?.applicationCondition
    const clauses = conditionClauses(condition ?? '')
    return clauses.length > 0 ? `${name}: ${personOnly(clauses[0])}${clauses.length > 1 ? ' 등' : ''}` : name
  }).join('\n')
}

/** '북한이탈주민으로 월평균소득 70% 이하'에서 사람만 남긴다. 소득 기준은 아래 신청 자격에서 모두 보인다. */
function personOnly({ who }: ConditionClause) {
  return who.replace(/(?:으로|로)(?:\s+(?:세대\s+)?(?:월평균)?소득.*)?$/, '')
}

/** 예비입주자를 함께 뽑으면 바로 입주할 집과 나눠 적고, 나눌 수 없으면 더한 수임을 밝힌다. */
function recruitmentFact({ supplyHouseholdCount: total, supplyRows, waitlistOnly }: HousingAnnouncementDetailData): readonly [string, string | null] {
  const count = total?.toLocaleString('ko-KR')
  if (waitlistOnly) return ['예비입주자', count ? `${count}명` : null]
  const split = splitRecruitment(supplyRows, total)
  if (split) return ['공급 세대', `${split.supply.toLocaleString('ko-KR')}세대 · 예비입주자 ${split.waitlist.toLocaleString('ko-KR')}명`]
  // 새 집마다 예비입주자를 따로 더 뽑는 공고는 전체 수에 예비입주자가 들어 있지 않다.
  const includesWaitlist = supplyRows.some((row) => recruitsOnlyWaitlist([row]))
  return ['공급 세대', count ? `${count}세대${includesWaitlist ? ' · 예비입주자 포함' : ''}` : null]
}

/** 가장 낮은 보증금과 월세. 주택형·신청 대상에 따라 다르면 '부터'를 붙인다. */
function amountFacts(groups: readonly HousingAnnouncementSupplyComplexGroup[], rentalTypeLabel: string): readonly (readonly [string, string | null])[] {
  const targets = groups.flatMap(({ rows }) => rows.flatMap((row) => row.targets))
  const known = (values: readonly (number | null)[]) => values.filter((value): value is number => value !== null && Number.isFinite(value) && value >= 0)
  const from = (values: readonly number[], format: (value: number) => string) => values.length === 0 ? null
    : `${format(Math.min(...values))}${new Set(values).size > 1 ? '부터' : ''}`
  const deposits = known(targets.map(({ deposit }) => deposit))
  const rents = known(targets.map(({ monthlyRent }) => monthlyRent))
  return [
    ['보증금', from(deposits, depositLabel)],
    ...(hasMonthlyRent(rentalTypeLabel) ? [['월세', (rents.length > 0 && mixedRentLabel(Math.min(...rents), Math.max(...rents))) || from(rents, formatHousingMoneyWon)] as const] : []),
  ]
}

/** '오전 10시'처럼 붙여 읽는 시각이 두 줄로 갈라지지 않게 한다. */
function unbrokenTime(text: string) {
  return text.replace(/(오전|오후) (\d+시)(?: (\d+분))?/g, (_, half, hour, minute) => [half, hour, minute].filter(Boolean).join('\u00a0'))
}
