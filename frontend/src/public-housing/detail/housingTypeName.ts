/** 면적을 모를 때 '30'처럼 숫자뿐인 주택형 이름은 면적이나 층으로 읽히므로 이름임을 밝힌다. */
export function typeNameWithoutArea(type: string) {
  return /^\d+$/.test(type) ? `${type}타입` : type
}
