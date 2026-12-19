import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useAuth } from '../contexts/AuthContext.jsx'
import { replaceDocument, changeDocumentAccess, deleteDocument } from '../api/documents.js'
import { validateDocumentFile } from '../utils/documentFile.js'
import DocumentScopeFields from './DocumentScopeFields.jsx'

export default function DocumentManagement({ document, onUpdated }) {
    const { user } = useAuth()
    const navigate = useNavigate()
    const [file, setFile] = useState(null)
    const [scope, setScope] = useState({ visibility: document.visibility || 'COMPANY', departmentId: document.departmentId || '' })
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState('')
    const [confirmDelete, setConfirmDelete] = useState(false)
    if (!document.canManage) return null

    async function run(action) {
        if (busy) return
        setBusy(true)
        setError('')
        try {
            if (action === 'replace') {
                const message = validateDocumentFile(file)
                if (message) { setError(message); return }
                onUpdated(await replaceDocument(document.id, document.documentVersion, file))
            } else if (action === 'access') {
                onUpdated(await changeDocumentAccess(document.id, document.documentVersion, scope))
            } else {
                await deleteDocument(document.id, document.documentVersion)
                navigate('/documents', { replace: true })
            }
        } catch (err) {
            setError(err.message)
        } finally {
            setBusy(false)
        }
    }

    return <section aria-label="문서 관리">
        <h2>문서 관리</h2>
        <p>수정하면 버전이 올라가며 검색 준비가 완료될 때까지 구버전은 검색하지 않습니다.</p>
        <label>새 버전 TXT 파일 <input type="file" accept=".txt,text/plain" disabled={busy}
            onChange={(event) => setFile(event.target.files[0] || null)} /></label>
        <button type="button" disabled={busy || !file} onClick={() => run('replace')}>새 버전 등록</button>
        <DocumentScopeFields admin={user.role === 'ADMIN'} scope={scope} onChange={setScope} disabled={busy} />
        <button type="button" disabled={busy} onClick={() => run('access')}>공개 범위 변경</button>
        <button type="button" disabled={busy} onClick={() => setConfirmDelete(true)}>문서 삭제</button>
        {confirmDelete && <div>
            <p>문서를 삭제하면 목록·조회·AI 검색에서 제외됩니다. 삭제할까요?</p>
            <button type="button" disabled={busy} onClick={() => run('delete')}>삭제 확인</button>
            <button type="button" disabled={busy} onClick={() => setConfirmDelete(false)}>삭제 취소</button>
        </div>}
        {busy && <p role="status">처리 중입니다. 검색 준비를 포함하면 시간이 걸릴 수 있습니다.</p>}
        {error && <p role="alert">{error}</p>}
    </section>
}
