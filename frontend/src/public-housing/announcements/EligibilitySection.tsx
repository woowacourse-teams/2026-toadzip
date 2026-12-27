import { useId, useState } from 'react'
import { Button } from '../../design-system/components/Button'
import { ExpandPanel } from '../../design-system/components/ExpandPanel'
import { Icon } from '../../design-system/components/Icon'
import tableStyles from '../detail/HousingAmountTable.module.css'
import type { HousingAnnouncementSupplyComplexGroup } from './announcementDetailPresentation.ts'
import { codeNameMeaning, conditionClauses, incomeRatioBasis, splitPeople, summarizeCondition, type EligibilitySummary } from './applicationCondition'
import { calledNames, distinctConditions, groupNames, shareConditions, summarizeApplicants, unlinkedNames, type EligibilityApplicant, type EligibilityGuide, type EligibilityLimit } from './eligibilityGuide'
import { isCodeName, targetEligibility, type TargetEligibility } from './supplyEligibility'
import styles from './EligibilitySection.module.css'

/** 먼저 보이는 경우의 수. 하나만 넘치면 줄이지 않고 다 보인다. */
const SUMMARY_CASES = 3

/** 공고문은 같은 사람도 소득에 따라 가군이나 나군에 넣는다. 어느 군인지 여기서 단정하지 않는다. */
const CHECK_CODE_NAME = '어느 군에 해당하는지는 공고문에서 확인해 주세요.'

/** '가군', '나군'이 누구인지. 대상을 고르기 전에 뜻부터 알 수 있게 한다. */
export function CodeNames({ groups, names }: { groups: readonly HousingAnnouncementSupplyComplexGroup[], names: readonly string[] }) {
  if (names.length === 0) return null
  const known = names.flatMap((name) => {
    const eligibility = targetEligibility(groups, name)
    const meaning = typeof eligibility === 'string' ? null : codeNameMeaning(name, eligibility.condition)
    return meaning === null ? [] : [{ name, meaning }]
  })
  return <div className={styles.eligibility}>
    {known.length > 0 && <dl className={styles.codeNames}>
      {known.map(({ name, meaning }) => <div key={name}><dt>{name}</dt><dd>{meaning}</dd></div>)}
    </dl>}
    <p className={styles.criteria}>{CHECK_CODE_NAME}</p>
  </div>
}

/**
 * 누가 신청하는지와 함께 보는 기준의 이름만 먼저 보이고, 금액과 확인할 항목은 펼치면 보인다. 내 자격은 위의 내 조건 비교가 판단한다.
 * 짧은 요약은 공급표의 문장으로 만들어 안내를 받는 동안 글이 바뀌지 않게 하고, 문장이 없는 대상만 안내로 만든다.
 */
