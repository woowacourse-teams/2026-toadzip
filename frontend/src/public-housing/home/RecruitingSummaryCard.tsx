import { Icon } from '../../design-system/components/Icon'
import { applicationNotice } from '../../housing/applicationNotice.ts'
import type { PublicHousingRepository } from '../../housing/publicHousingRepository.ts'
import { useNearestRecruitment } from './useNearestRecruitment'
import styles from './RecruitingSummaryCard.module.css'

/** 모바일 지도 첫 화면에서 지금 신청할 수 있는 공고가 있다는 것과 가장 급한 날짜를 먼저 알린다. */
export function RecruitingSummaryCard({ hidden = false, repository, onBrowse }: {
  /** 공고 목록을 보는 동안 감춰 두면, 지도로 돌아왔을 때 다시 묻지 않고 바로 보인다. */
  readonly hidden?: boolean
  readonly repository: PublicHousingRepository
  readonly onBrowse: () => void
}) {
  const { nearest, totalCount, applyingCount } = useNearestRecruitment(repository)
  if (!nearest || !totalCount) return null
  const applying = nearest.applicationStatus === 'APPLYING'
  const { schedule, urgent } = applicationNotice(applying ? 'APPLYING' : 'BEFORE_APPLICATION',
    applying ? nearest.applicationEndAt : nearest.applicationStartAt, nearest.dDay)
  // 접수 시작이 더 가까우면 그 날짜만 보고 지금 신청할 수 있는 공고가 없다고 여기기 쉽다.
  const lead = applyingCount === 0 ? '가장 빠른 일정은'
    : `접수중 ${applyingCount.toLocaleString('ko-KR')}건, ${applying ? '첫 마감은' : '다음 접수는'}`
  const date = applyingCount === 0 ? schedule : schedule?.replace(/ 접수 (?:마감|시작)$/, '')
  return (
    <button type="button" className={styles.card} hidden={hidden} data-recruiting-card data-map-bottom-card={hidden ? undefined : true} onClick={onBrowse}>
      <span>
        <strong>모집중인 공고 {totalCount.toLocaleString('ko-KR')}건 보기</strong>
        {nearest.dDay !== null && date && <small>{lead} <em data-urgent={urgent || undefined}>{date}</em>이에요</small>}
      </span>
      <Icon name="right" size={20} />
    </button>
  )
}
