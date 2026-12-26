import { expect, it } from 'vitest'
import { pageBehind } from './pageBehind'

const state = (pathname: string) => ({ pageBehind: { pathname, search: '?mapZoom=12', hash: '', key: 'k', state: null } })

it.each(['/explore', '/complexes/17', '/announcements/201', '/regions/28200', '/mypage/bookmarks'])('%s는 남겨 둔 채 그 위에 의견 보내기와 로그인을 연다', (pathname) => {
  expect(pageBehind(state(pathname))?.pathname).toBe(pathname)
})

it.each(['/admin', '/regions/2820', '/complexes'])('%s는 뒤에 남기지 않는다', (pathname) => {
  expect(pageBehind(state(pathname))).toBeNull()
})