export function EligibilitySection({ name, headed, eligibility, guide, guideFailed, applicants, rentalTypeLabel, ranked, onOpenDocument }: {
  /** 고른 신청 대상. 대상을 나누지 않는 공고면 null */
  name: string | null
  /** 고를 대상이 없어 자격의 제목을 따로 적는지 */
  headed: boolean
  eligibility: TargetEligibility
  /** 공고의 신청자격 안내. 받는 중이거나 받지 못했으면 undefined */
  guide: EligibilityGuide | null | undefined
  guideFailed: boolean
  /** 안내에서 이 대상에 신청할 수 있는 사람들. 하나로 정할 수 없으면 null */
  applicants: readonly EligibilityApplicant[] | null
  rentalTypeLabel: string
  ranked: boolean
  /** page는 자격이 적힌 공고문 쪽이다. 모르면 undefined */
  onOpenDocument?: (page?: number) => void
}) {
  const [open, setOpen] = useState(false)
  const contentId = useId()
  const title = [name, '신청 자격'].filter(Boolean).join(' ')
  const pages = applicants?.flatMap(({ page }) => page ?? []) ?? []
  const page = pages.length > 0 ? Math.min(...pages) : undefined
  const documentButton = (subject = '자격과 순위') => onOpenDocument && <Button size="sm" variant="secondary" className={styles.document} onClick={() => onOpenDocument(page)}>
    공고문{page !== undefined && ` ${page}쪽`}에서 {subject} 확인하기
  </Button>
  const condition = typeof eligibility === 'string' ? null : eligibility.condition

  // 이미 공개한 공고는 군마다 자격이 섞여 저장돼 있고, 안내에도 고친 공고인지 가릴 값이 없다.
  if (name !== null && isCodeName(name)) {
    const meaning = condition && codeNameMeaning(name, condition)
    return <div className={styles.eligibility} role="group" aria-label={title}>
      {meaning && <p>{meaning}</p>}
      <p className={styles.criteria}>{CHECK_CODE_NAME}</p>
      {documentButton()}
    </div>
  }

  // 누가 해당하는지 정리하지 못한 안내로 요약하면 누구나 신청할 수 있는 것처럼 보인다.
  const known = guide && applicants && eligibility !== 'varied' && !applicants.some(({ unresolved }) => unresolved) ? { guide, applicants } : null
  const summary = condition !== null ? summarizeCondition(condition) : known && summarizeApplicants(known.applicants, known.guide, name)
  if (!summary) {
    const waiting = eligibility !== 'varied' && guide === undefined && !guideFailed
    const reason = eligibility === 'varied' ? '신청 자격이 주택형마다 다를 수 있어요.'
      : waiting ? '신청 자격을 불러오고 있어요.'
        : guide === undefined ? '신청 자격을 불러오지 못했어요.' : '신청 자격을 아직 정리하지 못했어요.'
    return <>
      {headed && <h4>{title}</h4>}
      <div className={styles.eligibility} data-waiting={waiting || undefined}>
        <p className={styles.criteria}>{reason}{!waiting && !onOpenDocument && ' 공고문에서 확인해 주세요.'}</p>
        {/* 안내가 오면 자리가 바뀌므로, 그 전에는 누를 것을 두지 않는다. */}
        {!waiting && documentButton(ranked ? '자격과 순위' : '자격')}
      </div>
    </>
  }
  // 대상을 읽지 못한 단지와 읽은 단지가 섞인 공고는 공고 전체에서 신청할 수 있는 사람을 보인다.
  const mixed = name === null && condition === null && guide!.targets.length > 1
  const details = known && hasMoreThanSummary(known.applicants, known.guide) ? <ApplicantDetails {...known} target={name} condition={condition} />
    : condition !== null && hasMoreClauses(condition) ? <ConditionDetails condition={condition} rentalTypeLabel={rentalTypeLabel} /> : null
  return <>
    {headed && <h4>{title}</h4>}
    <div className={styles.eligibility} role="group" aria-label={title}>
      <Summary summary={summary} />
      {mixed && <p className={styles.criteria}>단지마다 신청할 수 있는 대상이 다를 수 있어요.</p>}
      {details === null ? documentButton() : <>
        <button type="button" className={tableStyles.more} aria-expanded={open} aria-controls={contentId}
          aria-label={`${title} ${open ? '접기' : '자세히 보기'}`} onClick={() => setOpen((value) => !value)}>
          {open ? '접기' : '신청 자격 자세히 보기'}<Icon name="down" size={16} />
        </button>
        <ExpandPanel id={contentId} open={open}>
          {details}
          {documentButton()}
        </ExpandPanel>
      </>}
    </div>
  </>
}

function Summary({ summary: { people, anyCase, criteria, partialCriteria, waived, note } }: { summary: EligibilitySummary }) {
  const shown = people.length > SUMMARY_CASES + 1 ? people.slice(0, SUMMARY_CASES) : people
  const partial = partialCriteria.length > 0 && `경우에 따라 ${partialCriteria.join(', ')} 기준도 있어요.`
  const others = [
    shown.length < people.length && '이 밖에 다른 경우도 있어요.',
    criteria.length > 0 && `${criteria.join(', ')} ${partial ? '기준이 있고,' : '기준도 있어요.'}`,
    partial,
    waived.length > 0 && `${waived.join('·')} 기준은 없어요.`,
    note,
  ].filter(Boolean)
  return <>
    {shown.length > 1 && anyCase && <p className={styles.criteria}>아래 중 하나에 해당하면 돼요.</p>}
    {shown.length === 1 ? <p>{shown[0]}</p> : <ul>{shown.map((person) => <li key={person}>{person}</li>)}</ul>}
    <p className={styles.criteria}>{others.join(' ')}</p>
  </>
}

function hasMoreClauses(condition: string) {
  const clauses = conditionClauses(condition)
  // 사람 한 줄이 자격의 전부면 펼쳐도 새로 볼 것이 없다.
  return clauses.length > 1 || clauses[0]!.limits.length > 0
}

function hasMoreThanSummary(applicants: readonly EligibilityApplicant[], guide: EligibilityGuide) {
  return applicants.length > SUMMARY_CASES + 1 || guide.others.length > 0 || applicants.some(({ limits, others }) => limits.length > 0 || others.length > 0)
}

/** 공급표에 적힌 자격 문장을 경우마다 나눠 적는다. */
function ConditionDetails({ condition, rentalTypeLabel }: { condition: string, rentalTypeLabel: string }) {
  const ratioBasis = incomeRatioBasis(condition, rentalTypeLabel)
  return <>
    <div className={styles.clauses}>
      {conditionClauses(condition).map((clause) => {
        const { own, common } = splitPeople(clause)
        return <Clause key={`${clause.people.join()}:${clause.limits.join()}`} title={own || common.join(', ')}
          lines={[own && common.join(', '), ...clause.limits]} />
      })}
    </div>
    {ratioBasis !== null && <p className={tableStyles.note}>{ratioBasis} 1·2인 가구나 맞벌이는 소득 기준이 더 높을 수 있어요.</p>}
  </>
}

