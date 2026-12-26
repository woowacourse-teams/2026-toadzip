import { agencyLabel, agencySymbol } from '../../housing/agencyLabel'
import styles from './AgencyLogo.module.css'

/** 어느 기관의 집인지 알리는 작은 공식 로고. 로고가 없는 기관은 이름을 글로 적으므로(agencyLabelBesideLogo) 아무것도 두지 않는다. */
export function AgencyLogo({ code }: { readonly code: string | null | undefined }) {
  const symbol = agencySymbol(code)
  return symbol && <img className={styles.logo} src={symbol.src} width={symbol.width} height={symbol.height} alt={agencyLabel(code) ?? ''} draggable={false} />
}
