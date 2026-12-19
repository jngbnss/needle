import { beforeEach, describe, expect, it, vi } from 'vitest'
import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Link, MemoryRouter, Route, Routes } from 'react-router-dom'
import DocumentDetail from './DocumentDetail.jsx'
import { getDocument } from '../api/documents.js'

vi.mock('../api/documents.js', () => ({ getDocument: vi.fn() }))
vi.mock('../contexts/AuthContext.jsx', () => ({ useAuth: () => ({ user: { role: 'EMPLOYEE' } }) }))
beforeEach(() => vi.resetAllMocks())

function renderDetail() {
    return render(<MemoryRouter initialEntries={['/documents/1']}>
        <Link to="/documents/2">다른 문서</Link>
        <Routes>
            <Route path="/documents/:id" element={<DocumentDetail />} />
            <Route path="/documents" element={<p>문서 목록 화면</p>} />
        </Routes>
    </MemoryRouter>)
}

describe('문서 상세', () => {
    it('로딩 후 이름과 본문을 보여주며 HTML은 실행하지 않는다', async () => {
        const content = '첫째 줄\n<script>unsafe()</script>'
        getDocument.mockResolvedValue({ id: 1, name: 'guide.txt', content })
        const { container } = renderDetail()
        expect(screen.getByRole('status')).toHaveTextContent('문서를 불러오는 중')
        await screen.findByRole('heading', { name: 'guide.txt' })
        expect(container.querySelector('.document-detail-content').textContent).toBe(content)
        expect(container.querySelector('script')).toBeNull()
        expect(getDocument).toHaveBeenCalledWith('1')
    })

    it('없는 문서 안내 후 문서함으로 돌아갈 수 있다', async () => {
        getDocument.mockRejectedValue(Object.assign(new Error('문서를 찾을 수 없습니다.'), { status: 404 }))
        const user = userEvent.setup()
        renderDetail()
        expect(await screen.findByRole('alert')).toHaveTextContent('문서를 찾을 수 없습니다.')
        await user.click(screen.getByRole('link', { name: '문서함으로 돌아가기' }))
        expect(screen.getByText('문서 목록 화면')).toBeInTheDocument()
    })

    it('조회 실패 후 다시 시도한다', async () => {
        getDocument.mockRejectedValueOnce(new Error('연결 실패'))
            .mockResolvedValueOnce({ id: 1, name: 'guide.txt', content: '본문' })
        const user = userEvent.setup()
        renderDetail()
        await user.click(await screen.findByRole('button', { name: '다시 시도' }))
        await screen.findByRole('heading', { name: 'guide.txt' })
        expect(screen.queryByRole('alert')).not.toBeInTheDocument()
        expect(getDocument).toHaveBeenCalledTimes(2)
    })

    it('다른 문서로 이동하면 이전 응답이 새 화면을 덮지 않는다', async () => {
        let finishFirst
        getDocument.mockImplementationOnce(() => new Promise((resolve) => { finishFirst = resolve }))
            .mockResolvedValueOnce({ id: 2, name: 'second.txt', content: '둘째 본문' })
        const user = userEvent.setup()
        renderDetail()
        await user.click(screen.getByRole('link', { name: '다른 문서' }))
        await screen.findByRole('heading', { name: 'second.txt' })
        await act(async () => { finishFirst({ id: 1, name: 'old.txt', content: '이전 본문' }) })
        expect(screen.queryByRole('heading', { name: 'old.txt' })).not.toBeInTheDocument()
        expect(screen.getByText('둘째 본문')).toBeInTheDocument()
    })
})
