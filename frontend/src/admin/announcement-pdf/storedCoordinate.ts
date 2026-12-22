/** 서버는 좌표를 소수 여섯 자리(약 0.1m)까지 받는다. 주소 검색 좌표는 여덟 자리라 맞춰 보낸다. */
export const storedCoordinate = (value: number) => Math.round(value * 1e6) / 1e6
