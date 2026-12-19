import { useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { getDocument } from '../api/documents.js'
import './DocumentDetail.css'
import DocumentIndexStatus from '../components/DocumentIndexStatus.jsx'
import DocumentManagement from '../components/DocumentManagement.jsx'

function DocumentDetail() {
    const { id } = useParams()
    return <DocumentDetailContent key={id} id={id} />
}

function DocumentDetailContent({ id }) {
    const [document, setDocument] = useState(null)
    const [status, setStatus] = useState('loading')
    const [error, setError] = useState('')
    const [reloadKey, setReloadKey] = useState(0)

    useEffect(() => {
        let ignore = false
        getDocument(id).then((data) => {
            if (ignore) return
            setDocument(data)
            setStatus('done')
        }).catch((err) => {
            if (ignore) return
            setError(err.message)
            setStatus('error')
        })
        return () => { ignore = true }
    }, [id, reloadKey])

    function retry() {
        setError('')
        setStatus('loading')
        setReloadKey((value) => value + 1)
    }

    return <section className="document-detail">
        <Link to="/documents">문서함으로 돌아가기</Link>
        {status === 'loading' && <p role="status">문서를 불러오는 중입니다...</p>}
        {status === 'error' && <div role="alert">
            <p>{error}</p>
            <button type="button" onClick={retry}>다시 시도</button>
        </div>}
        {status === 'done' && <>
            <h1>{document.name}</h1>
            {document.visibility && <p>버전 {document.documentVersion} · {document.visibility === 'COMPANY' ? '전사 공개' : '부서 전용'}</p>}
            <DocumentIndexStatus document={document} onUpdated={setDocument} />
            <div className="document-detail-content">{document.content}</div>
            <DocumentManagement key={`${document.id}:${document.documentVersion}`} document={document} onUpdated={setDocument} />
        </>}
    </section>
}

export default DocumentDetail
