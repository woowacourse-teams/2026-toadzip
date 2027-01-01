import { useId, useState } from 'react'
import { ExpandPanel } from '../../design-system/components/ExpandPanel'
import { Icon } from '../../design-system/components/Icon'
import { formatRentalConditionDate } from '../complexes/complexDetailPresentation.ts'
import tableStyles from '../detail/HousingAmountTable.module.css'
import type { HousingAnnouncementSupplyUnit } from './announcementDetailPresentation.ts'
import { competitionLabel, competitionRate, isUndersubscribed, type PastRecruitment, type PastResults, type PastRound } from './pastResults.ts'
import styles from './PastRecruitment.module.css'

/** 모집단위의 가장 최근 모집을 한 줄로 보이고, 누르면 지난 회차를 표로 펼친다. */
export function PastRecruitmentDisclosure({ unitName, recruitment: { district, rounds }, results, defaultOpen = false, onToggle }: {
  readonly unitName: string
  readonly recruitment: PastRecruitment
  readonly results: PastResults
  readonly defaultOpen?: boolean
  readonly onToggle?: (open: boolean) => void
}) {
  const [open, setOpen] = useState(defaultOpen)
  const panelId = useId()
  const showsCutline = rounds.some(({ waitlistCutline }) => waitlistCutline !== null)
  const place = district && lastPart(district)
  const title = place ? `${place} 전체 지난 모집 결과` : '지난 모집 결과'
  function toggle() {
    setOpen(!open)
    onToggle?.(!open)
  }
  return <div className={styles.past}>
    <button type="button" className={styles.summary} aria-expanded={open} aria-controls={panelId} onClick={toggle}>
      <span><b>{title}</b><small>{roundSummary(rounds[0]!)}</small></span>
      <strong>{competitionLabel(rounds[0]!)}</strong>
      <Icon name="down" size={18} />
    </button>
    <ExpandPanel id={panelId} open={open}>
      <div className={styles.rounds}>
        {place && <p>해당 모집단위의 지난 결과가 없어 {place} 전체 {results.programName && `${results.programName} `}결과를 표시해요.</p>}
        <table className={tableStyles.table}>
          <caption className={tableStyles.visuallyHidden}>{unitName} {title}</caption>
          <thead><tr><th scope="col">공고일</th><th scope="col">모집</th><th scope="col">신청</th><th scope="col">경쟁률</th>{showsCutline && <th scope="col">예비 당첨선</th>}</tr></thead>
          <tbody>
            {rounds.map((round) => <tr key={round.announcementDate}>
              <th scope="row"><time dateTime={round.announcementDate}>{shortDate(round.announcementDate)}</time></th>
              <td>{people(round.recruitCount)}</td>
              <td>{people(round.applicantCount)}</td>
              <td><strong>{competitionLabel(round)}</strong></td>
              {showsCutline && <td>{isUndersubscribed(round) ? '없음' : round.waitlistCutline}</td>}
            </tr>)}
          </tbody>
        </table>
        {showsCutline && <p>예비 당첨선은 마지막 예비입주자의 순위와 점수예요. 점수는 같은 순위에서만 비교할 수 있어요.</p>}
        <ResultsSource results={results} ranked={showsCutline} />
      </div>
    </ExpandPanel>
  </div>
}

/** 먼저 보이는 모집단위 수. 이보다 많으면 나머지는 눌러서 본다. */
const FIRST_UNITS = 5

/** 견줄 만한지. 시·군·구 합계는 여러 곳이 같은 값이라 한 곳으로 센다. */
export function isComparable(units: readonly HousingAnnouncementSupplyUnit[], results: PastResults) {
  return new Set(units.flatMap(({ name }) => {
    const recruitment = results.units.get(name)
    return recruitment ? [recruitment.district ?? name] : []
  })).size > 1
}

