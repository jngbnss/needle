import { useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { uploadDocument } from '../api/documents.js'
import { formatFileSize, validateDocumentFile } from '../utils/documentFile.js'
import './DocumentUpload.css'
import { useAuth } from '../contexts/AuthContext.jsx'
import DocumentScopeFields from '../components/DocumentScopeFields.jsx'

// 서버가 400의 이유를 알려주지 않아서, 흔한 원인을 함께 안내
const INVALID_FILE_HINT = 'UTF-8로 저장된 TXT 파일인지 확인해주세요.'
// 연결이 끊기면 저장됐는지 알 수 없으므로 자동 재시도하지 않고 확인을 안내
const CHECK_SAVED_HINT = '문서함에서 저장 여부를 확인한 뒤 다시 시도해주세요.'

function errorMessage(err) {
    if (err.status === 400) return `${err.message} ${INVALID_FILE_HINT}`
    if (err.status === 0 || err.status >= 502) return `${err.message} ${CHECK_SAVED_HINT}`
    return err.message
}

function DocumentUpload() {
    const navigate = useNavigate()
    const { user } = useAuth()
    const [scope, setScope] = useState({ visibility: user.role === 'ADMIN' ? 'COMPANY' : 'DEPARTMENT', departmentId: '' })
    const [file, setFile] = useState(null)
    const [error, setError] = useState('')
    const [isUploading, setIsUploading] = useState(false)

    const handleFileChange = (e) => {
        const selected = e.target.files[0] ?? null
        setFile(selected)
        setError(selected ? validateDocumentFile(selected) : '')
    }

    const handleSubmit = async (e) => {
        e.preventDefault()
        if (isUploading) return

        const message = validateDocumentFile(file)
        if (message) {
            setError(message)
            return
        }

        setIsUploading(true)
        setError('')

        try {
            const document = await uploadDocument(file, scope)
            navigate('/documents', { state: { uploadedName: document.name } })
        } catch (err) {
            setError(errorMessage(err))
            setIsUploading(false)
        }
    }

    return (
        <section className="upload">
            <h1>문서 등록</h1>
            <ul className="upload-rules">
                <li>UTF-8로 저장된 TXT 파일만 등록할 수 있습니다.</li>
                <li>파일 크기는 1MB 이하여야 하며, 빈 파일은 등록할 수 없습니다.</li>
            </ul>

            <form className="upload-form" onSubmit={handleSubmit} noValidate>
                <DocumentScopeFields admin={user.role === 'ADMIN'} scope={scope} onChange={setScope} disabled={isUploading} />
                <label htmlFor="document-file">파일 선택</label>
                <input
                    id="document-file"
                    type="file"
                    accept=".txt,text/plain"
                    onChange={handleFileChange}
                    disabled={isUploading}
                />
                {file && (
                    <p className="upload-file-info">
                        {file.name} · {formatFileSize(file.size)}
                    </p>
                )}
                {error && <p className="upload-error" role="alert">{error}</p>}
                {isUploading && <p role="status">문서를 저장한 뒤 AI 검색을 준비합니다. 잠시 기다려주세요.</p>}

                <div className="upload-actions">
                    <Link to="/documents">취소</Link>
                    <button type="submit" disabled={isUploading}>
                        {isUploading ? '등록 중...' : '등록'}
                    </button>
                </div>
            </form>
        </section>
    )
}

export default DocumentUpload
