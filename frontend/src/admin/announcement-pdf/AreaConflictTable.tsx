import type { AreaConflict } from './reviewChecks'
import styles from './PdfCorrection.module.css'

/** 전용면적이 다른 연결. 많이 다른 것부터 차이를 함께 보여 반올림 차이와 다른 집을 가려 보게 한다. */
export function AreaConflictTable({ conflicts }: { conflicts: AreaConflict[] }) {
  return <div className={styles.confirmChanges}><div tabIndex={0} role="region" aria-label="전용면적이 다른 연결">
    <table><thead><tr><th>공고 주택형</th><th>공고 전용</th><th>연결할 주택타입</th><th>차이</th></tr></thead>
      <tbody>{conflicts.map((item, index) => <tr key={index}><th scope="row">{item.name}</th><td>{`${item.area}㎡`}</td><td>{`${item.linkedName} · ${item.linkedArea}㎡`}</td><td>{`${item.gap}㎡`}</td></tr>)}</tbody></table></div></div>
}
