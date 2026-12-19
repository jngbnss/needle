import { describe, it, expect, vi, beforeEach } from 'vitest'
import { getDocuments, getDocument, uploadDocument, indexDocument, replaceDocument, deleteDocument, changeDocumentAccess, toDocument } from './documents.js'
import { request } from './client.js'

vi.mock('./client.js', () => ({ request: vi.fn() }))

describe('toDocument', () => {
    it('서버 응답을 화면용 이름으로 바꾼다', () => {
        expect(toDocument({ id: 1, filename: 'guide.txt', content: '입사 안내' })).toEqual({
            id: 1,
            name: 'guide.txt',
            content: '입사 안내',
            preview: '입사 안내',
        })
    })

    it('미리보기는 줄바꿈과 연속 공백을 한 칸으로 줄인다', () => {
        expect(toDocument({ id: 1, filename: 'a.txt', content: '  첫 줄\n\n둘째   줄  ' }).preview).toBe('첫 줄 둘째 줄')
    })

    it('미리보기는 100자까지만 보여주고 말줄임표를 붙인다', () => {
        const { preview } = toDocument({ id: 1, filename: 'a.txt', content: '가'.repeat(150) })

        expect(preview).toBe(`${'가'.repeat(100)}…`)
    })

    it('이모지가 잘려서 깨지지 않게 글자 단위로 자른다', () => {
        const { preview } = toDocument({ id: 1, filename: 'a.txt', content: '😀'.repeat(101) })

        expect(preview).toBe(`${'😀'.repeat(100)}…`)
    })

    it('본문이 없으면 빈 미리보기로 둔다', () => {
        expect(toDocument({ id: 1, filename: 'a.txt' }).preview).toBe('')
    })
})

describe('getDocuments', () => {
    beforeEach(() => {
        vi.clearAllMocks()
    })

    it('/documents에서 목록을 불러와 화면용으로 바꾼다', async () => {
        request.mockResolvedValue([
            { id: 1, filename: 'a.txt', content: 'A' },
            { id: 2, filename: 'b.txt', content: 'B' },
        ])

        const documents = await getDocuments()

        expect(request).toHaveBeenCalledWith('/documents')
        expect(documents.map((doc) => doc.name)).toEqual(['a.txt', 'b.txt'])
    })

    it('문서가 없으면 빈 배열을 돌려준다', async () => {
        request.mockResolvedValue([])

        await expect(getDocuments()).resolves.toEqual([])
    })

    it('서버 에러는 그대로 넘긴다', async () => {
        const error = Object.assign(new Error('로그인이 필요합니다.'), { status: 401 })
        request.mockRejectedValue(error)

        await expect(getDocuments()).rejects.toBe(error)
    })
})

describe('getDocument', () => {
    beforeEach(() => vi.resetAllMocks())

    it('문서 번호로 상세 내용을 조회한다', async () => {
        request.mockResolvedValue({ id: 1, filename: 'guide.txt', content: '입사 안내' })
        await expect(getDocument(1)).resolves.toMatchObject({ id: 1, name: 'guide.txt', content: '입사 안내' })
        expect(request).toHaveBeenCalledWith('/documents/1')
    })

    it('없는 문서 오류는 화면으로 전달한다', async () => {
        const error = Object.assign(new Error('문서를 찾을 수 없습니다.'), { status: 404 })
        request.mockRejectedValue(error)
        await expect(getDocument(99)).rejects.toBe(error)
    })
})

describe('uploadDocument', () => {
    beforeEach(() => {
        vi.clearAllMocks()
    })

    it('파일을 FormData의 file 칸에 담아 POST로 보낸다', async () => {
        request.mockResolvedValue({ id: 3, filename: 'guide.txt', content: '안내' })
        const file = new File(['안내'], 'guide.txt', { type: 'text/plain' })

        const document = await uploadDocument(file)

        const [path, options] = request.mock.calls[0]
        expect(path).toBe('/documents')
        expect(options.method).toBe('POST')
        expect(options.body).toBeInstanceOf(FormData)
        expect(options.body.get('file')).toBe(file)
        expect(document).toMatchObject({ id: 3, name: 'guide.txt' })
    })

    it('업로드 실패는 그대로 넘긴다', async () => {
        const error = Object.assign(new Error('이 기능을 사용할 권한이 없습니다.'), { status: 403 })
        request.mockRejectedValue(error)

        await expect(uploadDocument(new File(['a'], 'a.txt'))).rejects.toBe(error)
    })
})

describe('검색 준비 요청', () => {
    beforeEach(() => vi.resetAllMocks())
    it('POST로 재시도하고 처리 상태·버전을 화면에 전달한다', async () => {
        request.mockResolvedValue({ id: 1, filename: 'guide.txt', content: '본문',
            indexStatus: 'COMPLETED', documentVersion: 1, indexErrorCode: null })
        await expect(indexDocument(1)).resolves.toMatchObject({ indexStatus: 'COMPLETED', documentVersion: 1 })
        expect(request).toHaveBeenCalledWith('/documents/1/index', { method: 'POST' })
    })
})

describe('문서 버전·공개 범위 요청', () => {
    beforeEach(() => vi.resetAllMocks())
    it('수정과 삭제에 현재 버전을 포함한다', async () => {
        request.mockResolvedValue({ id: 1, filename: 'a.txt', content: '본문' })
        const file = new File(['새 본문'], 'a.txt')
        await replaceDocument(1, 2, file)
        expect(request.mock.calls[0][0]).toBe('/documents/1?expectedVersion=2')
        expect(request.mock.calls[0][1].method).toBe('PUT')
        expect(request.mock.calls[0][1].body.get('file')).toBe(file)
        await deleteDocument(1, 2)
        expect(request).toHaveBeenLastCalledWith('/documents/1?expectedVersion=2', { method: 'DELETE' })
    })
    it('공개 범위 요청에 버전과 부서를 전달한다', async () => {
        request.mockResolvedValue({ id: 1, filename: 'a.txt', content: '본문' })
        await changeDocumentAccess(1, 2, { visibility: 'DEPARTMENT', departmentId: '10' })
        expect(request).toHaveBeenCalledWith('/documents/1/access', { method: 'PATCH', body: {
            expectedVersion: 2, visibility: 'DEPARTMENT', departmentId: 10,
        } })
    })
})