/**
 * 안내로 받은 금액과 확인할 항목. 누가 신청하는지는 요약의 자격 문장이 이미 적었으므로, 문장이 없거나 사람마다 금액이 다를 때만 사람들마다 나눠 적는다.
 * 모두에게 똑같이 걸린 조건은 뒤에 한 번만 적는다.
 */
function ApplicantDetails({ applicants, guide, target, condition }: {
  applicants: readonly EligibilityApplicant[]
  guide: EligibilityGuide
  target: string | null
  /** 짧은 요약을 만든 자격 문장. 안내로 요약했으면 null */
  condition: string | null
}) {
  const { who, limits, others, cases } = shareConditions(applicants)
  const people = condition === null ? [] : summarizeCondition(condition).people
  const perPerson = cases.length === 1 || cases.length > people.length || cases.some((item) => item.limits.length > 0)
  const partialChecks = perPerson ? [] : [...new Set(cases.flatMap((item) => item.others))]
  const unlinked = groupNames(unlinkedNames(guide, target)).heads
  return <div className={styles.clauses}>
    {perPerson && cases.map((item) => {
      const { heads, details } = groupNames(calledNames(item, cases.length === 1, target))
      // 안내로 만든 요약이 바로 위에 다 적은 조건은 되풀이하지 않는다.
      const conditions = condition === null && cases.length === 1 ? '' : distinctConditions(item).join(', ')
      return <Clause key={JSON.stringify([item.names, item.who, item.others])} title={heads.join(', ') || conditions}
        lines={[heads.length > 0 && conditions, ...details]} limits={item.limits} others={item.others} />
    })}
    {!perPerson && people.length > SUMMARY_CASES + 1 && <Clause title="신청할 수 있는 경우" lines={people} />}
    {who.length + limits.length + others.length > 0 && <Clause group title="모두 갖춰야 하는 조건" lines={[who.join(', ')]} limits={limits} others={others} />}
    {partialChecks.length > 0 && <Clause group title="경우에 따라 확인할 내용" lines={partialChecks} />}
    {guide.others.length > 0 && <Clause group title="함께 확인할 내용" lines={guide.others} />}
    {[...guide.others, ...others, ...cases.flatMap((item) => item.others)].some((item) => item.includes('기준 중위소득'))
      && <em>기준 중위소득은 정부가 해마다 정하는 금액이에요. 가구원 수마다 달라요.</em>}
    {unlinked.length > 0 && <em>공고문에는 {unlinked.join(', ')} 자격도 따로 적혀 있어요. 어느 모집인지는 공고문에서 확인해 주세요.</em>}
  </div>
}

/** '3인'과 '817만원'이 줄바꿈으로 갈라지지 않게 붙인다. */
function keepAmounts(text: string) {
  return text.replace(/(\d인) (?=\d)/g, '$1\u00a0')
}

/** 누가 신청하는지를 먼저, 그 사람이 갖출 조건은 그 아래 한 줄씩 적는다. */
function Clause({ title, lines, limits = [], others = [], group }: {
  /** 비어 있으면 제목 없이 조건만 적는다. */
  title: string
  lines: readonly (string | false)[]
  limits?: readonly EligibilityLimit[]
  others?: readonly string[]
  /** 사람이 아니라 조건을 묶은 제목인지. 앞의 사람들과 간격을 벌린다. */
  group?: boolean
}) {
  // 소득·자산·자동차에 되풀이되는 설명은 무엇에 대한 말인지 밝혀 마지막에 한 번만 적는다.
  const namesWith = (detail: string) => [...new Set(limits.filter(({ details }) => details.includes(detail)).map(({ name }) => name))].join('·')
  const repeated = [...new Set(limits.flatMap(({ details }) => details))].filter((detail) => limits.filter(({ details }) => details.includes(detail)).length > 1)
  return <div data-group={group}>
    {title && <h5>{title}</h5>}
    {lines.filter((line) => line !== false && line !== '').map((line) => <span key={String(line)}>{line}</span>)}
    {limits.length > 0 && <dl className={styles.limits}>
      {limits.map(({ name, text, details }) => <div key={`${name}:${text}`}>
        <dt>{name}</dt>
        <dd>{keepAmounts(text)}{details.filter((detail) => !repeated.includes(detail)).map((detail) => <small key={detail}>{keepAmounts(detail)}</small>)}</dd>
      </div>)}
    </dl>}
    {repeated.map((detail) => <small key={detail}>{namesWith(detail)}: {detail}</small>)}
    {others.map((line) => <span key={line}>{line}</span>)}
  </div>
}
