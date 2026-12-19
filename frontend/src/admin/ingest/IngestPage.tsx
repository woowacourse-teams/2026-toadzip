import { AutoRunCard } from '../operations/AutoRunCard'
import { DataPipelineControl } from './DataPipelineControl'
import { PipelineHistory } from './PipelineHistory'
import styles from './IngestWorkspace.module.css'
import { useRef, useState } from 'react'
import complexStyles from './ComplexIngest.module.css'
import { ComplexIconButton } from './ComplexIconButton'

export function IngestPage({ domain }: { domain: 'complex' | 'announcement' }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [historyOpen, setHistoryOpen] = useState(false)
  const backdropPressed = useRef(false)
  function openHistory() {
    setHistoryOpen(true)
    dialog.current?.showModal()
  }
  function closeHistory() {
    dialog.current?.close()
    setHistoryOpen(false)
  }
  function outsideDialog(element: HTMLDialogElement, x: number, y: number) {
    const bounds = element.getBoundingClientRect()
    return x < bounds.left || x > bounds.right || y < bounds.top || y > bounds.bottom
  }
  return <section className={`admin-registration-page ${styles.page}`}>
    <header className={`admin-registration-heading ${domain === 'complex' ? complexStyles.pageHeading : ''}`}>
      <h1>{domain === 'complex' ? '단지 수집' : '공고 수집'}</h1>
      {domain === 'complex' ? <button type="button" className={complexStyles.historyButton} onClick={openHistory}>실행 이력</button> : null}
    </header>
    {domain === 'announcement' && <AutoRunCard />}
    <DataPipelineControl key={`control-${domain}`} domain={domain} onShowHistory={domain === 'complex' ? openHistory : undefined}
      history={domain === 'announcement' ? <PipelineHistory domain="announcement" /> : undefined} />
    {domain === 'complex' ? <dialog ref={dialog} className={complexStyles.historyDialog} aria-labelledby="complex-history-title"
      onClose={() => { setHistoryOpen(false); backdropPressed.current = false }}
      onPointerDown={event => { backdropPressed.current = event.target === event.currentTarget && outsideDialog(event.currentTarget, event.clientX, event.clientY) }}
      onPointerCancel={() => { backdropPressed.current = false }}
      onClick={event => {
        if (backdropPressed.current && event.target === event.currentTarget && outsideDialog(event.currentTarget, event.clientX, event.clientY)) closeHistory()
        backdropPressed.current = false
      }}>
      <header><h2 id="complex-history-title">실행 이력</h2><ComplexIconButton icon="close" label="이력 닫기" onClick={closeHistory} /></header>
      {historyOpen && <PipelineHistory domain="complex" readOnlyComplex onShowRegistration={closeHistory} />}
    </dialog> : null}
  </section>
}
