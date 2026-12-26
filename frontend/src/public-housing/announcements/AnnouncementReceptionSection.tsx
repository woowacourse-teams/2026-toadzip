import { toHttpUrl } from '../../housing/httpUrl.ts'
import { MISSING_DATA_LABEL } from '../../housing/missingData'
import { formatPhoneNumber } from '../../housing/phoneNumber'
import { shortRegionName } from '../../housing/regionLabel'
import type { HousingAnnouncementDetailReceptionPlace } from './HousingAnnouncementDetailPanel'
import styles from './AnnouncementReceptionSection.module.css'

/** 신청하는 방법별로 어디에 접수하는지 보인다. 방법 안에서 모두 같은 안내와 전화번호는 한 번만 적는다. */
export function AnnouncementReceptionSection({ places }: { readonly places: readonly HousingAnnouncementDetailReceptionPlace[] }) {
  if (places.length === 0) return null
  return <section aria-label="신청 방법" className={styles.section}>
    {groupByMethod(places).map(([method, group]) => {
      const guidance = commonValue(group, (place) => place.guidance)
      const phone = commonValue(group, (place) => formatPhoneNumber(place.phoneNumber))
      return <div key={method} className={styles.method}>
        <h3>{method === MISSING_DATA_LABEL ? '접수처' : `${method} 접수`}</h3>
        {guidance && <p className={styles.guidance}>{guidance}</p>}
        <ul className={styles.places}>
          {group.map((place, index) => {
            const url = toHttpUrl(place.url)
            const ownPhone = phone ? null : formatPhoneNumber(place.phoneNumber)
            return <li key={`${place.name ?? 'place'}-${index}`}>
              <strong>{place.name ?? MISSING_DATA_LABEL}</strong>
              {place.address?.trim() && <span>{shortRegionName(place.address.trim())}</span>}
              {!guidance && place.guidance?.trim() && <span>{place.guidance}</span>}
              {(url || ownPhone) && <p className={styles.links}>
                {url && <a href={url} target="_blank" rel="noreferrer">접수 사이트 열기</a>}
                {ownPhone && <PhoneLink number={ownPhone} />}
              </p>}
            </li>
          })}
        </ul>
        {phone && <p className={styles.links}><PhoneLink number={phone} /></p>}
      </div>
    })}
  </section>
}

function PhoneLink({ number }: { readonly number: string }) {
  return /^[\d-]+$/.test(number) ? <a href={`tel:${number.replaceAll('-', '')}`}>{number}</a> : <span>{number}</span>
}

function groupByMethod(places: readonly HousingAnnouncementDetailReceptionPlace[]) {
  const groups = new Map<string, HousingAnnouncementDetailReceptionPlace[]>()
  for (const place of places) groups.set(place.methodLabel, [...groups.get(place.methodLabel) ?? [], place])
  return [...groups]
}

function commonValue(places: readonly HousingAnnouncementDetailReceptionPlace[], read: (place: HousingAnnouncementDetailReceptionPlace) => string | null) {
  const first = read(places[0])?.trim()
  return first && places.every((place) => read(place)?.trim() === first) ? first : null
}
