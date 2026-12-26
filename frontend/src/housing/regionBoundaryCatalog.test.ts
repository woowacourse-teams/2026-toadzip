import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import points from './regionRepresentativePoints.json'
import { describe, expect, it } from 'vitest'
import { findBoundsByRegionNames, findRegionBoundaryMetadata, findRegionBoundaryName, findRegionBounds, parentRegionCode } from './regionBoundaryCatalog.ts'

describe('bundled region boundary catalog', () => {
  it('finds a parent city and its coordinate-less search districts without a network request', () => {
    const city = findRegionBoundaryMetadata('41110')
    const district = findRegionBoundaryMetadata('41111')
    expect(city?.name).toBe('경기도 수원시')
    expect(district?.name).toBe('경기도 수원시 장안구')
    expect(city?.bounds.southWestLat).toBeLessThanOrEqual(district?.bounds.southWestLat ?? -90)
    expect(city?.bounds.northEastLat).toBeGreaterThanOrEqual(district?.bounds.northEastLat ?? 90)
    expect(district?.path).toMatch(/^\/region-boundaries\/[^/]+\/41111\.geojson$/)
  })
  it('restores Ulleung to its land representative point rather than the offshore bounding-box center', () => {
    expect(findRegionBoundaryMetadata('47940')?.representativePoint).toEqual({
      latitude: 37.50275955, longitude: 130.86686789,
    })
  })
  it('keeps bundled representative points aligned with the server region policy', () => {
    const source = readFileSync(resolve(process.cwd(), '../backend/src/main/resources/map-clustering/representative-points.csv'), 'utf8')
    const expected = Object.fromEntries(source.trim().split('\n').slice(1)
      .map((row) => row.split(','))
      .filter((row) => row[2]?.startsWith('BASIC_REGION:'))
      .map((row) => [row[2]!.slice('BASIC_REGION:'.length), { latitude: Number(row[3]), longitude: Number(row[4]) }]))
    expect(points).toEqual(expected)
  })
  it.each(['41', '99999', '../41110', '', '4111000000'])('does not invent geometry for unsupported code %s', (code) => {
    expect(findRegionBoundaryMetadata(code)).toBeNull()
  })
  it('시·도는 속한 시·군·구를 모두 담고, 읍·면·동은 속한 시·군·구 범위를 쓴다', () => {
    const gyeonggi = findRegionBounds('41')!
    for (const code of ['41800', '41220', '41610']) {
      const district = findRegionBoundaryMetadata(code)!.bounds
      expect(gyeonggi.southWestLat).toBeLessThanOrEqual(district.southWestLat)
      expect(gyeonggi.southWestLng).toBeLessThanOrEqual(district.southWestLng)
      expect(gyeonggi.northEastLat).toBeGreaterThanOrEqual(district.northEastLat)
      expect(gyeonggi.northEastLng).toBeGreaterThanOrEqual(district.northEastLng)
    }
    expect(parentRegionCode('1144010100')).toBe('11440')
    expect(findRegionBounds('1144010100')).toEqual(findRegionBoundaryMetadata('11440')!.bounds)
    expect(parentRegionCode('11440')).toBeNull()
  })
  it('육지에서 먼 섬 때문에 시·도 지도가 바다로 채워지지 않게 한다', () => {
    expect(findRegionBounds('47')!.northEastLng).toBeLessThan(findRegionBoundaryMetadata('47940')!.bounds.southWestLng)
    expect(findRegionBounds('28')!.southWestLng).toBeGreaterThan(findRegionBoundaryMetadata('28720')!.bounds.southWestLng)
  })
  it('지역 이름들을 모두 담는 범위를 찾고 모르는 이름은 건너뛴다', () => {
    const gimcheon = findRegionBoundaryMetadata('47150')!.bounds
    expect(findBoundsByRegionNames(['경상북도 김천시', '없는 지역'])).toEqual(gimcheon)
    const both = findBoundsByRegionNames(['경상북도 김천시', '경상북도 의성군'])!
    expect(both.southWestLng).toBe(gimcheon.southWestLng)
    expect(both.northEastLng).toBeGreaterThan(gimcheon.northEastLng)
    expect(findBoundsByRegionNames(['없는 지역'])).toBeNull()
  })
  it('restores the known name of an unavailable boundary without inventing geometry', () => {
    expect(findRegionBoundaryName('26290')).toBe('부산광역시 남구')
    expect(findRegionBoundaryMetadata('26290')).toBeNull()
    expect(findRegionBoundaryName('99999')).toBeNull()
  })
})
