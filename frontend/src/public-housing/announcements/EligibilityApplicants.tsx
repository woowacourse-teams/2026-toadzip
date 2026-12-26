import { useId, useState } from 'react'
import { Button } from '../../design-system/components/Button'
import { Icon } from '../../design-system/components/Icon'
import tableStyles from '../detail/HousingAmountTable.module.css'
import styles from './EligibilityApplicants.module.css'
import { shareConditions, type EligibilityApplicant, type EligibilityGuide, type EligibilityLimit } from './eligibilityGuide'

/** 먼저 보이는 사람들의 수. 하나만 넘치면 줄이지 않고 다 보인다. */
const SUMMARY_CASES = 3

/** 누가 신청할 수 있는지 먼저 보이고, 금액과 확인할 항목은 펼치면 보인다. */
export function EligibilityApplicants({ target, applicants, guide, onOpenDocument }: {
  /** 고른 신청 대상. 대상을 나누지 않는 공고면 null */
  target: string | null
  applicants: readonly EligibilityApplicant[]
  guide: Pick<EligibilityGuide, 'unlinked' | 'others'>
  onOpenDocument?: () => void
}) {
  const [open, setOpen] = useState(false)
  const contentId = useId()
  const title = [target, '신청 자격'].filter(Boolean).join(' ')
  const { who, limits, others, cases } = shareConditions(applicants)
  const checks = [...new Set([...others, ...guide.others])]
  const pages = applicants.flatMap(({ page }) => page ?? [])
  const shown = open || cases.length <= SUMMARY_CASES + 1 ? cases : cases.slice(0, SUMMARY_CASES)
  const limitNames = [...new Set(applicants.flatMap((applicant) => applicant.limits.map(({ name }) => name)))]
  const more = [
    ...(limitNames.length > 0 ? [`${limitNames.join(', ')} 기준도 있어요.`] : []),
    ...(checks.length > 0 || cases.some((item) => item.others.length > 0) ? ['이 밖에 확인할 조건이 더 있어요.'] : []),
  ]
  return <div className={styles.applicants} role="group" aria-label={title}>
    <div id={contentId}>
      {cases.length > 1 && <p className={styles.lead}>아래 중 하나에 해당하면 신청할 수 있어요.</p>}
      <Cases cases={shown} target={cases.length > 1 ? null : target} open={open} />
      {shown.length < cases.length && <p className={styles.lead}>이 밖에 {cases.length - shown.length}가지 경우가 더 있어요.</p>}
      {(who.length > 0 || (open && limits.length > 0)) && <div className={styles.shared}>
        <b>누구나 갖춰야 하는 조건</b>
        {who.length > 0 && <span>{who.join(' · ')}</span>}
        {open && <Limits limits={limits} />}
      </div>}
      {!open && more.length > 0 && <p className={styles.hint}>{more.join(' ')}</p>}
      {open && <>
        {checks.length > 0 && <div className={styles.shared}>
          <b>함께 확인할 내용</b>
          {checks.map((other) => <span key={other}>{other}</span>)}
        </div>}
        {[...checks, ...cases.flatMap((item) => item.others)].some((item) => item.includes('기준 중위소득')) &&
          <p className={styles.hint}>기준 중위소득은 정부가 해마다 정하는 금액이에요. 가구원 수마다 달라요.</p>}
        {guide.unlinked.length > 0 && <div className={styles.shared}>
          <b>공고문에 함께 적힌 자격</b>
          <span>어느 모집에 해당하는지는 공고문에서 확인해 주세요.</span>
          <Cases cases={guide.unlinked} target={null} open />
        </div>}
        <p className={tableStyles.note}>공고문을 정리한 내용이라 빠지거나 다를 수 있어요. 당첨 순위는 공고문에서 확인해 주세요.</p>
        {onOpenDocument && <Button size="sm" variant="secondary" className={styles.document} onClick={onOpenDocument}>
          {pages.length === 0 ? '공고문에서 확인하기' : `공고문 ${Math.min(...pages)}쪽에서 확인하기`}
        </Button>}
      </>}
    </div>
    <button type="button" className={tableStyles.more} aria-expanded={open} aria-controls={contentId}
      aria-label={`${title} ${open ? '접기' : '자세히 보기'}`} onClick={() => setOpen((value) => !value)}>
      {open ? '접기' : '신청 자격 자세히 보기'}<Icon name="down" size={16} />
    </button>
  </div>
}

/** target은 제목에 이미 적힌 대상 이름이다. 그 이름뿐이면 되풀이하지 않지만, 다른 이름은 그 사람만 신청한다는 뜻이라 꼭 적는다. */
function Cases({ cases, target, open }: { cases: readonly EligibilityApplicant[], target: string | null, open: boolean }) {
  return <ul className={styles.cases}>
    {cases.map(({ names, who, limits, others, unresolved }) => {
      const conditions = who.filter((condition) => !names.includes(condition))
      return <li key={JSON.stringify([names, who, others])}>
        {names.length > 0 && names.join() !== target && <b>{names.join(', ')}</b>}
        {conditions.length > 0 && <span>{conditions.join(' · ')}</span>}
        {unresolved && <span>누가 해당하는지는 아직 정리하지 못했어요. 공고문에서 확인해 주세요.</span>}
        {open && <Limits limits={limits} />}
        {open && others.map((other) => <span key={other}>{other}</span>)}
      </li>
    })}
  </ul>
}

function Limits({ limits }: { limits: readonly EligibilityLimit[] }) {
  if (limits.length === 0) return null
  // 소득·자산·자동차에 똑같이 붙는 설명은 마지막에 한 번만 적는다.
  const repeated = limits.length < 2 ? [] : limits[0].details.filter((detail) => limits.every(({ details }) => details.includes(detail)))
  return <>
    <dl className={styles.limits}>
      {limits.map(({ name, text, details }) => <div key={name}>
        <dt>{name}</dt>
        <dd>{text}{details.filter((detail) => !repeated.includes(detail)).map((detail) => <small key={detail}>{detail}</small>)}</dd>
      </div>)}
    </dl>
    {repeated.map((detail) => <span key={detail} className={styles.hint}>{detail}</span>)}
  </>
}
