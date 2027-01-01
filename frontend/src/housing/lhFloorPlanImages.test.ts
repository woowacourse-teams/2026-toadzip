import { existsSync, readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, it } from 'vitest'

const IMAGES = join(process.cwd(), 'public/floor-plans/lh')
const CATALOG = join(process.cwd(), '../backend/src/main/resources/floor-plans/lh-public-rental.csv')

it('서버가 안내하는 LH 평면도 그림과 내보내는 그림이 같다', () => {
  const listed = readFileSync(CATALOG, 'utf8').trim().split('\n').slice(1).map((line) => line.split(',')[3])

  expect(listed.length).toBeGreaterThan(0)
  expect(listed.filter((image) => !existsSync(join(IMAGES, image)))).toEqual([])
  expect(readdirSync(IMAGES).filter((image) => !listed.includes(image))).toEqual([])
})
