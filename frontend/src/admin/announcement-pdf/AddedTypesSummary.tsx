import type { SheetHousingType, SupplySheet } from '../supply/supplySheet'
import { countText, moneyText } from './typeSupply'
import styles from './PdfCorrection.module.css'

/** 새로 추가하는 주택형. 값마다 한 줄이면 큰 공고에서 수천 줄이 되므로 주택형마다 한 줄로 보인다. */
export function AddedTypesSummary({ sheet, types }: { sheet: SupplySheet; types: SheetHousingType[] }) {
  if (!types.length) return null
  return <div className={styles.confirmChanges}><strong>{`새로 추가하는 주택형 ${types.length}개`}</strong>
    <div className={styles.tableScroll} tabIndex={0} role="region" aria-label="새로 추가하는 주택형"><table><thead><tr><th>주택형</th><th>연결 단지</th><th>전용면적</th><th>모집</th><th>보증금 (원)</th><th>월 임대료 (원)</th></tr></thead>
      <tbody>{types.map(type => <tr key={type.key}><th scope="row">{`${type.complexName} · ${type.name || '이름 없음'}`}</th><td>{type.housingComplexName ?? '없음'}</td><td>{type.exclusiveArea === null ? '없음' : `${type.exclusiveArea}㎡`}</td>
        <td>{countText(sheet, type) ?? '없음'}</td><td>{moneyText(sheet, type, 'rentalDeposit')}</td><td>{moneyText(sheet, type, 'monthlyRent')}</td></tr>)}</tbody></table></div></div>
}
