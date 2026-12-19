import { request } from './client.js'

const PREVIEW_LENGTH = 100

// 서버 응답 -> 화면용 이름. 서버 필드가 바뀌거나 추가되면 여기만 고치면 됨
export function toDocument(data) {
    const content = data.content ?? ''
    const oneLine = content.replace(/\s+/g, ' ').trim()
    const chars = Array.from(oneLine)

    return {
        id: data.id,
        name: data.filename,
        content,
        preview: chars.length > PREVIEW_LENGTH ? `${chars.slice(0, PREVIEW_LENGTH).join('')}…` : oneLine,
        ...(data.indexStatus !== undefined && {
            indexStatus: data.indexStatus,
            documentVersion: data.documentVersion,
            indexErrorCode: data.indexErrorCode,
        }),
        ...(data.visibility !== undefined && {
            visibility: data.visibility,
            departmentId: data.departmentId,
            canManage: data.canManage,
        }),
    }
}

export async function getDocuments() {
    const data = await request('/documents')
    return data.map(toDocument)
}

export async function getDocument(id) {
    const data = await request(`/documents/${encodeURIComponent(id)}`)
    return toDocument(data)
}

export async function indexDocument(id) {
    const data = await request(`/documents/${encodeURIComponent(id)}/index`, { method: 'POST' })
    return toDocument(data)
}

export async function uploadDocument(file, scope) {
    const formData = new FormData()
    formData.append('file', file)
    if (scope?.visibility) formData.append('visibility', scope.visibility)
    if (scope?.visibility === 'DEPARTMENT' && scope.departmentId) formData.append('departmentId', scope.departmentId)

    const data = await request('/documents', { method: 'POST', body: formData })
    return toDocument(data)
}

export async function replaceDocument(id, version, file) {
    const formData = new FormData()
    formData.append('file', file)
    const data = await request(`/documents/${id}?expectedVersion=${version}`, { method: 'PUT', body: formData })
    return toDocument(data)
}

export async function changeDocumentAccess(id, expectedVersion, scope) {
    const data = await request(`/documents/${id}/access`, { method: 'PATCH', body: {
        expectedVersion, visibility: scope.visibility,
        departmentId: scope.visibility === 'DEPARTMENT' && scope.departmentId ? Number(scope.departmentId) : null,
    } })
    return toDocument(data)
}

export function deleteDocument(id, expectedVersion) {
    return request(`/documents/${id}?expectedVersion=${expectedVersion}`, { method: 'DELETE' })
}
