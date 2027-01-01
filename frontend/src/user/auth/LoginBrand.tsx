import { useState } from 'react'
import { hasLoginHandoff } from '../conditions/conditionStorage'
import styles from './LoginBrand.module.css'

export function LoginBrand({ descriptionId }: { readonly descriptionId?: string }) {
  // 내 조건을 적고 로그인하러 온 사람에게는 적은 내용이 이어진다고 알린다. 닫을 때 입력을 비우므로 열 때 한 번만 본다.
  const [comparing] = useState(() => hasLoginHandoff())
  return <div className={styles.brand}>
    <div className={styles.brandLockup}>
      <img src="/logo-bok-search.svg" alt="" width="52" height="52" />
      <p className={styles.brandName}>공공주택 복덕방</p>
    </div>
    <p id={descriptionId} className={styles.value}><strong>{comparing
      ? <>로그인하면 입력한 조건으로<br />바로 비교해 드려요.</>
      : <>관심있는 공고를 저장하고<br />새 소식을 받아보세요.</>}</strong></p>
  </div>
}
