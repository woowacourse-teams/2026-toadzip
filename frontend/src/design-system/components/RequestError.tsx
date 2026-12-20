import { Button } from './Button'
import { Icon } from './Icon'
import styles from './RequestError.module.css'

export function RequestError({ title, onRetry, retryLabel = '다시 시도' }: {
  readonly title: string; readonly onRetry: () => void; readonly retryLabel?: string
}) {
  return <div className={styles.error} role="alert"><div><strong>{title}</strong><p>잠시 후 다시 시도해 주세요.</p></div><Button onClick={onRetry}><Icon name="reset" />{retryLabel}</Button></div>
}
