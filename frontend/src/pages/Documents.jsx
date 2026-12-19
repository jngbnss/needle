import { useEffect, useState } from "react";
import { Link, useLocation } from "react-router-dom";
import { getDocuments } from '../api/documents.js'
import { useAuth } from '../contexts/AuthContext.jsx'
import { canManage } from '../utils/roles.js'
import './Documents.css'
import DocumentIndexStatus from '../components/DocumentIndexStatus.jsx'

function Documents () {
    const { user } = useAuth()
    // 문서 등록 화면에서 넘어왔으면 방금 등록한 파일 이름
    const uploadedName = useLocation().state?.uploadedName
    const [documents, setDocuments] = useState([])
    const [status, setStatus] = useState('loading') // loading | done | error
    const [error, setError] = useState('')
    const [reloadKey, setReloadKey] = useState(0)

    useEffect(() => {
        // 화면을 떠난 뒤 도착한 응답은 무시
        let ignore = false

        getDocuments()
            .then((list) => {
                if (ignore) return
                setDocuments(list)
                setStatus('done')
            })
            .catch((err) => {
                if (ignore) return
                setError(err.message)
                setStatus('error')
            })

        return () => {
            ignore = true
        }
    }, [reloadKey])

    const retry = () => {
        setStatus('loading')
        setReloadKey((key) => key + 1)
    }

    const isManager = canManage(user)

    return (
        <section className="documents">
            <div className="documents-header">
                <h1>문서함</h1>
                {isManager && (
                    <Link to="/documents/new" className="documents-upload-link">
                        문서 등록
                    </Link>
                )}
            </div>
            
            {uploadedName && <p className="documents-success">'{uploadedName}' 문서를 등록했습니다.</p>}
            
            {status === 'loading' && <p role="status">문서를 불러오는 중입니다...</p>}

            {status === 'error' && (
                <div className="documents-error" role="alert">
                    <p>{error}</p>
                    <button type="button" onClick={retry}>다시 시도</button>
                </div>
            )}

            {status === 'done' && documents.length === 0 && (
                <div className="documents-empty">
                    <p>등록된 문서가 없습니다.</p>
                    <p>{isManager ? '문서 등록에서 TXT 문서를 올려주세요.' : '관리자가 문서를 등록하면 여기에 표시됩니다.'}</p>
                </div>
            )}

            {status === 'done' && documents.length > 0 && (
                <>
                    <p className="documents-count">총 {documents.length}개</p>
                    <ul className="documents-list">
                        {documents.map((document) => (
                            <li key={document.id}>
                                <p className="documents-name">
                                    <Link to={`/documents/${document.id}`}>{document.name}</Link>
                                </p>
                                <p className="documents-preview">{document.preview}</p>
                                <DocumentIndexStatus document={document} onUpdated={(updated) => {
                                    setDocuments((current) => current.map((item) => item.id === updated.id ? updated : item))
                                }} />
                            </li>
                        ))}
                    </ul>
                </>
            )}
        </section>
    )
}

export default Documents
