export const MAX_DOCUMENT_SIZE = 1024 * 1024

export function formatFileSize(bytes) {
    if (bytes < 1024) return `${bytes} B`
    if (bytes < MAX_DOCUMENT_SIZE) return `${(bytes / 1024).toFixed(1)} KB`
    return `${(bytes / MAX_DOCUMENT_SIZE).toFixed(1)} MB`     
}

// 서버 (DoxumentService)와 같은 기준으로 업로드 전에 미리 검사
export function validateDocumentFile(file) {
    if (!file) {
        return '업로드할 파일을 선택해주세요.'
    }
    const name = file.name.toLowerCase()
    if (!name.endsWith('.txt') || name.length <= 4) {
        return 'TXT 파일만 업로드할 수 있습니다.'
    }
    if (file.size === 0) {
        return '빈 파일은 업로드할 수 없습니다.'
    }
    if (file.size > MAX_DOCUMENT_SIZE) {
        return '파일은 1MB 이하여야 합니다.'
    }
    return ''
}