/** 모집단위들의 가장 최근 모집을 경쟁률이 낮은 순서로 견준다. 지난 결과가 없는 곳도 빠뜨리지 않고 맨 뒤에 둔다. 누르면 그곳만 고른다. */
export function PastRecruitmentComparison({ units, results, onChoose }: {
  readonly units: readonly HousingAnnouncementSupplyUnit[]
  readonly results: PastResults
  readonly onChoose: (unitName: string) => void
}) {
  const titleId = useId()
  const [showsAll, setShowsAll] = useState(false)
  const rows = units.map((unit) => ({ unit, past: results.units.get(unit.name) })).sort((left, right) => sortRate(left.past) - sortRate(right.past))
  const shown = rows.slice(0, showsAll ? rows.length : firstCount(rows.length))
  return <div className={styles.comparison}>
    <h4 id={titleId}>모집단위별 지난 경쟁률 <small>낮은 순</small></h4>
    <ol aria-labelledby={titleId}>
      {shown.map(({ unit, past }) => <li key={unit.name}>
        <button type="button" className={styles.choice} onClick={() => onChoose(unit.name)}>
          <span><b>{unit.name}</b><small>{comparedSummary(unit, past).map((part) => <span key={part}>{part} </span>)}</small></span>
          {past && <span className={styles.outcome}>
            <strong>{competitionLabel(past.rounds[0]!)}</strong>
            {past.rounds[0]!.waitlistCutline && <small>예비 {past.rounds[0]!.waitlistCutline}</small>}
          </span>}
          <Icon name="right" size={18} />
        </button>
      </li>)}
    </ol>
    {shown.length < rows.length && <button type="button" className={tableStyles.more} onClick={() => setShowsAll(true)}>
      {rows.length - shown.length}곳 더 보기<Icon name="down" size={16} />
    </button>}
    <ResultsSource results={results} ranked={rows.some(({ past }) => past?.rounds[0]!.waitlistCutline)} />
  </div>
}

/**
 * 결과를 받는 동안 견주는 목록만큼 자리를 잡아, 늦게 와도 읽던 집이 밀리지 않게 한다.
 * 출처 줄은 몇 줄로 꺾일지 글이 정하므로 같은 글로 자리를 잡는다. 대부분의 결과에 순위가 있어 긴 쪽으로 둔다.
 */
export function PastRecruitmentPlaceholder({ unitCount }: { readonly unitCount: number }) {
  if (unitCount < 2) return <div className={`${styles.past} ${styles.pending}`} aria-hidden="true"><div className={styles.summary} /></div>
  const count = firstCount(unitCount)
  return <div className={`${styles.comparison} ${styles.pending}`} aria-hidden="true">
    <h4>모집단위별 지난 경쟁률</h4>
    <ol>{Array.from({ length: count }, (_, index) => <li key={index} />)}</ol>
    {count < unitCount && <span className={tableStyles.more}>{unitCount - count}곳 더 보기</span>}
    <ResultsSource results={{ dataDate: new Date().toISOString(), sourceUrl: null }} ranked />
  </div>
}

function ResultsSource({ results: { dataDate, sourceUrl }, ranked }: { readonly results: Pick<PastResults, 'dataDate' | 'sourceUrl'>, readonly ranked: boolean }) {
  const label = 'LH 매입임대 모집 결과'
  return <p className={styles.source}>{ranked && '경쟁률은 전체 순위 합산 기준이에요. '}{formatRentalConditionDate(dataDate)} 기준{' '}
    {sourceUrl ? <a href={sourceUrl} target="_blank" rel="noopener noreferrer" aria-label={`${label}, 새 창`}>{label}</a> : label}</p>
}

/** 한 곳만 남기고 '1곳 더 보기'를 두지는 않는다. */
function firstCount(unitCount: number) {
  return unitCount <= FIRST_UNITS + 1 ? unitCount : FIRST_UNITS
}

function sortRate(past: PastRecruitment | undefined) {
  return (past && competitionRate(past.rounds[0]!)) ?? Number.MAX_VALUE
}

function comparedSummary({ recruitmentCount, waitlistOnly }: HousingAnnouncementSupplyUnit, past: PastRecruitment | undefined) {
  const latest = past?.rounds[0]
  return [
    recruitmentCount !== null && `이번 ${waitlistOnly ? '예비' : '공급'} ${people(recruitmentCount)}${waitlistOnly ? '명' : '세대'}`,
    latest ? `지난 ${past.district ? `${lastPart(past.district)} 전체 ` : ''}모집 ${people(latest.recruitCount)}명 · 신청 ${people(latest.applicantCount)}명` : '지난 결과 없음',
  ].filter((part) => part !== false)
}

function roundSummary({ announcementDate, recruitCount, applicantCount }: PastRound) {
  const [year, month] = announcementDate.split('-').map(Number)
  return `${year}년 ${month}월 · 모집 ${people(recruitCount)}명 · 신청 ${people(applicantCount)}명`
}

function people(count: number) {
  return count.toLocaleString('ko-KR')
}

/** 26.06.25 */
function shortDate(date: string) {
  return date.slice(2).replaceAll('-', '.')
}

/** '경상남도 김해시'는 '김해시' */
function lastPart(district: string) {
  return district.split(' ').at(-1)!
}
