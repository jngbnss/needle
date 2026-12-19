import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Routes, Route } from 'react-router-dom'
import DocumentManagement from './DocumentManagement.jsx'
import { replaceDocument, changeDocumentAccess, deleteDocument } from '../api/documents.js'
import { useAuth } from '../contexts/AuthContext.jsx'

vi.mock('../contexts/AuthContext.jsx', () => ({ useAuth: vi.fn() }))
vi.mock('../api/documents.js', () => ({ replaceDocument: vi.fn(), changeDocumentAccess: vi.fn(), deleteDocument: vi.fn() }))
vi.mock('../api/auth.js', () => ({ getSignupDepartments: vi.fn().mockResolvedValue([{ id: 10, name: '개발팀' }]) }))
const document = { id: 1, name: 'guide.txt', documentVersion: 2, visibility: 'DEPARTMENT', departmentId: 10, canManage: true }

beforeEach(() => {
    vi.clearAllMocks()
    useAuth.mockReturnValue({ user: { role: 'MANAGER' } })
})

function mount(doc = document, update = vi.fn()) {
    return render(<MemoryRouter initialEntries={['/documents/1']}><Routes>
        <Route path="/documents/1" element={<DocumentManagement document={doc} onUpdated={update} />} />
        <Route path="/documents" element={<p>문서 목록</p>} />
    </Routes></MemoryRouter>)
}

describe('문서 권한·버전·삭제 화면', () => {
    it('관리할 수 없는 문서에는 관리 기능이 없다', () => {
        mount({ ...document, canManage: false })
        expect(screen.queryByRole('button', { name: '문서 삭제' })).not.toBeInTheDocument()
    })

    it('새 파일 등록에 현재 버전을 전달한다', async () => {
        const update = vi.fn()
        replaceDocument.mockResolvedValue({ ...document, documentVersion: 3 })
        const user = userEvent.setup()
        mount(document, update)
        const file = new File(['새 내용'], 'new.txt', { type: 'text/plain' })
        await user.upload(screen.getByLabelText('새 버전 TXT 파일'), file)
        await user.click(screen.getByRole('button', { name: '새 버전 등록' }))
        expect(replaceDocument).toHaveBeenCalledWith(1, 2, file)
        expect(update).toHaveBeenCalledWith(expect.objectContaining({ documentVersion: 3 }))
    })

    it('삭제 확인 전에는 요청하지 않고, 확인 후 현재 버전으로 삭제한다', async () => {
        deleteDocument.mockResolvedValue(null)
        const user = userEvent.setup()
        mount()
        await user.click(screen.getByRole('button', { name: '문서 삭제' }))
        expect(deleteDocument).not.toHaveBeenCalled()
        await user.click(screen.getByRole('button', { name: '삭제 확인' }))
        expect(deleteDocument).toHaveBeenCalledWith(1, 2)
        await screen.findByText('문서 목록')
    })

    it('버전 충돌은 안내하고 수정 결과로 덮어쓰지 않는다', async () => {
        const update = vi.fn()
        changeDocumentAccess.mockRejectedValue(Object.assign(new Error('새로고침 후 다시 시도해주세요.'), { status: 409 }))
        const user = userEvent.setup()
        mount(document, update)
        await user.click(screen.getByRole('button', { name: '공개 범위 변경' }))
        expect(await screen.findByRole('alert')).toHaveTextContent('새로고침')
        expect(update).not.toHaveBeenCalled()
    })
})
