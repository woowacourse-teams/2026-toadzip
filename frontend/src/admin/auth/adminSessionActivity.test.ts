import { afterEach, expect, it, vi } from 'vitest'

afterEach(() => { vi.unstubAllGlobals(); vi.resetModules() })

it('파일을 읽기만 할 때는 탭끼리 잇는 채널을 열지 않아 HTML을 미리 만드는 빌드가 끝난다', async () => {
  const opened = vi.fn()
  vi.stubGlobal('BroadcastChannel', class {
    constructor(name: string) { opened(name) }
    addEventListener() {}
    postMessage() {}
  })
  vi.stubGlobal('fetch', vi.fn(async () => Response.json({})))
  vi.resetModules()
  const { adminFetch } = await import('./adminSessionActivity')
  expect(opened).not.toHaveBeenCalled()

  await adminFetch('/api/admin/announcements')
  await adminFetch('/api/admin/announcements')
  expect(opened).toHaveBeenCalledTimes(1)
})
