import { useMyPageReturnState } from './mypageNavigation'
import { Link } from 'react-router'
import { MapReturnLink } from '../../MapReturnLink'
import { Icon } from '../../design-system/components/Icon'
import styles from './MyPageReturn.module.css'

export function PageReturnLink() {
  const state = useMyPageReturnState()
  return state ? <Link className={styles.back} to={state.mypageReturn} aria-label="마이페이지로 돌아가기" title="마이페이지로 돌아가기">
    <Icon name="close" />
  </Link> : <MapReturnLink />
}
