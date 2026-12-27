import { useCallback, useEffect, useRef } from 'react'
import { cancelExtraction, OtherPdfJobError, rememberedJob, type ExtractionOptions } from './extractionApi'

/** 기다리는 동안 화면에 알릴 일. failed의 cause는 남겨 둔 작업이 지금 PDF의 것이 아니어서 조용히 넘길 때 null이다. */
type ExtractionReport<T> = {
  notice: (message: string | null) => void
  job: (jobId: number) => void
  done: (result: T, signal: AbortSignal) => void
  failed: (cause: unknown) => void
}

/**
 * 공고 하나의 추출 작업을 기다린다. 호출마다 비용이 들므로 작업 번호를 탭에 남겨, 화면을 떠났다 돌아와도 다시 부르지 않고 이어 붙게 한다.
 * 번호는 작업이 끝났을 때만 지운다. 화면을 떠나거나 stop으로 기다리기를 멈춘 것은 작업이 끝난 것이 아니므로 남긴다.
 * 새로 기다리기 시작하면 앞선 기다림을 멈추고, 멈춘 기다림은 늦게 끝나도 화면에 알리지 않는다.
 */
export function useExtractionRun(id: string) {
  const active = useRef<AbortController | null>(null)
  const stop = useCallback(() => active.current?.abort(), [])
  useEffect(() => stop, [stop])

  const start = useCallback(<T,>(begin: (signal: AbortSignal, options: Pick<ExtractionOptions, 'onNotice' | 'onJob'>) => Promise<T>, report: ExtractionReport<T>) => {
    active.current?.abort()
    const controller = new AbortController(), { signal } = controller
    active.current = controller
    const whileActive = <A,>(action: (value: A) => void) => (value: A) => { if (!signal.aborted) action(value) }
    void begin(signal, { onNotice: whileActive(report.notice), onJob: whileActive(jobId => { rememberedJob.set(id, jobId); report.job(jobId) }) })
      .then(whileActive(result => { rememberedJob.clear(id); report.done(result, signal) }))
      .catch(whileActive(cause => { rememberedJob.clear(id); report.failed(cause instanceof OtherPdfJobError ? null : cause) }))
  }, [id])

  /**
   * 작업을 서버에서 끝내고 기다림을 멈춘 뒤 멈춘 이유를 돌려준다. 그사이 끝난 작업이면 null이고, 기다리던 결과를 그대로 받는다.
   * 응답을 기다리는 사이 다른 기다림이 시작됐으면 늦은 응답이 그것을 끊거나 덮지 않게 null을 돌려준다.
   */
  const cancel = useCallback(async (jobId: number): Promise<string | null> => {
    const run = active.current
    const current = () => run !== null && active.current === run && !run.signal.aborted
    try {
      const message = await cancelExtraction(id, jobId)
      if (message === null || !current()) return null
      run!.abort(); rememberedJob.clear(id)
      return message
    } catch (cause) {
      if (!current()) return null
      throw cause
    }
  }, [id])

  return { start, cancel, stop }
}
