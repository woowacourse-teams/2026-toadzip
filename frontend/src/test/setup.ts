import '@testing-library/jest-dom/vitest'
import { cleanup, configure } from '@testing-library/react'
import { afterEach } from 'vitest'

// jsdom lacks native modal dialog methods. Focus trapping and layout are checked in a browser.
Object.defineProperty(HTMLDialogElement.prototype, 'showModal', {
  configurable: true,
  value(this: HTMLDialogElement) { this.open = true },
})
Object.defineProperty(HTMLDialogElement.prototype, 'close', {
  configurable: true,
  value(this: HTMLDialogElement) { this.open = false },
})

// 검색 결과는 평소 0.3초면 나오지만, 전체 테스트를 함께 돌리면 1.5초까지 걸려 기본값 1초를 넘는다.
configure({ asyncUtilTimeout: 3_000 })

afterEach(cleanup)
