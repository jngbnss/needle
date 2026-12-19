import { useEffect, useRef, useState } from 'react'
import { getDocument, indexDocument } from '../api/documents.js'
import { useAuth } from '../contexts/AuthContext.jsx'
import { canManage } from '../utils/roles.js'

const LABELS = {
    PENDING: '검색 준비 대기',
    PROCESSING: '검색 준비 중',
    COMPLETED: '검색 준비 완료',
    FAILED: '검색 준비 실패',
}

export default function DocumentIndexStatus({ document, onUpdated }) {
    const { user } = useAuth()
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState('')
    const active = useRef(true)
    useEffect(() => {
        active.current = true
        return () => { active.current = false }
    }, [])
    if (!document.indexStatus) return null

    async function run(retry) {
        if (busy) return
        setBusy(true)
        setError('')
        try {
            const updated = retry ? await indexDocument(document.id) : await getDocument(document.id)
            if (active.current) onUpdated(updated)
        } catch (err) {
            if (!active.current) return
            setError(err.message)
            if (retry) {
                try {
                    const updated = await getDocument(document.id)
                    if (active.current) onUpdated(updated)
                } catch { /* 기존 상태 유지 */ }
            }
        } finally {
            if (active.current) setBusy(false)
        }
    }

    return <div>
        <p>{LABELS[document.indexStatus] || '검색 상태 확인 필요'}</p>
        {document.indexStatus === 'FAILED' && <p>문서는 저장되어 있습니다. AI 검색 준비만 다시 시도해주세요.</p>}
        {document.indexStatus === 'PROCESSING' && <p>처리가 15분 이상 중단되면 다시 시도할 수 있습니다.</p>}
        <button type="button" disabled={busy} onClick={() => run(false)}
            aria-label={`${document.name} 상태 새로고침`}>상태 새로고침</button>
        {(document.canManage ?? canManage(user)) && document.indexStatus !== 'COMPLETED' &&
            <button type="button" disabled={busy} onClick={() => run(true)}
                aria-label={`${document.name} 검색 준비 재시도`}>{busy ? '확인 중...' : '검색 준비 재시도'}</button>}
        {error && <p role="alert">{error}</p>}
    </div>
}
