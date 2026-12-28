import { Fragment, type ReactNode, type RefObject } from 'react'
import { BookmarkError } from '../../user/bookmarks/BookmarkButton'
import { AgencyLogo } from '../agency/AgencyLogo'
import styles from './DetailPanel.module.css'

/** 붙여 쓴 괄호 앞에서도 줄을 바꿀 수 있어야 닫는 괄호만 다음 줄로 밀리지 않는다. */
function breakableTitle(title: string) {
  return title.split(/(?=\()/).map((part, index) => <Fragment key={index}>{index > 0 && <wbr />}{part}</Fragment>)
}

/** 공고·단지 상세가 함께 쓰는 머리글. 상태, 이름, 기관과 지역·유형 순서로 읽히고 행동은 오른쪽에 둔다. */
export function DetailPanelHeader({ agencyCode, context, badges, titleId, title, alias, address, headingRef, backButton, actions }: {
  readonly agencyCode: string | null
  readonly context: string
  readonly badges: ReactNode
  readonly titleId: string
  readonly title: string
  /** 이름 뒤 괄호로 붙어 온 다른 이름 */
  readonly alias?: string | null
  readonly address?: string | null
  readonly headingRef: RefObject<HTMLHeadingElement | null>
  readonly backButton?: ReactNode
  readonly actions: ReactNode
}) {
  return (
    <>
      <header className={styles.header}>
        {backButton}
        <div className={styles.headerMain}>
          <p className={styles.headerBadges}>{badges}</p>
          <h2 ref={headingRef} id={titleId} tabIndex={-1}>{breakableTitle(title)}{alias && <small>{alias}</small>}</h2>
          <p className={styles.headerContext}><AgencyLogo code={agencyCode} />{context && <span>{context}</span>}</p>
          {address && <p className={styles.headerAddress}>{address}</p>}
        </div>
        <div className={styles.headerActions}>{actions}</div>
      </header>
      <BookmarkError className={styles.headerError} />
    </>
  )
}
