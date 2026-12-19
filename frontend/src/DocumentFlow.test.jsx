import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import App from './App.jsx'
import { useAuth } from './contexts/AuthContext.jsx'
import { getDocuments, getDocument, uploadDocument } from './api/documents.js'

vi.mock('./contexts/AuthContext.jsx', () => ({ useAuth: vi.fn() }))
vi.mock('./api/documents.js', () => ({ getDocuments: vi.fn(), getDocument: vi.fn(), uploadDocument: vi.fn() }))

beforeEach(() => {
    vi.resetAllMocks()
    useAuth.mockReturnValue({ user: { id: 7, name: '등록자', role: 'MANAGER' }, isChecking: false, logout: vi.fn() })
})

function mount(path) {
    return render(<MemoryRouter initialEntries={[path]}><App /></MemoryRouter>)
}

describe('실제 라우트의 문서 흐름 (Mock API)', () => {
    it('등록 → 목록 → 이름 클릭 → 상세 화면을 연결한다', async () => {
        const document = { id: 1, name: 'guide.txt', content: '입사 안내', preview: '입사 안내' }
        uploadDocument.mockResolvedValue(document)
        getDocuments.mockResolvedValue([document])
        getDocument.mockResolvedValue(document)
        const user = userEvent.setup()
        mount('/documents/new')
        const file = new File(['입사 안내'], 'guide.txt', { type: 'text/plain' })
        await user.upload(screen.getByLabelText('파일 선택'), file)
        await user.click(screen.getByRole('button', { name: '등록' }))
        await user.click(await screen.findByRole('link', { name: 'guide.txt' }))
        await screen.findByRole('heading', { name: 'guide.txt' })
        expect(screen.getByText('입사 안내')).toBeInTheDocument()
        expect(uploadDocument).toHaveBeenCalledWith(file, { visibility: 'DEPARTMENT', departmentId: '' })
        expect(getDocument).toHaveBeenCalledWith('1')
    })

    it('비로그인은 상세 화면 대신 로그인 화면을 본다', async () => {
        useAuth.mockReturnValue({ user: null, isChecking: false })
        mount('/documents/1')
        await screen.findByRole('heading', { name: 'Needle 로그인' })
        expect(getDocument).not.toHaveBeenCalled()
    })

    it('직원은 상세 조회가 가능하지만 등록 주소는 차단된다', async () => {
        useAuth.mockReturnValue({ user: { name: '직원', role: 'EMPLOYEE' }, isChecking: false })
        getDocument.mockResolvedValue({ id: 1, name: 'guide.txt', content: '본문' })
        const view = mount('/documents/1')
        await screen.findByRole('heading', { name: 'guide.txt' })
        view.unmount()
        mount('/documents/new')
        await screen.findByRole('heading', { name: '접근 권한이 없습니다' })
        expect(uploadDocument).not.toHaveBeenCalled()
    })
})
