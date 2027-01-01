const SHORT_PROVINCE_NAMES = [
  ['서울특별시', '서울'], ['전남광주통합특별시', '전남광주'], ['부산광역시', '부산'], ['대구광역시', '대구'],
  ['인천광역시', '인천'], ['대전광역시', '대전'], ['울산광역시', '울산'], ['세종특별자치시', '세종'],
  ['경기도', '경기'], ['충청북도', '충북'], ['충청남도', '충남'], ['경상북도', '경북'], ['경상남도', '경남'],
  ['제주특별자치도', '제주'], ['강원특별자치도', '강원'], ['전북특별자치도', '전북'],
] as const

/** 앞의 시·도 이름을 '경기', '전북'처럼 줄인다. 모르는 이름은 그대로 둔다. */
export function shortRegionName(name: string) {
  const province = SHORT_PROVINCE_NAMES.find(([full]) => name === full || name.startsWith(`${full} `))
  return province ? `${province[1]}${name.slice(province[0].length)}` : name
}

/** 여러 지역은 첫 지역과 나머지 시·군·구 수로 줄인다. 지역이 없으면 null. */
export function regionSummary(names: readonly string[]) {
  const regions = names.map((name) => name.trim()).filter(Boolean)
  if (regions.length === 0) return null
  const first = shortRegionName(regions[0])
  return regions.length === 1 ? first : `${first} 외 ${regions.length - 1}개 지역`
}

/** 주소의 시·군·구 이름. '경기도 수원시 장안구 …'는 '수원시 장안구'. 주소를 모르거나 시·군·구가 없으면 null */
export function districtOfAddress(address: string | null) {
  const [, district, ward] = address?.trim().split(/\s+/) ?? []
  if (!district || !/[시군구]$/.test(district)) return null
  return district.endsWith('시') && ward?.endsWith('구') ? `${district} ${ward}` : district
}
